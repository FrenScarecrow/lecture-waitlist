---
title: '0-1 工程脚手架（F-1）'
type: 'feature'
created: '2026-11-29'
status: 'done'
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

- [x] `lecture-waitlist-backend/pom.xml` -- 建立 Spring Boot 4.1.x + Java 21 后端，引入 web/security/session-jdbc/mybatis/flyway/mysql/validation/test 依赖 -- 规则 11 只许 MyBatis 一个数据访问层
- [x] `lecture-waitlist-backend/src/main/resources/application.yml` -- `${DB_URL}/${DB_USER}/${DB_PASSWORD}` 占位 + Flyway/MyBatis/Spring Session 配置 -- 凭据不进文件
- [x] `lecture-waitlist-backend/src/main/resources/db/migration/V1__schema.sql` -- 建 6 表 + SPRING_SESSION + 唯一约束 + 索引 -- 规则 9/6，数据模型一致
- [x] `lecture-waitlist-backend/src/main/resources/db/migration/V2__seed.sql` -- seed 1 管理员 + 3 学生，BCrypt 哈希 -- 可登录演示
- [x] `lecture-waitlist-backend/src/main/java/...` -- 三层分包骨架 + 统一 envelope + 全局异常 + Clock Bean -- 规则 1/8/19
- [x] `lecture-waitlist-backend/src/test/java/...` -- JUnit 5 + Spring Boot Test 冒烟测试（不依赖 DB）-- 规则 19，`mvn package` 可通过
- [x] `lecture-waitlist-front/package.json` 等 -- Vue 3 + Vite + TS 工程 + hash 路由 + Vite `/api` 代理 -- 规则 15
- [x] `lecture-waitlist-front/src/...` -- 基础布局 + 登录页外壳 -- 鉴权留 0-2
- [x] `lecture-waitlist-front/vite.config.ts` -- `build.outDir` 指向后端 `static/` -- 构建期合体
- [x] `docker-compose.yml` -- backend + mysql 两容器，标注可选 -- ADR-010
- [x] `scripts/bootstrap.sh`（+ `bootstrap.cmd`）-- 准备数据库环境 -- 主路径起点
- [x] `build.sh` + `build.cmd` -- 编排 `npm ci && npm run build` 与 `mvn clean package` -- 规则 20
- [x] `README.md` -- 只写一条构建命令 + 启动方式 + 初始账号 -- 评审机可复现
- [x] `.env.example` -- 只写 `DB_URL`/`DB_USER`/`DB_PASSWORD` 变量名与示例值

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

## Review Triage Log

> 说明：本 spec 的 `baseline_commit` 早于 0-2～2-5 全部提交，评审 diff 因而覆盖 63 个提交、140 个文件。
> 下列判定按「是否属于 spec-0-1 脚手架问题」区分：属于后续故事的发现按 pre-existing 延迟登记，不在本故事打补丁。

**逐条判定：**

| ID | 发现 | 判定 | 依据 |
|---|---|---|---|
| B1 | README 让用户复制 `.env`，但 `.env` 只在 `bootstrap.sh` 子进程内被 source，随后单独执行的 `mvn spring-boot:run` 读不到变量 | medium | 验证 `scripts/bootstrap.sh:11-16` 的 `set -a; source .env` 不导出到父 shell；README 主路径会因 `${DB_URL}` 无法解析启动失败 |
| B2 | `bootstrap.cmd` 只校验变量不建库，与 `.sh` 及 README「校验环境变量 / 建库」不一致 | medium | 对照两脚本：`.sh:28-31` 有 `CREATE DATABASE IF NOT EXISTS`，`.cmd` 仅做空值检查；Windows 主路径缺建库能力 |
| B3 | 无 mysql CLI 时 bootstrap 跳过建库，README 未给手工建库命令 | low | `bootstrap.sh:32-34` 仅打印跳过；README 无 `CREATE DATABASE` 指引 |
| B4 | 缺 `.dockerignore`，Docker 构建上下文包含 node_modules/target/.git 等 | low | 仓库根无该文件；Docker 在 spec 中明确为可选、非验收前提 |
| B5 | `docker-compose.yml` 无 healthcheck，`depends_on` 不等待 MySQL 可连接；凭据硬编码 root | low | compose 仅声明启动顺序；同属可选路径，未纳入验收 |
| B6 | `Dockerfile` 以 root 运行、无 HEALTHCHECK/JVM 参数 | low | Dockerfile:20-24 无 USER/HEALTHCHECK |
| B7 | V1 缺 `lecture(end_at/start_at)`、`waitlist_entry(lecture_id,cohort,sort_ts,id)` 等查询索引 | low | V1 仅有 7 个索引；当前演示数据量无实际影响，补索引需新增迁移 |
| B8 | `audit_log` 无 student_id/waitlist_entry_id 列；坏 JSON 静默忽略 | low | `WaitlistAuditService.readObject()` 的忽略行为是 2-5 Design Notes 的既定口径（以 JSON 行 id 回放） |
| B9 | `audit_log/notification.created_at` 为秒精度，2-5 时点回放有亚秒边界歧义 | low | V1 与 `DATETIME(6)` 列不一致属实；`deferred-work.md` 已登记 |
| B10 | `promoteOne()` 写审计时 `seq` 固定为 1 | low | `LectureService.java:319`；回放不信任 `seq`（类注释明确），仅误导人工排查/未来聚合 |
| B11 | `GlobalExceptionHandler` 无兜底 `Exception` 处理，未预期异常走 Boot 默认错误体 | medium | 已核实仅 5 个 `@ExceptionHandler`；违反规则 8 的统一 envelope，属 0-1 交付物 |
| B12 | `spring.jackson.default-property-inclusion: non_null` 使 `ApiResponse.error` 的 `data` 字段消失 | low | `application.yml:25` + `ApiResponse.error` data=null；前端 `ApiEnvelope<T>` 的 `data` 为必填 |
| B13 | spec 缺 I/O & Edge-Case Matrix、Review Triage Log 等章节 | false | 无实际不良后果；且修复需编辑本 spec，按规则拒绝 |
| B14 | spec/sprint-status 状态与验证环境记录相互矛盾 | low | 属流程元数据；当前工作流正在推进状态，修复需编辑 spec/状态文件，按规则拒绝 |
| B15 | README 仍称「登录鉴权在 0-2 实现」，未反映已交付功能 | low | README.md:61；由 0-2 之后的实现造成，非 0-1 变更缺陷 |
| B16 | 前端无 `vue-tsc`/lint/test 脚本 | low | package.json 仅 dev/build/preview；D-010 已确立前端自动化测试在范围外，新增工具链超出直接修正 |
| B17 | `package-lock.json` 的 resolved 全指向 npmmirror，无 `.npmrc` 说明 | low | 已核实 lockfile 第 24 行；当前环境构建成功，换源非直接修正 |
| B18 | `ScaffoldSmokeTest` 硬编码 BCrypt 哈希，不读取 `V2__seed.sql` | low | 测试与 V2 当前一致；真正修复需解析 SQL/集成 DB，非直接修正 |
| B19 | 无 Flyway 迁移本身的自动化验证（测试用 H2 schema） | low | 属实；补齐需 Testcontainers/真实 DB 基础设施，超出直接修正 |
| B20 | `epic-2-context.md` 与实现（错误码/顺序号可见性）冲突 | low | 文档层面；修复编辑规划产物 |
| B21 | `architecture.md` 的 seq/cohort 描述与 2-5 行 id 回放实现不一致 | low | 同上 |
| B22 | 前端路由无兜底，未知 hash 渲染空白 | low | `router/index.ts` 仅 4 条路由；属 0-1 前端外壳交付物，修复为一行兜底 |
| B23 | `AdminHome.vue` 把浏览器本地墙钟当上海墙钟减 8 小时 | low | `AdminHome.vue:250-258` 使用本地 `getFullYear()/getHours()`；仅非 UTC+8 浏览器受影响，属 2-5 |
| B24 | 取消/退出/发布等无二次确认或撤销 | low | 属交互增强，非缺陷；修复需新增 UI 分支 |
| B25 | `application.yml` 未显式配置 session 超时、连接池、日志级别 | false | 默认值可用，无证据表明构成缺陷 |
| B26 | 无 CI 配置与 `.editorconfig` | low | 本故事未要求；补齐属新增基础设施 |
| B27 | `deferred-work.md` 台账格式不统一、含重复条目 | low | 属 workflow 产物格式问题，修复编辑台账文件 |
| E1 | `create()` 在 `regOpenAt` 留空且开始时间距当前 <30 分钟时产生倒置的报名窗口 | medium | 已核实 `LectureService.create:99-102` 取 now 后未校验 `regDeadline > now`；属 1-1 故事 |
| E2 | 无兜底异常处理 | medium | 与 B11 同根因 |
| E3 | `.env` 不会传入后续 mvn 进程 | medium | 与 B1 同根因 |
| E4 | compose 无 healthcheck | low | 与 B5 同根因 |
| E5 | AdminHome 时区转换缺陷 | low | 与 B23 同根因 |
| V1 | 登录成功后 `changeSessionId()` 的会话轮换无任何测试断言 | medium | 验证缺口层已核实 `src/test` 无 `changeSessionId` 命中；属 0-2 |
| V2 | `@Size` 上界校验分支零用例（201 字符标题等） | low | 验证缺口层已核实 `src/test` 无超长输入用例；属 1-1 |

**分组与路由：**

- **G1（B1、B2、B3、E3，medium）→ patch**：bootstrap 与 README 的数据库引导缺口。修复：让文档/脚本明确在当前 shell 加载 `.env`，并在 Windows 无建库能力时给出手工 `CREATE DATABASE` 步骤。
- **G2（B4、B5、B6、E4，low）→ reject**：Docker 为 spec 明确标注的可选、非验收路径，日常主路径不经过；修复涉及 healthcheck、非 root、构建上下文等多项配置，超出直接修正。
- **G3（B11、E2，medium）→ patch**：0-1 的统一 envelope 交付物缺少兜底异常处理。修复：增加 `Exception`（及未知路径）兜底并返回 `{code,message,data}`。
- **B12（low）→ patch**：移除 `default-property-inclusion: non_null`，保证 envelope 的 `data` 字段始终存在。
- **B22（low）→ patch**：为前端路由增加 catch-all 兜底重定向。
- **延迟（defer）**：B9、B10、B15、B17、B20、B21、B23、B27、E1、E5、V1、V2 —— 均属后续故事或流程产物的既有问题，非 0-1 变更缺陷，登记到 `deferred-work.md`。
- **拒绝（reject-low）**：B7、B8、B16、B18、B19、B24、B25、B26 —— 真实但低价值/演示规模不可见，且修复超出直接修正。
- **拒绝（规则）**：B13、B14 —— 修复需编辑本 spec 或状态元数据。

## Verification

**Commands:**

- `cd lecture-waitlist-front && npm ci && npm run build` -- 期望：前端构建成功，产物落入 `../lecture-waitlist-backend/src/main/resources/static/`
- `cd lecture-waitlist-backend && mvn clean package` -- 期望：BUILD SUCCESS，产出可执行 jar
- `cd lecture-waitlist-backend && mvn spring-boot:run` -- 期望：Flyway 迁移成功、应用启动、首页可访问
