---
title: '2-4 退出候补与截止清空'
type: 'feature'
created: '2026-12-01'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: 111bac8d898688e03878b950bfaed42fb6d5e431
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 候补学生加入后无法退出（2-1 只提供加入），报名截止后也没有人清空队列：过期候补永久残留，候补学生永远收不到「未入选」结果。FR-10 要求截止前可主动退出、截止后 1 分钟内清空并通知，且全程留痕。

**Approach:** 新增 `POST /api/lectures/{id}/leave-waitlist`——写事务锁 `lecture` 行、校验窗口、硬删除该学生候补行并写 `leave` 审计，不产生空位、不触发补位；`StudentHome.vue` 对已候补且窗口内的行显示「退出候补」，成功后刷新列表。新增进程内 `@Scheduled(fixedDelay = 60s)` 清空任务：每轮扫描 `reg_deadline < now` 且仍有候补行的讲座（最多 20 场），逐场独立事务锁行、先删候补行、再逐行写站内通知与 `clear` 审计，删除影响行数为 0 则跳过（幂等）。

## Boundaries & Constraints

**Always:**

- 写事务第一步 `SELECT … FOR UPDATE` 锁 `lecture` 行（规则 3/17）；时间一律 UTC、`now` 在锁后取自已注入 `Clock`（规则 7/19）。
- 退出窗口与报名一致：`reg_open_at ≤ now < reg_deadline`；截止时刻起视为关闭，窗口外 409 `REG_WINDOW_CLOSED`；讲座不存在或未候补 → 404 `NOT_FOUND`。
- 退出只删该学生的 `waitlist_entry`，不写通知、不调 `promoteOne()`、报名数不变（AC1/AC2）。
- 退出审计同事务：`action='leave'`、`actor_type='user'`、`actor_id=学生`、`seq=删除前顺序号`、`cohort/sort_ts=被删行`、`before`=候补行 JSON（含 `studentId`、`joinedAt`）。
- 清空只由进程内 `@Scheduled(fixedDelay = 60s)` 驱动（规则 16/ADR-011），不用惰性清空、独立进程或消息队列。
- 每轮扫描条件 `reg_deadline < now` 且存在候补行，`ORDER BY reg_deadline, id LIMIT 20`；每场讲座一个独立事务。
- 每场清空：锁 `lecture` 行 → 取该讲座候补行（按 `(cohort, sort_ts, id)`）→ `DELETE` → 影响行数 0 则跳过 → 逐行写通知 `候补已清空：《{title}》（未入选）`（`is_read=false`）与 `action='clear'` 审计（`actor_type='system'`、`actor_id=null`、`seq=队列序号`、`cohort/sort_ts`、`before`=行 JSON），全部同事务（规则 10）；若该行学生同时已有 `registration`（历史脏行）仍删行并写审计，但不发「未入选」通知。
- 若锁行后讲座已不存在则跳过该场；若 `now < reg_deadline`（扫描结果已过期）则跳过该场，不删不写。
- 前端只做展示态派生（已候补且窗口内才显示按钮）并透传后端错误文案，窗口判定以后端为准（规则 15）；退出成功后刷新列表更新「已候补」标记。

**Never:**

- 不新增 Flyway 迁移、不改表结构、不新增错误码。
- 不实现 2-5 审计查询、3-1 扩容、F-3 通知页。
- 不写「加入候补」审计（2-1 无）、不通知主动退出者本人。
- 不在只读请求里夹带清空副作用（ADR-011 否决惰性清空）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 退出成功 | 窗口内 + 已候补 | 200；删该候补行；写 `leave` 审计（seq/cohort/sort_ts/before）；无通知、报名数不变 | N/A |
| 未候补退出 | 窗口内 + 无候补行 | 404 `NOT_FOUND`；不写任何行 | 查无行 |
| 截止后退出 | `now ≥ reg_deadline` | 409 `REG_WINDOW_CLOSED`；不删不写 | 窗口校验 |
| 讲座不存在 | 锁行返回空 | 404 `NOT_FOUND` | N/A |
| 清空到期讲座 | `now = reg_deadline + 61s`，2 场到期 + 1 场未到期 | 到期两场逐行删候补、写通知 + `clear` 审计；未到期不动 | N/A |
| 重复清空 | 已无候补行 | 删 0 行即跳过；无通知/审计 | 幂等 |
| 清空遇脏行 | 候补行学生同时已报名 | 仍删行并写 `clear` 审计；不发通知 | 历史脏数据 |
| 超过每轮上限 | 21 场到期讲座 | 首轮清 20 场，次轮清第 21 场 | 每轮 ≤ 20 |

</frozen-after-approval>

## Code Map

- `.../service/LectureService.java` -- 新增 `@Transactional leaveWaitlist(lectureId, studentId)`（锁行→窗口→`findSeqNumber`/行快照→删行→`leave` 审计）与 `@Transactional clearExpiredWaitlist(lectureId)`（锁行→校验截止→有序取行→删→通知+`clear` 审计）；复用 `lockLectureById`、`toJson`、`AuditLog`/`Notification`；不调 `promoteOne()`。
- `.../controller/LectureController.java` -- 新增 `POST /{id}/leave-waitlist` → `ApiResponse<Void>`（沿用 `principalId`）。
- `.../config/SecurityConfig.java` -- `/api/lectures/*/leave-waitlist` 加 `hasRole("student")`。
- `.../mapper/WaitlistMapper.java` + `mapper/WaitlistMapper.xml` -- 新增 `findByLectureAndStudent`、`findByLectureOrdered`（`ORDER BY CASE cohort WHEN 'front' THEN 0 ELSE 1 END, sort_ts, id`）、`deleteByLecture`（返回影响行数）；复用 `findSeqNumber`、`deleteByLectureAndStudent`。
- `.../mapper/LectureMapper.java` + `mapper/LectureMapper.xml` -- 新增 `findExpiredWaitlistIds(now, limit)`（`reg_deadline < ?` 且 `EXISTS` 候补，`ORDER BY reg_deadline, id LIMIT ?`）。
- 新增 `.../service/WaitlistClearScheduler.java` -- `@Scheduled(fixedDelay = 60_000)` 扫描并逐场调用 `clearExpiredWaitlist`（不同 bean，事务生效）。
- 新增 `.../config/SchedulingConfig.java` -- `@EnableScheduling` + `@ConditionalOnProperty(app.waitlist-clear.scheduler.enabled, matchIfMissing = true)`。
- 新增 `src/test/resources/application.properties` -- `app.waitlist-clear.scheduler.enabled=false`，避免后台任务干扰既有 `@SpringBootTest`；调度测试直接调用调度方法、用 `@TestConfiguration` 固定 `Clock`。
- 测试 `.../LeaveWaitlistServiceTest.java`、`.../WaitlistClearSchedulerTest.java`（固定 Clock = 截止后 61s，覆盖 21 场上限）、`.../LeaveWaitlistControllerTest.java`（`@WebMvcTest` 契约 + 401/403）；`WaitlistMapperTest`/`LectureMapperTest` 增新查询切片用例。测试 schema 复用 `cancelpromotion-schema.sql`（含通知/审计表）。
- 前端 `src/views/StudentHome.vue` -- 操作列新增「退出候补」按钮（`waitlisted && !registered && regStatus(row).state === 'open'`），调用 `POST /leave-waitlist`、toast、刷新列表；沿用 `request`/`ApiError` 与既有 loading 模式。

## Tasks & Acceptance

**Execution:**

- [x] `.../mapper/WaitlistMapper.java` + XML -- 新增 `findByLectureAndStudent`、`findByLectureOrdered`、`deleteByLecture` -- 退出快照/清空有序取行
- [x] `.../mapper/LectureMapper.java` + XML -- 新增 `findExpiredWaitlistIds(now, limit)` -- 每轮扫描到期讲座
- [x] `.../service/LectureService.java` -- `leaveWaitlist()` 与 `clearExpiredWaitlist()` -- 退出与清空主流程（含审计/通知同事务）
- [x] `.../service/WaitlistClearScheduler.java` + `.../config/SchedulingConfig.java` -- 进程内 60s 定时清空 -- 规则 16/ADR-011
- [x] `.../controller/LectureController.java` + `.../config/SecurityConfig.java` -- 新增学生专用退出接口 -- API 契约
- [x] `src/test/resources/application.properties` -- 测试默认关闭后台调度 -- 隔离既有测试
- [x] 测试类 -- `LeaveWaitlistServiceTest`、`WaitlistClearSchedulerTest`（固定 Clock = 截止后 61s，覆盖 21 场上限、脏行不通知）、`LeaveWaitlistControllerTest`、mapper 切片 -- 覆盖 I/O 矩阵
- [x] `StudentHome.vue` -- 操作列新增「退出候补」按钮与处理函数（成功 toast + 刷新，失败显示后端文案）-- 学生可操作

**Acceptance Criteria:**

- Given 窗口内且已候补，when `POST /leave-waitlist`，then 200、候补行删除、写 1 条 `leave` 审计（含 seq/cohort/sort_ts/before）、无通知、报名数不变。
- Given 未候补 / 截止后 / 讲座不存在，when 退出，then 404 / 409 `REG_WINDOW_CLOSED` / 404，且不写任何行。
- Given `Clock` 固定在截止后 61 秒且有 2 场到期候补，when 调度任务跑一轮，then 两场候补行清空、每个被清空学生收到 1 条通知、写 `clear` 审计。
- Given 已清空的讲座，when 再跑一轮，then 删除 0 行、无新增通知/审计。
- Given 21 场到期讲座，when 跑两轮，then 首轮清 20 场、次轮清 1 场。
- Given 未到期讲座仍有候补，when 调度任务运行，then 不做任何改动。
- Given 被清空候补行的学生同时已报名（脏行），when 清空，then 行被删除并写 `clear` 审计、但不发通知。
- Given 学生已候补且窗口内，when 查看学生端列表，then 操作列显示「退出候补」，点击成功后列表刷新为未候补并提示成功。
- Given 核查，when 检查代码，then 清空事务第一步为锁 `lecture` 行、先删后写通知/审计、退出不触发补位。

## Implementation Notes

- 后端按 Code Map 落地：`leaveWaitlist()`（锁行→窗口→删除前取 seq/快照→删行→`leave` 审计，无通知/无补位）与
  `clearExpiredWaitlist()`（锁行→校验严格过截止→有序取行→整场 DELETE→逐行通知 + `clear` 审计，脏行只审计不通知）。
- `WaitlistClearScheduler` 以 `@Scheduled(fixedDelay = 60_000)` 每轮扫描 `findExpiredWaitlistIds(now, 20)` 并逐场调用
  Service（不同 bean，事务生效）；`SchedulingConfig` 由 `app.waitlist-clear.scheduler.enabled` 控制，测试默认关闭。
- 前端 `StudentHome.vue` 操作列新增「退出候补」（`waitlisted && !registered && 窗口内`），成功后刷新列表；
  `canRegister` 增加 `!row.waitlisted`，脏态（未满 + 已候补）渲染「退出候补」而非必得 409 的「报名」。
- 测试新增 `LeaveWaitlistServiceTest`(9，含 reg_open_at=NULL、脏行、删除影响 0 行)、`LeaveWaitlistControllerTest`(7)、
  `WaitlistClearSchedulerTest`(6，含单场失败隔离)、`LeaveAndClearRollbackTest`(2，审计/通知失败回滚)、
  `WaitlistClearExpiredSkipTest`(4，清空跳过分支)、`SchedulingWiringTest`(3，属性开关 + 生产上下文 @Scheduled 注册)，
  并在 `WaitlistMapperTest`/`LectureMapperTest` 补 4 个切片用例；按评审要求仅运行覆盖改动文件的 24 个测试（0 失败），
  全量复验由协调方执行；前端 `npm run build` 成功。
- 打包验证备注：本机有运行中的 `lecture-waitlist-backend-0.1.0.jar` 占用 Windows 文件锁，`mvn clean package` 的
  repackage 重命名被阻塞；已用隔离副本执行 `mvn clean package -DskipTests` 验证打包成功（退出码 0）。
- 评审补丁后协调方全量复验：后端 `mvn test` 177 tests、0 failures、0 errors、0 skipped（含 `SchedulingWiringTest` 3、
  `LeaveAndClearRollbackTest` 2、`WaitlistClearExpiredSkipTest` 4、调度单场失败隔离 1、退出 null 窗口/脏行/删除 0 行 3）；
  前端 `npm run build` 成功。工作区 `mvn clean package` 仍被用户已运行的后端进程锁 jar 阻断（未终止该进程）。

## Spec Change Log

## Review Triage Log

- BH1 调度循环无单场 try/catch，一场异常中止本轮，且 `ORDER BY reg_deadline,id` 每轮先重试同一失败场 → 后续到期讲座可能永久得不到清空 — low — 属实（`WaitlistClearScheduler.java:39-41`）；与「每场独立事务」意图矛盾，但当前无失败场可复现。patch：逐场捕获 + 记录 error 后续跑。
- BH2 fixedDelay 60s + 每轮 20 场上限使 FR-10「截止后 1 分钟内清空」在 >20 场同时到期时不可保证 — low — 属实（21 场用例即断言次轮才清第 21 场），但这是 PRD 口径与规则 16 上限的既有冲突，非本故事引入。defer：产品/规则层面定口径。
- BH3 扫描无年龄/结束时间上限，停机后重启会给早已结束的讲座补发「未入选」通知 — low — 通知内容真实（确未入选）、FR-10 要求清空全部残留；加保留期/抑制通知属新增产品规则，且会让残留行永远不删。拒绝。
- BH4 未满（脏态）讲座清空时仍告知「未入选」而空位尚在 — false — 截止后报名已关闭，空位无人可取；通知语义正确。
- BH5 `deleteByLecture` 未校验影响行数与快照一致，可能删掉快照外行 — false — 所有 `waitlist_entry` 写路径（join/leave/cancel/promote/clear）均先锁 `lecture` 行，快照与删除之间无其他写入可达。
- BH6 单场逐行 3 条语句持锁、队列大时长事务 — false — 规则 16 强制「先删后写通知/审计、同事务」；单场队列规模为一班学生，无证据表明可感知阻塞。
- BH7 `clearExpiredWaitlist` 的跳过分支（讲座不存在/未到截止/候补为空/删除 0 行）无测试 — low — 属实，均属防御分支。patch：补跳过分支用例。
- BH8 退出分支未测（删除 0 行竞态、脏行退出、`reg_open_at=null`、`now==reg_open_at` 边界）— low — 属实。patch：并入 V2，补 null 窗口与脏行退出用例；删除 0 行竞态用 mock 覆盖。
- BH9 生产调度接线未验证 — low — 与 V1 同根因，合并补丁。
- BH10 无 leave-vs-clear/join 并发测试 — low — 所有写路径在讲座行锁上串行；deadline 边界由固定 Clock 的 409/清空用例分别覆盖；加并发夹具属新增复杂度。拒绝。
- BH11 无 leave/clear 回滚测试 — low — 与 V3 同根因，合并补丁。
- BH12 spec `in-review` 与 sprint-status `in-progress` 不一致、triage 空 — false — sprint 同步按工作流在 step-05 进行，triage 日志本轮正在写入；非代码缺陷。
- BH13 Verification 段与实际执行不一致 — low — 工作区 `mvn test` 已实测 164 tests 全绿（surefire 报告为证）；`clean package` 仅被用户已运行进程锁 jar 阻断。修复即改 spec Verification，按规则拒绝。
- BH14 前端退出按钮无二次确认/队列位置提示 — false — 与既有「取消报名」一致，均为点击即执行；spec 已批准该交互，无独立缺陷。
- BH15 调度无日志/无配置文档 — low — logger 缺失属实（与 BH1 一并补）；`matchIfMissing=true` 已在类注释说明，配置文档非必需。
- BH16 新测试耦合 2-3 的 `cancelpromotion-schema.sql` 并复制夹具 — low — 与既有「测试 DDL 漂移」defer 同源；抽取共享夹具属新增抽象。拒绝。
- EC1 `canRegister` 未排除已候补行：脏态（未满 + 已候补）渲染「报名」而非「退出候补」，点击必得 409 — low — 正常不变量下 waitlist 蕴含满员，仅脏数据可达；修复为一行条件。patch：`canRegister` 加 `!row.waitlisted`。
- EC2 单场异常中止本轮 — low — 与 BH1 同根因，合并补丁。
- EC3 持锁逐行写通知/审计阻塞并发 — false — 与 BH6 同根因（规则 16 强制同事务）；单场规模有限。
- EC4 1 分钟保证受 20 场上限影响 — low — 与 BH2 同根因，合并 defer。
- V1 调度激活从未经 Spring 调度机制验证（测试全局关闭属性、直接调方法）— low — 验证缺口层已复现：改错前缀/删 `@EnableScheduling` 仍全绿。patch：加 `ApplicationContextRunner` 条件装配用例 + `ScheduledTaskHolder` 注册断言。
- V2 NULL `reg_open_at` 分支未验证（schema 可空，兄弟接口均有 NULL 用例）— low — 已复现：把 NULL 当关闭或去空判仍全绿。patch：补 `reg_open_at=null` 的退出用例。
- V3 leave/clear 无回滚/部分失败验证（规则 10 仅注释声明）— low — 已复现：去掉 `@Transactional` 仍全绿。patch：仿 `CancelPromotionRollbackTest` 补两条回滚用例。

## Design Notes

- **清空逐行写审计**：2-5 要按 `seq/cohort/sort_ts` 还原清空时刻的队列顺序；一场一行聚合无法还原，故每个被清空候补行各写一条 `clear` 审计（`seq` = 删除前有序列表下标，与读时 `ROW_NUMBER` 同口径）。
- **扫描不加锁、每场单独事务**：扫描是普通读；每场清空才 `FOR UPDATE` + 独立事务，避免单轮长事务（规则 16）。
- **退出不触发补位**：退出不产生空位（报名数不变），即便讲座处于未满脏状态也不碰 `registration`；补位唯一入口仍只有 `promoteOne()`。
- **定时任务开关**：`@EnableScheduling` 由 `app.waitlist-clear.scheduler.enabled` 控制（默认开），测试默认关，调度测试直接调用方法以固定 Clock 验证，不受真实 60s 墙钟影响。
- **单场失败不中止本轮**：每场清空是独立事务，循环内 try/catch 用 slf4j 记录 error（含 lectureId）后继续下一场；
  失败场整体回滚、下一轮重试，避免按 `reg_deadline, id` 排序时同一失败场长期阻塞后续到期讲座。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增退出/清空/调度用例通过
- `cd lecture-waitlist-front && npm run build` -- expected: 构建成功（含新增「退出候补」按钮）

**Manual checks (if no CLI):**

- 满员 + 候补：截止前退出 → 列表「已候补」消失、队列前移、报名数不变；截止 1 分钟内候补学生收到「候补已清空」通知。
