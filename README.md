# 讲座报名与候补系统（lecture-waitlist）

## 评分导航（先看这里）

评分材料按下面的位置组织，按维度可直接定位。目录约定沿用 BMAD 默认结构：规划产物在 `_bmad-output/planning-artifacts/`，实现规格与过程记录在 `_bmad-output/implementation-artifacts/`，其余汇总文件都在仓库根目录。

| 评分维度（分值） | 材料位置 | 看什么 |
| --- | --- | --- |
| 人机决策日志（25） | 根目录 `decision-log.md` | 15 条决策，其中否决 7 条、实质修改 7 条、接受偏离 1 条；每条含触发、建议、判断、结果、验证五项，依据指向具体 FR / NFR / ADR |
| 规划产物的可追溯性（20） | 根目录 `traceability.md` | 14 条 FR 的 `FR → ADR → 故事 → spec → 测试` 索引；另含 FR-5、FR-12 的逐条验收标准映射，抽查任一条可在三十秒内走通 |
| 实现与质量（20） | `lecture-waitlist-backend/`、`lecture-waitlist-front/`；本文档的「测试」「验收路径」两节 | 44 个测试类、289 个用例全绿；`retrospective.md §3.2` 是 NFR → 测试证据的对应表；每个故事的评审处置见 `spec-*.md` 的 Review Triage Log |
| 工作拆分与敏捷执行（15） | `_bmad-output/planning-artifacts/epics/…/epics.md` 与 `stories/`；`_bmad-output/implementation-artifacts/sprint-status.yaml`；`retrospective.md §3.4、§3.5、§5` | 4 个规划史诗 + 1 个交付后修订史诗；15 个规划故事（12 业务 + 3 支撑）+ 1 条交付后修订故事；每条验收标准都能翻译成测试断言；原 48 次状态提交 + 交付后修订 5 次；§3.4 是「故事 → 提交 → 日期」的执行对照，§3.5 是复盘产出的四项改进项，§5 是交付后修订 |
| 两个必做实验（15） | 根目录 `experiment-a.md`、`experiment-a-y-review.md`；`retrospective.md §1、§2` | 实验 A 的设计与控制变量、两组评审原文（X 23 条、Y 18 条）、六条局限；实验 B 的豁免说明在复盘第二节；4.1 交付后修订的变更控制见第五节 |
| 演示与团队协作（5） | 本文档的「团队分工」一节；终期演示录屏 `演示视频/演示视频-压缩.mp4` | 四人的职责划分与对应产物；提交分布说明；演示内容 |
| 加分项（≤5） | `.trae/skills/rule-compliance-check/SKILL.md`；根目录 `rule-compliance-check-report.md`；`retrospective.md §4` | 用 bmb 模块自定义的规则检查工作流，以及对 4 个提交、50 条判定的复核结果 |

必交产物的完整路径：

| 产物 | 位置 |
| --- | --- |
| 产品简报 | `_bmad-output/planning-artifacts/briefs/brief-lecture-waitlist-2026-11-22/brief.md` |
| PRD（FR-1～FR-14、4 条 NFR） | `_bmad-output/planning-artifacts/prds/prd-lecture-waitlist-2026-11-22/prd.md` |
| 架构与 ADR（12 条，每条含被否决的备选方案） | `_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md` |
| 项目上下文（20 条实现规则） | 同目录 `project-context.md` |
| 史诗与故事 | `_bmad-output/planning-artifacts/epics/epics-lecture-waitlist-2026-11-24/`（`epics.md` + `stories/`） |
| 实现规格与评审台账（15 份规划故事 + 1 份交付后修订，共 16 份） | `_bmad-output/implementation-artifacts/spec-*.md` |
| 冲刺状态与已知偏离 | `_bmad-output/implementation-artifacts/sprint-status.yaml`、`deferred-work.md` |
| 决策日志、复盘、追溯索引、实验证据、加分项报告 | 仓库根目录同名文件（`decision-log.md`、`retrospective.md`、`traceability.md`、`experiment-a.md`、`experiment-a-y-review.md`、`rule-compliance-check-report.md`） |
| 实验 A 对照组代码 | 分支 `feature/registration-transfer`（提交 `85a1091`），按实验设计不合并进 `main` |

## 项目简介

基于 Vue 3 + Spring Boot 4 + MyBatis + MySQL 的讲座报名与候补系统。核心：并发正确性（不超卖、不双占）+ 候补状态机（按序、幂等、可审计）。

## 技术栈

- 前端：Vue 3 + Vite + TypeScript（hash 路由）
- 后端：Spring Boot 4.1 + MyBatis（XML Mapper）+ Flyway + Java 21
- 数据库：MySQL 8.0+（开发环境 8.0.19，部署目标 8.4 LTS）

## 环境要求

- JDK 21
- Maven 3.9+
- Node.js 20+（npm 10+）
- MySQL 8.0+（本地或远程）

## 配置数据库连接

凭据通过环境变量传入，不写进代码或配置文件：

- `DB_URL`：如 `jdbc:mysql://localhost:3306/lecture_waitlist?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC`
- `DB_USER`：数据库用户
- `DB_PASSWORD`：数据库密码

可复制 `.env.example` 为 `.env` 并按需填写（`.env` 已被 gitignore，勿提交）。

> **注意：** `.env` 不会被自动加载到当前 shell；`bootstrap` 脚本只在自身进程内读取它。执行 `mvn spring-boot:run` 前，必须在**当前 shell** 显式加载（见下方启动步骤）。

## 一条命令构建

```bash
./build.sh      # Linux / macOS / Git Bash
```

或 Windows cmd：

```cmd
build.cmd
```

等价于：前端 `npm ci && npm run build`（产物落入后端 `src/main/resources/static/`），后端 `mvn clean package`。

## 启动（主路径：本地 MySQL + bootstrap + mvn spring-boot:run）

### Linux / macOS / Git Bash

```bash
set -a && source .env && set +a   # 在当前 shell 加载 DB_URL/DB_USER/DB_PASSWORD
./scripts/bootstrap.sh            # 校验环境变量，并在有 mysql CLI 时自动建库
cd lecture-waitlist-backend
mvn spring-boot:run               # 启动，Flyway 自动迁移建表并 seed 账号
```

### Windows cmd

`.env` 不会被 cmd 自动读取，请先在当前窗口设置环境变量（值按 `.env` 填写）：

```cmd
set "DB_URL=jdbc:mysql://localhost:3306/lecture_waitlist?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
set "DB_USER=root"
set "DB_PASSWORD=your_password_here"
scripts\bootstrap.cmd
cd lecture-waitlist-backend
mvn spring-boot:run
```

`bootstrap.cmd` 只校验上述变量、**不会建库**。请先用 MySQL 客户端手工执行（库名与 `DB_URL` 中的路径一致）：

```sql
CREATE DATABASE IF NOT EXISTS `lecture_waitlist`
  CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

> 若本机没有 `mysql` 命令行工具，`bootstrap.sh` 会跳过自动建库；同样请用任意 MySQL 客户端先执行上面的 `CREATE DATABASE` 语句。

启动后访问 <http://localhost:8080/> 即可看到登录页。

### 免构建启动（可选）

若已拿到构建好的可执行包（或本机执行过 `./build.sh` / `build.cmd`），可直接启动，不再需要 Maven 与 Node：

```bash
# Linux / macOS / Git Bash
java -jar lecture-waitlist-backend/target/lecture-waitlist-backend-0.1.0.jar
```

```cmd
:: Windows cmd（cmd 不会读取 .env，请先在当前窗口设置三个数据源变量）
java -jar lecture-waitlist-backend\target\lecture-waitlist-backend-0.1.0.jar
```

前置条件与源码运行相同：JDK 21、一个可用的 MySQL 8 库，以及 `DB_URL` / `DB_USER` / `DB_PASSWORD`（也可写成 `--spring.datasource.url=...`、`--spring.datasource.username=...`、`--spring.datasource.password=...` 命令行参数）。首次启动时 Flyway 自动建表并写入 4 个初始账号，日志出现 `Started LectureWaitlistApplication` 后访问 <http://localhost:8080/> 即可登录。

包内已包含前端静态资源与 `db/migration` 下的迁移脚本，因此**不需要 `npm`，也不需要手工导入 SQL**。时区不需要额外配置：应用内部用 `Clock.systemUTC()` 取当前时间，与运行机器的时区无关。

> 该 jar 由 `mvn clean package` 生成，位于 `target/`，不随 Git 仓库分发（`.gitignore` 已排除）；需要时按上文「一条命令构建」自行构建，或向组内索取构建产物。

## 初始账号

| 角色   | 用户名      | 密码         |
| ------ | ----------- | ------------ |
| 管理员 | `admin`     | `admin123`   |
| 学生   | `20260001`  | `student123` |
| 学生   | `20260002`  | `student123` |
| 学生   | `20260003`  | `student123` |

> 登录鉴权在故事 0-2 实现；本故事仅提供登录页外壳与账号 seed。

## 测试

后端测试不需要 MySQL、Docker 或网络，使用 H2 内存库（MODE=MySQL）与手写 schema 运行：

```bash
cd lecture-waitlist-backend && mvn test
```

预期输出末行为 `Tests run: 289, Failures: 0, Errors: 0, Skipped: 0`，随后 `BUILD SUCCESS`（288 个业务与契约用例 + 1 个启动可用性用例）。某个并发用例若偶发失败，先单独重跑该测试类再判断，不要直接认定功能有问题。

覆盖重点与复盘 §3.2 的 NFR 证据表逐条对应：并发抢最后一个名额（`RegistrationConcurrencyTest`）、同一空位并发补位只补一次（`CancelPromotionConcurrencyTest`）、补位幂等与孤儿自愈（`PromotionIdempotencyServiceTest`）、审计回放（`WaitlistAuditRoundTripTest`）、CSV 导出（`RegistrationExportServiceTest`）、启动可用性（`StartupHealthTest`）。

前端没有自动化测试，由下面的验收路径手工覆盖。

## 验收路径（5 步）

按顺序执行，每步给出预期结果；这也是 NFR-4「单机部署、零外部依赖、一条命令启动」的人工证据。

1. **构建**：`./build.sh`（Windows 用 `build.cmd`）。预期：前端产物落入 `lecture-waitlist-backend/src/main/resources/static/`，后端打出 `target/lecture-waitlist-backend-0.1.0.jar`，无报错。
2. **启动**：按上文设置 `DB_URL` / `DB_USER` / `DB_PASSWORD` 后执行 `cd lecture-waitlist-backend && mvn spring-boot:run`。预期：日志出现 Flyway 迁移与 `Started LectureWaitlistApplication`；`curl http://localhost:8080/api/health` 返回 `{"code":"OK","message":"success","data":{"status":"UP","service":"lecture-waitlist-backend"}}`。
3. **管理员发布**：浏览器打开 `http://localhost:8080/`，用 `admin / admin123` 登录，发布一场时间为将来、容量为 1 的讲座。预期：列表出现该讲座，余量显示 1。
4. **学生报名与满员**：用 `20260001 / student123` 登录并报名。预期：余量变为 0；换 `20260002` 登录，看到「已满」并可加入候补，拿到顺序号 1。
5. **取消与补位**：回到 `20260001` 取消报名。预期：名额立即释放，`20260002` 变为「已报名」并在个人中心收到「您已补位成功」的站内通知；管理员在「候补顺序审计」与「关键操作日志」中能看到本次取消与补位记录。

第 5 步同时覆盖 FR-6、FR-8、FR-9、FR-11、FR-14 与 NFR-2 / NFR-3；第 2 步覆盖 NFR-4。

**管理端入口（3a）**：用 `admin / admin123` 登录后打开「讲座总览」，表格应列出全部讲座（含已结束）及其 id；点击「容量调整」「候补审计」「导出名单」应跳到对应 tab 并预填该讲座 id；发布新讲座成功后提示应包含新讲座 id。该步覆盖 FR-11/FR-12/FR-13 的管理端入口与 NFR-4。

## 可选：Docker

提供 `docker-compose.yml`（`backend` + `mysql` 两容器），标注为**可选**、不作为验收前提；本机无 Docker 时使用上面的本地 MySQL 主路径。

## 团队分工

四人小组。分工按「谁对哪一段负责」划分，不按代码行数；仓库的提交由组长统一执行，原因见本节末。

| 学号 / 姓名 | 角色 | 负责范围 | 对应产物 |
| --- | --- | --- | --- |
| 2601020045 李立健 | 组长 | 选题与范围裁剪、全部规划产物（简报 / PRD / 架构与 12 条 ADR / 20 条规则 / 史诗拆分）、支撑故事 0-1～0-3、故事 3-1～3-3、交付后修订 4.1、决策日志、实验 A、加分项 | `brief.md`、`prd.md`、`architecture.md`、`project-context.md`、7 份 spec、`decision-log.md`、`experiment-a.md`、`rule-compliance-check-report.md` |
| 2601020022 冯奕哲 | 成员 | 故事 1-1 发布讲座、1-2 浏览列表与实时余量、1-3 报名讲座；演示（参与录制） | `spec-1-1`、`spec-1-2`、`spec-1-3`、发布 / 列表 / 报名接口、`LectureListControllerTest`、`RegistrationConcurrencyTest` |
| 2601020020 蔡宇 | 成员 | 故事 1-4 取消报名、2-1 加入候补、2-2 取消触发补位；演示（参与录制） | `spec-1-4`、`spec-2-1`、`spec-2-2`、`LectureService` 的取消与补位路径、`JoinWaitlistControllerTest`、`CancelPromotionConcurrencyTest` |
| 2601020019 方鹏 | 成员 | 故事 2-3 补位幂等、2-4 退出候补与截止清空、2-5 候补顺序审计；编写团队 README 文档（readme.docx） | `spec-2-3`、`spec-2-4`、`spec-2-5`、`PromotionIdempotencyServiceTest`、`WaitlistClearSchedulerTest`、`WaitlistAuditRoundTripTest` |

**提交分布说明**：四人的工作以规划产物、各故事 spec 的评审处置（Review Triage Log）、实验记录与演示的形式留在仓库中；提交线只保留一条，是为了避免多分支合并冲突与工具配置不一致。`decision-log.md` 的 15 条决策记录的是人对智能体建议的取舍，不涉及人际分歧。

## 演示视频

终期演示录屏：`演示视频/演示视频-压缩.mp4`（约 22 MB，1600×1000，时长 10 分 52 秒）。为便于评审机直接克隆，仓库内提交的是压缩版；原始 301 MB 录屏留在本地，不纳入 Git。

## AI 使用声明

本项目全程使用 AI 辅助开发，所有使用环节如实记录如下。

**使用的工具与模型**

| 阶段 | 客户端 | 接入模型 |
| --- | --- | --- |
| 规划产物与故事 0-1～2-5 | Claude Code 终端版 | DeepSeek V4 Flash |
| 0-3 学生个人中心、3.x 故事、实验 A | Trae IDE | DeepSeek V4.1 Flash |
| 交付后修订 4.1（2026-12-11） | Trae IDE | 同 3.x（DeepSeek V4.1 Flash） |

两套客户端使用的是同一套 BMAD-Method v6.12.4 技能集，仓库中的 `.claude/skills/` 与 `.trae/skills/` 即对应物。

**AI 承担的工作**

- 分析阶段：产品简报的初稿由 AI 起草，包括问题陈述、目标用户与成功度量。
- 规划与方案：PRD、架构与 ADR、史诗与故事拆分、project-context 的 20 条实现规则，均由 AI 生成。
- 实施：每个故事的代码、测试与文档由 AI 编写，并在提交前自测。
- 评审：每个故事完成后由 AI 执行多轮代码评审，逐条给出发现与严重度。
- 加分项：`rule-compliance-check` 工作流由 bmb 模块构建，用于按 20 条规则自动校验代码改动。

**人承担的工作**

- 选题、范围裁剪、架构取舍与技术栈决策；
- 对 AI 每条建议的采纳与否——共 15 条记录在 `decision-log.md`，其中否决 7 条；
- 需求与排期判断，例如 3.1 暂缓、实验 A 的分组设计；
- 所有对外交付内容的最终确认与提交。

**可核查的证据**

- `decision-log.md`：15 条决策，每条包含触发、建议、判断、结果、验证五项；
- `_bmad-output/`：各阶段规划产物，以及每条故事的 spec 与评审 triage 记录；
- `retrospective.md`：过程度量、实验 A 结论、实验 B 豁免说明与交付后修订（§5）；
- 会话记录：Claude Code 存于 `~/.claude/projects`，Trae 存于客户端本地，作为决策日志的原始依据。



