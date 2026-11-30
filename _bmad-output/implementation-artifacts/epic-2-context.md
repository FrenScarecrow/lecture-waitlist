# Epic 2 Context: 候补与自动补位

<!-- Compiled from planning artifacts. Edit freely. Regenerate with compile-epic-context if planning docs change. -->

## Goal

满员讲座上，学生可主动选择加入候补并拿到按加入时间分配的可见顺序号；有人取消报名（或扩容）产生空位时，系统在同一事务内立即按候补顺序把队首自动补为已报名并站内通知。补位必须幂等——同一空位只补一人、重复触发不二次补位、不双占——且加入、补位、退出、清空全程留痕可审计。报名截止前候补者可退出；截止后 1 分钟内系统清空整个候补队列并通知。

## Stories

- Story 2.1: 满员提示与主动加入候补
- Story 2.2: 取消触发直接补位
- Story 2.3: 补位幂等与重复触发防护
- Story 2.4: 退出候补与截止清空
- Story 2.5: 候补顺序审计

## Requirements & Constraints

- 加入候补是学生**主动**行为，不加入则不参与补位；同一学生对同一讲座不得重复候补。
- 顺序号对学生可见，按加入时间递增。
- 取消（或扩容）产生空位时立即补位队首并写站内通知（仅告知、无需确认）；无候补者时仅释放名额、不补位。
- 同一空位只补一人；并发/重复触发补位不得二次补位、不得双占（NFR-2）。
- 报名截止前候补者可主动退出，退出不产生空位、不触发补位；截止后 1 分钟内清空整个候补队列并通知（SM-4）。
- 候补的加入时间、顺序号、补位/退出/清空全程留痕，任意时点顺序可追溯还原（FR-11）。
- 加入候补/退出候补仅在报名窗口内且讲座未开始/未结束；时间边界一律 UTC 比较，展示层才转 Asia/Shanghai。
- 通知与审计行必须与产生它们的业务变更写在同一个事务里。
- 错误码：满员 `LECTURE_FULL`(409)、窗口外 `REG_WINDOW_CLOSED`(409)、重复候补 `DUPLICATE_WAITLIST`(409)；`DuplicateKeyException` 不得抛 500，须映射为对应业务码。

## Technical Decisions

- **硬删除 + 唯一约束**：`waitlist_entry`/`registration` 只存当前有效行，补位消费/退出/清空即删行，`COUNT(*)` 即有效数；`UNIQUE(lecture_id, student_id)` 兜底防双占（ADR-004）。
- **先锁后读**：凡影响容量/报名/候补的写事务，第一条 SQL 必须是 `SELECT … FOR UPDATE` 锁 `lecture` 行，之后才能 `COUNT` 判容量；加锁前禁止对该讲座做普通 `SELECT`（ADR-005）。
- **补位同步同事务 + 原子消费**：`promoteOne()` 是唯一补位入口——锁候补队首行，`DELETE … WHERE id=? AND lecture_id=?` 影响行数为 1 才 `INSERT registration(source='promoted')`，`first_entered_at` 取被消费候补行的 `sort_ts`；影响行数为 0 则直接返回（幂等落点）（ADR-006）。
- **候补排序键**：`(cohort, sort_ts)`，`cohort` 数值优先级 `front→0`/`normal→1`；顺序号读时用 `ROW_NUMBER() OVER (PARTITION BY lecture_id ORDER BY …)` 计算，不落库（ADR-007）。
- **通知同事务**：站内通知即本库 `notification` 行，与补位/移出/清空同事务写入（ADR-009）。
- **候补清空定时任务**：进程内 `@Scheduled(fixedDelay=60s)`，每场一个独立事务，先锁 `lecture` 行再删候补并写通知/审计，删除影响行数为 0 则跳过（幂等），每轮最多 20 场（ADR-011）。
- **数据模型**：`waitlist_entry(lecture_id, student_id, cohort, sort_ts, joined_at)`；`sort_ts` 参与业务排序，`joined_at` 仅作审计时间戳。
- **测试口径**：JUnit 5 + 注入 `Clock`；补位幂等用「并发触发两次取消，断言只有一条补位记录」。

## UX & Interaction Patterns

- 满员讲座报名被拒后显示「加入候补」选项，学生确认后进入候补并看到顺序号（如「第 3 位」）。
- 补位成功、被移出候补、候补自动清空均通过站内通知告知（通知页 + 未读标记），无需确认。
- 顺序号在个人中心/列表对学生可见；时间展示统一 UTC→Asia/Shanghai。

## Cross-Story Dependencies

- 故事 2.2 引入补位唯一入口 `promoteOne()`；故事 2.3 加固幂等；故事 3.1（扩容）复用同一入口，禁止另写补位逻辑。
- 故事 1.4（取消报名）先交付「释放名额」；故事 2.2 对取消事务做增量修改——存在候补者时调用 `promoteOne()`，使报名数保持不变。
- 故事 2.5 交付「候补顺序可重构」的查询口径，依赖 2.2/2.3/2.4 写入的 `audit_log` 记录。
- 依赖支撑故事 F-1 的 Flyway 基线建表（`waitlist_entry`、`notification`、`audit_log` 等）与 F-2 的学生鉴权。
