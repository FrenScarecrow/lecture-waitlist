---
title: '0-1 工程脚手架（F-1）'
type: 'feature'
created: '2026-11-29'
status: 'in-progress'
route: 'dispatch'
review_loop_iteration: 0
context: []
baseline_commit: c94bca342f53ddd9f1a9748da6044a568f649f67
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 仓库目前只有规划文档，没有可运行代码。后续所有故事（账号角色、发布报名、候补补位、运营治理）都依赖一个稳定的前后端工程骨架、基线数据模型与一条命令的构建/启动方式，否则无法迭代与评审。

**Approach:** 建立 `lecture-waitlist-front/`（Vue 3 + Vite + TS）与 `lecture-waitlist-backend/`（Spring Boot 4 + MyBatis + Flyway + MySQL）两个独立工程；用 Flyway 基线迁移按最终数据模型一次性建齐 6 张业务表 + SPRING_SESSION 表并 seed 账号；提供构建脚本与 bootstrap 脚本，主路径为本地 MySQL + `mvn spring-boot:run`，docker-compose 仅作可选。

## Boundaries & Constraints

**Always:**

- 技术栈固定：前端 Vue 3 + Vite + TypeScript（路由 hash 模式 `createWebHashHistory()`）；后端 Spring Boot 4.1.x + MyBatis（XML Mapper）+ Flyway + Java 21；数据库 MySQL 8.0+（开发环境 8.0.19，部署目标 8.4 LTS）。
- 工程结构：`lecture-waitlist-front/` 与 `lecture-waitlist-backend/` 两独立工程；构建期前端产物复制进后端 `src/main/resources/static/`，运行态单 jar 同源（无需 Nginx）。
- 主路径为「本地 MySQL + `scripts/bootstrap` 脚本 + `mvn spring-boot:run`」。
- `application.yml` 用 `${DB_URL}`、`${DB_USER}`、`${DB_PASSWORD}` 占位；提供 `.env.example`，只写变量名与示例值。
- Flyway 建表：`user`、`lecture`、`registration`（含 `first_entered_at`）、`waitlist_entry`（含 `cohort`、`sort_ts`、`joined_at`）、`notification`、`audit_log`（含 `actor_type`、`seq`、`cohort`、`sort_ts`）；同时建 `SPRING_SESSION` / `SPRING_SESSION_ATTRIBUTES`、`uq_registration`、`uq_waitlist`，以及 `lecture(reg_deadline)`、`registration(lecture_id)`、`waitlist_entry(lecture_id)` 索引。
- seed 1 个管理员 + 3 个学生账号，密码 BCrypt 哈希；README 写明初始账号与密码。
- 后端三层分包 `controller/`、`service/`、`mapper/`（规则 1）；统一响应 envelope `{ code, message, data }` 与全局 `@RestControllerAdvice`（规则 8）。
- 前端提供基础布局与登录页外壳（登录表单可见，实际鉴权留 0-2）；开发期 Vite dev server 把 `/api` 代理到后端（规则 15）。
- 测试脚手架就位：JUnit 5 + Spring Boot Test，时间相关逻辑注入 `java.time.Clock`（规则 19）。

**Never:**

- docker-compose 不作为验收前提（仍生成，但标注为可选）。
- 不实现任何鉴权逻辑（登录页仅外壳）。
- 不引入 Redis / 消息队列 / 云 SDK / 第二数据访问层（规则 11）。
- `lecture` 表不设 `active_count` / `remaining` 计数列（规则 6）。
- 不打印、不写入 DB 凭据（只经环境变量）。
- 不替换技术方案，不跳过验收。

</frozen-after-approval>

## Code Map

- 仓库根 `D:\bmad_lecture\lecture-waitlist\` —— 当前只有规划文档与 `_bmad*`，无任何代码；前端/后端/scripts 均需从零创建。
- `_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md` —— ADR-001…ADR-011 与最终数据模型（表字段/约束/语义），实现须一致。
- `_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md` —— 规则 1…20（硬约束）。
- `_bmad-output/planning-artifacts/epics/epics-lecture-waitlist-2026-11-24/stories/F-1-project-scaffold.md` —— 本故事 AC（已按用户修正 AC2/AC3 与 MySQL 版本）。
- `_bmad-output/implementation-artifacts/sprint-status.yaml` —— 键 `0-1-project-scaffold`（backlog），完工后改 `review`。

## Tasks & Acceptance

**Execution:**

- [ ] `lecture-waitlist-backend/pom.xml` -- 建立 Spring Boot 4.1.x + Java 21 后端，引入 web/security/session-jdbc/mybatis/flyway/mysql/validation/test 依赖 -- 规则 11 只许 MyBatis 一个数据访问层
- [ ] `lecture-waitlist-backend/src/main/resources/application.yml` -- `${DB_URL}/${DB_USER}/${DB_PASSWORD}` 占位 + Flyway/MyBatis/Spring Session 配置 -- 凭据不进文件
- [ ] `lecture-waitlist-backend/src/main/resources/db/migration/V1__schema.sql` -- 建 6 表 + SPRING_SESSION + 唯一约束 + 索引 -- 规则 9/6，数据模型一致
- [ ] `lecture-waitlist-backend/src/main/resources/db/migration/V2__seed.sql` -- seed 1 管理员 + 3 学生，BCrypt 哈希 -- 可登录演示
- [ ] `lecture-waitlist-backend/src/main/java/...` -- 三层分包骨架 + 统一 envelope + 全局异常 + Clock Bean -- 规则 1/8/19
- [ ] `lecture-waitlist-backend/src/test/java/...` -- JUnit 5 + Spring Boot Test 冒烟测试（不依赖 DB）-- 规则 19，`mvn package` 可通过
- [ ] `lecture-waitlist-front/package.json` 等 -- Vue 3 + Vite + TS 工程 + hash 路由 + Vite `/api` 代理 -- 规则 15
- [ ] `lecture-waitlist-front/src/...` -- 基础布局 + 登录页外壳 -- 鉴权留 0-2
- [ ] `lecture-waitlist-front/vite.config.ts` -- `build.outDir` 指向后端 `static/` -- 构建期合体
- [ ] `docker-compose.yml` -- backend + mysql 两容器，标注可选 -- ADR-010
- [ ] `scripts/bootstrap.sh`（+ `bootstrap.cmd`）-- 准备数据库环境 -- 主路径起点
- [ ] `build.sh` + `build.cmd` -- 编排 `npm ci && npm run build` 与 `mvn clean package` -- 规则 20
- [ ] `README.md` -- 只写一条构建命令 + 启动方式 + 初始账号 -- 评审机可复现
- [ ] `.env.example` -- 只写 `DB_URL`/`DB_USER`/`DB_PASSWORD` 变量名与示例值

**Acceptance Criteria:**

- Given 干净的仓库根，when 执行 `npm ci && npm run build` 与 `mvn clean package`，then 两个构建均成功产出（前端产物落入后端 `static/`，后端产出可执行 jar）。
- Given 本地 MySQL 8.0.19 已建库 `lecture_waitlist` 且环境变量 `DB_URL`/`DB_USER`/`DB_PASSWORD` 已设置，when `mvn spring-boot:run` 启动，then Flyway 全部迁移成功、6 张业务表 + SPRING_SESSION + 唯一约束 + 索引均存在、seed 账号已写入。
- Given 服务已启动，when 浏览器访问首页，then 前端页面与登录表单可见（hash 路由可用）。
- Given seed 账号，when 用 README 中的管理员账号尝试登录，then 登录请求可被后端接收（鉴权在 0-2 落地，0-1 仅验证会话/密码设施就位）。
- Given 生成的 `docker-compose.yml`，when 阅读其说明，then 明确标注为可选、不作为验收前提。
- Given 代码库，when 检查依赖与 `lecture` 表结构，then 无 Redis/MQ/云 SDK/第二数据访问层，且 `lecture` 无 `active_count`/`remaining` 列。

## Implementation Notes

- 技术栈落地：Spring Boot 4.1.3 + MyBatis 4.1.0 + Flyway 12.4.0 + Vue 3.5 / Vite 6.4。
- 关键发现：Spring Boot 4 把 Flyway 自动配置拆为独立模块 `spring-boot-flyway`，仅加 `flyway-core`/`flyway-mysql` 不足以触发迁移——已补 `spring-boot-flyway` 依赖。
- MySQL 8 连接：`application.yml` 增加 Hikari `allowPublicKeyRetrieval=true` + `useSSL=false`（caching_sha2_password 非 SSL 连接必需），`${DB_URL}` 占位符不变。
- seed 账号：`admin`/`admin123`、`20260001..3`/`student123`（BCrypt `$2a$10$`，由 Python bcrypt 生成）。
- 前端产物由 `vite build` 直出 `lecture-waitlist-backend/src/main/resources/static/`（`outDir` + `emptyOutDir: true`）。
- 验证：前端 `npm ci && npm run build` ✓；后端 `mvn clean package` ✓（3 测试通过，含 BCrypt 匹配）；`java -jar` 启动后 Flyway 成功应用 2 条迁移，6 业务表 + 2 SPRING_SESSION 表 + `uq_registration`/`uq_waitlist` + 3 索引均就位；`/api/health` 返回统一 envelope；首页返回 index.html；4 个 seed 账号入库。

## Spec Change Log

## Design Notes

数据模型基线（与 architecture.md 一致，硬删除 + 唯一约束兜底）：`registration` 与 `waitlist_entry` 各带 `UNIQUE(lecture_id, student_id)`；`waitlist_entry` 排序键 `(cohort, sort_ts)`，`cohort` ∈ front/normal；`lecture` 无 status 列（读时派生）与无计数列。时间一律 UTC。

## Verification

**Commands:**

- `cd lecture-waitlist-front && npm ci && npm run build` -- 期望：前端构建成功，产物落入 `../lecture-waitlist-backend/src/main/resources/static/`
- `cd lecture-waitlist-backend && mvn clean package` -- 期望：BUILD SUCCESS，产出可执行 jar
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- 期望：Flyway 迁移成功、应用启动、首页可访问
