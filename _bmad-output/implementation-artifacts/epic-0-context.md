# Epic 0 Context: 工程支撑（Foundation）

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

为三个业务史诗（发布报名、候补补位、运营治理）提供稳定的技术底座：前后端分离工程骨架、账号角色鉴权、学生个人中心。目标是让后续所有故事都能在「单机、零外部依赖、一条命令构建与启动」的环境上迭代，且并发正确性与候补状态机所需的表结构、会话、统一错误规范在此一次性就位。

## Stories

- Story 0-1: 工程脚手架（F-1）
- Story 0-2: 账号与角色（F-2）
- Story 0-3: 学生个人中心（F-3）

## Requirements & Constraints

- **NFR-4 部署与环境**：单机部署、零外部依赖（无 SMTP/短信/微信），电脑浏览器访问，部署运行门槛低。
- **技术栈固定**：Vue 3 + Vite + TypeScript；Spring Boot 4 + MyBatis（XML）+ MySQL 8.0+（开发环境 8.0.19，部署目标 8.4 LTS）+ Java 21。
- **工程结构**：`lecture-waitlist-front/` 与 `lecture-waitlist-backend/` 两独立工程，构建期前端产物复制进后端 `static/`，运行态单 jar 同源。
- **规则 8 错误码规范**：统一 `{ code, message, data }` envelope；全局 `@RestControllerAdvice` 映射业务异常，禁止 `DuplicateKeyException` 抛 500。
- **规则 9 唯一约束**：Flyway 必须建 `UNIQUE(lecture_id, student_id)` on `registration` 与 `waitlist_entry`。
- **规则 6 计数禁止冗余列**：`lecture` 表不设 `active_count`/`remaining`，余量由报名数对 `capacity` 派生。
- **规则 11 禁引入**：Redis/消息队列/云 SDK/第二数据访问层；会话必须 Spring Session JDBC。
- **规则 15 前后端边界**：前端只经 `/api` 调后端；hash 路由；开发期 Vite 代理 `/api`；部署同源。
- **规则 19/20 测试与构建**：JUnit 5 + Spring Boot Test，时间注入 `Clock`；前端 `npm ci && npm run build`、后端 `mvn clean package`，README 只写这一条构建命令。

## Technical Decisions

- **ADR-001 前后端分离形态**：两个目录独立构建，构建期合体、运行态单 jar 同源，无需 Nginx。
- **ADR-002 三层架构**：Controller（取参/校验）→ Service（业务/事务/锁）→ Mapper（SQL），依赖只向下。
- **ADR-003 数据访问**：MyBatis（XML Mapper）+ Flyway 版本化迁移。
- **ADR-008 登录与会话**：Spring Security + 服务端会话 cookie + Spring Session JDBC（MySQL）+ BCrypt；角色单列 `role` ∈ {student, admin}。
- **ADR-010 部署形态**：单 jar 同源；Docker Compose 两容器为可选方案；主路径为本地 MySQL + `scripts/bootstrap` + `mvn spring-boot:run`。
- **数据模型（6 张表，由 0-1 Flyway 基线一次性建好）**：`user`、`lecture`（无 status 列、无计数列，含 `reg_deadline`）、`registration`（含 `first_entered_at`，`source` ∈ direct/promoted）、`waitlist_entry`（`cohort` ∈ front/normal，`sort_ts`、`joined_at`）、`notification`、`audit_log`（append-only，含 `actor_type`/`seq`/`cohort`/`sort_ts`）；另建 `SPRING_SESSION` / `SPRING_SESSION_ATTRIBUTES`。

## UX & Interaction Patterns

- 前端提供基础布局与登录页**外壳**（登录表单可见，实际鉴权在 0-2 落地）。
- 前端路由使用 hash 模式（`createWebHashHistory()`）。

## Cross-Story Dependencies

- 0-2 依赖 0-1 的工程骨架、`user` 表与 `SPRING_SESSION` 表、BCrypt、登录页外壳。
- 0-3 依赖 0-1 的工程骨架与 0-2 的会话/当前用户解析。
- 三个业务史诗（1/2/3）全部依赖 0-1 的 Flyway 基线（`audit_log`/`notification` 等表由 0-1 一次性建好，各业务故事在其事务内写入）。
