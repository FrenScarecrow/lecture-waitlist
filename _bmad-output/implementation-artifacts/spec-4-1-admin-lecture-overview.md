---
title: '4-1 管理端讲座总览与操作入口'
type: 'feature'
created: '2026-12-11'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: 'f7919350f49fe53f9e4325ab1f09da9e2e181be2'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 管理员只能靠 UI 之外的渠道查找讲座 id，且看不到含已结束的全部讲座及报名/候补计数，无法从总览直接进入容量调整、候补顺序审计与报名名单导出。

**Approach:** 新增只读 `GET /api/admin/lectures`（`LectureMapper.findAllWithCounts()` + 新 `AdminLectureOverviewService` 用注入 `Clock` 派生三态）返回全部讲座；`AdminHome.vue` 新增「讲座总览」tab（表格、刷新、三个预填入口），发布成功后读取 `data.id` 显示并刷新总览。

## Boundaries & Constraints

**Always:**

- Controller 只取参/调 Service/返回；新只读查询放新 Service；SQL 只在 Mapper；新接口不加事务/锁、不写审计/通知（规则 1/2）。
- 时间一律 UTC；`status` 由后端用注入 `Clock` 派生：`now < startAt` → 已发布；`startAt ≤ now < endAt` → 已开始；`now ≥ endAt` → 已结束（规则 7、ADR-011）。
- 排序 `start_at DESC, id DESC`；统一 `{code,message,data}` envelope；`/api/admin/**` 复用 `SecurityConfig` 门禁（规则 14）：学生 403 `FORBIDDEN`、匿名 401 `UNAUTHORIZED`。
- 前端只做 UTC→Asia/Shanghai 展示；讲座 id 独立成列且始终可见；空列表「暂无讲座」，加载失败显示后端错误文案。

**Never:**

- 不改 `LectureService`、`LectureListItem`、`findNotEndedWithRemaining` 及既有接口语义；不改表结构/迁移；不新增计数列。
- 不改 3.1/3.2/3.3 故事卡与 spec、`experiment-a.md`、`experiment-a-y-review.md`、PRD、architecture/ADR、`V1__schema.sql`。
- 不做搜索/筛选/批量/分页；不引入前端测试框架或新依赖；不修改 3-1 容量卡片结构。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 三态边界 | 固定 Clock：`now < startAt` / `now == startAt` / `startAt ≤ now < endAt` / `now == endAt` | 已发布 / 已开始 / 已开始 / 已结束 | N/A |
| 含已结束 + 排序 | 三场讲座起止时间交错 | 全部返回，`start_at DESC, id DESC`；id 相同按 id 倒序 | N/A |
| 计数 | 一场 2 报名 3 候补；另一场无报名候补 | `registeredCount`/`waitlistedCount` 分别为 2/3 与 0/0 | N/A |
| 空列表 | 无讲座 | 200，`data: []` | N/A |
| 越权 | 学生 / 匿名 | 不返回数据 | 403 `FORBIDDEN` / 401 `UNAUTHORIZED` |
| 总览空态 | 前端列表为空 | 表格显示「暂无讲座」 | N/A |
| 加载失败 | 接口报错 | 显示后端错误文案 | 同左 |
| 三个入口 | 点击某行「容量调整/候补审计/导出名单」 | 切到对应 tab、预填该讲座 id、清空该 tab 上次结果/错误 | N/A |
| 发布成功 | `POST /api/admin/lectures` 返回 `data.id=N` | 提示「发布成功，讲座 id：N」，刷新总览 | N/A |

</frozen-after-approval>

## Code Map

- `.../controller/AdminController.java` — 新增 `GET /lectures`，返回 `ApiResponse<List<AdminLectureOverviewItem>>`；构造器增加第 5 个依赖 `AdminLectureOverviewService`，既有方法不动。
- 新增 `.../domain/AdminLectureOverviewRow.java` — MyBatis 结果 bean（默认构造 + getter/setter）：`id/title/startAt/endAt/capacity/registeredCount/waitlistedCount`，**不含 status**，作为 `findAllWithCounts()` 的 `resultType`。
- 新增 `.../domain/AdminLectureOverviewItem.java` — 响应 record：`id/title/startAt/endAt/capacity/status/registeredCount/waitlistedCount`。
- 新增 `.../service/AdminLectureOverviewService.java` — 注入 `LectureMapper` 与 `Clock`；查 Row、派生 status、构造 Item；不加事务（规则 2）。三态派生按 `LectureService.deriveStatus` 同口径在新服务内实现（不抽取共享工具，避免改既有服务）。
- `.../mapper/LectureMapper.java` + `resources/mapper/LectureMapper.xml` — 新增 `findAllWithCounts()`（additive，不改既有查询）：`SELECT l.id, l.title, l.start_at, l.end_at, l.capacity, (SELECT COUNT(*) FROM `registration` r WHERE r.lecture_id = l.id) AS registered_count, (SELECT COUNT(*) FROM `waitlist_entry` w WHERE w.lecture_id = l.id) AS waitlisted_count FROM `lecture` l ORDER BY l.start_at DESC, l.id DESC`。
- `src/views/AdminHome.vue` — 「发布讲座」之后新增「讲座总览」tab：刷新按钮 + 表格（id/标题/起止时间/容量/状态/报名数/候补数 + 操作列三个入口）；入口切 tab 并预填 `resizeLectureId`/`auditLectureId`/`exportLectureId`，同时清空对应结果与错误；发布成功后读 `data.id` 提示并刷新总览。复用既有 `formatShanghai` 与 `request`；不改容量卡片结构。
- 测试：新增 `AdminLectureOverviewServiceTest`（固定 `Clock`：三态边界、含已结束、计数、排序）、`AdminLectureOverviewControllerTest`（`@WebMvcTest(AdminController.class)`，mock 五个 Service 依赖：`LectureService`、`WaitlistAuditService`、`RegistrationExportService`、`AuditLogQueryService`、`AdminLectureOverviewService`；覆盖 200/403/401）、`LectureMapperTest` 增 `findAllWithCounts` 用例；既有 6 个 `@WebMvcTest(AdminController.class)`（`AuthSecurityTest`、`LectureControllerTest`、`WaitlistAuditControllerTest`、`CapacityAdjustmentControllerTest`、`RegistrationExportControllerTest`、`AuditLogControllerTest`）补 `@MockitoBean AdminLectureOverviewService`。

## Tasks & Acceptance

**Execution:**

- [x] `.../domain/AdminLectureOverviewRow.java` — 新增 mapper 结果 bean（无 status） — MyBatis 映射
- [x] `.../domain/AdminLectureOverviewItem.java` — 新增响应 record（含 status） — 响应契约
- [x] `.../mapper/LectureMapper.java` + XML — 新增 `findAllWithCounts()` — 全部讲座 + 读时计数
- [x] `.../service/AdminLectureOverviewService.java` — 查 Row、派生三态、映射 Item — 只读业务
- [x] `.../controller/AdminController.java` — 新增 `GET /lectures` — 管理员入口
- [x] `AdminHome.vue` — 讲座总览 tab、表格、刷新、三个预填入口、发布成功读 `data.id` — 管理端交互
- [x] 测试 — 新增服务/控制器测试、`LectureMapperTest` 用例、既有切片补 mock — 覆盖 AC
- [x] 验证 — `mvn test` 与 `./build.sh` 全绿并报告实际测试类/用例数 — 规则 20
- [x] `sprint-status.yaml` — in-progress → review → done，每次单独提交 — 跟踪要求（三次状态变更均已单独提交）

**Acceptance Criteria:**

- Given 管理员，when `GET /api/admin/lectures`，then 返回全部讲座（含已结束），按 `start_at DESC, id DESC`，含 id/标题/起止/容量/状态/报名数/候补数。
- Given 固定 `Clock`，when `now` 等于 `startAt` / 等于 `endAt`，then 状态为「已开始」/「已结束」。
- Given 学生或匿名访问，then 403 `FORBIDDEN` / 401 `UNAUTHORIZED`，且 Service 未被调用。
- Given 总览为空或加载失败，then 分别显示「暂无讲座」或后端错误文案。
- Given 某行三个入口，when 点击，then 切到对应 tab、预填讲座 id、清空该 tab 上次结果/错误。
- Given 发布讲座成功，then 提示包含 `data.id` 并刷新总览。
- Given 全量构建，then `mvn test` 全绿且 `./build.sh` 成功。

## Implementation Notes

- 后端：`AdminLectureOverviewRow`（bean，无 status）+ `findAllWithCounts()`（两条标量子查询派生计数，`ORDER BY l.start_at DESC, l.id DESC`）；`AdminLectureOverviewService` 用注入 `Clock` 派生「已发布/已开始/已结束」，单次只读查询不加事务（规则 2）；`AdminController` 构造器新增第 5 个依赖，`GET /api/admin/lectures` 仅取参/调 Service/返回 envelope。
- 前端：`AdminHome.vue` 在「发布讲座」后插入「讲座总览」tab（进入页面即加载 + 刷新按钮 + `empty-text="暂无讲座"` + 错误行），行内三个 link 按钮分别切 tab 并预填 `resizeLectureId`/`auditLectureId`/`exportLectureId` 且清空该 tab 结果与错误；发布成功改为读 `body.data.id` 提示「发布成功，讲座 id：N」并刷新总览。
- 测试：新增 `AdminLectureOverviewServiceTest`（8 例：三态边界 4 例 + 含已结束/顺序 + 计数 + 字段映射 + 空列表）、`AdminLectureOverviewControllerTest`（4 例：200/空列表/403/401，越权用例断言 Service 未被调用）、`LectureMapperTest` 增 2 例（排序+计数、空表）；6 个既有 `@WebMvcTest(AdminController.class)` 切片各补 `@MockitoBean AdminLectureOverviewService`。
- 验证：`mvn test` 44 个测试类 / 289 个用例全绿；`npm ci && npm run build` 成功（产物写入后端 `static/`）；`mvn clean package` BUILD SUCCESS（首次 `clean` 因 target 目录被占用失败，手动清理后重跑成功）。
- 评审修复（patch）：容量调整成功后刷新总览；总览三入口切行时清空上一场 `resizeCapacity`/`auditAt`；加载失败时隐藏总览表格、加载中空表文案显示「加载中…」；本段用例数更正为 8。
- 构建环境说明：本机无 Git Bash；WSL 执行 `./build.sh` 时第 1 步前端成功，第 2 步因 WSL 进程读不到 Windows `JAVA_HOME` 而失败，改用 Windows 原生 `mvn clean package` 等价完成（BUILD SUCCESS）。

## Spec Change Log

## Review Triage Log

| # | 来源 | 位置 | 发现 | 判定 | 证据 / 处置 |
|---|------|------|------|------|-------------|
| 1 | blind-hunter | `AdminHome.vue` onResize | 容量调整成功后总览不刷新，与发布成功即刷新不一致 | low | 已确认：成功分支只写 `resizeResult`。patch：成功后 `await loadOverview()` |
| 2 | blind-hunter | `AdminHome.vue` openResize/openAudit | 切到另一行时保留上一场 `resizeCapacity`/`auditAt`，可能误提交 | low | 已确认。patch：`openResize` 清空 `resizeCapacity`，`openAudit` 清空 `auditAt` |
| 3 | blind-hunter | `AdminHome.vue` loadOverview | 三条加载路径无请求序号，旧响应可能覆盖新数据 | low | 已确认真实但需并发/连点才触发；修法需新增请求序号状态。defer（见 deferred-work） |
| 4 | blind-hunter | `AdminHome.vue` 总览错误态 | 加载失败时表格仍显示「暂无讲座」，与错误文案矛盾；失败丢弃旧数据 | low | 已确认。patch：错误时隐藏表格，加载中空表文案显示「加载中…」；保留清空旧数据的既有取舍 |
| 5 | blind-hunter | `AdminHome.vue` onSubmit | `body.data.id` 无空值兜底，缺失时被误报为「发布失败」 | false | `LectureService.create` 仅在 insert 成功后返回带自增 id 的 `Lecture`，失败抛异常；不存在 200 + null data 的路径 |
| 6 | blind-hunter | `AdminLectureOverviewService.deriveStatus` | 三态口径复制自 `LectureService`，缺一致性护栏 | false | spec Design Notes 已明确接受复制以避免改 `LectureService`（约束禁止）；当前口径一致，未证明漂移 |
| 7 | blind-hunter | `LectureMapper.xml findAllWithCounts` | `ORDER BY start_at DESC` 无索引、结果无 LIMIT | false | 不分页是用户明确排除的范围；课程规模下无界全表可接受；改索引需动 `V1__schema.sql`（冻结）；`idx_*_lecture_id` 论断仅针对两条 COUNT，成立 |
| 8 | blind-hunter | `README.md` | 未补 4.1 验收路径，测试数 275 已过期 | low | 已确认 README 需同步，但用户本轮明确限定只改 4.1 代码文件，文档更新超出范围。defer（见 deferred-work） |
| 9 | blind-hunter | `traceability.md` | 未登记 4.1 作为 FR-11/12/13 的管理端入口 | low | 同 #8：追溯表更新超出本轮显式文件范围。defer（见 deferred-work） |
| 10 | blind-hunter | 故事卡 4.1 | 故事卡 status 仍为 draft，与 sprint-status 未双写 | low | 项目 AI-1 要求双写。patch：故事卡随状态提交同步为 review/done |
| 11 | blind-hunter | 评审 diff | 状态变更与实现混在同一批改动 | false | git 历史已分开：a450a77（in-progress）、bd32ee0（实现）、035bb31（review） |
| 12 | blind-hunter | spec Implementation Notes | 写 ServiceTest「7 例」，实际 8 例 | low | 已确认。patch：Implementation Notes 更正为 8 例 |
| 13 | blind-hunter | `AdminLectureOverviewItem.status` | 仅中文字面量，无稳定英文码 | false | AC1 明确要求「已发布/已开始/已结束」；新增英文字段超出已批准契约 |
| 14 | blind-hunter | 总览表格 | 缺「余量」派生列 | false | 已批准字段清单无 remaining 列；增加即 scope creep |
| 15 | blind-hunter | spec 流程章节 | Spec Change Log / Review Triage Log 为空 | false | Review Triage Log 本次评审已填充；Spec Change Log 仅在 bad_spec 回环时写入，当前为空正确 |
| 16 | edge-case-hunter | `AdminHome.vue` onSubmit | 200 但 data 缺失时 TypeError 被吞为「发布失败」 | false | 同 #5，后端不存在该响应路径 |
| 17 | edge-case-hunter | `AdminHome.vue` loadOverview | 并发加载旧响应覆盖新列表 | low | 同 #3。defer |
| 18 | edge-case-hunter | `AdminHome.vue` openResize/openAudit | 上一场请求未返回即切行，旧结果回填到新讲座表单 | low | 已确认：resize/audit 原本就无请求序号；修法为新增状态。defer（见 deferred-work） |
| 19 | edge-case-hunter | `AdminHome.vue` openResize | 切换行保留上一场 `resizeCapacity` | low | 同 #2。patch |
| 20 | edge-case-hunter | `AdminHome.vue` 总览空态 | 加载中/失败时同时显示「暂无讲座」 | low | 同 #4。patch |
| 21 | edge-case-hunter | spec Implementation Notes | 用例计数 7 与代码 8 不符 | low | 同 #12。patch |
| 22 | verification-gap | `AdminHome.vue` 总览与入口 | 前端交互无自动化验证，`npm run build` 无法发现 tab/id/提示回归 | medium | 验证缺口评审已确认仓库无前端测试框架（D-010，spec 禁止引入）；维持手工验收并登记。defer（见 deferred-work） |
| 23 | 手工验收 | `AdminHome.vue` 总览「操作」列 | 手工验收发现操作列三个按钮折行 | low | 已确认。patch：flex + gap 12 + nowrap + 列宽 280 |

## Design Notes

- **Row 与 Item 分离**：MyBatis 用带 setter 的 Row，避免 record 映射问题；status 由 Service 派生后再构造响应 record。
- **为何不复用 `LectureListItem`**：它含学生视角字段且查询过滤 `end_at > now`，无法满足「含已结束」。
- **计数口径**：`COUNT(registration)` / `COUNT(waitlist_entry)` 读时派生，不落库、不维护冗余列（规则 6）；报名/候补表已有 `idx_*_lecture_id`。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn test` — expected: 全绿，报告测试类数与用例数
- `./build.sh` — expected: 前端 `npm ci && npm run build` 与后端 `mvn clean package` 均成功

**Manual checks (if no CLI):**

- 管理员登录后切「讲座总览」：id 列可见、已结束讲座可见、计数与状态正确；点击三个入口能切 tab 并预填 id；学生账号访问接口返回 403。
