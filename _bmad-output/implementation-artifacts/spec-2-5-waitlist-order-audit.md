---
title: '2-5 候补顺序审计'
type: 'feature'
created: '2026-12-01'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: ac9bd81cde1211e9ecc889989a8ed55a03003f1c
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 补位/退出/清空只留下各自的审计行，但「加入候补」从未写审计（2-1 明确留给 2-5），也没有任何接口能把 `audit_log` 还原成某一时刻的候补顺序。管理员无法回答「某次补位时谁排第几、为什么是他」，FR-11/NFR-2 的「任意时点顺序可追溯还原」缺最后一环。

**Approach:** ① `joinWaitlist()` 增写 `join` 审计（actor=学生、seq=加入时顺序号、cohort/sort_ts、after=候补行 JSON 含行 id），与写入同事务。② 新增管理员只读接口 `GET /api/admin/lectures/{id}/waitlist-audit?at=<ISO8601>`：取该讲座 `created_at ≤ at` 的审计事件按 id 顺序回放——`join` 放入、`leave`/`clear`/`promote` 按 `before` JSON 的行 id 移出——再按 `(cohort, sort_ts, 行 id)` 排序并读时计算 `seq`，关联 `user` 表补学号/姓名；`at` 缺省取当前时刻。③ `AdminHome.vue` 增加「候补顺序审计」卡片（讲座 id + 时点 → 结果表格）。

## Boundaries & Constraints

**Always:**

- `join` 审计与候补行写入同一事务（规则 10）：`action='join'`、`actor_type='user'`、`actor_id=学生`、`seq=写入后顺序号`（`findSeqNumber`）、`cohort`、`sort_ts`、`after`=候补行 JSON（含 `id`、`studentId`、`cohort`、`sortTs`、`joinedAt`）；不写 `before`。
- 顺序重建口径与业务排序一致（规则 12/13）：`ORDER BY CASE cohort WHEN 'front' THEN 0 ELSE 1 END, sort_ts, id`，`seq` 读时计算不落库；结果中的 `sortTs`/`joinedAt` 取被回放的 `join` 事件（重新加入视为新生命周期）。
- 时间一律 UTC：`at` 与审计 `created_at` 均为 `Instant`（规则 7）；`at` 缺省用注入 `Clock` 的当前时刻。
- 回放只认 `created_at ≤ at` 的事件，按 `audit_log.id` 升序（同一秒内仍保序）；未知 `action` 忽略；被移除的行 id 不在队列时忽略（幂等）。
- 接口仅管理员可用（`/api/admin/**` 规则 14）；讲座不存在 → 404 `NOT_FOUND`；`at` 非法 → 400 `VALIDATION_ERROR`。
- 学号/姓名按 `actor_id` 批量查 `user` 表；用户缺失时字段为 `null`，不影响顺序重建。
- 前端只做输入收集与展示：时点按 Asia/Shanghai 选择、转 UTC 发送，结果时间展示转 Asia/Shanghai（规则 7/15）；后端错误文案透传。

**Never:**

- 不改表结构、不新增迁移、不新增错误码；不为历史（2-5 前）缺 `join` 审计的讲座补数据。
- 不实现 3-3 的通用操作日志页、3-1 扩容、3-2 导出。
- 不做写操作、不加锁、不开事务（纯只读回放）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 重建当前顺序 | 3 条 join（1 front、2 normal） | 按 `(cohort, sort_ts, id)` 返回 seq 1..3、学号/姓名/cohort/sortTs/joinedAt | N/A |
| 指定过去时点 | `at` 早于某次 join/leave | 该事件不计入，返回 `at` 时刻的队列 | N/A |
| 退出后重建 | join A、B 后 leave A | 只剩 B，seq 重排为 1 | N/A |
| 补位/清空后重建 | promote 或 clear 消费了行 | 被消费行不在结果中 | N/A |
| 重新加入 | A join → leave → 再次 join | `at` 在再加入后时按新 `sort_ts` 排到当前位置 | N/A |
| 无事件 | 讲座无审计行 | 空列表 | N/A |
| 讲座不存在 | 锁外查询无该讲座 | 404 `NOT_FOUND` | 查无 |
| `at` 非法 / 越权 / 未认证 | 非 ISO-8601 / 学生 / 匿名 | 400 / 403 / 401 envelope | 规则 14 |

</frozen-after-approval>

## Code Map

- `.../service/LectureService.java` -- `joinWaitlist()`（340 起）在 `waitlistMapper.insert` 成功后、返回前写 `join` 审计（复用 `waitlistSnapshot`，`seq` 用 `findSeqNumber` 的返回值）。
- `.../mapper/AuditLogMapper.java` + `mapper/AuditLogMapper.xml` -- 新增 `findByLectureUpTo(lectureId, at)`：`lecture_id=? AND created_at <= ? ORDER BY id`。
- `.../mapper/UserMapper.java` + `mapper/UserMapper.xml` -- 新增 `findByIds(List<Long> ids)`（`SELECT id,username,password_hash,name,role ... WHERE id IN (...)`）。
- 新增 `.../service/WaitlistAuditService.java` -- 只读回放：查讲座（新 `LectureMapper.findById`）→ 取事件 → 按行 id 增删 → 排序算 seq → 批量查用户 → 组装视图。
- 新增 `.../domain/WaitlistOrderEntry.java`、`.../domain/WaitlistOrderView.java`（record）-- 响应 DTO。
- `.../mapper/LectureMapper.java` + XML -- 新增 `findById(Long id)`（读路径，不加锁）。
- `.../controller/AdminController.java` -- 新增 `GET /lectures/{id}/waitlist-audit`（`@RequestParam(required=false) Instant at`）→ `ApiResponse<WaitlistOrderView>`；构造器增注入 `WaitlistAuditService`。
- 测试：新增 `WaitlistAuditServiceTest`（@SpringBootTest + `@Sql({"/cancelpromotion-schema.sql","/usermapper-schema.sql"})`，直接插审计行控制 `created_at`）、`WaitlistAuditControllerTest`（@WebMvcTest(AdminController.class)，200/404/400/401/403）；`AuditLogMapperTest`（新切片）与 `UserMapperTest` 增查询用例。
- `JoinWaitlistServiceTest` -- 改 `@Sql("/cancelpromotion-schema.sql")`（原 `joinwaitlist-schema.sql` 无 `audit_log`），增 join 审计断言；`AuthSecurityTest`/`LectureControllerTest`（均 `@WebMvcTest(AdminController.class)`）补 `@MockitoBean WaitlistAuditService`。
- 前端 `src/views/AdminHome.vue` -- 新增「候补顺序审计」卡片：讲座 id + 可选时点（Asia/Shanghai 选择、转 UTC 发送）+ 查询按钮；结果表格展示 seq/学号/姓名/cohort/加入时间（转 Asia/Shanghai），错误文案透传；沿用 `request`/`ApiError` 与既有表单卡片样式。

## Tasks & Acceptance

**Execution:**

- [x] `.../service/LectureService.java` -- `joinWaitlist()` 写 `join` 审计（同事务，seq/cohort/sort_ts/after）-- 加入留痕
- [x] `.../mapper/AuditLogMapper.java` + XML、`.../mapper/LectureMapper.java` + XML、`.../mapper/UserMapper.java` + XML -- `findByLectureUpTo`、`findById`、`findByIds` -- 回放与姓名查询
- [x] `.../service/WaitlistAuditService.java` + 两个 DTO -- 按审计事件回放还原任意时点顺序并算 seq -- FR-11 核心
- [x] `.../controller/AdminController.java` -- `GET /api/admin/lectures/{id}/waitlist-audit?at=` -- 管理员查询入口
- [x] 测试类 -- 服务回放矩阵、控制器契约、mapper 切片、join 审计断言 -- 覆盖 I/O 矩阵
- [x] `AdminHome.vue` -- 「候补顺序审计」查询卡片与结果表格（时点 UTC 转换、错误透传）-- 管理员可操作

**Acceptance Criteria:**

- Given 一场讲座有多名学生加入候补，when 管理员查询当前顺序，then 返回按 `(cohort, sort_ts, 行 id)` 排序的 seq 1..N，含学号/姓名/cohort/sortTs/joinedAt。
- Given 指定过去时点，when 查询，then 只回放该时点前的 join 与移除事件，返回该时点的顺序。
- Given 某行已被 leave/clear/promote 消费，when 查询其后的时点，then 该行不出现在结果中。
- Given 学生退出后重新加入，when 查询再加入后的时点，then 其按新 `sort_ts` 排在当前位置（新生命周期）。
- Given 讲座不存在 / `at` 非法 / 学生或匿名访问，then 404 / 400 / 403 / 401。
- Given 管理员在页面填入讲座 id 与时点，when 查询，then 表格按 seq 展示学号/姓名/cohort/加入时间（Asia/Shanghai）。
- Given 核查代码，when 检查，then `join` 审计与候补写入同事务、重建口径与规则 12 一致、接口不写任何行。

## Implementation Notes

- `joinWaitlist()` 在候补行写入后、返回前写 `join` 审计：`actor_type='user'`、`actor_id=学生`、`seq=findSeqNumber`、`cohort/sort_ts`、`after=waitlistSnapshot(entry)`（含行 id）、无 `before`；与写入同事务，审计失败整体回滚（`joinAuditFailureRollsBackWaitlistInsert`）。
- 新增 `WaitlistAuditService.reconstruct(lectureId, at)`：`LectureMapper.findById` 校验存在（404）→ `AuditLogMapper.findByLectureUpTo` 按 id 升序取 `created_at ≤ at` 事件 → `join` 按 after JSON 行 id 放入、`leave`/`clear`/`promote` 按 before JSON 行 id 移出（未知 action 与被移除行缺失均忽略）→ 按 `(cohort, sort_ts, 行 id)` 排序算 `seq` → `UserMapper.findByIds` 批量补学号/姓名（缺失为 null）。纯只读、不加锁、不开事务；`at` 缺省取注入 `Clock`。
- 新增 `AdminController GET /lectures/{id}/waitlist-audit?at=`（`/api/admin/**` 既有 admin 门禁）；`at` 非法经全局类型不匹配映射 400 `VALIDATION_ERROR`。`AuthSecurityTest`/`LectureControllerTest` 补 `WaitlistAuditService` mock；`UserMapper` 不再是单方法接口，`AuthSecurityTest` 的桩改为匿名实现。
- 前端 `AdminHome.vue` 新增「候补顺序审计」卡片：讲座 id + 可选时点（按 Asia/Shanghai 墙钟解释后转 UTC 发送），结果表格展示 seq/学号/姓名/cohort/加入时间（Asia/Shanghai），错误文案透传。
- 测试：`WaitlistAuditServiceTest`(10，回放矩阵)、`WaitlistAuditControllerTest`(6，契约/401/403/400/404)、`AuditLogMapperTest`(2)、`UserMapperTest`(+2)、`LectureMapperTest`(+1)、`JoinWaitlistServiceTest`(2，join 审计 + 回滚)。
- 验证：后端全量 199 tests、0 failures、0 errors；前端 `npm run build` 成功。工作区 `mvn clean package` 仍被用户已运行的后端进程锁 jar 阻断（未终止该进程），隔离副本 `clean package` 已 BUILD SUCCESS。
- 残余：2-5 之前无 `join` 审计的历史候补行无法回放还原（不做历史补数据）；`audit_log.created_at` 为秒精度，同一秒内事件靠自增 id 保序。
- 评审补丁：`readObject` 捕获坏 JSON 按无效事件忽略、用户查询空安全；新增 `WaitlistAuditRoundTripTest`(3) 用真实服务写出的审计 JSON 往返验证 join/leave/promote/clear；`AdminHome.vue` 在讲座 id/时点变化时清空旧结果；删除已无引用的 `joinwaitlist-schema.sql`。
- 评审补丁后协调方全量复验：后端 `mvn test` 205 tests、0 failures、0 errors、0 skipped（`WaitlistAuditServiceTest` 13、`WaitlistAuditRoundTripTest` 3）；前端 `npm run build` 成功。工作区 `mvn clean package` 仍被用户已运行的后端进程锁 jar 阻断（未终止该进程）。

## Spec Change Log

## Review Triage Log

- BH1 `cancelRegistration()` 的脏行清理与 `promoteOne()` 的孤儿自愈直接删候补行且无审计，回放会把它们“复活” — low — 属实（2-3 代码路径），但只影响历史脏数据；补审计属改动 2-3 语义。defer：跨故事决定。
- BH2 `readTree` 未捕获异常，单条坏 JSON 让整个回放 500 且非统一 envelope — low — 属实（Jackson 3 异常非受检、全局无 catch-all）；正常写入的审计 JSON 不会坏，仅手工改库可达。patch：捕获后按无效事件忽略并补用例。
- BH3 `findByLectureUpTo` 无 action 过滤/LIMIT，`findByIds` 的 IN 无上限 — low — 单场审计行规模为一班学生的加入/退出事件，无证据表明可感知；加过滤/分页属新增面。拒绝。
- BH4 缺 `(lecture_id, created_at)` 复合索引 — low — 修复需新增迁移，与本故事「不改表结构」边界冲突；单场数据量小。拒绝。
- BH5 Java `nullsLast` 与 SQL `NULL` 排序不一致 — false — `sort_ts` 为 NOT NULL 列、join 快照必写；null 仅坏数据可达，且坏数据走 fallback。
- BH6 `findByIds` 多取 `password_hash` — low — 内部只读接口，无对用户可见影响；收窄投影属微优化。拒绝。
- BH7 action/cohort 字面量多处重复 — low — 抽取共享常量属新增抽象，无已证缺陷。拒绝。
- BH8 `LectureMapper.findById` 用 `SELECT *` 只为判存在 — low — 单行主键查询，无实际代价。拒绝。
- BH9 回放三查无事务/无快照一致性 — low — spec 明确「纯只读、不开事务」；删除竞态只导致空列表而非错误数据。拒绝。
- BH10 空队列与「2-5 前无 join 审计」不可区分 — low — 已在 Implementation Notes 记为残余；加 `incomplete` 标记属新增契约。拒绝。
- BH11 无法直接看到「某次补位为何是他」的事件时间线 — false — 属 3-3 通用日志页；本故事 AC 只要求任意时点队列快照。
- BH12 接受未来 `at` 并回显 — false — 未来时点的队列快照等于当前状态，语义正确。
- BH13 spec `in-review` 与 sprint `in-progress` 不一致、triage 空 — false — sprint 同步在 step-05，triage 本轮写入；非代码缺陷。
- BH14 Verification 段与实跑口径不一致 — low — 工作区 `mvn test` 已实测 199 tests 全绿；`clean package` 仅被用户进程锁阻断。修复即改 spec，按规则拒绝。
- BH15 Code Map 行号过期 — low — 修复即改 spec，按规则拒绝；评审后另行同步。
- BH16 I/O 矩阵遗漏若干边界行 — low — 修复即改 spec，按规则拒绝。
- BH17 `non_null` 使缺失用户的字段被省略而非 null — low — 前端用 `|| '—'` 容错，无可见故障；修复即改 spec 措辞。拒绝。
- BH18 无「真实写入 → 回放」的往返测试 — low — 属实：回放用例自写 JSON，`waitlistSnapshot` 键名改名会静默破坏。patch：加真实服务往返用例。
- BH19 `JoinWaitlistServiceTest` 改用 2-3 schema，`joinwaitlist-schema.sql` 成为死夹具 — low — 属实，且死夹具会持续漂移。patch：删除未引用夹具。
- BH20 回滚测试用 `@MockitoSpyBean` 全局 stub — low — 回滚路径仍被真实验证；更窄注入属测试技巧改进。拒绝。
- BH21 后端覆盖缺口（坏 JSON/缺 id/重复 id/秒边界/非数字 id/+08:00 等）— low — 坏 JSON 与缺 id 并入 P1 补丁；其余属过度覆盖或框架默认行为。部分 patch。
- BH22 管理端未展示回放的 `at` 与列标注 — low — AC 只要求 seq/学号/姓名/cohort/加入时间；补充展示属新增。拒绝。
- BH23 前端接口字段非空声明与 null 渲染 — low — 后端 `sortTs`/`joinedAt` 对正常行非空；缺用户仅影响脏数据。拒绝。
- BH24 前端时区换算两套机制、无往返验证 — low — 无前端测试框架（D-008）；`Intl` 与 UTC+8 换算对 Asia/Shanghai 一致。拒绝。
- BH25 时点选择可未来、分钟截断排除当前分钟内事件 — low — 留空即当前时刻，精确到秒由页面默认路径覆盖。拒绝。
- BH26 改讲座 id 后旧结果仍显示 — low — 属实且会误导并列查询。patch：id/时点变化时清空结果。
- BH27 架构文档仍以 seq/cohort/sort_ts 描述还原 — low — 与实现的「行 id 生命周期回放」不一致；修改规划文档超出本故事代码边界。defer。
- EC1 坏 JSON 致 500 — low — 与 BH2 同根因，合并补丁。
- EC2 全部 join 缺 studentId 时 `users.get(null)` NPE — low — 坏数据可达；`Map.of()` 拒 null 键属实。patch：空安全取值。
- EC3 `at` 超出 MySQL DATETIME/Timestamp 范围错误为 500 — low — 管理端日期控件不会产生极端年份；加范围守卫属新增校验。拒绝。
- EC4 死夹具 `joinwaitlist-schema.sql` — low — 与 BH19 同根因，合并补丁。
- V1 join 审计的 `created_at`/`sort_ts` 无断言、无真实 join 回放 — low — 验证缺口层已复现：把 `now` 提前仍全绿。patch：加 join→reconstruct 往返用例并断言。
- V2 回放的移除依赖 `before.id`，生产者测试未钉住 id — low — 已验证：投影去掉 id 后移除事件被忽略且全绿。patch：往返用例覆盖 leave/promote/clear。

## Design Notes

- **为什么用行 id 配对增删**：`audit_log` 无 `student_id` 列，但 `before`/`after` JSON 的候补行快照含行 `id`；以行 id 作为生命周期键，`join` 放入、`leave`/`clear`/`promote` 移出，重新加入自然产生新 id、新生命周期。
- **`seq` 读时计算而非信任审计值**：审计里的 `seq` 是事件发生时的位置；回放某时点的顺序按最终集合重排，口径与 `ROW_NUMBER` 一致。
- **纯读回放**：接口不加锁、不开事务，复用既有 `audit_log` append-only 语义；同一秒内事件仍按自增 id 保序。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增审计回放/接口/mapper 用例通过
- `cd lecture-waitlist-front && npm run build` -- expected: 构建成功（含新增审计查询卡片）

**Manual checks (if no CLI):**

- 管理员查询某讲座：当前顺序与列表页显示的候补顺序一致；把 `at` 调到某学生退出之前，该学生重新出现在原位置。
