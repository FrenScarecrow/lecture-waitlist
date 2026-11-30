# Epic 1 Context: 讲座发布与报名

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

管理员能发布讲座，学生能浏览未结束讲座列表、实时看到剩余名额并报名或取消报名。这是产品的第一条闭环：把人工接龙式的发布与报名替换为受容量与报名窗口约束的在线报名，并在并发下保证不超卖、不双占。Epic 1 产出的报名数据与取消路径是后续候补与自动补位能力的输入。

## Stories

- Story 1.1: 发布讲座
- Story 1.2: 浏览列表与实时余量
- Story 1.3: 报名讲座
- Story 1.4: 取消报名

## Requirements & Constraints

- 发布讲座：管理员填写标题、开始时间、结束时间、容量、报名开始时间（可空，为空即发布即开放），可选地点/主讲人/类型；报名截止由系统派生为开始前 30 分钟并落库，不要求管理员输入。拒绝条件：容量 ≤ 0、报名开始时间 ≥ 报名截止。发布成功后学生端立即可见，状态为「已发布」。发布流程 ≤ 5 步。
- 列表与余量：学生只浏览未结束讲座；每场显示「剩余 N 人」，N=0 显示「已满」；报名未开始时显示「报名未开始/X 点开放」且不可报名；余量在下次读取时反映最新值，已结束讲座不进入报名列表。
- 报名：仅「已发布」且当前时间处于报名窗口 [报名开始, 报名截止] 内可报名；有空位立即成功占位；满员拒绝；同一学号对同一场只能报名一次。报名开始前、截止后，或讲座已开始/已结束后均拒绝。
- 取消报名：报名窗口内可取消自己已报名的讲座并释放名额；窗口外拒绝。本 epic 内取消只释放名额，补位在后续 epic 接入。
- 并发正确性：并发报名/取消下最后一个名额只被一人占用，任一时刻有效报名数 ≤ 容量，不超卖、不双占。
- 错误语义：满员 `LECTURE_FULL` 409、窗口外 `REG_WINDOW_CLOSED` 409、重复报名 `ALREADY_REGISTERED` 409、输入校验失败 `VALIDATION_ERROR` 422、越权 `FORBIDDEN` 403；唯一键冲突不得抛 500。

## Technical Decisions

- 技术栈固定：Vue 3 + Vite + TypeScript；Spring Boot 4.1 + MyBatis（XML）+ MySQL 8.0+（开发 8.0.19 / 目标 8.4 LTS）+ Java 21。
- 工程形态：front / back 两个独立工程，构建期把 Vue 产物复制进后端 `static/`，运行态单 jar 同源托管页面与 `/api`（同一域、零 CORS）；开发期 Vite 代理 `/api`；前端路由用 hash 模式。
- 三层架构：Controller 取参校验 → Service 业务/事务/锁 → Mapper SQL，依赖只向下。
- 数据模型：`lecture` 无 `status` 列，状态读时由 `start_at`/`end_at` 派生（已发布/已开始/已结束）；`reg_deadline` 在发布时按开始前 30 分钟计算写入。`registration` 用 `UNIQUE(lecture_id, student_id)` 防双占，取消即硬删行，历史留 `audit_log`；字段含 `source`(direct/promoted)、`registered_at`、`first_entered_at`。
- 先锁后读：凡影响容量/报名的写事务，第一步 `SELECT … FOR UPDATE` 锁 `lecture` 行，再 `COUNT(*)` 与 `capacity` 比较；隔离级别 REPEATABLE READ；禁止「先查后改」的无锁写法。
- 时间一律 UTC 存储与边界比较，展示层转 Asia/Shanghai；时间逻辑注入 `Clock` 便于测试。
- 接口统一 `{ code, message, data }` envelope，全局 `@RestControllerAdvice` 映射业务异常；`DuplicateKeyException` 捕获映射为 `ALREADY_REGISTERED`，输入校验用 Bean Validation（`@Valid`）。

## UX & Interaction Patterns

- 管理员发布（UJ-1）：点「发布讲座」→ 填标题/开始/结束/容量/报名开始（可选地点/主讲人/类型）→ 提交；系统派生截止并校验，成功后生成「已发布」，提交后即出现在学生端列表；校验失败时提示具体字段。
- 学生报名（UJ-2）：列表看到「剩余 N 人」→ 点「报名」→ 成功提示；满员讲座显示「已满」且报名被拒（加入候补的入口属于 Epic 2）；报名未开始显示「报名未开始/X 点开放」不可报名。

## Cross-Story Dependencies

- 前置支撑故事 F-1（工程脚手架/Flyway 基线建表）与 F-2（账号与角色登录鉴权）：发布需 admin 角色，浏览/报名/取消需 student 登录；表结构由 F-1 按最终数据模型一次建好。
- Story 1.3 报名依赖 Story 1.1 先存在「已发布」讲座；Story 1.2 列表的余量口径由 1.3/1.4 的增删驱动。
- Story 1.4 取消本 epic 只交付「释放名额」，补位接入在 Epic 2 的 Story 2.2 对取消事务做增量修改（存在候补者时调用 `promoteOne()`，报名数保持不变）。
