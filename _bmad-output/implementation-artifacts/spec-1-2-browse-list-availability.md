---
title: '1-2 浏览列表与实时余量'
type: 'feature'
created: '2026-11-30'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: 0027368c7bfeba7f72123268d44b0a74b4ac5f03
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 1-1 已能发布讲座，但学生端仍是占位页，无法看到任何讲座、也不知道还剩多少名额。学生无法决定报哪场、会不会白跑。

**Approach:** 新增只读接口 `GET /api/lectures`（登录即可访问），返回未结束讲座列表，每场带「剩余名额」（`capacity − COUNT(registration)` 派生）与「状态」（按 `start_at`/`end_at` 读时派生）；前端学生端占位页改为讲座列表，展示「剩余 N 人 / 已满 / 报名未开始·X 点开放」及状态，时区展示层转 Asia/Shanghai。

## Boundaries & Constraints

**Always:**

- 只读接口 `GET /api/lectures`（authenticated，学生/管理员皆可），不新增迁移、不改表结构。
- 余量 `remaining = capacity − COUNT(registration)`，用 `LEFT JOIN registration` + `COUNT` 派生，不落冗余计数列（规则 6）。
- 状态读时派生（ADR-011）：已发布 = `now < start_at`；已开始 = `start_at ≤ now < end_at`；已结束 = `now ≥ end_at`。列表只返回未结束（`now < end_at`），已结束不进入列表（FR-4）。
- 时间一律 UTC 存储、读时边界比较用 UTC（规则 7）；`now` 用注入的 `Clock`（UTC），展示层转 Asia/Shanghai。
- 前端展示三态（由返回的 `reg_open_at`/`reg_deadline`/`remaining` 派生）：`now < reg_open_at` → 「报名未开始 · 剩余 N 人 · X 点开放」；`reg_open_at ≤ now < reg_deadline` → 「剩余 N 人」（`remaining > 0`）或「已满」（`remaining = 0`）；`now ≥ reg_deadline` → 「报名已截止」。报名未开始/已截止不可报名由 1-3 强制，1-2 只负责展示。
- 统一 envelope `{ code, message, data }`（规则 8）；错误映射复用 `GlobalExceptionHandler`。

**Never:**

- 不新增 Flyway 迁移、不加 `status` 列、不加计数列。
- 不实现报名（1-3）、取消（1-4）、候补（epic 2）、容量调整（3-1）。
- 不写 `audit_log`；列表是纯读、不加事务、不加锁。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 列表有空位 | 未结束讲座，报名数 < 容量 | 200，包含该讲座，`remaining = capacity − count`，`status` 派生 | N/A |
| 列表已满 | 报名数 = 容量 | 200，包含该讲座，`remaining = 0` | N/A |
| 报名未开始 | `now < reg_open_at` | 200，包含该讲座并返回 `reg_open_at`（前端据其显示报名未开始） | N/A |
| 报名已截止 | `reg_deadline ≤ now < end_at` | 200，包含该讲座并返回 `reg_deadline`（前端据其显示「报名已截止」） | N/A |
| 已开始未结束 | `start_at ≤ now < end_at` | 200，包含该讲座，`status = 已开始` | N/A |
| 已结束过滤 | `now ≥ end_at` | 不包含该讲座 | N/A |
| 无讲座 | 无任何未结束讲座 | 200，空数组 | N/A |
| 未认证 | 无会话 | 401 `UNAUTHORIZED` envelope | SecurityConfig 入口 |

</frozen-after-approval>

## Code Map

- `lecture-waitlist-backend/src/main/resources/db/migration/V1__schema.sql` -- `lecture`（无 status/计数列、`reg_open_at`/`reg_deadline`）与 `registration`（`UNIQUE(lecture_id, student_id)`、`idx_registration_lecture_id`）已就位；1-2 只读，不新增迁移。
- `.../domain/Lecture.java` -- 实体（时间 `Instant`），复用；新增列表响应 DTO（含 `remaining`、`status`）。
- `.../mapper/LectureMapper.java` + `.../resources/mapper/LectureMapper.xml` -- 新增列表查询：`LEFT JOIN registration` + `COUNT` + `GROUP BY` + `WHERE end_at > #{now}`（`useGeneratedKeys` insert 保留）。
- `.../service/LectureService.java` -- 新增 `list()`：查未结束讲座，派生 `status` 与 `remaining`，返回 DTO 列表；复用 `Clock`。
- `.../controller/` -- 新增 `LectureController`（`@RequestMapping("/api/lectures")`）`GET` 列表；落在 `/api/**`（SecurityConfig 已 authenticated）。
- `.../config/ClockConfig.java` -- `Clock` bean（UTC），注入用于 `now`。
- `.../handler/UtcInstantTypeHandler.java` -- 已全局把 `Instant` ↔ UTC `DATETIME` 读写；列表读回时间自动走 UTC。
- `.../common/ApiResponse.java` / `GlobalExceptionHandler.java` -- envelope 复用；本故事无新异常路径。
- 前端 `src/views/StudentHome.vue` -- 占位页 → 讲座列表（`el-table`/卡片：标题、时间、状态、剩余 N/已满/报名未开始）。
- 前端 `src/composables/useAuth.ts` -- `request()` 复用；时间展示层转 Asia/Shanghai。
- 测试 `.../LectureMapperTest.java` -- 增列表查询测试（LEFT JOIN 计数、`end_at > now` 过滤）。
- 测试 `.../LectureControllerTest.java` 或新 `LectureListControllerTest.java` -- `GET /api/lectures` 契约（200 派生 remaining/status、401）。

## Tasks & Acceptance

**Execution:**

- [x] `.../domain/LectureListItem.java`（或 record）-- 列表响应 DTO（id/title/startAt/endAt/capacity/regOpenAt/regDeadline/location/speaker/type/remaining/status）-- 派生字段载体
- [x] `.../mapper/LectureMapper.java` + `.../resources/mapper/LectureMapper.xml` -- 增 `findNotEndedWithRemaining(Instant now)` -- LEFT JOIN 计数派生余量、过滤已结束
- [x] `.../service/LectureService.java` -- 增 `list()`：调 mapper，逐条派生 `status`（已发布/已开始），组装 DTO -- 读时派生
- [x] `.../controller/LectureController.java` -- 新增 `GET /api/lectures` -- 登录即可访问的列表接口
- [x] 前端 `src/views/StudentHome.vue` -- 讲座列表：显示标题/时间/状态 + 三态「报名未开始·X 点开放」/「剩余 N 人」或「已满」/「报名已截止」，时区转 Asia/Shanghai -- 展示
- [x] `.../LectureMapperTest.java` -- 增列表查询测试：计数派生、已结束过滤、空列表 -- Mapper SQL 验证
- [x] `.../LectureListControllerTest.java` -- `@WebMvcTest`：200（remaining/status 派生）、401 -- HTTP 契约 + I/O 边界

**Acceptance Criteria:**

- Given 未结束讲座且报名数 < 容量，when `GET /api/lectures`，then 200 返回该讲座且 `remaining = capacity − count`、`status` 派生正确。
- Given 报名数 = 容量，when `GET /api/lectures`，then 该讲座 `remaining = 0`。
- Given `now ≥ end_at` 的讲座，when `GET /api/lectures`，then 不包含该讲座。
- Given `start_at ≤ now < end_at` 的讲座，when `GET /api/lectures`，then 包含且 `status = 已开始`。
- Given `now < reg_open_at` 的讲座，when `GET /api/lectures`，then 包含并返回 `reg_open_at`（前端据此显示报名未开始）。
- Given `reg_deadline ≤ now < end_at` 的讲座，when `GET /api/lectures`，then 包含并返回 `reg_deadline`（前端据此显示「报名已截止」）。
- Given 未认证，when `GET /api/lectures`，then 401 `UNAUTHORIZED` envelope。
- Given 检查实现，when 核查，then 无新增迁移、无 status/计数列、余量由 `COUNT` 派生（规则 6）、时间 UTC（规则 7）。

## Implementation Notes

- 实现完成，7 项任务全绿。后端 `mvn clean package` BUILD SUCCESS，共 51 测试通过（新增 `LectureListControllerTest` 5 / `LectureMapperTest` 增至 7，0 失败）；前端 `npm ci && npm run build` 成功、产物落入后端 `static/`。
- 列表 SQL：`LEFT JOIN registration` + `COUNT(r.id)` + `GROUP BY` 派生 `remaining = capacity − count`（规则 6）；`WHERE end_at > now` 过滤已结束；`status` 在 service 层读时派生（已发布/已开始，ADR-011），不落库。
- `status` 用中文字符串（`已发布`/`已开始`）与前端字面量对齐；前端用 `Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai' })` 做展示层时区转换（规则 7）。
- 残余风险：未对真实 MySQL 跑 `mvn spring-boot:run` 端到端（本机无 DB）；列表契约由 `@WebMvcTest` 覆盖、计数 SQL 由 H2 `@MybatisTest` 覆盖。
- 评审（step-04）patch 修复 6 项：`StudentHome.vue` 抽取单一 `availability()` 派生态（label/class 同源）且「报名未开始」标签带日期；`LectureMapper.xml` `remaining` 用 `GREATEST(0, ...)` 防负值；`LectureListControllerTest` 增 `verify(...).findNotEndedWithRemaining(NOW)` 与 `now == start_at` 边界；`LectureMapperTest` 增 `end_at == now` 过滤边界。全量 `mvn clean package` 现 53 测试通过，0 失败。

## Spec Change Log

## Review Triage Log

- BH1/VG1 前端三态与时区逻辑无测试 — low：`StudentHome.vue` 的 availabilityLabel/Class 与 Asia/Shanghai 格式化无自动化覆盖，前端无测试框架；按 D-008「仅后端 JUnit、前端测试框架属范围外」，out-of-scope，defer。
- BH2/VG-other2 availabilityLabel/Class 重复派生逻辑 — low：label 与 class 各重算同一组 `now < regOpenAt`/`now ≥ regDeadline` 分支，可各自漂移；修复为抽取单一派生状态。
- BH3 「报名未开始」标签缺日期 — low：`formatShanghaiTime` 只出 HH:mm，跨天报名开始会显示「09:00 开放」歧义；修复为用带日期的 `formatShanghai`。
- BH4/VG-other1/EC2 前端用客户端时钟派生状态 — low：`Date.now()` 与后端 `Clock` 可能不一致；但单机部署前后端同机、且设计文档已注明「前端用本地时钟比较」，实际偏差可忽略；defer（修复需后端返回权威 now/状态，加 API 面）。
- BH5 缺 `now == start_at` 边界测试 — low：`deriveStatus` 等号应判「已开始」，现有 started 用例 now 严格晚于 start；补边界用例。
- BH6 缺 `end_at == now` 过滤边界测试 — low：SQL `end_at > now` 应排除恰好结束的讲座，现有用例 end 远在 past；补边界用例。
- BH7 列表无分页/上限 — low：小规模（几十场）、FR-4 未要求分页，非缺陷，reject。
- BH8 测试 registration schema 漂移 — low：`lecturemapper-schema.sql` 的 registration 省略 UNIQUE/index、DATETIME(6)，与 V1 不一致；与 1-1 已 defer 的「测试 DDL 漂移」同源，defer。
- BH9 `@MockitoBean UserMapper` 未使用 — low：@WebMvcTest 下 UserMapper 无消费者、mock 为死桩；无害且移除有打断上下文装配风险，reject。
- BH10 status 魔法字符串跨层重复 — low：后端已用 `STATUS_PUBLISHED/STARTED` 常量，仅前端 union 类型与 el-tag 两处硬编码，第三态不在此范围，reject。
- EC1 负 `remaining` 未 clamp — low：`capacity − COUNT` 理论上可为负；NFR-1 保证 `count ≤ capacity`、前端已 `remaining <= 0` 判满，但补 `GREATEST(0, ...)` 更稳，patch。
- VG2 `list()` 传给 SQL 的 `now` 未 pin — low：`LectureListControllerTest` 桩 `findNotEndedWithRemaining(any())` 未校验参数，改坏「按 now 过滤」无测试失败；补 `verify(...).findNotEndedWithRemaining(NOW)`。

## Design Notes

- **余量派生而非计数列**（规则 6 / ADR-005）：`remaining = capacity − COUNT(registration)`，`COUNT(*)` 是唯一事实源，无漂移；列表纯读不加锁，读到的是查询瞬间的最新已提交值（FR-4「下次读取反映最新值」）。
- **状态读时派生**（ADR-011）：`lecture` 无 `status` 列，`status` 是 `start_at`/`end_at` 对 `now` 的纯函数；列表 SQL 只过滤 `end_at > now`，状态在 service 层用 `Clock` 派生。
- **UTC 边界**（规则 7）：后端 `now` 与时间字段一律 UTC；前端用 `regOpenAt`（UTC Instant）与本地时钟比较，展示层转 Asia/Shanghai 显示「X 点开放」与时间。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增列表 Mapper/Controller 测试通过
- `cd lecture-waitlist-front && npm ci && npm run build` -- expected: 前端构建成功，产物落入后端 `static/`
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- expected: student 登录后 `GET /api/lectures` 返回未结束讲座及 `remaining`/`status`

**Manual checks (if no CLI):**

- 学生登录后看到讲座列表与「剩余 N 人」；发布一场已满讲座（capacity=已报名数）显示「已满」；报名未开始讲座显示「报名未开始 / X 点开放」；已结束讲座不出现。
