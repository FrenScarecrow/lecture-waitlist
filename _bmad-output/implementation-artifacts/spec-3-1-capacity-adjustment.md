---
title: '3-1 容量调整'
type: 'feature'
created: '2026-12-05'
status: 'done'
baseline_commit: '464f8accd63f72c86a42326ff9c5b0af432e316a'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** FR-12 未实现：管理员发布后无法调整容量，扩容不能立即按候补顺序补位，缩容不能把超员报名者按「后报名者先移出」转入候补队首；3-3 已把 resize 审计留给本故事。

**Approach:** `LectureService` 新增唯一写入口 `resizeCapacity()`（`FOR UPDATE` 锁讲座行；扩容循环复用 `promoteOne()`；缩容按 `registered_at` 倒序移出并写 `cohort='front'` 候补，`sort_ts=first_entered_at`），同事务写 `resize` 审计；`AdminController` 新增 `PUT /api/admin/lectures/{id}/capacity`；`AdminHome.vue` 新增「容量调整」tab 并把 `resize` 加入日志动作筛选。

## Boundaries & Constraints

**Always:**

- 写事务第一步 `lockLectureById`（`FOR UPDATE`），锁后才 `COUNT`/改容量（规则 3/17）。
- 窗口 `[created_at, start_at − 60min]`（含边界）；`now > start_at − 60min` 一律 409 `CAPACITY_WINDOW_CLOSED`，状态非「已发布」由窗口隐式拒绝。
- 扩容：先 `UPDATE lecture.capacity` 并同步内存对象，再循环 `promoteOne(lecture, now)` 直至无空位或无候补；禁止另写补位逻辑（规则 5）。
- 缩容：仅当 `newCapacity < 当前报名数` 时，按 `registered_at DESC, id DESC` 取超员者，删除 `registration` 行并插入 `waitlist_entry(cohort='front', sort_ts=first_entered_at, joined_at=now)`；不触发补位；每个移出者同事务写站内通知「讲座容量调整，您的报名已转入候补队列」。
- 缩容移入者整体排在现有候补之前，内部按 `first_entered_at` 排序（ADR-007/规则 13）。
- 容量不变：200 no-op，不改库、不补位、不写审计。
- `resize` 审计与业务同事务（规则 10）：`actor_type='user'`、`actor_id=管理员`、`action='resize'`；`before/after` 含变更前后 `capacity/registeredCount/waitlistedCount`，`after.moved` 数组含 `studentId/registrationId/waitlistEntryId/sortTs/joinedAt`，供 2-5 回放与历史核对。
- `/api/admin/**` 仅管理员（规则 14）；学生 403 `FORBIDDEN`、匿名 401 `UNAUTHORIZED`；统一 `{code,message,data}` envelope；请求体 `capacity` 必填且 ≥1（422 `VALIDATION_ERROR`）。
- 时间 UTC、经注入 `Clock`（规则 7/19）；缩容移入的 `sort_ts` 直接读报名行，不查 `audit_log`（AC 11）。

**Never:**

- 不新增 Flyway 迁移、不改表结构；不改 `promoteOne()` 签名与既有补位语义。
- 不改 2-2/2-3/2-4 既有行为、CSV 导出、日志查询服务；不做 3.1 之外的容量调整历史页。
- 不提供批量/预览/撤销接口；不维护冗余计数列（规则 6）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 扩容有候补 | 容量 1→3，报名 1、候补 3 | 按队首补 2 人；报名=3、候补=1；补位者收站内通知 | N/A |
| 扩容无候补 | 容量 1→5，报名 1 | 仅改容量，报名数不变 | N/A |
| 缩容超员 | 容量 5→2，报名 5 | 后报名 3 人转 `front`；报名=2；不触发补位；移出者各收 1 条转入候补通知 | N/A |
| 缩容不超员 | 容量 5→4，报名 2 | 仅改容量 | N/A |
| 缩容有存量候补 | 2 名 `normal` 候补 | 移入者排在 `normal` 之前，内部按 `first_entered_at` | N/A |
| 窗口外 | `now > start_at − 60min` / 已开始 | 无变更、无审计 | 409 `CAPACITY_WINDOW_CLOSED` |
| 讲座不存在 | 任意 | 无副作用 | 404 `NOT_FOUND` |
| 容量相同 | new = old | 200，返回当前计数，无审计 | N/A |
| 非法容量 | 0 / 缺失 / 非整数 | 无副作用 | 422 `VALIDATION_ERROR` |
| 越权 | 学生 / 匿名 | 不泄露 | 403 / 401 |
| 并发扩容 | 两请求同时 1→2 | 锁串行，只补 1 人 | N/A |

</frozen-after-approval>

## Code Map

- `.../service/LectureService.java` -- 新增 `resizeCapacity(Long actorId, Long lectureId, int newCapacity)`：锁行、窗口、增减容、审计、返回结果 DTO；复用 `promoteOne()`（L283-351）、`toJson()` 与快照风格（L560-601）；仿 `cancelRegistration()`（L216-268）的锁后校验结构。
- `.../mapper/LectureMapper.java` + `resources/mapper/LectureMapper.xml` -- 新增 `updateCapacity(id, capacity)`；`lockLectureById` 直接复用。
- `.../mapper/RegistrationMapper.java` + XML -- 新增 `findLatestByLecture(lectureId, limit)`（`ORDER BY registered_at DESC, id DESC LIMIT ?`）与 `deleteByIdAndLecture(id, lectureId)`。
- `.../mapper/WaitlistMapper.java` + XML -- 新增 `countByLecture(lectureId)`；`insert` 直接复用（写 `front` 行）。
- `.../controller/AdminController.java` -- 新增 `PUT /lectures/{id}/capacity`，`@Valid` 解析 `ResizeCapacityRequest`，`principalId()` 取管理员 id，返回 `ApiResponse<ResizeCapacityResult>`。
- 新增 `.../controller/ResizeCapacityRequest.java`（`record`，`@NotNull @Min(1) Integer capacity`）与 `.../domain/ResizeCapacityResult.java`（`record(lectureId, previousCapacity, capacity, registeredCount, waitlistedCount, promotedCount, movedCount)`）。
- `src/views/AdminHome.vue` -- 在「发布讲座」后新增「容量调整」tab（讲座 id + 新容量 + 提交/loading/错误/结果摘要），`LOG_ACTIONS`/`ACTION_LABELS` 加 `resize`；沿用 `request()` 与 `.publish-*` 样式（L689-793）。
- `.../service/WaitlistAuditService.java` -- 新增 `resize` 分支：读取 `after.moved` 数组，按 `waitlistEntryId/studentId/cohort/sortTs/joinedAt` 构造回放行加入队列（与 `join` 同口径）；未知/坏 JSON 仍忽略。
- 测试：`CapacityAdjustmentServiceTest`（仿 `CancelPromotionServiceTest`，H2 + `cancelpromotion-schema.sql`，覆盖矩阵/窗口/审计/通知，断言缩容移出者通知文案）、`CapacityAdjustmentConcurrencyTest`（仿 `CancelPromotionConcurrencyTest`，两并发扩容只补 1 人）、`CapacityAdjustmentControllerTest`（仿 `RegistrationExportControllerTest`，200/404/409/422/403/401）、`WaitlistAuditServiceTest` 增 resize 回放用例（缩容后 `front` 条目出现在队首）。
- 不改：`promoteOne()`、`cancelRegistration()`、`leaveWaitlist()`、`clearExpiredWaitlist()`、`V1__schema.sql`、`RegistrationExportService`、`AuditLogQueryService`。

## Tasks & Acceptance

**Execution:**

- [x] DTO（Request/Result）-- 定义 API 契约 -- 参数校验与响应边界
- [x] 三个 Mapper + XML -- 新增查询/更新/删除 -- 持久层
- [x] `LectureService.resizeCapacity` -- 锁行、窗口、扩容补位、缩容移入、resize 审计 -- FR-12 核心
- [x] `AdminController` -- PUT 端点 -- 管理员入口
- [x] `AdminHome.vue` -- 容量调整 tab + 日志动作 -- 管理员操作
- [x] 测试类 -- 覆盖 I/O 矩阵、窗口、权限、并发 -- 验证
- [x] `mvn test` + `npm run build` -- 全量回归 -- 验收

**Acceptance Criteria:**

- Given 容量 1、报名 1、候补 3，when 扩容到 3，then 按队列补入 2 人、报名=3、候补=1，补位者各收 1 条通知。
- Given 容量 5、报名 5（B 晚于 A 报名），when 缩容到 2，then A 保留、B 等 3 人进入 `front` 且按 `first_entered_at` 排序，报名=2，每人收到「讲座容量调整，您的报名已转入候补队列」。
- Given 缩容完成，when 查询缩容后的候补顺序审计，then 被移入者出现在 `front` 队列前部。
- Given 讲座开始前 61 分钟，when 调整容量，then 成功；Given 开始前 59 分钟或已开始，then 409 `CAPACITY_WINDOW_CLOSED`，无任何行变更。
- Given 学生或匿名用户，when 调容量接口，then 403 `FORBIDDEN` / 401 `UNAUTHORIZED`。
- Given 调整成功，when 查看关键操作日志，then 出现 `resize` 记录（操作人为管理员，before/after 含容量与计数）。

## Implementation Notes

## Spec Change Log

## Review Triage Log

| # | 来源 | 发现 | 判定 | 依据与处置 |
|---|------|------|------|-----------|
| 1 | blind-hunter | spec 的 Implementation Notes / Spec Change Log / Review Triage Log 为空 | low | 拒绝：修复即编辑本 spec，按规则一律拒绝；本表即本轮评审台账。 |
| 2 | blind-hunter | 非整数 capacity 未返回 422 | low | 拒绝：`GlobalExceptionHandler` 对 `HttpMessageNotReadableException` 固定 400，既有 `LectureControllerTest.malformedJsonReturns400Envelope` 已锁定全局契约；前端 `el-input-number` 无法产生非整数，改全局映射超出最小修复。 |
| 3 | blind-hunter | `after.moved` 未写 `cohort`，回放却读 `cohort` | false | `addResizedRows` 缺省回填 `front`，与缩容移入语义一致，回放结果正确。 |
| 4 | blind-hunter | 缩容通知未含讲座标题 | false | 冻结意图要求文案逐字为「讲座容量调整，您的报名已转入候补队列」，不得改动。 |
| 5 | blind-hunter | `deleteByIdAndLecture != 1` 时静默 `continue` | false | 全程持有 `lecture` 行锁，选中行在锁内不可能被并发删除，影响行数必为 1，坏结果不可达。 |
| 6 | blind-hunter | 缩容未防护同一学生已有候补行 | false | `register` 拒绝已候补、join/补位/取消共同维护互斥不变量，正常流程不存在同一学生双行；2-3 已自愈历史脏行。 |
| 7 | blind-hunter | 服务层未校验 `newCapacity ≥ 1` 与上限 | false | 唯一生产入口 Controller 已 `@Min(1)`；服务层非系统边界，无绕过路径，符合分层校验设计。 |
| 8 | blind-hunter | 「发布时间晚于开始前 60 分钟」窗口为空未定义 | false | 窗口冻结为 `[created_at, start_at − 60min]`，空窗口一律 409 即正确行为。 |
| 9 | blind-hunter | story AC6 引用不存在的「已发布」状态列 | false | 实现按时间派生状态，开始前 60 分钟后必为已发布，窗口拒绝与 AC 判定口径一致；spec Design Notes 已说明隐式拒绝。 |
| 10 | blind-hunter | 前端缩容无二次确认/影响预览 | low | 拒绝：意图明确不做预览/撤销；补确认弹窗属新增交互复杂度，且表单需显式输入讲座 id 与容量。 |
| 11 | blind-hunter | 容量不变时前端仍提示「调整成功」 | false | 请求确实成功，结果区已展示「容量 2 → 2」，不构成错误信息。 |
| 12 | blind-hunter | 结果区缺 `role="status"`，改输入后旧错误残留 | low | 转 patch：结果区补 `role="status"`；`watch` 中同时清空 `resizeError`。 |
| 13 | blind-hunter | 后端测试缺口（缩容 200、负数、并发组合） | low | 拒绝：缩容响应形状已由服务测试覆盖，负值与 0 同属 `@Min(1)`；扩容×缩容并发超出 I/O 矩阵要求。 |
| 14 | blind-hunter | 服务测试只覆盖 `source='direct'` | low | 拒绝：`resizeCapacity` 不读取 `registration.source`；ADR-007 断言（`sort_ts=first_entered_at`）已由缩容用例覆盖。 |
| 15 | blind-hunter | spec 的 I/O 矩阵缺行 | low | 拒绝：修复即编辑本 spec。 |
| 16 | blind-hunter | 审计 `after.moved` 不含 `source`/原报名时间 | false | 冻结契约限定 moved 字段；ADR-004 硬删除报名行即接受原始行不可回溯。 |
| 17 | blind-hunter | 窗口外与「已开始」共用「已截止」文案 | false | 对已开始讲座「已截止」同样成立，错误码与状态正确。 |
| 18 | edge-case-hunter | 缩容移出者已有 `waitlist_entry` 时唯一键冲突回滚 | false | 同 #6：互斥不变量下不可达，脏数据由 2-3 自愈。 |
| 19 | edge-case-hunter | `deleteByIdAndLecture` 影响行数不为 1 时静默跳过 | false | 同 #5：锁内影响行数必为 1。 |
| 20 | edge-case-hunter | 非整数 capacity 实际为 400 而非 422 | low | 拒绝：同 #2，全局异常契约与既有测试已锁定，前端无法产生该请求。 |
| 21 | verification-gap | 真实缩容→审计→回放无往返验证，`waitlistEntryId` 契约仅靠手写夹具 | low | 转 patch：在 `WaitlistAuditRoundTripTest` 增加真实缩容后审计 id 与真实候补行 id 一致、`reconstruct` 出现 front 行、补位后消失的用例。 |
| 22 | verification-gap | `findLatestByLecture` 的 `registered_at` 相同时 `id DESC` 兜底无测试 | low | 转 patch：在 `RegistrationMapperTest` 增加同 `registered_at`、不同 id 的排序用例，断言后插入者先被选中。 |
| 23 | verification-gap（其他） | 非整数 capacity 契约偏差无测试 | low | 拒绝：同 #2/#20。 |

## Design Notes

- **窗口判定**：只需 `now.isAfter(start_at − 60min)` 即拒绝；下界 `created_at ≤ now` 恒成立，且 `now < start_at` 使状态必为「已发布」，无需额外状态字段。
- **扩容为何循环 `promoteOne()`**：规则 5 要求唯一补位入口；每次调用在锁内重算计数，循环自然停在 `min(新容量, 原报名数 + 候补数)`。
- **缩容顺序**：`registered_at DESC, id DESC` 落实「后报名者先移出」；插入 `front` 用报名行 `first_entered_at` 作 `sort_ts`，与规则 13 一致。
- **容量不变 no-op**：重复提交不产生噪音审计，也不在无容量变化时触发补位。
- **`after.moved` 含 `waitlistEntryId`**：2-5 回放按该行 id 与后续 `promote`/`leave` 事件配对，保证缩容后审计页与真实队列一致。
- **无冗余计数列**：报名/候补数一律锁内 `COUNT(*)`（规则 6）。

## Verification

**Commands:**

- `cd lecture-waitlist-backend; mvn test` -- expected: 新增用例全绿，既有 234 tests 不回归
- `cd lecture-waitlist-front; npm run build` -- expected: 构建成功且产物落入后端 `static/`

**Manual checks (if no CLI):**

- 管理员页面调整容量，观察报名/候补计数变化；缩容后用「候补顺序审计」与「关键操作日志」核对 `front` 队列与 `resize` 快照。
