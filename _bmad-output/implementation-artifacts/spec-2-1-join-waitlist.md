---
title: '2-1 满员提示与主动加入候补'
type: 'feature'
created: '2026-11-30'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: 7c7977670f93e93e23f5277709205a9a1e57b515
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 学生能看到满员讲座（1-2）却无法排队，满员后只能干等；有人取消也不知道谁先谁后。候补是「报名 → 取消 → 补位」闭环的前置：先让学生按顺序排上队，2-2 才能按序补位。

**Approach:** 新增学生端 `POST /api/lectures/{id}/join-waitlist`：写事务第一步 `SELECT … FOR UPDATE` 锁 `lecture` 行，锁后校验报名窗口、满员、未重复候补，再写 `waitlist_entry`（`cohort='normal'`、`sort_ts = joined_at = now`），返回读时计算的顺序号。列表增返回 `waitlisted`，前端满员时显示「加入候补」、加入后显示「已候补」。

## Boundaries & Constraints

**Always:**

- 写事务第一步必须是 `SELECT … FOR UPDATE` 锁 `lecture` 行（规则 3/17）。
- 顺序号读时用 `ROW_NUMBER() OVER (PARTITION BY lecture_id ORDER BY CASE cohort WHEN 'front' THEN 0 ELSE 1 END, sort_ts)` 计算，**不落库**（规则 12）；正常加入 `cohort='normal'`、`sort_ts = joined_at = now`（ADR-007）。
- 硬删除 + `UNIQUE(lecture_id, student_id)` 兜底防重复候补（ADR-004/规则 9）；重复候补 `DUPLICATE_WAITLIST`（409）。
- 加入候补窗口与报名一致：`reg_open_at ≤ now < reg_deadline`，窗口外 `REG_WINDOW_CLOSED`（409）。
- 满员是加入候补的前提：锁行后校验 `COUNT(registration) ≥ capacity`，非满员返回 `LECTURE_NOT_FULL`（409）提示「讲座未满，请直接报名」。
- 时间一律 UTC、边界用 UTC 比较，`now` 用注入的 `Clock`（规则 7/19）。
- `waitlist_entry` 的增删只经 `LectureService.joinWaitlist()`（规则 4）；学生身份从 session 解析，接口学生专用，admin 403（规则 14）。
- 讲座不存在（锁行返回空）→ 404 `NOT_FOUND`。

**Never:**

- 不新增 Flyway 迁移、不加计数列/顺序号列、不改表结构。
- 不实现补位 `promoteOne()`（2-2）、退出候补（2-4）、截止清空（2-4）。
- 不写 `audit_log`（顺序审计属 2-5）；不加缓存/队列（规则 11）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 加入成功 | 满员 + 窗口内 + 未候补 | 200，写 `waitlist_entry`（cohort=normal、sort_ts=joined_at=now），返回顺序号 | N/A |
| 重复候补 | 该学生已候补同一场 | 409 `DUPLICATE_WAITLIST` | 查重 / 唯一约束 |
| 已报名 | 窗口内 + 该学生已报名 | 409 `ALREADY_REGISTERED` | 锁后查报名行，优先于满员判定 |
| 非满员 | 窗口内 + 该学生未报名 + 报名数 < 容量 | 409 `LECTURE_NOT_FULL` | 锁后 COUNT 判断 |
| 窗口外 | `now < reg_open_at` 或 `now ≥ reg_deadline` | 409 `REG_WINDOW_CLOSED` | 窗口校验 |
| 讲座不存在 | lecture id 无对应行 | 404 `NOT_FOUND` | 锁行返回空 |
| 未认证 | 无会话 | 401 `UNAUTHORIZED` envelope | SecurityConfig |
| 非学生 | admin 会话 | 403 `FORBIDDEN` envelope | SecurityConfig |

</frozen-after-approval>

## Code Map

- `.../db/migration/V1__schema.sql` -- `waitlist_entry`（`UNIQUE(lecture_id, student_id)`、`cohort`、`sort_ts`、`joined_at`）已就位；2-1 只写，不新增迁移。
- `.../mapper/LectureMapper.java` + `LectureMapper.xml` -- `lockLectureById` 复用；`findNotEndedWithRemaining` 需重构为标量子查询（避免加第二个 `LEFT JOIN waitlist_entry` 造成笛卡尔积）并增 `waitlisted`。
- `.../domain/LectureListItem.java` -- 增 `waitlisted` 字段。
- `.../domain/WaitlistEntry.java`（新）+ `.../mapper/WaitlistMapper.java` + `.../resources/mapper/WaitlistMapper.xml`（新）-- `insert`、`countByLectureAndStudent`、`findSeqNumber`（ROW_NUMBER）。
- `.../service/LectureService.java` -- 增 `joinWaitlist(lectureId, studentId)`：锁行 → 404 → 窗口校验 → 已报名校验 → 满员校验 → 查重 → insert → 返回顺序号。
- `.../controller/LectureController.java` -- 增 `POST /api/lectures/{id}/join-waitlist`，返回顺序号。
- `.../config/SecurityConfig.java` -- 增 `/api/lectures/*/join-waitlist` → `hasRole("student")`。
- 前端 `src/views/StudentHome.vue` -- 满员且未报名/未候补时显示「加入候补」；已候补显示「已候补」；加入成功提示「第 N 位」并刷新。
- 测试 `.../WaitlistMapperTest.java`（新）、`.../JoinWaitlistControllerTest.java`（新）。

## Tasks & Acceptance

**Execution:**

- [x] `.../domain/WaitlistEntry.java` -- waitlist 实体（id/lectureId/studentId/cohort/sortTs/joinedAt）-- 映射 `waitlist_entry`
- [x] `.../mapper/WaitlistMapper.java` + `.../resources/mapper/WaitlistMapper.xml` -- `insert`、`countByLectureAndStudent`、`findSeqNumber`（ROW_NUMBER）-- 写行 + 查重 + 顺序号
- [x] `.../domain/LectureListItem.java` -- 增 `waitlisted` -- 列表「已候补」标记
- [x] `.../mapper/LectureMapper.java` + `.../resources/mapper/LectureMapper.xml` -- `findNotEndedWithRemaining` 重构为标量子查询并增 `waitlisted` -- 避免笛卡尔积 + 派生候补标记
- [x] `.../service/LectureService.java` -- 增 `joinWaitlist(lectureId, studentId)` -- 锁行 + 窗口/满员/查重 + insert + 顺序号
- [x] `.../controller/LectureController.java` -- 增 `POST /api/lectures/{id}/join-waitlist` -- 候补接口
- [x] `.../config/SecurityConfig.java` -- 增 `/api/lectures/*/join-waitlist` → `hasRole("student")` -- 学生专用
- [x] 前端 `src/views/StudentHome.vue` -- 「加入候补」/「已候补」按 `waitlisted` + 满员 + 报名状况切换 -- 候补交互
- [x] `.../WaitlistMapperTest.java` -- H2：insert/count/ROW_NUMBER 顺序号 -- Mapper 验证
- [x] `.../JoinWaitlistControllerTest.java` -- `@WebMvcTest`：200 返回顺序号、409 重复/窗口外、404、401、403 -- HTTP 契约 + I/O 边界

**Acceptance Criteria:**

- Given 满员 + 窗口内 + 未候补，when `POST /api/lectures/{id}/join-waitlist`，then 200 写 `waitlist_entry`（cohort=normal、sort_ts=joined_at=now）并返回顺序号。
- Given 顺序号，when 核查，then 按 `(cohort, sort_ts)` 递增、读时 `ROW_NUMBER()` 计算、不落库。
- Given 该学生已候补同一场，when 再加入，then 409 `DUPLICATE_WAITLIST`。
- Given 窗口内、该学生未报名且报名数 < 容量，when 加入候补，then 409 `LECTURE_NOT_FULL`。
- Given 该学生已报名，when 加入候补，then 409 `ALREADY_REGISTERED`（优先于满员判定）。
- Given `now < reg_open_at` 或 `now ≥ reg_deadline`，when 加入候补，then 409 `REG_WINDOW_CLOSED`。
- Given 未认证，when 加入候补，then 401；Given admin，when 加入候补，then 403。
- Given 列表查询，when 当前学生已候补某场，then 该场 `waitlisted = true`。
- Given 核查代码，when 检查，then 写事务第一条 SQL 是 `FOR UPDATE` 锁 `lecture` 行、顺序号不落库、增删只经 `joinWaitlist()`。

## Implementation Notes

- 实现完成，10 项任务全绿。后端 `mvn clean package` 全量通过（新增 `JoinWaitlistControllerTest` 13 / `WaitlistMapperTest` 3 / `LectureMapperTest` 13，0 失败）；前端 `npm run build` 成功。
- `joinWaitlist()`：`lockLectureById`（FOR UPDATE，第一条 SQL）→ 404 → 窗口校验（`REG_WINDOW_CLOSED`）→ 满员校验（`count < capacity` → `LECTURE_NOT_FULL`）→ 查重（`DUPLICATE_WAITLIST`）→ insert（cohort=normal、sort_ts=joined_at=now）→ `findSeqNumber`（ROW_NUMBER）→ catch `DuplicateKeyException` → `DUPLICATE_WAITLIST`。
- 列表 `findNotEndedWithRemaining` 由 `LEFT JOIN + COUNT + GROUP BY` 重构为标量子查询，分别派生 `remaining`/`registered`/`waitlisted`，避免加候补 JOIN 造成笛卡尔积。
- 残余风险：真实 MySQL 未跑端到端（本机无 DB）；`ROW_NUMBER()` 与标量子查询仅 H2 MySQL 模式验证。
- 评审（step-04）patch 修复 4 项：`joinWaitlist` 补「已报名 → `ALREADY_REGISTERED`」；`findSeqNumber` 加 `id` tiebreaker（并发同 `sort_ts` 时确定顺序）；`LectureListControllerTest` 补 `waitlisted` JSON 断言；新增 `JoinWaitlistServiceTest`（@SpringBootTest+H2，断言持久化 cohort/sort_ts 与 FIFO）。全量 `mvn clean package` 现 106 测试通过，0 失败。

## Spec Change Log

- 2026-12-01：代码评审 conflict 处置（human 批准）——保留实现行为，回写 AC4 / I-O 矩阵 / Code Map：`ALREADY_REGISTERED` 优先于满员判定；仅直接调用 API 可见，前端对已报名学生不显示按钮。

## Review Triage Log

- BH1/EC1/VG-other `joinWaitlist` 未校验「已报名」— low：已报名学生（满员由其自身报名贡献）可再入候补，出现「已报名 + 已候补」双态；前端虽门禁但后端是事实源，补 `registrationMapper.countByLectureAndStudent > 0 → ALREADY_REGISTERED`。
- BH2/VG-other `register()` 未校验「已候补」— low：候补学生遇到空位可直报，遗留孤儿候补行；该互斥属 2-2 补位接入的语义，defer。
- BH3/EC2 `findSeqNumber` 无确定性 tiebreaker — low：`sort_ts=now` 在锁前捕获，并发加入同微秒会 tie；补 `id` 作最终排序键（id=插入序=锁序）。
- BH4 测试 `lecturemapper-schema.sql` 的 `waitlist_entry` 缺 UNIQUE — low：与既有「测试 DDL 漂移」同源，defer。
- BH5 测试 schema `sort_ts`/`joined_at` 用 DATETIME 而非 DATETIME(6) — low：同源漂移，defer。
- BH6 `findSeqNumber` 返回 null 未守卫 — low：insert 成功后必有该行、null 不可达，reject。
- BH7 顺序号仅 toast 展示、刷新后不可见 — low：列表「已候补」无位置；toast 已满足「可见」，持久位置展示 defer。
- BH8 `WaitlistMapper` javadoc 宣称「增删」但只实现 insert — low：文档小瑕疵，2-4 引入 delete 时再改，reject。
- BH9 `canJoinWaitlist` 用 `<= 0` — low：`remaining` 经 GREATEST 恒 ≥0，`===0` 更精确，纯风格，reject。
- VG1 列表 `waitlisted` 缺 JSON 边界断言 — low：`LectureListControllerTest` 未断言 `$.data[0].waitlisted`，补 true/false 断言（对齐 `registered`）。
- VG2 `joinWaitlist` 持久字段仅被 mock ArgumentCaptor 覆盖 — low：无真实 DB 的 service 级测试，补 `@SpringBootTest`+H2 断言持久化 `cohort='normal'`/`sort_ts` 及 FIFO 顺序。

## Design Notes

- **顺序号读时派生（ADR-007/规则 12）**：顺序号是 `(cohort, sort_ts)` 的纯函数，用 `ROW_NUMBER()` 读时算，不落库；正常加入 `cohort='normal'`、`sort_ts=joined_at=now`，缩容移入者（3-1）才 `cohort='front'`、`sort_ts=first_entered_at`。
- **列表查询重构**：原 `LEFT JOIN registration + COUNT + GROUP BY` 若再加 `LEFT JOIN waitlist_entry` 会笛卡尔积、`COUNT` 被放大；改为标量子查询分别派生 `remaining`/`registered`/`waitlisted`。
- **满员校验**：`joinWaitlist` 在窗口校验后加 `count ≥ capacity` 判断，非满员返回 `LECTURE_NOT_FULL`（409），保证候补只存在于满员状态。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增 Waitlist Mapper/Controller 测试通过
- `cd lecture-waitlist-front && npm ci && npm run build` -- expected: 前端构建成功
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- expected: student 满员讲座加入候补成功、返回顺序号、重复/窗口外返回对应错误

**Manual checks (if no CLI):**

- 学生登录，满员讲座显示「加入候补」，点加入 → 提示「第 N 位」；已候补场次显示「已候补」；窗口外加入 → 拒绝。

### Review Findings

- [x] [Review][Decision] `joinWaitlist` 将已报名校验置于满员校验之前，与冻结 AC4/Code Map 顺序冲突 — 已解决：human 决定保留实现行为，回写冻结 spec（AC4/I-O 矩阵/Code Map/Spec Change Log），`ALREADY_REGISTERED` 优先于满员判定。
- [x] [Review][Patch] `now` 在 `FOR UPDATE` 锁行前捕获，锁等待下 `sort_ts` 可能早于实际入队序 — 已修复：`now` 移至锁行之后读取 [lecture-waitlist-backend/src/main/java/com/lecturewaitlist/service/LectureService.java:189-198]
- [x] [Review][Patch] 加入成功后 `joiningId` 先清零再刷新列表，刷新完成前按钮仍可点击，重复点击会先见成功 toast 再收 409 — 已修复：`joiningId` 改为刷新完成后清零 [lecture-waitlist-front/src/views/StudentHome.vue:173-191]
- [x] [Review][Patch] `WaitlistMapper` 注释/javadoc 与实现不一致：XML 注释写「按 (cohort, sort_ts)」但 SQL 含 `id` tiebreaker；javadoc 宣称「增删」但只有 `insert` — 已修复：注释/javadoc 对齐 `(cohort, sort_ts, id)` 与实际写路径
- [x] [Review][Patch] `AuthSecurityTest` 中 `@MockitoBean WaitlistMapper` 冗余 — 验证为 false：删除后 `@MapperScan` 会实例化 `waitlistMapper`，切片无 `SqlSessionFactory` 导致 11 个用例 context 加载失败；该 mock 是切片必需，已回滚，不改。
- [x] [Review][Patch] `findSeqNumber` 的 `id` tiebreaker 无确定性测试：现有用例 `sort_ts` 互不相同 — 已修复：新增 `findSeqNumberBreaksSortTsTiesById`（相同 `sort_ts` + front/normal 混合） [lecture-waitlist-backend/src/test/java/com/lecturewaitlist/WaitlistMapperTest.java:94-104]
- [x] [Review][Defer] 缺 `joinWaitlist` 真实 DB 并发/重复加入测试（`DuplicateKeyException` 唯一约束最后防线仅由 mock 覆盖） [lecture-waitlist-backend/src/test/java/com/lecturewaitlist/JoinWaitlistServiceTest.java:47-85] — deferred: 与 1-3 并发测试同源，2-2/2-3 补位并发时一并覆盖
- [x] [Review][Defer] `epic-2-context.md` 错误码清单与 UX 描述同实现不一致（缺 `LECTURE_NOT_FULL`/`ALREADY_REGISTERED`，列了 2-1 不返回的 `LECTURE_FULL`；「顺序号在列表可见」与 BH7 defer 矛盾） [_bmad-output/implementation-artifacts/epic-2-context.md:27,44] — deferred: 修复需编辑 agent 上下文文档
- [x] [Review][Defer] 测试 DDL 与 V1 漂移：`lecturemapper-schema.sql` 的 `waitlist_entry` 缺 `UNIQUE(lecture_id, student_id)`、时间列为 `DATETIME` 而非 `DATETIME(6)`，三份测试 schema 互不一致 [lecture-waitlist-backend/src/test/resources/lecturemapper-schema.sql:30-38] — deferred: 与既有「测试 DDL 漂移」同源
- [x] [Review][Defer] `joinwaitlist-schema.sql` 只建 3 张表却跑 `@SpringBootTest` 全量上下文，2-2/2-4 引入通知/审计/定时任务后会缺表启动失败 [lecture-waitlist-backend/src/test/resources/joinwaitlist-schema.sql:1-40] — deferred: 测试基础设施统一时处理
- [x] [Review][Defer] `register()` 未校验「已候补」，候补学生可直报留下孤儿候补行；2-2 `promoteOne()` 接入时存在唯一键冲突卡队首的连锁风险 [lecture-waitlist-backend/src/main/java/com/lecturewaitlist/service/LectureService.java:111-150] — deferred: 已登记 deferred-work，属 2-2 互斥语义
- [x] [Review][Defer] `epic-2-context.md` 未定义 `front` 移入场景下 `joined_at` 语义（移入时间 vs 首次进入时间） [_bmad-output/implementation-artifacts/epic-2-context.md:37] — deferred: 属 3-1 语义，需编辑上下文文档
- [x] [Review][Defer] 列表 `remaining` 的 `GREATEST(0, …)` 超容量裁剪无用例覆盖（报名数 > capacity 时仍应为 0） [lecture-waitlist-backend/src/main/resources/mapper/LectureMapper.xml:29-33] — deferred: 当前无路径可超容量，3-1 容量调整时补
- [x] [Review][Defer] 顺序号/标量子查询仅 H2 MySQL 模式验证，无 Testcontainers/真实 MySQL 端到端（规则 19） — deferred: 本机无 Docker，与 1-1/1-3 同源
- [x] [Review][Defer] 前端 `canJoinWaitlist` 依赖 `Date.now()` 做业务窗口判断（规则 15） [lecture-waitlist-front/src/views/StudentHome.vue:203-205] — deferred: 与 1-2/1-4 已 defer 的「客户端时钟」同源

**Rejected**

- [false] 「joinWaitlist 未校验讲座未开始/未结束」— 报名窗口 `now < reg_deadline` 已包含该语义：`create()` 派生 `reg_deadline = start_at − 30min` 且强制 `end_at > start_at`，锁内窗口通过即讲座未开始、未结束；无 API 可产生违反该不变式的数据。
- [false] 「`findSeqNumber` 返回 null 导致 200 + data:null」— insert 在同一事务内先执行且失败即抛异常；成功后该行必然存在，子查询按 `student_id` 过滤必得一行，null 不可达。
- [false] 「`ROW_NUMBER()` 要求 MySQL 8.0+ 但未标注」— architecture.md:6 明确 MySQL 8.0+（开发 8.0.19 / 部署 8.4 LTS），窗口函数可用。
- [false] 「`canJoinWaitlist` 用 `<= 0` 与 BH9 结论不一致」— `remaining` 经 `GREATEST(0, …)` 恒 ≥ 0，`<= 0` 与 `=== 0` 行为完全等价。
- [low] 「spec I/O 矩阵与 AC 缺 `ALREADY_REGISTERED`」— 事实成立，但修复方式是编辑本 spec，评审不改冻结文本。
- [low] 「spec 状态 done 与 sprint-status review 不一致、测试数 13 vs 14、Spec Change Log 为空」— 事实成立，修复方式是编辑本 spec。
- [low] 「`epic-2-context.md` 未被 spec context 引用（孤儿文档）」— 修复方式是编辑本 spec frontmatter。
