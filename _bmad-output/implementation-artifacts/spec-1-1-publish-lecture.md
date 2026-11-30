---
title: '1-1 发布讲座'
type: 'feature'
created: '2026-11-30'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: bf3dd145ef72b6d4215b5e1a5b6171fac334b2fb
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 管理员（助教）目前无法发布讲座，学生端没有任何讲座可浏览、报名或候补。后续「浏览列表与余量」「报名」「取消」「候补」全部依赖先存在「已发布」的讲座。

**Approach:** 新增管理端「发布讲座」入口与 `POST /api/admin/lectures` 接口：管理员填标题、开始/结束时间、容量、报名开始时间（可选地点/主讲人/类型），后端校验后派生 `reg_deadline = start_at − 30min` 并写入 `lecture` 行，`created_at` = 发布时间。复用 0-1 已建的 `lecture` 表，不新增迁移；发布成功即学生可见（列表浏览见 1-2）。

## Boundaries & Constraints

**Always:**

- 只复用 `lecture` 表（V1 已建：无 `status` 列、无计数列，`reg_open_at` 可空、`reg_deadline` 非空）；本次不新增/修改 Flyway 迁移。
- `reg_deadline` 由系统派生 = `start_at − 30min`（系统常量、不可配置），非管理员输入；`created_at` = 发布时间（UTC）。
- 时间一律按 UTC 存储、边界比较用 UTC（规则 7）；`created_at`/派生截止用注入的 `Clock`（UTC）。
- 接口落在 `POST /api/admin/lectures`（`/api/admin/**` 已 hasRole(admin) 门禁）；前端只经 `/api/**` 调后端（规则 15）。
- 校验失败返回 `VALIDATION_ERROR`（422）并提示具体字段（规则 8）。
- 拒绝条件：容量 ≤ 0 提示「容量」；结束时间 ≤ 开始时间提示「结束时间」；报名开始时间 < 当前时间、或报名窗口不足 30 分钟（`reg_open_at > reg_deadline − 30min`）提示「报名开始时间」；必填项缺失提示对应字段。
- 讲座时间：`end_at > start_at`（结束时间必须晚于开始时间，无 30 分钟要求）。
- 报名时间：`reg_open_at` 为空 → 默认当前时间（= 发布时间 `created_at`，发布即开放报名）；非空时须满足 `now ≤ reg_open_at ≤ reg_deadline − 30min`（报名开始时间不早于当前时间，且报名结束时间至少晚于报名开始时间 30 分钟）。
- 标题/开始时间/结束时间/容量必填；地点/主讲人/类型可选。

**Never:**

- 不新增 Flyway 迁移、不改 `lecture` 表结构。
- 不实现列表浏览（1-2）、报名（1-3）、取消（1-4）、候补（epic 2）；本故事只做「创建讲座」。
- 不写 `audit_log`（关键操作日志属 3-3）；不引入 Redis/缓存/队列/第二数据访问层（规则 11）。
- 不存储 `status` 列（ADR-011：状态由 `start_at`/`end_at` 读时派生）。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 发布成功（报名立即开放） | title/start/end/capacity，reg_open 空，可选字段可空 | 200，写 `lecture`：`reg_deadline=start−30min`、`created_at=now`、`reg_open_at=now`（默认当前时间），返回讲座 | N/A |
| 发布成功（未来开放报名） | reg_open_at 满足 `now < reg_open_at ≤ reg_deadline − 30min` | 200，`reg_open_at` 存 UTC，报名窗口未到 | N/A |
| 容量非法 | capacity ≤ 0 | 422 `VALIDATION_ERROR`，提示「容量」 | Bean Validation |
| 报名开始早于当前时间 | reg_open_at < now（非空） | 422 `VALIDATION_ERROR`，提示「报名开始时间」 | Service 校验 |
| 报名窗口不足 30 分钟 | reg_open_at > reg_deadline − 30min | 422 `VALIDATION_ERROR`，提示「报名开始时间」 | Service 校验 |
| 结束时间不晚于开始时间 | end_at ≤ start_at | 422 `VALIDATION_ERROR`，提示「结束时间」 | Service 校验 |
| 必填缺失 | title/start/end/capacity 任一缺失 | 422 `VALIDATION_ERROR`，提示对应字段 | Bean Validation |
| 未认证 | 无会话 | 401 `UNAUTHORIZED` envelope | SecurityConfig 入口 |
| 非管理员 | student 会话 | 403 `FORBIDDEN` envelope | SecurityConfig hasRole(admin) |

</frozen-after-approval>

## Code Map

- `lecture-waitlist-backend/src/main/resources/db/migration/V1__schema.sql` -- `lecture` 表已就位（`reg_deadline` NOT NULL、`reg_open_at` 可空、无 status/计数列）；复用，不新增迁移。
- `.../java/com/lecturewaitlist/domain/User.java` -- 现有普通类实体模式（getter/setter）；新增 `Lecture` 实体沿用。
- `.../java/com/lecturewaitlist/controller/LoginRequest.java` -- Bean Validation record 模式（`@NotBlank`/`@Size`）；新增 `CreateLectureRequest` 沿用。
- `.../java/com/lecturewaitlist/mapper/UserMapper.java` + `.../resources/mapper/UserMapper.xml` -- MyBatis 接口 + XML 模式；新增 `LectureMapper` + `LectureMapper.xml`（`insert`，含 `useGeneratedKeys` 回填 id）。
- `.../java/com/lecturewaitlist/service/AuthService.java` -- Service 层构造注入 + `BizException` 模式；新增 `LectureService`（校验、派生 deadline、insert、返回）。
- `.../java/com/lecturewaitlist/controller/AdminController.java` -- 现有 `@RequestMapping("/api/admin")`；在此新增 `POST /lectures`，构造注入 `LectureService`（沿用 `AuthController` 的构造注入风格）。
- `.../java/com/lecturewaitlist/common/ApiResponse.java` / `BizException.java` / `GlobalExceptionHandler.java` -- envelope 与异常映射，复用；校验错误走 422 `VALIDATION_ERROR`。
- `.../java/com/lecturewaitlist/config/ClockConfig.java` -- `Clock` bean（UTC），注入用于 `created_at` 与 `reg_deadline`。
- `.../java/com/lecturewaitlist/LectureWaitlistApplication.java` -- 已 `@MapperScan("com.lecturewaitlist.mapper")`；新 mapper 落该包即被扫描。
- 前端 `src/views/AdminHome.vue` -- 占位页，改为发布讲座表单（`el-form` + `el-date-picker` + `el-input`，≤5 步）。
- 前端 `src/composables/useAuth.ts` -- 模块级 `request()` 封装，复用 POST；错误走 `ApiError`。
- 前端 `src/views/LoginView.vue` -- Element Plus 引入方式（`ElInput`/`ElButton`/图标 + `element-plus/dist/index.css`），表单页参照。
- 测试 `.../src/test/java/com/lecturewaitlist/UserMapperTest.java` -- `@MyBatisTest` + H2（MODE=MySQL）模式；新增 `LectureMapperTest`。

## Tasks & Acceptance

**Execution:**

- [x] `.../domain/Lecture.java` -- 新增 lecture 实体（id/title/startAt/endAt/capacity/regOpenAt/regDeadline/location/speaker/type/createdAt）-- 映射 `lecture` 表
- [x] `.../controller/CreateLectureRequest.java` -- 新增请求 record + Bean Validation（标题/时间/容量必填、容量 > 0、字段长度上限按 schema）-- 输入校验
- [x] `.../mapper/LectureMapper.java` + `.../resources/mapper/LectureMapper.xml` -- `insert(Lecture)`（`useGeneratedKeys` 回填 id）-- 写 `lecture` 行
- [x] `.../service/LectureService.java` -- `create(request)`：校验容量、报名开始区间、结束时间；派生 `reg_deadline` 与 `created_at`（Clock）；insert 并返回 -- 业务规则集中
- [x] `.../controller/AdminController.java` -- 新增 `POST /api/admin/lectures`，构造注入 `LectureService` -- admin-only 发布接口
- [x] 前端 `src/views/AdminHome.vue` -- 发布讲座表单（标题/开始/结束/容量/报名开始/可选地点/主讲人/类型），成功后提示；时间转 UTC 后提交 -- ≤5 步
- [x] `.../src/test/java/.../LectureMapperTest.java` -- H2 `@MyBatisTest`：insert 后列映射与 id 回填 -- Mapper SQL 验证
- [x] `.../src/test/java/.../LectureControllerTest.java` -- `@WebMvcTest` 切片：200 派生 deadline、422 容量/报名开始/结束时间校验、403 student、401 未认证 -- HTTP 契约 + I/O 边界

**Acceptance Criteria:**

- Given admin 会话 + 合法字段（reg_open 空），when `POST /api/admin/lectures`，then 200 创建讲座，`reg_deadline = start−30min`、`created_at = now(UTC)`、`reg_open_at = now(UTC)`（默认当前时间）。
- Given `capacity ≤ 0`，when 提交，then 422 `VALIDATION_ERROR` 且 message 提示「容量」。
- Given `reg_open_at`（非空）< 当前时间，when 提交，then 422 `VALIDATION_ERROR` 且 message 提示「报名开始时间」。
- Given `reg_open_at > reg_deadline − 30min`（报名窗口不足 30 分钟），when 提交，then 422 `VALIDATION_ERROR` 且 message 提示「报名开始时间」。
- Given `end_at ≤ start_at`，when 提交，then 422 `VALIDATION_ERROR` 且 message 提示「结束时间」。
- Given student 会话，when `POST /api/admin/lectures`，then 403 `FORBIDDEN`。
- Given 未认证，when `POST /api/admin/lectures`，then 401 `UNAUTHORIZED`。
- Given 发布成功，when 学生端列表（1-2），then 该讲座可见（本故事仅保证数据落库；列表展示由 1-2 验证）。

## Implementation Notes

- 实现完成，8 项任务全绿。后端 `mvn clean package` BUILD SUCCESS，共 31 测试通过（AuthControllerSliceTest 4 / AuthSecurityTest 11 / LectureControllerTest 9 / LectureMapperTest 2 / ScaffoldSmokeTest 3 / UserMapperTest 2，0 失败 0 错误 0 跳过）；前端 `npm ci && npm run build` 成功、产物落入后端 `static/`。
- 范围外新增 `.../handler/UtcInstantTypeHandler.java` + `mybatis.type-handlers-package`：本机 JVM 默认时区为 Asia/Shanghai，MyBatis 内置 `InstantTypeHandler` 写 `DATETIME` 会按本地墙钟落库，违反规则 7「UTC 存储」。该处理器强制以 UTC Calendar 读写 `Instant`，`@MappedTypes(Instant.class)` 全局注册，后续故事的时间列一并受益；已由 `LectureMapperTest` 的 UTC 往返断言覆盖。
- 既有 `AuthControllerSliceTest`/`AuthSecurityTest` 因新增第二个 mapper，在切片上下文补 `@MockitoBean`（`LectureMapper`/`LectureService`），为测试装配修复、非行为变更。
- 残余风险：未对真实 MySQL 跑 `mvn spring-boot:run` 端到端（本机无 DB 凭据）；HTTP 契约由 `@WebMvcTest` 覆盖、SQL 映射由 H2 `@MybatisTest` 覆盖，但 Flyway + Spring Session JDBC + MySQL 全链路未实测（与 0-2 相同的环境限制）。
- 评审（step-04）patch 修复 4 项：`UtcInstantTypeHandler` 静态 `Calendar` 改为每次调用新建（线程安全）；`GlobalExceptionHandler` 补 `HttpMessageNotReadableException` → 400 `VALIDATION_ERROR` envelope（规则 8）；`LectureService` 可选字段 trim + 空串置 null；`LectureControllerTest` 补边界通过/必填 null/完整 200 响应断言。全量 `mvn clean package` 现 40 测试通过（LectureControllerTest 9→18），0 失败。
- 后置补充（用户要求）：报名开始时间留空由「存 NULL」改为「默认当前时间（= 发布时间）」，`LectureService` 在空时赋 `regOpenAt = now`；同步更新 frozen 块、I/O 矩阵、AC、`CreateLectureRequest` 注释与 `LectureControllerTest`（空时断言 `reg_open_at == now`）。
- 后置补充：报名开始时间校验由「> 当前时间」放宽为「≥ 当前时间」（允许等于当前时间）；`LectureService` 改为 `isBefore(now)` 才拒绝，`LectureControllerTest` 增 `regOpenAtExactlyNowIsAccepted`、`regOpenAtBeforeNowReturns422`。

## Spec Change Log

## Review Triage Log

- BH1/EC4 `UtcInstantTypeHandler` 静态可变 `Calendar` 跨线程共享 — low：`private static final Calendar UTC` 被 MyBatis 单实例复用，H2/Connector/J 当前只读不 mutate、未实测竞态，但属潜在线程安全隐患；修复为每次调用新建 Calendar。
- BH5/EC3 缺 `HttpMessageNotReadableException` 处理 — low：`POST /api/admin/lectures` 新引入 `Instant` 解析，畸形 JSON/坏时间串走 Spring 默认 400 而非规则 8 envelope；修复为加 `@ExceptionHandler` → 400 `VALIDATION_ERROR` envelope。
- BH3/EC2 未校验开始时间在未来 — false：人定决策。frozen 块「讲座时间：end_at > start_at（无 30 分钟要求）」+ 用户更正「结束时间大于开始时间即可、报名开始时间大于当前时间」只要求 reg_open 在未来；已过去讲座由 1-2 列表按「未结束」过滤，非缺陷。
- EC1 null start/end/capacity 达 service 致 NPE — false：controller `@Valid @RequestBody` 的 `@NotNull`/`@Min` 已拦截，service 不会收到 null，路径不可达。
- BH2 `LectureMapper.xml` 可空参数无 `jdbcType` — false：本项目仅目标 MySQL（NFR-4/ADR），Connector/J 对 `jdbcTypeForNull=OTHER` 的 null 写入正常；`insertStoresNullForOptionalColumns` 已用 H2 MySQL 模式验证 null 落库，跨库可移植性不适用。
- BH4 可选字段空串未归一为 NULL — low：API 层若收 `""` 会落空串；前端已 `trim()?x:null` 规避，但后端「可选→NULL」未在服务层兜底；修复为 service 对可选字段 trim 后空串置 null。
- BH6 Controller 校验分支覆盖不全 — low：@Size 超长、capacity/start/end 为 null、空白标题未测；补少量断言覆盖 `@NotNull` 与超长分支。
- BH7 Controller 缺边界「通过」用例 — low：capacity=1、报名窗口恰好 30min、regOpen 恰晚于 now、endAt 恰晚于 startAt 未测，`isAfter` 的 off-by-one 会漏过；补边界通过用例。
- BH8 200 用例只断言 `$.data.title` — low：id 回填、regDeadline/createdAt 值、Instant 序列化格式未断言；补全响应契约断言。
- BH9 前端表单校验仅视觉、无 el-form rules/disabled-date — low：客户端无校验但服务端 422 已兜底回显字段错误；客户端校验属 UX 打磨、超出本故事 AC（D-006 最小 UI），拒绝。
- BH10/VG1 测试 DDL 与 V1 迁移漂移 — low：`lecturemapper-schema.sql` 手写副本省略 `idx_lecture_reg_deadline`/ENGINE/CHARSET/COMMENT，`@MybatisTest` 关 Flyway，INSERT 未对真实 V1 DDL 验证；列映射忠实但 V1 列变更会漏检。修复需 Testcontainers/真实 MySQL（本机无 Docker，V1 的 ENGINE/CHARSET/COMMENT 亦非 H2 支持），defer。
- VG2 前端→后端契约无测试锁定 — low：前端无测试框架，`AdminHome.vue` 实际 POST 体无断言；按 D-010「仅后端 JUnit、前端测试框架属范围外」，out-of-scope，defer。
- BH11/VG-other UTC 处理器仅 H2 验证、依赖驱动尊重 Calendar — low：真实 MySQL 未跑端到端（本机无 DB），JVM TZ=UTC 下测试无法区分自定义 handler 与内置；已记于 Implementation Notes 残余风险，defer（环境限制）。

## Design Notes

- **`reg_deadline` 派生而非输入**（D-002 已裁决）：报名截止恒等于开始前 30 分钟，手填只会产生一种无效输入，故表单只读展示、后端计算写入。
- **UTC 边界**：`created_at`/`reg_deadline` 在 UTC 下计算（`Clock.systemUTC()`）；前端 `el-date-picker` 收集本地时间，序列化时转 UTC ISO-8601 提交，后端按 UTC 解析入库。比较一律 UTC，展示层转 Asia/Shanghai。
- **状态读时派生**（ADR-011）：`lecture` 无 `status` 列，发布后即「已发布」（`now < start_at`），列表故事 1-2 据此过滤「未结束」讲座。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增 LectureMapperTest / LectureControllerTest 通过
- `cd lecture-waitlist-front && npm ci && npm run build` -- expected: 前端构建成功，产物落入后端 `static/`
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- expected: admin 登录后 `POST /api/admin/lectures` 返回 200 且 `reg_deadline` 派生正确；student 会话返回 403

**Manual checks (if no CLI):**

- 浏览器以 admin 登录，发布一场讲座（容量、报名开始留空），确认成功提示、`reg_deadline` 只读展示为开始前 30 分钟；以 student 登录访问该接口返回 403。
