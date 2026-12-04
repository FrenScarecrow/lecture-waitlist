---
title: '3-3 关键操作日志'
type: 'feature'
created: '2026-12-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: 'd3684180345b4404a23617b186dd9c368cee3006'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** FR-14 只在 2-5 落地了候补顺序回放：发布讲座与报名不写 `audit_log`，管理员也没有查看全量关键操作日志的入口，补位纠纷与容量调整历史无法从界面核对。

**Approach:** 在 `create()`/`register()` 内补写 publish/register 审计（与业务同事务）；新增只读 `AuditLogQueryService` 与 `GET /api/admin/audit-logs`（按 id 倒序的游标分页）；`AdminHome.vue` 增加「关键操作日志」tab，含讲座 id/动作筛选与「加载更多」。已有 join/leave/cancel/promote/clear 写入保持不变。

## Boundaries & Constraints

**Always:**

- 审计写与业务变更同事务（规则 10）；`audit_log` append-only，不新增 update/delete。
- publish：`actor_type='user'`、`actor_id=管理员 id`、`action='publish'`、`after`=讲座快照；register：`actor_type='user'`、`actor_id=学生 id`、`action='register'`、`after`=报名行快照。
- `/api/admin/**` 仅管理员（规则 14）；学生 403 `FORBIDDEN`、匿名 401 `UNAUTHORIZED`；统一 `{code,message,data}` envelope。
- 查询只读、不加事务/锁（规则 2）；游标分页不用 offset、不 `COUNT(*)`：`WHERE id < cursor`，按 `id` 倒序。
- `limit` 默认 100、上限 200（越界夹取）；`nextCursor` = 本页条数等于 `limit` 时的最后一条 id，否则 null。
- 时间 UTC 存储与比较，展示层转 Asia/Shanghai（规则 7/15）；操作人/讲座名由 `user`/`lecture` 左连接补齐，缺失为 null；`actor_type='system'` 时后端返回 null，前端显示「系统」。
- 前端沿用 AdminHome 的 tab/表单/`request()`/错误提示模式；筛选变化时重置游标并清空已加载列表。
- 日志详情：摘要列 + 展开行显示 before/after；JSON pretty-print（`JSON.stringify(JSON.parse(x), null, 2)`，非法 JSON 回退原文），等宽字体，容器设固定最大高度、内部滚动，避免长快照撑爆表格。

**Never:**

- 不实现 3.1 容量调整（D-012），不写 `resize` 审计、不改 `lecture` 表。
- 不新增 Flyway 迁移、不做日志编辑/删除、不输出 `password_hash`。
- 不改 2-5 候补顺序回放语义与 `WaitlistAuditService`。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 发布讲座 | 管理员 POST /api/admin/lectures | lecture 行 + publish 审计同事务 | 422/403/401 |
| 报名 | 学生 POST /api/lectures/{id}/register | registration 行 + register 审计同事务 | 409 等 |
| 查看首页 | GET /api/admin/audit-logs（无 cursor） | 最近 `limit` 条，id 倒序，含 `nextCursor` | N/A |
| 续页 | `?cursor=<上一页最后 id>` | 仅 `id < cursor` 的记录 | N/A |
| 末页 | 本页条数 < limit | `nextCursor=null` | N/A |
| limit 越界 | `limit=0` / `limit=500` | 夹取为 1 / 200 | N/A |
| 按讲座筛选 | `?lectureId=` | 仅该讲座日志 | 讲座不存在 → 404 `NOT_FOUND` |
| 按动作筛选 | `?action=join` | 仅该动作（未知值返回空数组） | N/A |
| 系统操作 | `actor_type='system'` | 后端 actor 字段 null；前端显示「系统」 | N/A |
| 审计写失败 | audit_log insert 抛错 | 业务整体回滚，无半条记录 | 500 |
| 越权 | 学生/匿名 | 不泄露日志 | 403 / 401 |

</frozen-after-approval>

## Code Map

后端根 `lecture-waitlist-backend/src/main/java/com/lecturewaitlist`；前端根 `lecture-waitlist-front/src`。

- `{后端根}/service/LectureService.java` -- `create` L80-118 在 insert 后补 publish 审计（新增 `Long actorId` 入参）；`register` L139-183 在 insert 后补 register 审计；复用 `toJson` L549；新增 `ACTION_PUBLISH`/`ACTION_REGISTER` 常量。
- `{后端根}/controller/AdminController.java` -- `createLecture` L53-56 从 `Authentication` 取 `UserPrincipal.id()`；新增 `GET /audit-logs`（`lectureId/action/cursor/limit` 参数）；新增私有 `principalId`（同 `LectureController` L62-68）。
- `{后端根}/domain/AuditLogView.java` -- 新 record：id/createdAt/actorId/actorType/actorUsername/actorName/lectureId/lectureTitle/action/seq/cohort/sortTs/before/after。
- `{后端根}/domain/AuditLogPage.java` -- 新 record：`List<AuditLogView> items, Long nextCursor`。
- `{后端根}/mapper/AuditLogMapper.java` + `src/main/resources/mapper/AuditLogMapper.xml` -- **文件已存在**，只在其中新增 `findRecent(lectureId, action, cursor, limit)`；禁止改动现有 `insert` 与 `findByLectureUpTo`。SQL：LEFT JOIN lecture/user、`<if cursor>` `a.id < #{cursor}`、`ORDER BY a.id DESC`、LIMIT；新增独立 constructor resultMap（参考 `WaitlistMapper.xml` L87-103，Instant 用 `UtcInstantTypeHandler`）。
- `{后端根}/service/AuditLogQueryService.java` -- 新增 `list(lectureId, action, cursor, limit)`：lectureId 非空查 `findById`（null→404）；action 去空白转 null；limit 夹取 [1,200]；按本页条数计算 `nextCursor`。
- `{前端根}/views/AdminHome.vue` -- `el-tabs` 内加「关键操作日志」tab：可选讲座 id 输入 + 动作下拉（全部/publish/register/join/cancel/promote/leave/clear）；复用 L317-338 查询流程、L303-315 `formatShanghai`；列：时间/讲座/动作/操作人/顺序/队列/排序时间；展开行 pretty-print before/after（非法 JSON 回退原文）、等宽字体、`max-height` + `overflow:auto`；`actor_type='system'` 或操作人为空显示「系统」；「加载更多」用 `nextCursor` 追加，筛选变化重置游标并清空列表。
- 测试 -- `AuditLogQueryServiceTest`（H2 + `cancelpromotion-schema.sql` + `usermapper-schema.sql`：首页无 cursor、带 cursor 续页、末页 `nextCursor=null`、limit 夹取、讲座/动作筛选、404、操作人缺失）、`AuditLogControllerTest`（`@WebMvcTest(AdminController.class)`：200+`nextCursor`、参数传递、404/403/401/400）、`OperationAuditRollbackTest`（mock `AuditLogMapper` 抛错→publish/register 回滚）；`LectureControllerTest` 7 处 `.user("admin")` 改 `authentication()` + `UserPrincipal` 并断言 publish 审计；`CancelPromotionServiceTest` 补 promote seq/cohort/sortTs（AC6）；`RegistrationConcurrencyTest` 改 `@Sql(cancelpromotion-schema.sql)`；4 个 AdminController 切片补 `@MockitoBean AuditLogQueryService`。

## Tasks & Acceptance

**Execution:**
- [x] `LectureService.java` -- 补 publish/register 审计、create 加 actorId -- FR-14 写入覆盖
- [x] `AuditLogView.java` + `AuditLogPage.java` -- 日志查询响应模型 -- 管理员读取
- [x] `AuditLogMapper.java`/XML -- 仅新增 `findRecent`，不动既有 insert/回放 -- 游标分页 SQL
- [x] `AuditLogQueryService.java` -- 只读查询、404、limit 夹取、nextCursor -- 业务边界
- [x] `AdminController.java` -- create 传 actorId + `GET /audit-logs` -- 接口入口
- [x] 测试类 -- 覆盖 I/O 矩阵、回滚、AC6、既有切片补 mock -- 可验证性
- [x] `AdminHome.vue` -- 筛选 + 列表 + 加载更多 + 「系统」展示 -- 管理员可查看

**Acceptance Criteria:**
- Given 管理员发布讲座或学生报名，when 操作成功，then 同事务新增对应审计，action/actor/lectureId/after 正确。
- Given 审计写入失败，when 发布讲座或报名，then 业务行整体回滚，无半条记录。
- Given 管理员首次查询，when 不传 cursor，then 返回最近 `limit` 条、id 倒序，并给出 `nextCursor`。
- Given 传入上一页最后一条 id 作为 cursor，then 仅返回 `id < cursor` 的下一页；本页不足 `limit` 时 `nextCursor=null`。
- Given `limit` 越界，then 夹取到 [1,200]。
- Given 按讲座/动作筛选，then 仅返回匹配记录；讲座不存在 404。
- Given 学生或匿名访问，then 403 `FORBIDDEN` / 401 `UNAUTHORIZED`。
- Given 系统操作事件，then 后端操作人字段为 null 且前端显示「系统」。
- Given 展开某条日志，when 快照为合法 JSON，then pretty-print 后以等宽字体显示，容器固定最大高度并可内部滚动。
- Given 补位发生，then promote 审计 seq=1、cohort/sort_ts 与队首一致（AC6）。

## Implementation Notes

## Spec Change Log

## Review Triage Log

| # | 来源 | 位置 | Finding | Verdict | 证据 / 去向 |
|---|------|------|---------|---------|-------------|
| 1 | blind-hunter | AdminHome.vue `actorLabel` | user 行缺姓名/学号时显示「系统」 | false | 用户明确要求「操作人列为空时显示系统」；user 无删除路径，999L 仅为测试构造。 |
| 2 | blind-hunter, edge-case-hunter | AuditLogMapper.xml join | system 行若带非空 actor_id 会返回用户信息 | false | 现有 promote/clear 写入均 actor_id=null；无路径产生非空 system actor_id。 |
| 3 | blind-hunter | AdminHome.vue 动作列 | 表格显示英文原值，与下拉中文标签不一致 | low | 可见但仅影响可读性；一行映射可修 → patch。 |
| 4 | blind-hunter | AdminHome.vue `LOG_ACTIONS` | 缺 resize 选项 | false | 用户明确指定 7 个动作选项；3.1 未实现，不会产生 resize 行。 |
| 5 | blind-hunter | AdminHome.vue `formatShanghai` | 时间只到分钟 | low | 行按 id 倒序已表达先后；补秒需新增 formatter，超出直接修正 → reject。 |
| 6 | blind-hunter, edge-case-hunter | AdminHome.vue `onLogSearch`/`onLogLoadMore` | 在途请求与筛选/查询竞态，旧响应覆盖新结果并改写游标条件 | medium | 可复现：查询未返回时改筛选或再次查询；加请求序号守卫 → patch。 |
| 7 | blind-hunter, edge-case-hunter, verification-gap | AdminHome.vue 模板空态 | 查询失败同时显示错误与「暂无日志」 | low | 失败分支 `logQueried=true` 且列表空；空态加 `!logError` → patch。 |
| 8 | blind-hunter | AdminHome.vue | 进入 tab 不自动加载、无刷新 | low | 规格只要求筛选查询；自动刷新是新增行为 → reject。 |
| 9 | blind-hunter | AuditLogView / XML | 列表携带全部 before/after，200 行可能数 MB | false | 快照为百字节级；200 行约数十 KB，未达声称量级。 |
| 10 | blind-hunter | V1 schema / XML | action 过滤无索引且未记录权衡 | low | 规格禁止新增迁移；修法是改 spec Design Notes（禁止）→ reject。 |
| 11 | blind-hunter, verification-gap | AuditLogQueryServiceTest | seq/cohort/sortTs 映射从未被断言，改错列名/typeHandler 不会被发现 | medium | 真实 Mapper fixture 从未赋值这三列 → patch：补 fixture 与断言。 |
| 12 | blind-hunter | AuditLogQueryServiceTest | 依赖自增 id 连号（newest-1） | false | `@Sql` 每个测试重建 schema，隔离内存库内 id 从 1 连续，稳定。 |
| 13 | blind-hunter | AuditLogQueryService | 讲座删除后 404 看不到历史 | false | I/O 矩阵明确「讲座不存在 → 404」；且无删除讲座路径。 |
| 14 | blind-hunter, edge-case-hunter | AdminHome.vue `parseLogLectureId` | 超过 `MAX_SAFE_INTEGER` 的 id 精度丢失 | low | 日常不可达；一行 `Number.isSafeInteger` 可修 → patch。 |
| 15 | blind-hunter | 测试 | 无真实 DB 的 publish/register 成功落库 + 审计测试 | medium | 现有仅为切片 mock + 回滚测试；补 H2 集成测试 → patch。 |
| 16 | blind-hunter | spec/sprint | Code Map 行号/状态/CancelPromotion 声明不一致 | false | CancelPromotion 断言在基线已存在且通过；status 由流程推进；修 spec 被禁止。 |
| 17 | blind-hunter | package.json | `npm run build` 无 `vue-tsc` 类型检查 | low | 预存在问题，非本故事引入 → defer。 |
| 18 | blind-hunter | AdminController / Service | limit 默认值两处硬编码 100 | low | 开发者可见的重复，用户无感；统一需调整契约与测试 → reject。 |

## Design Notes

- **create 签名变更**：Service 不依赖 Web 层；actorId 由 Controller 从 `UserPrincipal` 取，保持分层。
- **游标而非 offset**：日志 append-only，`id` 单调递增；`id < cursor` 稳定且无需 COUNT，新增日志不会造成翻页漂移。
- **左连接 enrich**：单条 SQL 同时取讲座标题与操作人；用户/讲座缺失时字段为 null，不阻断列表。
- **展开区限高**：审计快照可能很长；pretty-print + 等宽 + 固定最大高度/内部滚动，保证表格行高可控。
- **promote 的 seq=1 正确**：`selectHeadForUpdate` 取的就是 `(cohort, sort_ts, id)` 队首，被补位者必然是第 1 位；2-5 回放也不信任事件 seq，故不改写入。
- **容量调整（3.1）**：实现时按同一模型写 `resize`（before/after 容量），日志页按 action 原值展示，无需改本故事。

## Verification

**Commands:**
- `cd lecture-waitlist-backend && mvn test` -- expected: 全部通过，新增用例覆盖 I/O 矩阵
- `cd lecture-waitlist-front && npm run build` -- expected: 构建成功且产物写入后端 `static/`

**Manual checks (if no CLI):**
- 管理员登录 → 发布讲座 → 学生报名 → 「关键操作日志」按讲座/动作筛选，核对 publish/register 行、Asia/Shanghai 时间、操作人与快照；翻页后追加正确；学生访问 `/api/admin/audit-logs` 返回 403。
