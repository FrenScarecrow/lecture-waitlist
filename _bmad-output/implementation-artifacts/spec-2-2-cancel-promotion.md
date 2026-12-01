---
title: '2-2 取消触发直接补位'
type: 'feature'
created: '2026-12-01'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: d6c1045b10fbf99ede9cf35d83a4c79acb589d0e
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 满员讲座有人取消后，1-4 只释放名额、候补队列不动，候补学生只能干等；2-1 已让人排队，但没有按序补入的执行者，「报名 → 取消 → 补位」闭环缺最后一环。

**Approach:** 在 `cancelRegistration()` 同一事务内写取消审计并调用唯一补位入口 `promoteOne()`：锁候补队首行，`DELETE … WHERE id=? AND lecture_id=?` 影响行数为 1 才插入 `registration(source='promoted', first_entered_at=被消费行 sort_ts)`，同事务写站内通知与补位审计；无候补者仅释放名额。`register()` 增「已候补」互斥，防止孤儿候补行卡队首。

## Boundaries & Constraints

**Always:**

- 写事务第一步仍是 `SELECT … FOR UPDATE` 锁 `lecture` 行；取消/补位同事务（规则 3/10/17）。
- `promoteOne()` 是唯一补位入口（规则 4/5）：public、**不加** `@Transactional`，必须在已持有 `lecture` 行锁的事务内调用；3-1 扩容复用，禁止另写补位逻辑。
- 取队首 `ORDER BY CASE cohort WHEN 'front' THEN 0 ELSE 1 END, sort_ts, id LIMIT 1 FOR UPDATE`；原子消费 `DELETE … WHERE id=? AND lecture_id=?`，影响行数 ≠ 1 直接返回、不 INSERT（规则 18）。
- 补位报名 `source='promoted'`、`registered_at=now`（锁后取）、`first_entered_at=候补行 sort_ts`（ADR-004/007）。
- 补位通知文案 `您已补位成功：《{lecture.title}》`，与补位/审计同事务写（ADR-009）。
- 审计同事务：取消 `action='cancel'`、`actor_type='user'`、`actor_id=取消学生`、`before`=被删报名行 JSON；补位 `action='promote'`、`actor_type='system'`、`actor_id=null`、`seq=1`、`cohort/sort_ts=被消费行`、`before`=候补行 JSON（含 `studentId`）、`after`=新报名行 JSON（含 `studentId`）。
- `register()` 锁行、窗口校验、已报名校验后，若该学生已在候补 → 409 `DUPLICATE_WAITLIST`（文案「已加入候补，无法直接报名」）。
- 时间一律 UTC、`now` 经注入的 `Clock`（规则 7/19）。

**Never:**

- 不新增 Flyway 迁移、不改表结构、不加计数列。
- 不实现扩容补位（3-1）、退出候补/截止清空（2-4）、审计查询（2-5）、通知页（F-3）。
- 不新增错误码；不用异步/定时补位。
- 不改前端（本故事无 UI 契约变化）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 满员有候补取消 | 窗口内 + 已报名 + 队列非空 | 200；删报名行 + 补队首为 `promoted`，报名总数不变；wailist 行删除；写通知 + promote 审计 | N/A |
| 无候补取消 | 窗口内 + 已报名 + 队列空 | 200；仅报名 -1；写 cancel 审计；无通知/补位审计 | N/A |
| 未报名取消 | 窗口内 + 未报名 | 404 `NOT_FOUND`；不补位、不写任何审计 | 删 0 行 |
| 已候补学生直报 | 窗口内 + 未报名 + 已候补 | 409 `DUPLICATE_WAITLIST` | 互斥校验 |
| 窗口外取消 | `now < reg_open_at` 或 `now ≥ reg_deadline` | 409 `REG_WINDOW_CLOSED`；不补位 | 沿用 1-4 |
| 讲座不存在 | 锁行返回空 | 404 `NOT_FOUND` | N/A |
| 并发两个取消 + 1 候补 | 两取消并发 / 同一报名重复取消 | 只补 1 人、只 1 条补位通知/审计；多余空位保留；重复取消之一 404 | 行锁串行 + 原子删除 |

</frozen-after-approval>

## Code Map

- `.../db/migration/V1__schema.sql` -- `registration`/`waitlist_entry`/`notification`/`audit_log` 表已就位；本故事只读写，无迁移。
- `.../service/LectureService.java` -- `cancelRegistration()`（157-179）锁行→窗口→删行，需接入审计与 `promoteOne()`；`register()`（111-150）增已候补互斥；`joinWaitlist()`（187-235）不动。
- `.../mapper/LectureMapper.java` + XML -- `lockLectureById` 复用，不改。
- `.../mapper/RegistrationMapper.java` + XML -- `insert`/`countByLectureAndStudent`/`deleteByLectureAndStudent` 复用；2-2 增 `findByLectureAndStudent`（取消审计 before 快照）。
- `.../mapper/WaitlistMapper.java` + XML -- 现只有 `insert`/`countByLectureAndStudent`/`findSeqNumber`；增 `selectHeadForUpdate`、`deleteByIdAndLecture`。
- `.../controller/LectureController.java` -- `POST /{id}/cancel` 已存在，不改；无新接口。
- 新增 `.../domain/Notification.java`、`.../mapper/NotificationMapper.java` + XML -- 通知同事务写。
- 新增 `.../domain/AuditLog.java`、`.../mapper/AuditLogMapper.java` + XML -- 审计同事务写。
- 测试 `.../WaitlistMapperTest.java` -- 复用切片模式，2-2 增队首排序/`deleteByIdAndLecture` 用例；`joinwaitlist-schema.sql` 只有 3 表，本故事新建 `cancelpromotion-schema.sql`（含 notification/audit_log），并新增 `CancelPromotionServiceTest`/`CancelPromotionConcurrencyTest`/`PromotionAtomicConsumeTest`/`CancelPromotionRollbackTest`。
- 相关 `@WebMvcTest`（`LectureControllerTest`/`LectureListControllerTest`/`LectureRegisterControllerTest`/`LectureCancelControllerTest`/`JoinWaitlistControllerTest`，以及 `AuthControllerSliceTest`/`AuthSecurityTest`）-- `@Import(LectureService.class)` 并 mock 现有 mapper，需补 `NotificationMapper`/`AuditLogMapper` mock。
- 前端 `src/views/StudentHome.vue` -- 不改。

## Tasks & Acceptance

**Execution:**

- [x] `.../domain/Notification.java` + `.../mapper/NotificationMapper.java` + XML -- `insert`（user_id/text/is_read/created_at）-- 同事务写补位通知
- [x] `.../domain/AuditLog.java` + `.../mapper/AuditLogMapper.java` + XML -- `insert`（actor/lecture/action/seq/cohort/sort_ts/before/after/created_at）-- 同事务写取消/补位审计
- [x] `.../mapper/WaitlistMapper.java` + XML -- `selectHeadForUpdate`（排序含 id tiebreaker）、`deleteByIdAndLecture`（返回影响行数）-- 取队首 + 原子消费
- [x] `.../service/LectureService.java` -- 注入两 mapper；`cancelRegistration()` 写 cancel 审计后调 `promoteOne()`；新增 `promoteOne(lecture, now)`（无队首返回 / 删 0 行返回 / 插入 promoted 报名 + 通知 + promote 审计）；`register()` 增已候补互斥 -- 补位主流程
- [x] 5 个 `@WebMvcTest` -- 补 `@MockitoBean NotificationMapper`/`AuditLogMapper`；`LectureRegisterControllerTest` 补已候补直报 409 -- 切片上下文 + 互斥契约
- [x] `.../test/resources/cancelpromotion-schema.sql` + `.../CancelPromotionServiceTest.java` -- @SpringBootTest+H2 覆盖 I/O 矩阵（有/无候补、FIFO、404、first_entered_at、通知/审计落库、互斥）-- 服务集成验证
- [x] `.../CancelPromotionConcurrencyTest.java` -- 并发两次取消断言仅一条补位记录 -- NFR-2/规则 19

**Acceptance Criteria:**

- Given 满员 + 窗口内 + 该学生已报名 + 队列非空，when 取消，then 200、队首变 `promoted`、报名总数不变、候补行删除、通知与 promote 审计各 1 条。
- Given 队列为空，when 取消，then 200、仅报名 -1、写 cancel 审计、无补位通知/审计。
- Given 候补顺序（front 优先、同 cohort 按 sort_ts、同时间按 id），when 取消，then 被补者恰为队首且 `first_entered_at` = 该候补行 `sort_ts`。
- Given 并发两次取消（同一报名或两个名额 + 1 候补），when 完成，then 只产生一条补位报名/通知/审计，无二次补位。
- Given 原子消费影响行数为 0，when 补位，then 不 INSERT registration、直接返回。
- Given 该学生已候补，when `POST /register`，then 409 `DUPLICATE_WAITLIST`。
- Given 未报名/窗口外/讲座不存在，when 取消，then 404/409/404 且不触发补位。
- Given 核查代码，when 检查，then `promoteOne()` 是唯一补位入口、取消事务第一条 SQL 为 `FOR UPDATE` 锁 `lecture`、审计/通知与业务同事务。

### Review Findings

- [x] [Review][Defer] 存量孤儿候补行补位时撞 `UNIQUE(lecture_id, student_id)`（`DuplicateKeyException` → 409 `DUPLICATE_KEY`「资源已存在」、取消整体回滚、队首持续卡住）；取消者本人为队首时被立即补回、取消失效 [lecture-waitlist-backend/src/main/java/com/lecturewaitlist/service/LectureService.java:253] — deferred: 批准口径为「互斥不清理」，需 2-3 幂等加固或一次性数据修复；已登记 deferred-work
- [x] [Review][Defer] 测试 DDL 漂移：`cancelpromotion-schema.sql` 缺 V1 的四个索引、`registrationmapper-schema.sql` 的 `waitlist_entry` 用 `DATETIME` 而 V1 为 `DATETIME(6)` [lecture-waitlist-backend/src/test/resources/registrationmapper-schema.sql:32] — deferred: 与既有「测试 DDL 与 V1 漂移」同源，测试基础设施统一（Flyway-on-H2 或 Testcontainers）时处理
- [x] [Review][Defer] `audit_log.created_at` / `notification.created_at` 为秒精度，与 `registration.registered_at` 的微秒精度不一致，2-5 按时间对账可能有亚秒偏差 [lecture-waitlist-backend/src/main/resources/db/migration/V1__schema.sql:61] — deferred: V1 既有表结构，修复需新增迁移，超出本故事「不新增迁移」边界
- [x] [Review][Defer] `register()` 在 `lockLectureById` 之前取 `now`，与 `cancelRegistration()`/`joinWaitlist()` 的「锁后取 now」不一致 [lecture-waitlist-backend/src/main/java/com/lecturewaitlist/service/LectureService.java:134] — deferred: 1-3 既有代码（本故事未改该行），`registered_at` 轻微偏早无用户可见影响
- [x] [Review][Patch] `promoteOne()` 的 `boolean` 返回值无任何用例断言（唯一调用方丢弃返回值；`return true/false` 改错仍全绿，「3-1 据此判断是否补到人」契约未验证）[lecture-waitlist-backend/src/main/java/com/lecturewaitlist/service/LectureService.java:242]
- [x] [Review][Patch] 补位通知 `is_read=false` 与通知/审计 `created_at` 无字段级断言（写错为已读不会被发现，F-3 未读列表将失效）[lecture-waitlist-backend/src/test/java/com/lecturewaitlist/CancelPromotionServiceTest.java:82]
- [x] [Review][Patch] `twoCancelsWithSingleWaitlistPromotesOnlyOnce` 注释「registration 从 2 → 0 → 补 1」与实际锁串行轨迹（2→1→2→1）不符 [lecture-waitlist-backend/src/test/java/com/lecturewaitlist/CancelPromotionConcurrencyTest.java:96]
- [x] [Review][Patch] 并发测试以 `Instant` 直绑 `JdbcTemplate`，与同批测试「UTC 文本写入」的约定不一致（当前无时间断言，语义差异不会暴露）[lecture-waitlist-backend/src/test/java/com/lecturewaitlist/CancelPromotionConcurrencyTest.java:151]
- [x] [Review][Patch] 「满员 + 已候补」必须返回 `DUPLICATE_WAITLIST`（而非 `LECTURE_FULL`）的优先级无用例固定（现有用例容量 5、报名 0，绕开了该组合）[lecture-waitlist-backend/src/test/java/com/lecturewaitlist/LectureRegisterControllerTest.java:159]
- [x] [Review][Patch] deferred-work.md 中 2-2 的三条遗留项追加在「Deferred from: code review of spec-2-1」小节标题之下，来源归属错误 [\_bmad-output/implementation-artifacts/deferred-work.md:75]

#### Rejected

- low — deferred-work.md 2-1 段旧条目（「`promoteOne()` 保证互斥并清理」等）已过时：新 2-2 条目已记录真实处理方式；改历史台账属记账，不改代码。
- low — spec Implementation Notes 的 119/124 tests 数字不一致：修复即改 spec 本体。
- low — spec 分诊日志 BH5/BH6 已过时（所述遗漏在文档中已存在）：修复即改 spec 本体。
- low — spec 冻结矩阵 typo「wailist」与「未报名取消：删 0 行」的判定顺序描述：修复即改 spec 本体。
- false — `promoteOne()` 无容量校验：规则 5 参考实现同样无校验；调用方删除 1 行报名即保证 1 个空位；3-1 未实现，无实际可达路径。
- false — `promoteOne()` 无事务运行时断言：spec 明确要求 public 且不加 `@Transactional`，当前唯一调用方在事务内且已持锁。
- false — `PromotionAtomicConsumeTest` 覆盖「不可达」分支：测试显式以 mock 模拟并验证规则 18 规定的行为，真实并发由 `CancelPromotionConcurrencyTest` 覆盖。
- low — `cancelNotRegisteredReturns404NotFound` 的 delete stub 失效：404 由前置快照读触发，delete-0 为锁内防御分支，stub 无行为影响。
- low — 四个测试类重复夹具：抽取公共 fixture 属新增抽象，非直接修正。
- false — 新增查询用 `SELECT *`：`LectureMapper.xml:52` 既有同款写法；审计 JSON 由显式字段构建，新增列不会扩散。
- low — 审计断言仅用 `String.contains`：已覆盖关键字段；改为 JSON 反序列化属重写断言。
- false — cancel 审计无关联 promote 的字段：spec Boundaries 已固定字段集；同事务自增 id 顺序即可配对。
- false — 仅候补者取消返回 404「未报名该讲座」：其确实未报名，退出候补属 2-4 范围。
- low — sprint-status 为 `review` 而 spec frontmatter 为 `done`：修复需改 spec/跟踪文件，状态同步属构建流程职责。
- false — 「不改前端」与新增 409 `DUPLICATE_WAITLIST` 文案矛盾：前端仅透传后端 message，无源码改动，无 UI 契约变化。
- false — `promoteOne()` 无事务运行时保护：同「无事务运行时断言」，无实际可达故障路径。
- low — 并发测试缺 try/finally 与 worker 超时：`ready.await`/`future.get` 已有超时；补 try/finally 属新增防御代码。
- false — 取消 `now < reg_open_at` 分支未在 2-2 服务测试覆盖：`LectureCancelControllerTest#cancelBeforeWindowReturns409RegWindowClosed` 已用真实 `LectureService` 覆盖。
- low — sprint-status 与 spec status 冲突：同跟踪状态同步项，修复即改 spec。

## Implementation Notes

- 实现完成，7 项任务全绿。后端 `mvn clean package`：119 tests，0 failures，0 errors，BUILD SUCCESS（新增 `CancelPromotionServiceTest` 8、`CancelPromotionConcurrencyTest` 2）；前端 `npm run build` 成功（无源码改动，回归）。
- `cancelRegistration()`：锁 `lecture` 行 → 锁后取 `now` → 窗口校验 → `findByLectureAndStudent` 取快照（null → 404）→ 删除（0 行 → 404）→ 写 cancel 审计 → `promoteOne()`。
- `promoteOne(lecture, now)`：`selectHeadForUpdate`（`(cohort, sort_ts, id)`，`FOR UPDATE`）→ 无队首返回 → `deleteByIdAndLecture` ≠ 1 返回 → 插 `promoted` 报名（`first_entered_at=head.sortTs`）→ 通知「您已补位成功：《标题》」→ promote 审计（system/seq=1）。
- `register()`：已报名校验后增已候补校验 → 409 `DUPLICATE_WAITLIST`。
- 审计快照用 Jackson 3（Spring Boot 4 的 `tools.jackson.databind.ObjectMapper`）序列化小 Map；`audit_log` 无 `student_id` 列，`before/after` 显式带 `studentId` 供 2-5/3-3 还原。
- 为支持 `register()` 的已候补查询，`registrationmapper-schema.sql` 补建 `waitlist_entry`；`AuthControllerSliceTest`/`AuthSecurityTest` 因 `LectureService` 新依赖补了两个 mapper mock。
- 残余风险：仅 H2（MODE=MySQL）验证，无真实 MySQL 端到端；`promoteOne()` 依赖调用方事务（3-1 扩容必须在自己的事务内调用）；孤儿候补行仍由唯一约束兜底，未写跳过分支（2-3 加固）。
- 评审（step-04）patch 6 项：`promoteOne()` 改为返回 boolean（无队首/消费 0 行 false）；补位审计 before 补 `joinedAt`；`CancelPromotionServiceTest` 补 cancel/promote JSON 字段断言；`WaitlistMapperTest` 增 3 个队首/删除切片用例；新增 `PromotionAtomicConsumeTest`（消费 0 行不 INSERT）与 `CancelPromotionRollbackTest`（通知写失败整体回滚）。全量 `mvn clean package` 124 tests、0 failures；前端 `npm run build` 成功。
- 评审 defer：存量「已报名 + 已候补」孤儿行在补位时会自补或撞唯一约束（2-2 只阻止新增，清理留 2-3/数据修复）；测试 DDL 第三份副本与精度漂移；真实 MySQL 端到端。均已登记 `deferred-work.md`。

## Spec Change Log

## Review Triage Log

- BH1 `promoteOne` 返回 void、与批准计划的「无队首返回 false」不符 — low — 计划约定返回布尔值，实现为 void，3-1 需另查队列才知是否补到人；空位前置校验部分为 false（调用方保证本次确有 1 个空位，规则 5 伪代码亦无此校验）。patch：改为 boolean。
- BH2 / EC1 / V-other2 存量孤儿候补行（学生已报名且仍在候补）为队首时补位 INSERT 撞唯一约束 — medium — `GlobalExceptionHandler` 把 `DuplicateKeyException` 映射 409，事务回滚、取消失败且队首持续卡住；该脏数据由 2-2 前 `register()` 未校验造成，2-2 已阻止新增，存量清理 defer。
- BH3 补位审计 before 缺 `joined_at` — low — 正常候补 `sort_ts=joined_at` 尚可还原，front（3-1）会丢加入时间；快照补 `joinedAt` 并断言。
- BH4 审计 JSON 受 `spring.jackson.default-property-inclusion: non_null` 影响 — false — cancel/promote 快照的键均来自 NOT NULL 列或业务必设值，无可达 null 键，未观察到字段丢失。
- BH5 Code Map 称 `RegistrationMapper` 不改但新增 `findByLectureAndStudent` — low — 文档与实码不一致，修复方式是改 spec，按评审规则拒绝；评审后另行同步 Code Map。
- BH6 变更面清单漏 `RegistrationMapper`/测试 schema/Auth 测试 — low — 文档不完整，修复为改 spec/plan，按规则拒绝。
- BH7 I/O 矩阵缺孤儿/无空位/回滚/标题边界行 — low — 修复需改 human-owned 冻结矩阵，且部分场景已由 AC/Design Notes 覆盖；拒绝。
- BH8 原子消费影响行数为 0 分支无用例 — low — verified 缺口；新增 mock `deleteByIdAndLecture→0` 用例断言不 INSERT。
- BH9 `selectHeadForUpdate`/`deleteByIdAndLecture` 无 Mapper 切片测试 — low — verified 缺口；在 `WaitlistMapperTest` 补队首排序与 `lecture_id` 守卫用例。
- BH10 取消审计内容未断言 + 取消测试 delete stub 失效 — low — 内容断言并入 V1 patch；失效 stub 无害（测试仍验证 404），其余拒绝。
- BH11 取消流程多一次读、delete 0 分支不可达 — false — 该读用于生成 audit `before` 快照；delete 0 保留为 1-4 既有并发兜底，非缺陷。
- BH12 测试用系统 Clock / 硬编码 H2 URL — low — Clock 为注入的同一 bean 且所有时间相对比较，非边界用例不产生不确定性；H2 URL 是既有测试惯例，并入测试基础设施 defer。
- BH13 新增第三份测试 schema 且时间精度漂移 — low — verified；与既有测试 DDL 漂移同源，defer。
- BH14 通知无读取接口/无 `lecture_id` — false — 2-2 AC 只要求同事务写行；读取属 F-3，文案已含讲座标题，不依赖 `lecture_id`。
- BH15 `DUPLICATE_WAITLIST` 复用两种语义 — low — spec 明确不新增错误码、前端已门禁，仅 API 直接调用可见且文案不同；拒绝。
- BH16 sprint-status 仍 in-progress、变更日志空 — false — 状态由 bmad-build 后续步骤同步，非代码缺陷。
- BH17 deferred-work 旧条目仍写「保证互斥并清理」、计划字段清单不一致 — low — 修复会改既有 deferred 条目/计划，按规则拒绝；本次 defer 条目记录真实处理方式。
- BH18 typo/行号/计划缺前端验证 — low — 冻结块 typo 仅 human 可改；行号为文档噪声，拒绝。
- BH19 队首查询缺复合索引 / `FOR UPDATE` 锁范围 — false — 未证明目标规模有性能问题；`idx_waitlist_lecture_id` 可用，lecture 行锁已串行化同讲座补位；加索引需迁移，超出「不新增迁移」边界。
- BH20 `seq` 固定 1 无法区分同事务多补位 — false — 每次消费时队首 seq 确为 1；每条审计带 `cohort/sort_ts`，2-5 可按 `sort_ts` 还原消费顺序。
- EC2 / V-other1 取消者本人是遗留候补队首 → 被立即补回、取消失效 — medium — 需「已报名 + 已候补」存量脏数据；2-2 已阻止新增，并入存量孤儿 defer。
- EC3 互斥只防新增、不清理存量 — low — 与 BH2/EC2 同根因，并入存量孤儿 defer。
- V1 取消审计 `before` / 补位 `after` JSON 字段无断言 — low — 预验证缺口；补 `source/registeredAt/firstEnteredAt/joinedAt` 字段级断言。
- V2 通知/审计写失败时取消不回滚无测试 — low — 预验证缺口；新增 `@MockitoBean NotificationMapper` 抛错用例断言整体回滚。
- V-other3 delete 0 分支不可达、测试 stub 不执行 — false — 同 BH11，保留为并发兜底，非缺陷。

## Design Notes

- **`promoteOne()` 不加 `@Transactional`**：它必须加入调用方事务（此时 `lecture` 行已锁定）。同类自调用不经过代理没关系——事务由外层 `cancelRegistration()` 提供；3-1 扩容在自己的事务内调用同一方法即可。
- **审计 JSON 含 `studentId`**：`audit_log` 无 `student_id` 列，被消费的候补行删除后只能靠 `before/after` 还原「谁被补入」；JSON 用 Spring 的 `ObjectMapper` 序列化小 Map，满足 2.5/3.3 的追溯口径。
- **互斥而非清理**：`register()` 已候补拒绝从源头阻止孤儿候补行；`promoteOne()` 仍由 `UNIQUE(lecture_id, student_id)` 兜底（2-3 加固幂等），不额外写「跳过孤儿行」分支。
- **通知/审计与补位同事务**：任一 insert 失败整体回滚，取消也不生效（规则 10/ADR-009）。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增 CancelPromotion 服务/并发测试通过
- `cd lecture-waitlist-front && npm run build` -- expected: 前端构建成功（本故事无前端改动，回归验证）

**Manual checks (if no CLI):**

- 满员 + 1 候补：报名者取消 → 候补者变已报名、收到「您已补位成功：《…》」、候补队列空、报名总数不变；无候补取消 → 余量 +1、无通知。
