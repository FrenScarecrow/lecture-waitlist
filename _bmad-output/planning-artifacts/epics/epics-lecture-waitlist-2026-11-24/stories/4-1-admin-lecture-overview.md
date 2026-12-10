---
story_key: "4.1"
title: "管理端讲座总览与操作入口"
epic: "史诗四 交付后修订"
fr: ["FR-11", "FR-12", "FR-13"] # 不新增 FR，作为三条 FR 的管理端入口
adr: ["ADR-002", "ADR-008", "ADR-011"]
rules: ["规则 1", "规则 2", "规则 6", "规则 7", "规则 14", "规则 15"]
status: review
---

# Story 4.1：管理端讲座总览与操作入口

> 说明：本故事不新增 FR，作为 FR-11（候补顺序审计）、FR-12（容量调整）、FR-13（报名名单导出）的管理端入口。

**作为** 管理员（助教），
**我希望** 在管理端看到全部讲座（含已结束）的 id、状态、容量与报名/候补计数，并从总览直接进入容量调整、候补顺序审计与报名名单导出，
**以便** 不再依赖任何 UI 之外的渠道去查找讲座 id。

## 验收标准

1. `GET /api/admin/lectures` 返回全部讲座（含已结束），按 `start_at DESC, id DESC` 排序；每项含 `id`、`title`、`startAt`、`endAt`、`capacity`、`status`、`registeredCount`、`waitlistedCount`。`status` 由后端用注入 `Clock` 读时派生：`now < startAt` → 已发布；`startAt ≤ now < endAt` → 已开始；`now ≥ endAt` → 已结束（ADR-011，规则 7）。
2. 管理端新增「讲座总览」tab（置于「发布讲座」之后），表格展示上述字段；讲座 id 独立成列且始终可见；空列表显示「暂无讲座」；加载失败显示后端错误文案。
3. 每行提供「容量调整」「候补审计」「导出名单」三个入口；点击后切换到对应 tab 并预填该讲座 id，同时清空该 tab 上一次的结果/错误；三个 tab 的既有接口与行为不变。
4. 发布讲座成功后，前端使用 `POST /api/admin/lectures` 返回的 `data.id`：成功提示显示「发布成功，讲座 id：N」，并刷新总览；不得丢弃该 id。
5. 总览接口仅管理员可用：学生 403 `FORBIDDEN`、匿名 401 `UNAUTHORIZED`；统一 `{code,message,data}` envelope；只读查询不加事务/锁（规则 2）。
6. 不新增 Flyway 迁移、不改表结构、不改 `LectureService`、不改 `GET /api/lectures` 与 `/api/admin/lectures/{id}/**` 的既有语义；计数由 `COUNT(*)` 读时派生（规则 6），报名/候补表已有的 `idx_*_lecture_id` 足以支撑。
7. 后端测试覆盖：状态三态与边界（固定 `Clock`）、已结束讲座可见、报名/候补计数、排序、403/401；`mvn test` 全绿、`npm run build` 通过。前端按 D-010 无自动化测试框架，由 README 验收路径手工覆盖。
8. 既有冻结证据无改动：Epic 3 的 3.1/3.2/3.3 故事卡与 spec、`experiment-a.md`、`experiment-a-y-review.md`、PRD、architecture/ADR、`V1__schema.sql` 均不被本故事修改。

## Boundaries & Constraints

**Always:**

- Controller 只取参/调 Service/返回；新只读查询放新 Service；Mapper 只放 SQL（规则 1）。
- 只读接口不加事务/锁（规则 2）；不写审计/通知。
- 时间一律 UTC；状态派生在后端，前端只做 UTC→Asia/Shanghai 展示（规则 7/15）。
- `/api/admin/**` 由 `SecurityConfig` 统一门禁（规则 14）。

**Never:**

- 不修改 `LectureService`、`LectureListItem`、`LectureMapper.findNotEndedWithRemaining` 的既有行为。
- 不修改 3.1/3.2/3.3 的故事卡与 spec，不修改实验 A 证据文件。
- 不新增/修改迁移，不新增冗余计数列，不引入新依赖。
- 不做分页/搜索/批量操作（课程规模小；如未来需要另立故事）。
- 不用学生端 `GET /api/lectures` 作为管理端数据源（它过滤已结束且不面向管理端）。

## Code Map

- `.../controller/AdminController.java` — 新增 `GET /lectures`，返回 `ApiResponse<List<AdminLectureOverviewItem>>`。
- 新增 `.../domain/AdminLectureOverviewRow.java` — MyBatis 结果 bean（带默认构造与 setter）：`id/title/startAt/endAt/capacity/registeredCount/waitlistedCount`，**不含 status**，作为 `findAllWithCounts()` 的 `resultType`。
- 新增 `.../domain/AdminLectureOverviewItem.java` — 响应 record：`id/title/startAt/endAt/capacity/status/registeredCount/waitlistedCount`。
- 新增 `.../service/AdminLectureOverviewService.java` — 只读：调用 mapper 得到 `AdminLectureOverviewRow`，按注入 `Clock` 派生 status，再构造 `AdminLectureOverviewItem`；不写库、不加事务。
- `.../mapper/LectureMapper.java` + `resources/mapper/LectureMapper.xml` — 新增 `findAllWithCounts()`（`resultType=AdminLectureOverviewRow`，additive，不改既有查询）：
  ``SELECT l.id, l.title, l.start_at, l.end_at, l.capacity, (SELECT COUNT(*) FROM `registration` r WHERE r.lecture_id = l.id) AS registered_count, (SELECT COUNT(*) FROM `waitlist_entry` w WHERE w.lecture_id = l.id) AS waitlisted_count FROM `lecture` l ORDER BY l.start_at DESC, l.id DESC``。
- `AdminHome.vue` — 新增「讲座总览」tab（表格 + 刷新 + 三个入口）；发布成功后读取 `data.id` 并刷新总览。
- 测试：新增 `AdminLectureOverviewServiceTest`（固定 `Clock`、三态边界、含已结束、计数、排序）、`AdminLectureOverviewControllerTest`（200/403/401；**mock AdminController 的五个依赖**：`LectureService`、`WaitlistAuditService`、`RegistrationExportService`、`AuditLogQueryService`、`AdminLectureOverviewService`）、`LectureMapperTest` 增查询用例；既有 `@WebMvcTest(AdminController.class)` 补 `@MockitoBean AdminLectureOverviewService`。

## Design Notes

- **状态派生为何在新服务内重复两行**：约束禁止修改 `LectureService`；其 `deriveStatus` 为 private 且依赖 `LectureListItem`。4.1 在新服务内按同一口径实现（`now < startAt` / `now < endAt`），不抽取共享工具，避免触碰既有服务。
- **Row 与 Item 分离**：MyBatis 结果映射使用带默认构造与 setter 的 `AdminLectureOverviewRow`，避免 record 映射问题；`status` 由 service 派生后再构造响应对象 `AdminLectureOverviewItem`，mapper 不返回 `status`。
- **为何不直接复用 `LectureListItem`**：它含学生视角字段（`registered`/`waitlisted`），且其查询过滤 `end_at > now`，无法满足「含已结束」。
- **计数口径**：`registeredCount = COUNT(registration)`、`waitlistedCount = COUNT(waitlist_entry)`，与规则 6 一致，不落库、不维护冗余列。
- **是否分页**：不分页。单机课程规模下讲座数量有限；总览是操作入口，不是历史归档。未来需要时另立故事。
