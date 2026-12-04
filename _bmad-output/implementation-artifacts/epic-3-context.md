# Epic 3 Context: 运营与治理

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

管理员（助教本人）在讲座发布后、开始前 60 分钟的窗口内调整容量：扩容立即按候补顺序补入候补者直至满员或无候补，缩容把超出部分按「后报名者先移出」转入候补队首且不触发补位；管理员可一键导出报名名单 CSV 供 Excel 直接打开，并查看所有关键操作日志，从而还原补位顺序与容量调整历史。该史诗把前两个史诗的业务动作收口为可运营、可审计的闭环，使补位纠纷有据可查。

## Stories

- Story 3.1: 容量调整
- Story 3.2: 报名名单导出
- Story 3.3: 关键操作日志

## Requirements & Constraints

- 容量调整窗口为 [发布时间, 开始前 60 分钟]，且讲座状态须为「已发布」；窗口外或状态不符一律拒绝（`CAPACITY_WINDOW_CLOSED`，409）。
- 扩容后报名数 = min(新容量, 原报名数 + 候补数)，按候补顺序逐个补入；满员时未加入候补的学生**不得**被自动补入（SM-6 验收边界）。
- 缩容后报名数 = 新容量；被移出者按「后报名者先移出」进入候补，整体排在现有候补之前，内部按首次进入该讲座队列的时间排序；缩容不产生空位、不触发补位。
- 补位者须收到站内通知；通知与审计记录与业务变更同事务写入，禁止先提交业务再异步补写。
- CSV 须以 UTF-8 with BOM 开头，Excel 直接打开中文无乱码；字段含学号、姓名、报名时间、候补顺序（若适用），与库内数据一致。
- 导出与日志查看仅限管理员；学生访问返回 403（`FORBIDDEN`），不重定向、不泄露信息。
- 发布讲座、报名、取消、补位、加入/退出候补、容量调整、候补自动清空等所有关键操作都须留日志，每条含操作人、时间、讲座、动作、前后状态/顺序。
- `audit_log` 为 append-only，硬删除后它是历史的唯一来源；日志须能还原任意时点的候补顺序与容量调整历史。
- 时间存储与边界判断一律 UTC，仅展示层转 Asia/Shanghai；接口统一 `{ code, message, data }`，`DuplicateKeyException` 不得抛 500。

## Technical Decisions

- **三层边界**：Controller 只取参/校验/返回，Service 承载业务、`@Transactional` 与加锁，Mapper 只放 MyBatis XML SQL；容量写入的唯一入口是 `resizeCapacity()`，禁止另写增删 `registration`/`waitlist_entry` 的路径。
- **先锁后读**：容量调整写事务第一条 SQL 必须是 `SELECT … FOR UPDATE` 锁 `lecture` 行，之后才 `COUNT(*)` 派生当前报名数与候补数；不设 `active_count`/`remaining` 计数列。
- **复用补位例程**：扩容逐个调用 `promoteOne()`（与取消共用唯一补位入口），不得重复实现补位逻辑；其幂等依赖「删除队首影响行数为 1 才插入报名」。
- **缩容语义**：按 `registered_at` 从晚到早挑出超出者，删除其 `registration` 行并以 `cohort='front'`、`sort_ts = registration.first_entered_at`、`joined_at = now` 写入 `waitlist_entry`；`sort_ts` 直接读报名行，不查已删除的候补行或审计表。
- **审计模型**：`audit_log(actor_id, actor_type, lecture_id, action, seq, cohort, sort_ts, before, after, created_at)`，append-only；`action` 需覆盖全部关键操作类型；容量调整记录变更前后容量。
- **CSV 输出**：后端以流式响应写出，先输出 BOM（`\uFEFF`）再写表头与行；报名时间按统一时间格式导出，候补顺序采用读时 `ROW_NUMBER()` 口径，不落库。
- **只读接口**：导出与日志查询为只读请求，不加事务；分页/筛选在 Mapper SQL 内完成。
- **测试口径**：JUnit 5 + 注入固定 `Clock`（如开始前 61 分钟可调、59 分钟被拒）；断言扩容补位数、缩容后报名数与候补排序、CSV BOM 与字段、日志条目与业务同事务。

## UX & Interaction Patterns

- 管理员在某场讲座的管理页查看当前报名数与候补数，修改容量并提交，即时看到报名数上涨/候补缩短的反馈；窗口外给出明确拒绝提示。
- 名单导出为一键下载，无需额外配置；文件可直接用 Excel 打开。
- 日志以列表形式供管理员查看，可据此核对补位顺序与容量调整历史；时间展示统一 UTC→Asia/Shanghai。

## Cross-Story Dependencies

- Story 3.1 复用故事 2.2 引入、2.3 加固的 `promoteOne()`；依赖 1.1 的 `created_at`/容量字段、1.3 的 `registered_at`/`first_entered_at`、2.1 的候补队列。
- Story 3.2 依赖 1.3 的报名行与 2.1/2.2 的候补记录；候补顺序号沿用 2.5 的读时排序口径。
- Story 3.3 依赖 F-1 的 Flyway 基线建好 `audit_log`、`notification` 表，以及前序各故事在各自事务内写入审计行；2.5 提供候补顺序重构口径，3.3 补齐管理员日志视图与全量操作类型覆盖。
- 全部故事依赖 F-2 的管理员鉴权与角色判别；F-3 学生个人中心不参与本史诗。
