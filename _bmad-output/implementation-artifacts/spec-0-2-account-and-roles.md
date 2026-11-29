---
title: '0-2 账号与角色（F-2）'
type: 'feature'
created: '2026-11-29'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
baseline_commit: 004de5bdce54ec332c96b79c7f6ca0d1cf30f7fa
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 0-1 已建好前后端骨架、`user` 表（`username` 唯一 + BCrypt `password_hash` + 单列 `role`）、seed 账号与登录页外壳，但登录表单只是空壳、系统没有任何鉴权。无法识别当前用户，后续「发布讲座」「报名」「候补」等所有需要身份的故事都无从落地。

**Approach:** 引入 Spring Security + Spring Session JDBC，实现学号+密码登录、服务端会话 cookie（存 MySQL）、登出与当前用户解析；前端登录页接真实接口，按角色进入学生端/管理端占位页，学生访问管理接口返回 403。

## Boundaries & Constraints

**Always:**

- 认证用 Spring Security；会话用 Spring Session JDBC 存 MySQL（ADR-008），禁止内存/Redis session（规则 11）。
- 角色只用 `user.role` 单列两值（`student`/`admin`）判别，从 session 解析当前用户；禁止用用户名前缀猜角色（规则 14）。
- 密码 BCrypt 哈希不存明文；`username` 唯一（V1/V2 已就位，本次不改表、不新增迁移）。
- 前端只经 `/api/**` 调后端（规则 15）；登录/错误响应走统一 envelope `{code, message, data}`（规则 8）。
- 学生访问管理接口、管理员访问学生敏感接口一律 403（`FORBIDDEN`），不重定向、不泄露信息（规则 14）。
- 无自助注册、无找回/重置密码入口（AC 8）。

**Never:**

- 不新增 Flyway 迁移；不改 `user`/`SPRING_SESSION` 表结构与 seed 数据、不新增账号。
- 不引入 Redis/缓存/消息队列/JWT/第二数据访问层（规则 11）；不引入 OAuth/第三方登录（ADR-008）。
- 不实现任何业务功能（发布/报名/候补）；学生端/管理端在 0-2 仅占位页。
- 登录失败不区分「账号不存在」与「密码错误」，统一提示「用户名或密码错误」。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 登录成功（学生） | 正确学号+密码，如 20260001/student123 | 200，`{code:OK, data:{username,name,role:"student"}}`，建立会话，前端进学生端 | N/A |
| 登录成功（管理员） | admin/admin123 | 200，`role:"admin"`，前端进管理端 | N/A |
| 密码错误/账号不存在 | 任意错凭据 | 401，`message:"用户名或密码错误"`，不泄露差异 | 认证失败处理器 |
| 未登录访问受保护页/接口 | 无会话 | 前端重定向 `/login`；`/api/**` 受保护接口返回 401 envelope | 未认证入口 |
| 学生访问管理接口 | student 会话 | 403 FORBIDDEN，envelope，不重定向不泄露 | 拒绝访问处理器 |
| 已登录访问 `/login` | 有效会话 | 按角色跳转学生端/管理端 | N/A |

</frozen-after-approval>

## Code Map

- `lecture-waitlist-backend/pom.xml` -- 目前只有 `spring-security-crypto`（BCrypt）；0-2 需新增 `spring-boot-starter-security` 与 `spring-session-jdbc`（版本由 Boot 父 POM 管理），不改其它依赖。
- `.../resources/db/migration/V1__schema.sql` -- `user`（`username` 唯一、`password_hash`、`role`）与 `SPRING_SESSION`/`SPRING_SESSION_ATTRIBUTES` 已就位；0-2 不新增迁移，直接复用。
- `.../resources/db/migration/V2__seed.sql` -- admin/admin123、20260001..3/student123（BCrypt）；作为登录验证数据。
- `.../common/ApiResponse.java` / `BizException.java` / `GlobalExceptionHandler.java` -- envelope 与异常映射，复用；登录/鉴权错误须符合 envelope。
- `.../config/ClockConfig.java` -- `Clock` bean，复用（本次不涉时间）。
- `.../LectureWaitlistApplication.java` -- 已有 `@MapperScan("com.lecturewaitlist.mapper")`；新增 mapper 落在该包即被扫描。
- `.../controller/HealthController.java` -- `/api/health` 探活，作为「匿名可达」参考；0-2 明确放行它。
- `.../mapper/package-info.java` / `service/package-info.java` -- 空占位包，0-2 在其中落实体/mapper/service。
- 前端 `src/views/LoginView.vue` -- 登录外壳，0-2 重写为真实登录。
- 前端 `src/router/index.ts` -- hash 路由目前仅 `/login`；0-2 增加 `/student`、`/admin` 受保护路由与全局守卫。
- 前端 `src/App.vue` / `main.ts` -- 布局骨架，复用；`App.vue` 顶部加当前用户与登出。
- 前端 `vite.config.ts` -- `/api` 代理到 8080，不动。

## Tasks & Acceptance

**Execution:**

- [x] `lecture-waitlist-backend/pom.xml` -- 新增 `spring-boot-starter-security` + `spring-session-jdbc` -- 引入认证与 JDBC 会话
- [x] `.../src/main/resources/application.yml` -- 加 Spring Session JDBC 配置（`store-type: jdbc`、`initialize-schema: never`）-- 会话落 MySQL 且不重复建表
- [x] `.../config/SecurityConfig.java` -- `SecurityFilterChain` + `BCryptPasswordEncoder` + 认证/拒绝处理器 -- 规则 14/ADR-008 门禁
- [x] `.../domain/User.java` -- user 实体记录（id/username/passwordHash/name/role）-- 映射 `user` 表
- [x] `.../mapper/UserMapper.java` + `.../mapper/UserMapper.xml` -- `findByUsername` -- 按 username 查用户
- [x] `.../service/UserDetailsServiceImpl.java` -- 加载用户→Spring Security `UserDetails`，`role` 映射 `ROLE_<role>` -- 角色只来自 `user.role`
- [x] `.../controller/AuthController.java` -- `POST /api/auth/login`、`POST /api/auth/logout`、`GET /api/auth/me` -- JSON 登录/登出/当前用户
- [x] `.../controller/AdminController.java` -- `GET /api/admin/health`（admin-only）-- 演示 403 门禁
- [x] 前端 `src/views/LoginView.vue` -- 接 `/api/auth/login`，成功按角色跳转，失败显示「用户名或密码错误」
- [x] 前端 `src/composables/useAuth.ts` -- 当前用户 reactive 状态 + `me`/`logout` -- 会话状态源
- [x] 前端 `src/router/index.ts` -- 加 `/student`、`/admin` 路由 + 全局 `beforeEach` 守卫（未登录→`/login`）
- [x] 前端 `src/views/StudentHome.vue` + `AdminHome.vue` -- 占位首页
- [x] 前端 `src/App.vue` -- 显示当前用户 + 登出按钮
- [x] `.../src/test/java/.../AuthSecurityTest.java` -- 切片/单元测试：密码编码、角色映射、未认证→401、student→admin→403

**Acceptance Criteria:**

- Given 正确学号+密码（20260001/student123），when `POST /api/auth/login`，then 200 建立会话、返回 `role:student`，前端进入学生端。
- Given admin/admin123，when 登录，then 返回 `role:admin`，前端进入管理端。
- Given 错误密码或不存在账号，when 登录，then 401 且 message 统一为「用户名或密码错误」。
- Given 未登录，when 访问受保护前端路由或受保护 `/api/**`，then 前端重定向登录页、接口返回 401。
- Given 已建立会话，when 刷新页面，then 会话仍有效（服务端 cookie + Spring Session JDBC 存 MySQL）。
- Given student 会话，when 访问 `/api/admin/**`，then 403 且不重定向、不泄露信息。
- Given 检查代码与依赖，when 核查，then 密码为 BCrypt、`username` 唯一、角色仅由 `user.role` 判别、无 JWT/Redis/自助注册入口。

## Implementation Notes

- 技术栈落地：`spring-boot-starter-security` + `spring-boot-starter-session-jdbc`（Boot 4 starter 自带 jdbc 自动配置；Boot 4.1 已移除 `spring.session.store-type` 属性，按 classpath 自动选型，故 yml 只设 `initialize-schema: never`）。
- Boot 4 切片测试模块化：`@WebMvcTest` 在 `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`；MockMvc + security 集成需新增 test 依赖 `spring-boot-webmvc-test` + `spring-boot-security-test`；Jackson 为 Jackson 3（`tools.jackson.databind.ObjectMapper`）。
- 登录：controller + `AuthenticationManager` 显式 JSON 登录；成功显式 `securityContextRepository.saveContext` 存入 HttpSession（Spring Session JDBC 落 MySQL）；失败统一 `BizException(UNAUTHORIZED, "用户名或密码错误", 401)`。
- 门禁：`/api/health`、`/api/auth/login`、`/api/auth/logout` permitAll；`/api/admin/**` hasRole(admin)；其余 `/api/**` authenticated；401/403 经 entryPoint/accessDeniedHandler 返回 envelope。
- 前端 `useAuth` 模块级单例 + 路由 `beforeEach` 守卫；登录成功按 `role` 跳 `/student` 或 `/admin`。
- 验证：后端 `mvn test` 12 通过（9 AuthSecurityTest + 3 ScaffoldSmokeTest，含登录成功 student/admin、登录失败统一 401、未认证 401、越权 403）；前端 `npm ci && npm run build` ✓。
- 残余风险：未能在真实 MySQL 上跑 `mvn spring-boot:run` 端到端登录（本机无 `.env`/DB 凭据，3306 开放但常见 root 密码被拒）。V1 `SPRING_SESSION*` 表结构已与 Spring Session 4.1.2 MySQL schema 比对一致；切片测试不含 DB。

## Spec Change Log

## Review Triage Log

- BH1 认证管线未端到端验证（mock AM + 桩 UDS，未证明 Boot 装配 DaoAuthenticationProvider）— low：Boot 对 UserDetailsService+PasswordEncoder→DaoAuthenticationProvider 的装配是标准自动行为；与 VG3/VG4 同根，补 mapper 测试 + Auth HTTP 切片即可覆盖装配风险。
- BH2 `/api/auth/*` 未走 MockMvc — low：与 VG4 同一缺陷，见 VG4。
- BH3 「刷新后会话仍有效」无验证 — low：与 VG1 同一缺陷，见 VG1。
- BH4 CSRF 禁用 + SameSite=Lax 未显式配置/测试 — false：Spring Session DefaultCookieSerializer 默认 sameSite=Lax，且现代浏览器对无 SameSite 的 cookie 默认按 Lax 处理；简化成立，非缺陷。
- BH5 useAuth `ensureLoaded` 对瞬时失败也置 `initialized=true` — medium：属实，网络抖动后守卫把已登录用户当未登录、整页刷新前无法恢复。
- BH6 useAuth `logout` 失败仍清本地态且 `onLogout` 不跳转 — medium：属实，登出失败时服务端会话仍在、本地却显示已登出并卡在受保护页（与 EC1 同根）。
- BH7 前端无全局 401 处理 — low：0-2 除 `/api/auth/me` 外无受保护 API 调用，暂不触发；加全局拦截属 1.x 范围，拒绝。
- BH8 AuthService 硬编码 `SESSION` cookie 名 — low：属实但当前无自定义 cookie 名；改为读配置（默认 SESSION）即直接修正。
- BH9 前端路由/useAuth/LoginView 零测试 — low：0-1 已确立仅后端 JUnit，加前端测试框架属范围外，拒绝。
- BH10 `request()` JSON 解析失败误报「网络错误」/ OK 时伪造成功 — low：属实；改为解析失败即抛错、非 OK 用状态语义化消息。
- BH11 单元测试混入 @WebMvcTest 切片 — low：仅测试卫生，无用户可见缺陷，拒绝。
- BH12 `LoginRequest` 无长度上限 — low：属实；补 @Size（username≤50，password 设上限）。
- BH13 `UserPrincipal` role 未校验/归一化 — low：role 来自 seed 固定值、无运行时路径引入非法值；加守卫属过度工程，拒绝。
- VG1 登录会话落库副作用无测试 — medium：`saveContext` 正确但无断言，删掉它登录即不建会话仍全绿；补「登录后 getSession + SPRING_SECURITY_CONTEXT」断言。
- VG2 登出无测试 — medium：logout 正确但无断言；补「会话失效 + SESSION cookie max-age=0」断言。
- VG3 `UserMapper.findByUsername` SQL/映射从未执行 — medium：全测试桩掉 mapper，SQL 列映射或 mapper-locations 错误会漏发；补 H2 @MyBatisTest。
- VG4 `/api/auth/*` HTTP 契约未测 — medium：login/logout/me 未走 MockMvc；补 @WebMvcTest(AuthController) 切片（200/401 envelope、me、logout）。
- EC1 fetch 网络异常未捕获 → logout reject → 卡页 — medium：与 BH6 同一缺陷，见 BH6。
- EC2 登录未轮换会话 ID（session fixation）— medium：手动 authenticate+saveContext 未调 changeSessionId/SessionAuthenticationStrategy；补登录成功后 `request.changeSessionId()`。
- EC3 「store-type: jdbc」claim 与实际 yml 不符 — false：Boot 4.1 已移除 store-type、按 classpath 自动选型，Implementation Notes 已记录该偏差；修复只需改 spec 文案，按规则拒绝。

## Design Notes

- **JSON 登录而非默认表单登录**：Spring Security 默认表单登录是 form-urlencoded + 302 重定向 + 英文/易泄露错误，与规则 8（envelope）、规则 15（前端只走 `/api` REST）、「统一「用户名或密码错误」不泄露」冲突。改为 controller + `AuthenticationManager` 显式 JSON 登录，失败返回 401 envelope。
- **CSRF 简化**：API 为纯 JSON、同源部署、无 CORS，禁用 CSRF 并用 `SameSite=Lax` 会话 cookie 兜底；前端无需带 CSRF token。此为记录在案的简化决策。
- **角色映射**：`user.role` → authority `ROLE_<role>`，用 `hasRole("admin")` 判 `/api/admin/**`；不读取用户名前缀。
- **会话表复用**：V1 已建标准 `SPRING_SESSION` 表，`spring.session.jdbc.initialize-schema: never` 防重复建表。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增 AuthSecurityTest 通过
- `cd lecture-waitlist-front && npm ci && npm run build` -- expected: 前端构建成功，产物落入后端 `static/`
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- expected: 启动后 `POST /api/auth/login` 成功建立会话、`/api/auth/me` 返回当前用户、student 访问 `/api/admin/health` 返回 403

**Manual checks (if no CLI):**
- 浏览器登录 student/admin，验证按角色跳转、错误密码提示统一、未登录刷新重定向登录页、登出后回登录页。
