---
title: Sprint Change Proposal — 管理端讲座总览与操作入口（新增史诗四 / 故事 4.1）
date: 2026-12-10
status: proposed
scope: Moderate
trigger: 2026-12-10 管理端最终验收
workflow: bmad-correct-course
project: lecture-waitlist
revision: v3
---

# Sprint Change Proposal：管理端讲座总览与操作入口

## 修订记录

| 版本 | 日期 | 变更 | 依据 |
| --- | --- | --- | --- |
| v1 | 2026-12-10 | 新增故事 3.4，重开 Epic 3（`epic-3: done → in-progress`） | 初版提案 |
| v2 | 2026-12-10 | 改为新建「史诗四 交付后修订」与故事 4.1；Epic 3 保持 `done`；补 D-015、`retrospective.md §5`、`traceability.md` 备注 | `f382444`（2026-12-05 13:34，epic-3→done、3-1 review→done）；`87deb4f`（2026-12-06 14:40，14 个故事 frontmatter→done，最终验收基线） |
| v3 | 2026-12-10 | 删除 D-018；重写 D-015 为「建议被否决」；README 决策计数统一为 17；FR Coverage Map 改为表下加注；补基线说明 | 用户复核意见 |

## 1. 问题摘要

### 1.1 触发

2026-12-10 管理端最终验收时确认：容量调整、候补顺序审计、报名名单导出三个 tab 都要求管理员手工输入讲座 id，但管理员在 UI 的任何位置都看不到该 id。此前已发现该问题并暂缓修改，本次决定修正。

### 1.2 核心问题

**故事级交付完整，跨故事的管理端旅程缺少「发现讲座 id」这一步。**

问题分类：

- 主类：**验收阶段发现的可用性缺陷**（干系人最终验收时决定必须修正）。
- 次类：**故事拆分时的理解缺口**——3.1 的 spec 明确「表单需显式输入讲座 id」，3.2 的 AC5 明确「管理员在页面输入讲座 id 并点击导出」，2.5 的审计 UI 也是 id 输入；每个故事都把 id 当作既有输入，但没有故事负责让管理员获得 id。

因此，修复作为**新增史诗四「交付后修订」中的故事 4.1** 承载，而不是修改 Epic 3 的 3.1/3.2/3.3 故事卡与 spec。

### 1.3 证据（均已核实）

| # | 证据 | 位置 | 核实结果 |
| --- | --- | --- | --- |
| E1 | 容量调整 tab 要求输入讲座 id | `AdminHome.vue` L85-93 | `el-input-number v-model="resizeLectureId"` |
| E2 | 候补顺序审计 tab 要求输入讲座 id | `AdminHome.vue` L139-147 | `el-input-number v-model="auditLectureId"` |
| E3 | 报名名单导出 tab 要求输入讲座 id | `AdminHome.vue` L201-209 | `el-input-number v-model="exportLectureId"` |
| E4 | 日志表的讲座列只显示标题，标题缺失才回退 `#id` | `AdminHome.vue` L560-563 | `lectureLabel()` 优先 `lectureTitle`；且仅日志 tab 使用，不覆盖其余三个 tab |
| E5 | 发布成功后丢弃返回的讲座 id | `AdminHome.vue` L488-512 | `request<unknown>('/api/admin/lectures')` 不读取 `data.id`；后端 `AdminController` L66-70 实际返回 `ApiResponse<Lecture>`（含 id） |
| E6 | 学生端列表过滤已结束讲座 | `LectureMapper.xml` L46-48 | `WHERE l.end_at > #{now}`；已结束讲座不返回，且学生列表不展示 id |
| E7 | 管理端没有 `GET /lectures` 列表接口 | `AdminController.java` L40-127 | 现有为 `POST /lectures`、`GET /health`、`GET /audit-logs` 与按 id 的容量/审计/导出接口 |
| E8 | 发布成功提示不含 id | `AdminHome.vue` L505 | 仅 `ElMessage.success('发布成功')` |
| E9 | README 5 步验收路径不覆盖三个 tab 的入口 | `README.md` L154-164 | 第 5 步要求管理员在「候补顺序审计」查看记录，但未说明 id 从哪来；容量调整与导出不在路径中 |

补充核实：

- `/api/admin/**` 已由 `SecurityConfig` L43 统一限定 `hasRole("admin")`，新增只读管理端接口可直接复用该门禁。
- `LectureListItem` 已有 `status` 字段，但学生端 SQL 只取未结束讲座，状态只有「已发布/已开始」两态；管理端总览需要含「已结束」三态，不能直接复用该查询。
- `registration` / `waitlist_entry` 均已有 `idx_*_lecture_id` 索引，按讲座 `COUNT(*)` 不需要新增迁移。

## 2. Checklist 逐项结论

> 执行模式：Batch（按用户要求一次性给出逐项结论与完整提案）。共 26 项：20 项 Done/N/A，6 项 Action-needed。

### Section 1 — Understand the Trigger and Context

| ID | 结论 | 状态 |
| --- | --- | --- |
| 1.1 | 触发故事不是单条故事；触发于管理端最终验收，涉及 3.1（容量调整）、3.2（导出）与 2.5 交付的审计 UI。 | [x] Done |
| 1.2 | 核心问题是管理端缺少讲座 id 的发现与选择入口；分类为「验收阶段发现的可用性缺陷 + 故事拆分理解缺口」。 | [x] Done |
| 1.3 | 证据 E1–E9 已逐条在代码/文档中核实，见 §1.3。 | [x] Done |

### Section 2 — Epic Impact Assessment

| ID | 结论 | 状态 |
| --- | --- | --- |
| 2.1 | Epic 3 已于 `f382444` 完成并验收（`epic-3: done`、3-1 review→done），不重开；端到端缺口由新增 Epic 4 承载。 | [!] Action-needed |
| 2.2 | 新建「史诗四 交付后修订」与故事 4.1；Epic 3 及 3.1/3.2/3.3 的故事卡、spec、sprint-status 一律不动。 | [x] Done |
| 2.3 | 所有其他史诗均已完成，无后续计划中的史诗受影响。 | [N/A] |
| 2.4 | 无史诗失效；新增史诗四承载交付后修订；4.1 是跨故事入口，不新增 PRD 功能需求。 | [x] Done |
| 2.5 | 无需重排现有史诗；史诗四排在验收基线之后，4.1 优先实施。 | [x] Done |

### Section 3 — Artifact Conflict and Impact Analysis

| ID | 结论 | 状态 |
| --- | --- | --- |
| 3.1 | PRD 无冲突：FR-11/FR-12/FR-13 的目标与 MVP 不变；按约束不修改 PRD。入口缺失属验收阶段发现的可用性缺陷，由 4.1（Epic 4）承载，不是需求变更。 | [x] Done |
| 3.2 | 架构无冲突：故事 4.1 新增只读管理端接口，遵循 ADR-002 三层、ADR-008 鉴权、ADR-011 状态读时派生；无表结构、迁移、现有接口语义变更。 | [x] Done |
| 3.3 | 无正式 UX 文档；`AdminHome.vue` 是事实上的管理端 UX。新增「讲座总览」tab 与三处入口，归入 4.1（Epic 4）实现范围。 | [!] Action-needed |
| 3.4 | 需同步：`epics.md`、`sprint-status.yaml`、`README.md`、`decision-log.md`、`retrospective.md`、`traceability.md`；不编辑 `epic-3-context.md`，若 build 需要则新建 `epic-4-context.md`；无 CI/IaC/监控影响；新增后端测试，前端无自动化测试框架（D-008）。 | [!] Action-needed |

### Section 4 — Path Forward Evaluation

| ID | 结论 | 状态 |
| --- | --- | --- |
| 4.1 | Option 1 直接调整：新建史诗四「交付后修订」与故事 4.1，可行。Effort: **Low**；Risk: **Low**。 | [x] Viable |
| 4.2 | Option 2 回滚：不可行。没有可回滚的近期故事能简化问题；回滚 3.1 会破坏实验 A 的 X 组证据（提交 `249b940`），回滚 3.2/3.3 也不解决 id 发现。 | [x] Not viable |
| 4.3 | Option 3 PRD/MVP 复核：不需要。范围不缩减、目标不变，MVP 仍完整可交付。 | [x] Not viable |
| 4.4 | 选定 **Option 1**。理由：最小增量、零迁移、零现有接口语义变更、完整保留验收与实验证据。 | [x] Done |

### Section 5 — Sprint Change Proposal Components

| ID | 结论 | 状态 |
| --- | --- | --- |
| 5.1 | 问题摘要已写入 §1。 | [x] Done |
| 5.2 | Epic 影响与制品调整已写入 §2/§3。 | [x] Done |
| 5.3 | 推荐路径与理由已写入 §4。 | [x] Done |
| 5.4 | MVP 不受影响；行动项与顺序见 §6。 | [x] Done |
| 5.5 | 移交计划见 §6：Moderate，PO/DEV 协调。 | [x] Done |

### Section 6 — Final Review and Handoff

| ID | 结论 | 状态 |
| --- | --- | --- |
| 6.1 | Checklist 26 项已全部给出结论；6 项 Action-needed 均有对应提案。 | [x] Done |
| 6.2 | 提案与证据、约束逐条核对一致，可执行。 | [x] Done |
| 6.3 | 等待用户显式批准；批准前不修改任何文件与代码。 | [!] Action-needed |
| 6.4 | `sprint-status.yaml` 待批准后更新（`epic-3: done` 不变；新增 `epic-4: in-progress` 与 `4-1-admin-lecture-overview: backlog`）。 | [!] Action-needed |
| 6.5 | 移交对象、责任与成功标准见 §6，待批准后确认。 | [!] Action-needed |

## 3. 影响分析

### 3.1 Epic 影响

- **Epic 3（运营与治理）**：保持 `done` 与既有验收口径不变，不重开。`f382444` 已将 epic-3 置为 done，`87deb4f` 完成最终验收同步。
- **Epic 4（交付后修订，新增）**：承载故事 4.1「管理端讲座总览与操作入口」；不计入原 12 条业务故事。
- **Epic 0/1/2**：不受影响。2.5 交付的审计 UI 只作为 4.1 的入口消费方，其故事卡与 spec 不修改。
- **Epic 顺序**：原有史诗顺序不变；史诗四排在验收基线之后。

### 3.2 故事影响

- 新增 **4.1 管理端讲座总览与操作入口**（Epic 4，backlog）。
- 3.1/3.2/3.3：故事卡、spec、Review Triage Log 全部不改。
- 2.5：故事卡与 spec 不改；其审计 tab 仅新增「从总览预填 id」的入口。

### 3.3 制品冲突与调整

| 制品 | 影响 | 需要动作 |
| --- | --- | --- |
| PRD | 无冲突；不新增 FR，不缩 MVP | 不改 |
| Architecture / ADR | 无冲突；新增只读接口遵循既有 ADR | 不改 |
| `epics.md` | 新增史诗四「交付后修订」与故事 4.1；保留原 12 条业务故事 + 3 条支撑故事计数 | 批准后更新 |
| `sprint-status.yaml` | `epic-3: done` 保持不变；新增 `epic-4: in-progress` 与 `4-1-admin-lecture-overview: backlog` | 批准后更新 |
| `epic-3-context.md` | 不编辑；若 build 需要则新建 `epic-4-context.md` | 按需新建 |
| `README.md` | 验收路径说明总览入口；按增量口径更新史诗/故事/规格/决策计数与测试数 | 实现后更新 |
| `decision-log.md` | 补 D-015（新建 Epic 4 而非重开 Epic 3） | 批准后更新 |
| `retrospective.md` | 补 §5「交付后修订」 | 批准后更新 |
| `traceability.md` | 加交付后修订备注，把 4.1 指到 FR-11/12/13 | 批准后更新 |
| 测试 | 新增后端服务/控制器/mapper 用例；新控制器测试 mock AdminController 的五个依赖；既有 `@WebMvcTest(AdminController)` 补新 mock | 4.1 内完成 |
| 迁移 / 数据库 | 无新增迁移、无表结构变更 | 不改 |
| CI / IaC / 监控 | 无影响 | 不改 |

### 3.4 约束核对（必须遵守）

| 约束 | 是否满足 | 说明 |
| --- | --- | --- |
| 不重开 Epic 3、不改 3.1/3.2/3.3 的 sprint-status | 满足 | `epic-3: done` 保持不变；新增 Epic 4 / 4.1 |
| 不修改 3.1/3.2/3.3 故事卡与 spec | 满足 | 4.1（Epic 4）独立承载；旧故事零改动 |
| 不改 `experiment-a.md` / `experiment-a-y-review.md` | 满足 | 实验证据文件零改动 |
| 不改 PRD、architecture/ADR、数据库/迁移 | 满足 | 只新增只读接口与前端入口 |
| 不改现有接口语义 | 满足 | `GET /api/lectures` 与 `/api/admin/lectures/{id}/**` 均不改；新增 `GET /api/admin/lectures` |
| 不改 `LectureService` | 满足 | 新增 `AdminLectureOverviewService`；`LectureMapper` 只新增查询方法 |
| 新增史诗四 / 故事 4.1 承载总览与入口 | 满足 | 见 §5.1 |

## 4. 推荐路径

**选定：Option 1 — Direct Adjustment（新建史诗四「交付后修订」与故事 4.1；Epic 3 保持 `done`）。**

理由：

- 问题不是单条故事的实现错误，而是跨故事的管理端旅程缺口；新增一个只读总览故事即可闭环。
- 不触碰 3.1/3.2/3.3 的故事卡与 spec，完整保留实验 A 的 X 组证据与 23 条 Review Triage Log。
- 零数据库迁移、零现有接口语义变更，回归风险低。
- 实现量小：后端 1 个只读接口 + 1 个服务 + 1 个 mapper 查询；前端 1 个总览 tab + 三个入口预填 + 发布成功保留 id。

已考虑但不采用：

- **重开 Epic 3（把 `epic-3` 从 `done` 改回 `in-progress`）**：否决。`f382444`（2026-12-05 13:34）已将 epic-3 置为 done 并把 3-1 review→done；`87deb4f`（2026-12-06 14:40）完成 14 个故事 frontmatter 的最终验收同步。重开会与已验收历史冲突，故新建 Epic 4 承载修订。
- **在学生列表显示 id**：学生端列表过滤已结束讲座，且管理端不应依赖学生页面；不完整。
- **在日志表直接显示 `#id`**：只能覆盖有审计记录的讲座，日志页不是操作选择器；且仍需手工抄 id。
- **直接查数据库**：违反管理员可用性目标与规则 15。

## 5. 详细变更提案

### 5.1 新增史诗四 / 故事 4.1（故事卡草案）

```markdown
---
story_key: "4.1"
title: "管理端讲座总览与操作入口"
epic: "史诗四 交付后修订"
fr: ["FR-11", "FR-12", "FR-13"] # 不新增 FR，作为三条 FR 的管理端入口
adr: ["ADR-002", "ADR-008", "ADR-011"]
rules: ["规则 1", "规则 2", "规则 6", "规则 7", "规则 14", "规则 15"]
status: backlog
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
7. 后端测试覆盖：状态三态与边界（固定 `Clock`）、已结束讲座可见、报名/候补计数、排序、403/401；`mvn test` 全绿、`npm run build` 通过。前端按 D-008 无自动化测试框架，由 README 验收路径手工覆盖。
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
```

### 5.2 `epics.md` 修改提案

**文件**：`_bmad-output/planning-artifacts/epics/epics-lecture-waitlist-2026-11-24/epics.md`

**保留原计数**：Overview 仍写「3 个业务史诗（共 12 条业务故事）+ 3 条支撑故事」；支撑故事说明仍为「不计入 12 条业务故事」。不把 12 改成 13。

**Overview 追加一句**（不改原句）：

```text
另设「史诗四 交付后修订」，承载最终验收后新增的管理端入口故事 4.1（不计入原 12 条业务故事）。
```

**Epic List 在史诗三之后追加一节**：

```text
### 史诗四：交付后修订

用户成果：管理员无需外部渠道即可看到讲座 id，并从总览进入容量调整、候补顺序审计与名单导出。

- **4.1 管理端讲座总览与操作入口**（作为 FR-11/FR-12/FR-13 的管理端入口，不新增 FR）— `stories/4-1-admin-lecture-overview.md`
```

**FR Coverage Map 表下加注**（不新增行）：

```text
注：故事 4.1 为 FR-11/12/13 提供管理端入口，不新增 FR，原 14 条覆盖不变。
```

### 5.3 `sprint-status.yaml` 修改提案

**文件**：`_bmad-output/implementation-artifacts/sprint-status.yaml`

**保持 Epic 3 原样**：

```yaml
  epic-3: done
  3-1-capacity-adjustment: done
  3-2-export-csv: done
  3-3-audit-log: done
  epic-3-retrospective: optional
```

**在 Epic 3 之后新增 Epic 4**：

```yaml
  epic-4: in-progress  # 2026-12-10 交付后修订，未列入原冲刺计划
  4-1-admin-lecture-overview: backlog
  epic-4-retrospective: optional
```

同时把 `last_updated` 更新为 `12-10-2026 23:37`。批准后、实现前完成此更新。

### 5.4 `epic-4-context.md`（按需新建）

**不编辑** `epic-3-context.md`；Epic 3 上下文保持验收时状态。

若 build 流程需要上下文文件，则新建 `_bmad-output/implementation-artifacts/epic-4-context.md`，内容建议：

- Goal：交付后修订，补齐管理端讲座 id 的发现与操作入口；不改变 Epic 3 的验收结论。
- Stories：`Story 4.1: 管理端讲座总览与操作入口`。
- Requirements & Constraints：总览展示全部讲座（含已结束）与 id；状态后端读时派生三态；计数 `COUNT(*)`；只读、管理员专属；不新增 FR。
- Technical Decisions：新增只读 `GET /api/admin/lectures`；`AdminLectureOverviewRow`（mapper resultType）+ `AdminLectureOverviewItem`（响应）+ 新服务派生 status；不修改 `LectureService`、现有学生列表 SQL 与 `/api/admin/lectures/{id}/**` 语义；不新增迁移。
- UX & Interaction Patterns：管理员从「讲座总览」选择讲座，一键跳转并预填 id；发布成功提示新讲座 id。
- Cross-Story Dependencies：4.1 为 3.1/3.2/2.5 的管理端入口，不改变这些故事的业务语义与验收标准。

### 5.5 `README.md` 修改提案

**文件**：`README.md`

1. 评分导航「工作拆分与敏捷执行」行改为增量口径：

```text
4 个规划史诗 + 1 个交付后修订史诗；15 个规划故事（12 业务 + 3 支撑）+ 1 条交付后修订故事；原 48 次状态提交，交付后修订另 N 次（按实际提交数填写）。
```

2. README 三处决策计数统一为 17 条（评分导航 L9、提交分布说明 L181、可核查证据 L213）：`16 条决策` → `17 条决策`；分类计数为否决 8、实质修改 7、接受偏离 1、选题 1。

3. 规格台账：`实现规格与评审台账（15 份）` → `实现规格与评审台账（15 份规划故事 + 1 份交付后修订 spec）`。

4. 验收路径追加一条说明（不改变 5 步结构）：

```text
> 管理端入口：登录管理员后，「讲座总览」列出全部讲座（含已结束）及其 id；容量调整、候补顺序审计、报名名单导出均可从总览一键进入并预填 id；发布成功提示也会显示新讲座的 id。
```

5. 实现完成后按实测更新测试类/用例数（L11、L148）与团队分工中 4.1 的归属说明（若团队决定追加给某位成员）。

### 5.6 代码变更地图（批准后实施）

| 层 | 文件 | 变更 |
| --- | --- | --- |
| 后端 Controller | `AdminController.java` | 新增 `GET /api/admin/lectures` |
| 后端 Service | 新增 `AdminLectureOverviewService.java` | 只读查询 + 状态派生 + Row→Item 映射 |
| 后端 Domain | 新增 `AdminLectureOverviewRow.java` | MyBatis 结果 bean（带 setter，不含 status） |
| 后端 Domain | 新增 `AdminLectureOverviewItem.java` | 响应 record（含 status） |
| 后端 Mapper | `LectureMapper.java` / `LectureMapper.xml` | 新增 `findAllWithCounts()`，`resultType=AdminLectureOverviewRow`，不改既有查询 |
| 后端测试 | 新增 `AdminLectureOverviewServiceTest`、`AdminLectureOverviewControllerTest`；`LectureMapperTest` 增用例；既有 AdminController 切片补 mock | 覆盖 AC1/5/7；新控制器测试 mock 五个依赖 |
| 前端 | `AdminHome.vue` | 新增总览 tab、表格、刷新、三个入口预填、发布成功保留 id |
| 文档 | `epics.md`、`sprint-status.yaml`、`README.md`、`decision-log.md`、`retrospective.md`、`traceability.md`；按需新建 `epic-4-context.md` | 见 §5.2–§5.5、§5.7–§5.9 |

### 5.7 `decision-log.md` 补充提案

**文件**：`decision-log.md`

新增 1 条决策（原 16 条 + D-015 = 17 条）：

## D-015  2026-12-10  新建 Epic 4，不重开 Epic 3

触发  2026-12-10 管理端最终验收发现容量调整、候补顺序审计、报名名单导出三个
      tab 都要求手工输入讲座 id，而管理员在 UI 任何位置都看不到该 id
建议  智能体初版建议新增故事 3.4 并重开 Epic 3，理由是最小改动：复用 Epic 3
      的运营治理语义，不新增史诗
判断  否决，改为新建 Epic 4。依据 f382444（2026-12-05 13:34，epic-3→done、
      3-1 review→done）与 87deb4f（2026-12-06 14:40，14 个故事 frontmatter→done，
      最终验收基线）；重开 Epic 3 会与已验收历史冲突，故由 Epic 4 承载
结果  Epic 3 保持 done；新增 Epic 4「交付后修订」与故事 4.1；原 15 条故事与
      48 次状态提交基线不动
验证  git diff 证明 3.1/3.2/3.3、experiment-a、epic-3-context 未动；4.1 的
      验收路径走通

### 5.8 `retrospective.md` 补充提案

**文件**：`retrospective.md`

新增 §5「交付后修订」，内容要点：

- 原 15 条规划故事（12 业务 + 3 支撑）与 48 次状态提交不变；交付后修订另计提交次数（按实际填写）。
- §3.1 的 15 个故事、42 个测试类、275 个测试方法、48 次状态提交为 2026-12-06 基线；交付后修订后的数字见本节。
- Epic 3 的验收结论不变：`f382444` 与 `87deb4f` 的记录保持有效；不重开 Epic 3。
- 实验 A 证据未动：`experiment-a.md`、`experiment-a-y-review.md`、3.1 的 11 条 AC 与 spec-3.1 的 23 条 Review Triage Log 均不变。
- 交付后修订新增 Epic 4 与故事 4.1，依据 D-015。

### 5.9 `traceability.md` 补充提案

**文件**：`traceability.md`

在「已知断点与口径说明」或 FR 索引后追加一条交付后修订备注：

```text
### 交付后修订（Epic 4 / 故事 4.1）

4.1「管理端讲座总览与操作入口」不新增 FR，作为 FR-11（候补顺序审计）、FR-12（容量调整）、FR-13（报名名单导出）的管理端入口：总览展示全部讲座（含已结束）的 id、状态、容量与报名/候补计数，并可预填 id 跳转到对应操作 tab。原 14 条 FR 的覆盖关系不变。
```

### 5.10 明确不改清单

- Epic 3 的 `epic-3: done` 与 3.1/3.2/3.3 的 sprint-status；不重开 Epic 3。
- 故事 3.1/3.2/3.3 的故事卡与 `spec-3-1/3-2/3-3-*.md`（含 23 条 Review Triage Log）。
- `epic-3-context.md`（不编辑；如需上下文，新建 `epic-4-context.md`）。
- `experiment-a.md`、`experiment-a-y-review.md`。
- PRD、`architecture.md`、全部 ADR、`project-context.md`。
- `V1__schema.sql` 及任何数据库/迁移。
- `LectureService`、`LectureListItem`、`LectureMapper.findNotEndedWithRemaining`。
- `GET /api/lectures`、`POST /api/admin/lectures`、`PUT /api/admin/lectures/{id}/capacity`、`GET /api/admin/lectures/{id}/waitlist-audit`、`GET /api/admin/lectures/{id}/registrations.csv`、`GET /api/admin/audit-logs` 的既有语义。

## 6. 实施移交

### 6.1 范围分类

**Moderate**：需要 backlog 重组（新建史诗四与故事 4.1；Epic 3 保持 `done`），但实现量小（1 个只读接口 + 1 个管理端 tab + 入口预填 + 测试/文档）。

### 6.2 角色与交付物

| 角色 | 责任 | 交付物 |
| --- | --- | --- |
| 用户 / PO | 批准本提案；确认 4.1 的归属与文档计数口径 | 批准记录 |
| Developer（Amelia / bmad-build） | 创建 `stories/4-1-admin-lecture-overview.md` 与 `spec-4-1-admin-lecture-overview.md`；实现后端/前端；补测试；更新 README、decision-log、retrospective、traceability；按需新建 `epic-4-context.md` | 故事文件、spec、代码、测试、文档 |
| 评审 | 按现有三层评审（blind-hunter / edge-case-hunter / verification-gap）审 4.1 | Review Triage Log |

### 6.3 实施顺序

1. 批准提案。
2. 更新 `epics.md`（新增史诗四与 4.1，保留 12+3 计数）与 `sprint-status.yaml`（`epic-3: done` 不变；新增 `epic-4: in-progress`、`4-1-admin-lecture-overview: backlog`）。
3. 创建故事文件 `stories/4-1-admin-lecture-overview.md`（内容取 §5.1）。
4. 由 build 流程创建 `spec-4-1-admin-lecture-overview.md` 并实现：后端只读接口 → 前端总览 tab → 发布成功保留 id → 测试 → 文档。
5. `mvn test` 全绿、`npm run build` 通过；按 README 验收路径手工验证管理端入口。
6. 更新 `sprint-status.yaml` 至 `review`/`done`；4.1 done 后 epic-4 置 done；故事文件 frontmatter 与 sprint-status 双写（AI-1）；补 decision-log D-015、retrospective §5、traceability 备注；按实测同步 README 计数。

### 6.4 成功标准

- 管理员登录后无需任何外部渠道即可看到全部讲座（含已结束）的 id、状态、容量、报名数、候补数。
- 从总览点击任一入口，目标 tab 的讲座 id 已预填，提交后复用既有接口成功。
- 发布成功后提示新讲座 id，且总览刷新可见。
- 学生/匿名访问 `GET /api/admin/lectures` 分别返回 403/401。
- `mvn test` 全绿；`npm run build` 成功；Epic 3（含 `epic-3: done` 与 3.1/3.2/3.3）、实验 A、PRD、ADR、迁移零改动。

### 6.5 风险与缓解

| 风险 | 等级 | 缓解 |
| --- | --- | --- |
| 直接重开 Epic 3 会与已验收历史冲突 | Medium | 不重开；新建 Epic 4 / 4.1（依据 `f382444`、`87deb4f`）。 |
| 新服务重复状态派生逻辑，未来与 `LectureService` 漂移 | Low | 4.1 的测试固定三态边界；spec 注明同口径；若未来允许重构，再抽共享工具 |
| 新增 `AdminController` 依赖导致既有切片测试上下文失败 | Low | 在 4.1 内给所有 `@WebMvcTest(AdminController.class)` 补 `@MockitoBean AdminLectureOverviewService`；新控制器测试 mock 五个依赖（`LectureService`、`WaitlistAuditService`、`RegistrationExportService`、`AuditLogQueryService`、`AdminLectureOverviewService`） |
| 总览无分页，讲座很多时表格变长 | Low | 课程规模小；先不做分页，必要时另立故事 |
| README 计数与实际不一致 | Low | 实现完成后按 `mvn test` 实测与文件数统一更新 |

## 7. 审批

本提案不修改任何代码或规划文件；§5.2–§5.9 的变更均在批准后执行。

请选择：

- **批准**：按 §6.3 进入 backlog 更新与 4.1（Epic 4）实现。
- **修改**：指出需要调整的结论、故事 AC 或文档口径。
- **暂不批准**：保留现状，记录为 deferred work。
