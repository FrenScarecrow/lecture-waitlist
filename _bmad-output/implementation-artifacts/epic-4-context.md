# Epic 4 Context: 交付后修订

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

交付后修订，补齐管理端讲座 id 的发现与操作入口；不改变 Epic 3 的验收结论。

## Stories

- Story 4.1: 管理端讲座总览与操作入口

## Requirements & Constraints

- 总览展示全部讲座（含已结束）及其 id、标题、起止时间、容量、状态、报名数与候补数。
- `status` 由后端以注入 `Clock` 读时派生三态：未开始为「已发布」、进行中为「已开始」、已结束为「已结束」。
- 报名/候补计数用 `COUNT(*)` 读时派生，不落库、不维护冗余列。
- 只读、管理员专属：`/api/admin/**` 复用 `SecurityConfig` 统一门禁；学生 403、匿名 401。
- 不新增 FR；4.1 是 FR-11/FR-12/FR-13 的管理端入口。
- 不新增迁移、不改表结构、不改 `LectureService` 与现有接口语义，不修改 Epic 3 的故事卡与 spec。

## Technical Decisions

- 新增只读 `GET /api/admin/lectures`，返回 `ApiResponse<List<AdminLectureOverviewItem>>`。
- `AdminLectureOverviewRow`（mapper `resultType`，不含 status）+ `AdminLectureOverviewItem`（响应 record，含 status）；新服务 `AdminLectureOverviewService` 派生 status 并做 Row→Item 映射。
- `LectureMapper` 新增 `findAllWithCounts()`，additive，不改既有学生列表 SQL 与 `/api/admin/lectures/{id}/**` 语义。
- 既有 `@WebMvcTest(AdminController.class)` 切片需补 `@MockitoBean AdminLectureOverviewService`；新增服务/控制器测试与 `LectureMapperTest` 用例。

## UX & Interaction Patterns

- 管理端新增「讲座总览」tab，置于「发布讲座」之后；id 独立成列且始终可见。
- 管理员从总览选择讲座，一键跳转容量调整、候补顺序审计、报名名单导出并预填 id，跳转时清空目标 tab 上一次的结果/错误。
- 发布讲座成功提示显示新讲座 id，并刷新总览。

## Cross-Story Dependencies

- 4.1 为 3.1（容量调整）、3.2（报名名单导出）、2.5（候补顺序审计）的管理端入口，不改变这些故事的业务语义与验收标准。
- 依赖 F-2 的管理员鉴权与角色判别；不依赖学生端 `GET /api/lectures`（它过滤已结束讲座）。
