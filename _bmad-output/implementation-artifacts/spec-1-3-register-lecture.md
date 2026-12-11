---
title: '1-3 报名讲座'
type: 'feature'
created: '2026-11-30'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: b6bcba0a6775af592035493ed37a2c3557c56280
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 学生能看到讲座与余量（1-2），但无法真正报名占用名额。报名是并发正确性的核心：必须保证同一空位只被一人占用、同一学号不双占，否则后面候补补位无从谈起。

**Approach:** 新增学生端 `POST /api/lectures/{id}/register`：写事务第一步 `SELECT … FOR UPDATE` 锁 `lecture` 行，锁后才校验报名窗口、查重、`COUNT` 判断容量，再写 `registration`（`source='direct'`、`first_entered_at = registered_at`）；唯一约束兜底防双占。前端列表加「报名」按钮，成功后刷新余量。

## Boundaries & Constraints

**Always:**

- 写事务第一步必须是 `SELECT … FOR UPDATE` 锁 `lecture` 行，之后才允许 `COUNT`/查重/写报名（规则 3/17）；禁止「先查后改」的无锁写法。
- 计数派生（规则 6）：`COUNT(*)` 对 `capacity` 判断满员，不设计数列；唯一约束 `UNIQUE(lecture_id, student_id)` 是最后防线（规则 9）。
- 报名窗口：`reg_open_at ≤ now < reg_deadline` 才可报名；`now < reg_open_at`（报名开始前）或 `now ≥ reg_deadline`（报名截止后，含已开始/已结束）一律拒绝 `REG_WINDOW_CLOSED`（409）。
- 满员拒绝 `LECTURE_FULL`（409）；重复报名拒绝 `ALREADY_REGISTERED`（409）；`DuplicateKeyException` 捕获映射为 `ALREADY_REGISTERED`，不 500（规则 8）。
- 时间一律 UTC、边界用 UTC 比较，`now` 用注入的 `Clock`（规则 7/19）；`source='direct'`、`first_entered_at = registered_at = now`（ADR-004 数据模型）。
- `registration` 的增删只经 `LectureService.register()`（规则 4）；学生身份从 session 解析，接口学生专用，admin 访问 403（规则 14）。
- 讲座不存在（锁行返回空）→ 404 `NOT_FOUND`。

**Never:**

- 不新增 Flyway 迁移（`registration` 表 V1 已建）、不加计数列、不改表结构。
- 不实现取消报名（1-4）、候补/补位（epic 2）、容量调整（3-1）。
- 不写 `audit_log`（关键操作日志属 3-3）；不加缓存/队列/第二数据访问层（规则 11）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 报名成功 | 窗口内 + 有空位，学生未报过 | 200，写 `registration`（source=direct，first_entered_at=registered_at=now），报名数+1 | N/A |
| 满员 | 窗口内 + 报名数 = 容量 | 409 `LECTURE_FULL` | 锁后 COUNT 判断 |
| 重复报名 | 该学生已报过同一场 | 409 `ALREADY_REGISTERED` | 查重 / 唯一约束 |
| 报名开始前 | `now < reg_open_at` | 409 `REG_WINDOW_CLOSED` | 窗口校验 |
| 报名截止后 | `now ≥ reg_deadline` | 409 `REG_WINDOW_CLOSED` | 窗口校验 |
| 讲座不存在 | lecture id 无对应行 | 404 `NOT_FOUND` | 锁行返回空 |
| 未认证 | 无会话 | 401 `UNAUTHORIZED` envelope | SecurityConfig |
| 非学生 | admin 会话 | 403 `FORBIDDEN` envelope | SecurityConfig |

</frozen-after-approval>

## Code Map

- `.../db/migration/V1__schema.sql` -- `registration`（`UNIQUE(lecture_id, student_id)`、`source`、`registered_at`/`first_entered_at` DATETIME(6)）已就位；`lecture` 无计数列。
- `.../domain/UserPrincipal.java` -- 会话主体含 `id`；报名时从 principal 取 student id。
- `.../domain/Lecture.java` -- 复用；锁行 `SELECT ... FOR UPDATE` 返回该实体。
- `.../mapper/LectureMapper.java` + `LectureMapper.xml` -- 增 `lockLectureById(id)`（`SELECT * FROM lecture WHERE id=#{id} FOR UPDATE`）。
- `.../domain/Registration.java`（新）+ `.../mapper/RegistrationMapper.java` + `.../resources/mapper/RegistrationMapper.xml`（新）-- `insert`、`countByLecture`、`countByLectureAndStudent`。
- `.../service/LectureService.java` -- 增 `register(lectureId, studentId)`：锁 → 窗口校验 → 查重 → 计数容量 → insert → 捕获 `DuplicateKeyException` → `ALREADY_REGISTERED`。
- `.../controller/LectureController.java` -- 增 `POST /api/lectures/{id}/register`，从 `Authentication` 取 principal id。
- `.../config/SecurityConfig.java` -- 增 `/api/lectures/*/register` → `hasRole("student")`。
- `.../common/GlobalExceptionHandler.java` -- `DuplicateKeyException` 映射为 `ALREADY_REGISTERED`（409），替代现有 `DUPLICATE_KEY`。
- 前端 `src/views/StudentHome.vue` -- 列表加「报名」按钮（报名中且 `remaining>0` 时），成功后刷新列表、失败弹 `ApiError` 消息。
- 前端 `src/composables/useAuth.ts` -- `request()` 复用 POST。
- 测试 `.../RegistrationMapperTest.java`（新）、`LectureRegisterControllerTest.java`（新）、`RegistrationConcurrencyTest.java`（新，100 线程）。

## Tasks & Acceptance

**Execution:**

- [x] `.../domain/Registration.java` -- registration 实体（id/lectureId/studentId/source/registeredAt/firstEnteredAt）-- 映射 `registration` 表
- [x] `.../mapper/RegistrationMapper.java` + `.../resources/mapper/RegistrationMapper.xml` -- `insert`、`countByLecture`、`countByLectureAndStudent` -- 写行 + 计数
- [x] `.../mapper/LectureMapper.java` + `.../resources/mapper/LectureMapper.xml` -- 增 `lockLectureById`（`SELECT … FOR UPDATE`）-- 规则 3/17 第一步锁行
- [x] `.../service/LectureService.java` -- 增 `register(lectureId, studentId)`：锁行 → 窗口/查重/容量校验 → insert（source=direct、first_entered_at=registered_at=now）→ 捕获 DuplicateKeyException -- 业务 + 事务 + 并发锁
- [x] `.../controller/LectureController.java` -- 增 `POST /api/lectures/{id}/register`，从 principal 取 student id -- 报名接口
- [x] `.../config/SecurityConfig.java` -- 增 `/api/lectures/*/register` → `hasRole("student")` -- 学生专用
- [x] `.../common/GlobalExceptionHandler.java` -- `DuplicateKeyException` → `ALREADY_REGISTERED`（409）-- 规则 8
- [x] 前端 `src/views/StudentHome.vue` -- 「报名」按钮（报名中且有余量时），点击调 register，成功刷新、失败提示 -- 报名交互
- [x] `.../RegistrationMapperTest.java` -- H2：insert/计数 SQL -- Mapper 验证
- [x] `.../LectureRegisterControllerTest.java` -- `@WebMvcTest`：200 成功、409 满员/重复/窗口外、401、403 -- HTTP 契约 + I/O 边界
- [x] `.../RegistrationConcurrencyTest.java` -- 100 线程抢最后名额，断言成功数=1、行数≤容量 -- NFR-1 并发正确性

**Acceptance Criteria:**

- Given 报名窗口内且有空位、学生未报过，when `POST /api/lectures/{id}/register`，then 200 写入 `registration` 且 `source='direct'`、`first_entered_at = registered_at`。
- Given 报名数已达容量，when 报名，then 409 `LECTURE_FULL`。
- Given 该学生已报过同一场，when 再报名，then 409 `ALREADY_REGISTERED`。
- Given `now < reg_open_at` 或 `now ≥ reg_deadline`，when 报名，then 409 `REG_WINDOW_CLOSED`。
- Given 100 个并发请求抢最后一个名额，when 同时报名，then 成功数恰好 1、`registration` 行数不超过容量（NFR-1）。
- Given 未认证，when 报名，then 401；Given admin，when 报名，then 403。
- Given 核查代码，when 检查，then 写事务第一条 SQL 是 `FOR UPDATE` 锁 `lecture` 行、无计数列、`DuplicateKeyException` 不抛 500。

## Implementation Notes

- 实现完成，11 项任务全绿。后端 `mvn clean package` 共 67 测试通过（新增 `LectureRegisterControllerTest` 10 / `RegistrationMapperTest` 3 / `RegistrationConcurrencyTest` 1，0 失败）；前端 `npm run build` 成功。
- `register()` 顺序：`lockLectureById`（FOR UPDATE，第一条 SQL）→ 404 → 窗口校验（`now < reg_open_at` 或 `now ≥ reg_deadline` → `REG_WINDOW_CLOSED`）→ 查重 → 计数容量 → insert（source=direct、first_entered_at=registered_at=now）→ catch `DuplicateKeyException` → `ALREADY_REGISTERED`。
- 并发测试：H2 MODE=MySQL + Hikari，100 个互异 student id 抢最后名额，成功数恰好 1——证明 `FOR UPDATE` 行锁序列化了竞争（非仅靠唯一约束）。
- 4 个既有 `@WebMvcTest` 因新增 `RegistrationMapper` 补了 `@MockitoBean`，为测试装配修复、非行为变更。
- 残余风险：真实 MySQL InnoDB 行锁并发未端到端验证（本机无 DB）；报名按钮状态仍由前端 `Date.now()` 派生（已在 deferred-work 的「后端权威 now」项）。
- 评审（step-04）patch 修复 5 项：全局 `DuplicateKeyException` 回退为通用 `DUPLICATE_KEY`（报名语义留 service catch）；补 `MethodArgumentTypeMismatchException` → 400 envelope；`LectureController` 强转加 `instanceof` 守卫；补 `now == reg_open_at` 与 `reg_open_at == null` 两条通过用例；前端刷新错误与报名成功提示隔离。全量 `mvn clean package` 现 69 测试通过（LectureRegisterControllerTest 10→12），0 失败。

## Spec Change Log

## Review Triage Log

- BH1/EC1/VG2 `GlobalExceptionHandler` 把任意 `DuplicateKeyException` 映射为 `ALREADY_REGISTERED` — low：`user.username`/`waitlist` 等未来唯一冲突会被误标「已报名该讲座」；service 层已 catch 报名冲突并转 `ALREADY_REGISTERED`，全局改动冗余且是隐患；修复为恢复通用 `DUPLICATE_KEY`，报名语义留在 service。
- BH2 `reg_open_at == null` 分支未测 — low：1-1 后 `reg_open_at` 恒非空，该分支仅防御遗留数据；补一条 null 视为「发布即开放」的通过用例。
- BH3 `now == reg_open_at` 开放边界未测 — low：`now.isBefore(regOpenAt)` 下等号应放行，现只测了截止等号拒绝；补边界通过用例。
- BH4 前端无「已报名」状态 — low：已报名学生仍看到可点「报名」按钮，靠 409 toast 提示；要前置显示需列表返回「当前学生是否已报名」字段（后端改动），defer。
- BH5 `"direct"` 魔法字符串 — low：单点使用、取值稳定；等 2-2 引入 `promoted` 时再抽常量/枚举，reject。
- BH6 并发测试无法区分锁与唯一约束 — false：`UNIQUE(lecture_id, student_id)` 是复合键，100 个互异 student id 不会冲突，唯一约束不会「封顶 1 行」；若 `FOR UPDATE` 失效，100 线程都会 `COUNT=0` 后各插 1 行 → 100 行，故断言「恰好 1 行」确能证明序列化。真实 MySQL InnoDB 验证仍按计划 defer。
- BH7/EC3 缺 `MethodArgumentTypeMismatchException` 处理 — low：`/api/lectures/abc/register` 走 Spring 默认 400 无 envelope；补 handler → 400 `VALIDATION_ERROR` envelope。
- BH8/EC2 `LectureController.register()` 未做 `instanceof` 校验强转 `UserPrincipal` — low：当前 SecurityConfig 保证 principal 类型，但防御性不足；补 `instanceof` 守卫（同 `AuthService.currentUser`）。
- BH9/VG3 测试 `registration` schema 用 `DATETIME` 而非 `DATETIME(6)` — low：与既有的「测试 DDL 与 V1 漂移」同源，当前只整秒时间戳、无业务读回；defer。
- EC4 报名成功后刷新失败被误报为「报名失败」— low：`loadLectures()` 抛错落入外层 catch；修复为刷新单独 try、失败不覆盖成功提示。
- EC5 单个 `registeringId` 被首次完成清空、并发点击时第二按钮 loading 丢失 — low：少见且仅视觉，reject。
- VG1 前端报名 UI 无自动化验证 — low：无前端测试框架，按 D-008 属范围外，defer。

## Design Notes

- **锁后读（规则 3/17）**：`REPEATABLE READ` 下普通 `SELECT` 会建一致性快照；报名事务第一条 SQL 必须是 `SELECT … FOR UPDATE` 锁 `lecture` 行，锁行是「当前读」，其后的 `COUNT`/查重才反映最新已提交，从而保证 100 并发下最后一个名额只被一人占用。
- **查重优先于满员**：先 `countByLectureAndStudent`（已报过 → `ALREADY_REGISTERED`），再 `countByLecture` 比容量（满 → `LECTURE_FULL`），避免「已报名但满员」误报满员；唯一约束仍兜底（并发最后防线）。
- **并发测试环境**：无 Docker/本地 MySQL，100 线程并发测试用 H2（MODE=MySQL）+ 真实连接池近似 MySQL InnoDB 行锁；真实 MySQL 并发验证与环境端到端一起 defer（见 deferred-work）。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增 Registration Mapper/Controller/并发测试通过
- `cd lecture-waitlist-front && npm ci && npm run build` -- expected: 前端构建成功
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- expected: student 报名成功、满员/重复/窗口外返回对应 409

**Manual checks (if no CLI):**

- 学生登录，对有余量的讲座点「报名」→ 成功、余量 -1；满员讲座报名 → 「已满」；重复报名 → 「已报名」；报名未开始/已截止 → 拒绝。
