# Epic 0 Context: 工程支撑（Foundation）

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

为三条业务史诗提供技术底座：一键构建、单机启动的前后端分离骨架，按最终数据模型建好的数据库基线，账号登录与 student/admin 角色鉴权，以及学生个人中心。目标是让后续故事共享同一套工程形态、表结构、会话与通知机制，在单机、零外部依赖、低运维门槛下迭代。

## Stories

- Story 0-1: 工程脚手架（F-1）
- Story 0-2: 账号与角色（F-2）
- Story 0-3: 学生个人中心（F-3）

## Requirements & Constraints

- 环境：单机部署、零外部依赖（无邮件/短信/微信推送），电脑浏览器访问；一条命令完成构建与启动。
- 技术栈：Vue 3.5 + Vite + TypeScript；Spring Boot 4.1 + MyBatis（XML）+ Flyway + MySQL 8.0+（开发 8.0.19 / 目标 8.4 LTS）+ Java 21；Maven 3.9。
- 工程形态：front/backend 两独立工程，构建期前端产物进后端 `static/`，运行态单 jar 同源；开发期 Vite 代理 `/api`；前端 hash 路由。
- 数据库基线：Flyway 建 `user`、`lecture`、`registration`、`waitlist_entry`、`notification`、`audit_log` 及会话表；报名与候补表必须 `UNIQUE(lecture_id, student_id)`；`lecture` 无计数/状态列。
- 接口规范：统一 `{ code, message, data }` 与全局异常映射；唯一键冲突不得抛 500；校验失败 422、越权 403。
- 鉴权：仅 student/admin，用 `user.role` 判别；学生访问管理操作 403；未登录跳登录页；无自助注册。
- 初始数据：seed 1 管理员 + 3 学生，README 写明初始账号密码。
- 禁止：Redis/缓存、消息队列、云 SDK、第二数据访问层；会话必须 Spring Session JDBC。
- 通知仅站内；未读数与 `is_read = false` 行数一致，点开即已读。

## Technical Decisions

- 同源部署：单 jar 单端口托管页面与 `/api`，无需 Nginx；Docker Compose 为可选，主路径本地 MySQL + `scripts/bootstrap` + `mvn spring-boot:run`。
- 三层架构：Controller 取参校验 → Service 业务/事务/锁 → Mapper SQL，依赖只向下。
- 硬删除 + 审计留痕：取消/补位/退出/清空即删行，历史靠 append-only `audit_log`；`COUNT(*)` 即有效报名数。
- 会话：Spring Security + 服务端会话 cookie + Spring Session JDBC + BCrypt。
- 时间：存 UTC、边界按 UTC 比较，展示转 Asia/Shanghai；时间逻辑注入 `Clock`。
- 表要点：`lecture` 无 status（读时派生）含 `reg_deadline`；`registration` 含 `source`/`registered_at`/`first_entered_at`；`waitlist_entry` 含 `cohort`/`sort_ts`/`joined_at`；`audit_log` 含 `actor_type`/`seq`/`cohort`/`sort_ts`。

## UX & Interaction Patterns

- 登录页外壳随脚手架就位，鉴权在 0-2 接入；按角色进入学生端/管理端；失败统一提示「用户名或密码错误」。
- 学生个人中心展示自己的报名、候补（含顺序号）与通知（倒序）及未读标记，仅限本人数据。

## Cross-Story Dependencies

- 0-2 依赖 0-1 的骨架、`user` 表、BCrypt、会话表与登录页外壳。
- 0-3 依赖 0-1 表结构与 0-2 的会话/当前用户解析；通知与候补数据由业务故事写入，0-3 负责读取与已读标记。
- 业务史诗 1/2/3 依赖 0-1 的 Flyway 基线与响应规范、0-2 的鉴权；补位/清空通知的展示依赖 0-3。
