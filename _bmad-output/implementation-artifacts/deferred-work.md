# 延迟工作（Deferred Work）

- source_spec: `_bmad-output/implementation-artifacts/spec-1-1-publish-lecture.md`
  summary: 让 `LectureMapper` 测试跑在真实 Flyway `V1__schema.sql` 上，消除 H2 手写副本与迁移的漂移风险。
  evidence: V1 含 `ENGINE/CHARSET/COLLATE/COMMENT/ROW_FORMAT` 等 H2（MODE=MySQL）不支持的语法，且本机无 Docker 无法走 Testcontainers/真实 MySQL；当前 `lecturemapper-schema.sql` 列映射忠实、但 V1 列变更会漏检，需一次测试基础设施决策（Flyway-on-H2 兼容化或引入 Testcontainers）。漂移面已扩散到多份手写 schema 与多个测试类（`cancelpromotion-schema.sql`、`registrationmapper-schema.sql`、`waitlistmapper-schema.sql`、`usermapper-schema.sql`，被 `CancelPromotionServiceTest`、`WaitlistAuditRoundTripTest`、`LectureMapperTest`、`RegistrationMapperTest`、`RegistrationExportServiceTest`、`WaitlistMapperTest`、`UserMapperTest` 等使用），统一治理成本随测试类增加持续上升。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-1-publish-lecture.md`
  summary: 为 `AdminHome.vue` 的发布表单补前端组件/端到端测试，锁定实际 POST 体（时间序列化、可选字段 null 折叠）。
  evidence: D-010 已确立「仅后端 JUnit，前端测试框架属范围外」，故本次不引入 vitest/Playwright；后端 `LectureControllerTest` 只锁定后端解析器、未锁定前端序列化器。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-1-publish-lecture.md`
  summary: 对真实 MySQL 跑一次端到端验证，确认 `UtcInstantTypeHandler` 的 DATETIME UTC 落库与回读。
  evidence: 本机无 DB 凭据，`mvn spring-boot:run` 未执行；UTC 处理器当前仅由 H2 往返断言覆盖，且该断言在 JVM TZ=UTC 下无法区分自定义 handler 与内置。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-2-browse-list-availability.md`
  summary: 为 `StudentHome.vue` 的三态展示与 Asia/Shanghai 时区转换补前端组件测试。
  evidence: D-010 已确立「仅后端 JUnit、前端测试框架属范围外」，本次不引入 vitest/Playwright；前端三态逻辑（availabilityLabel/Class）目前无自动化覆盖。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-2-browse-list-availability.md`
  summary: 列表报名状态由前端 `Date.now()` 派生，改为后端返回权威 `now`（或派生态）以避免客户端时钟偏差。
  evidence: 单机部署前后端同机、偏差可忽略，且设计文档已注明「前端用本地时钟比较」；若未来多客户端/时间敏感场景需后端权威时间。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-2-browse-list-availability.md`
  summary: 让 `lecturemapper-schema.sql` 的 `registration` 表与 V1 一致（补 UNIQUE/index/DATETIME(6)）。
  evidence: 与 1-1 已 defer 的「测试 DDL 与 V1 迁移漂移」同源；当前省略 UNIQUE/index/DATETIME(6) 不影响 COUNT/LEFT JOIN 测试结果，但长期存在漂移风险。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-3-register-lecture.md`
  summary: 列表返回「当前学生是否已报名」字段，前端据此把按钮改为「已报名」而非可点击的「报名」。
  evidence: 报名接口的 409 toast 已能提示重复，但前置展示需后端列表增加 per-student 已报名标记，属跨接口改动。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-3-register-lecture.md`
  summary: 让测试 `registration` schema 的 `registered_at`/`first_entered_at` 用 `DATETIME(6)` 与 V1 一致。
  evidence: 与既有的「测试 DDL 与 V1 漂移」同源；当前只整秒时间戳、无业务读回，微秒精度未验证。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-3-register-lecture.md`
  summary: 为 `StudentHome.vue` 报名按钮/门禁/刷新补前端组件测试。
  evidence: 前端无测试框架，D-010 已确立「仅后端 JUnit、前端测试框架属范围外」；报名 UI 交互目前无自动化覆盖。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-4-cancel-registration.md`
  summary: 补取消报名并发测试（两个并发取消同一报名 → 一个 200、一个 404，取消 vs 报名竞态）。
  evidence: FOR UPDATE 序列化已由 1-3 注册并发测试证明、取消复用同锁，0 行→404 已测；专门取消并发测试价值低，等 2-2 补位接入时一并做取消+补位并发。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-4-cancel-registration.md`
  summary: 为 `StudentHome.vue` 的 `registered` 显示与取消报名交互补前端组件测试。
  evidence: 无前端测试框架，D-010 已确立范围外；「报名/取消报名」切换与「已报名」状态目前无自动化覆盖。

- source_spec: `_bmad-output/implementation-artifacts/spec-1-4-cancel-registration.md`
  summary: 取消按钮/报名按钮的可用状态改为后端权威时间，避免前端 `Date.now()` 偏差。
  evidence: 与 1-2 已 defer 的「客户端时钟/后端权威 now」同源；单机部署偏差可忽略。

- source_spec: `_bmad-output/implementation-artifacts/spec-2-1-join-waitlist.md`
  summary: 报名/候补互斥——`register()` 与 `joinWaitlist()` 双向校验（已报名不可候补、已候补不可直报）。
  evidence: `joinWaitlist` 已补「已报名→ALREADY_REGISTERED」；反向（已候补学生遇空位直报）属 2-2 补位接入语义，届时由 `promoteOne()` 保证互斥并清理候补行。

- source_spec: `_bmad-output/implementation-artifacts/spec-2-1-join-waitlist.md`
  summary: 让测试 schema 的 `waitlist_entry` 补 UNIQUE(lecture_id, student_id) 与 `DATETIME(6)`，与 V1 一致。
  evidence: 与既有「测试 DDL 与 V1 漂移」同源；当前 UNIQUE/DATETIME(6) 不影响 waitlisted 派生与顺序号测试，但长期存在漂移风险。

- source_spec: `_bmad-output/implementation-artifacts/spec-2-1-join-waitlist.md`
  summary: 列表持久展示候补顺序号（`waitlistSeq`），而非仅 join 成功的 toast。
  evidence: join 响应已返回顺序号、toast 满足「可见」；刷新后列表仅显示「已候补」无位置，持久展示需列表查询增加 per-student 顺序号。

## Deferred from: code review of spec-2-1-join-waitlist (2026-12-01)

- 缺 `joinWaitlist` 真实 DB 并发/重复加入测试（`DuplicateKeyException` 唯一约束最后防线仅由 mock 覆盖）；与 1-3 并发测试同源，2-2/2-3 补位并发时一并覆盖。
- `epic-2-context.md` 错误码清单与 UX 描述同实现不一致（缺 `LECTURE_NOT_FULL`/`ALREADY_REGISTERED`，列了 2-1 不返回的 `LECTURE_FULL`；「顺序号在列表可见」与既有 BH7 defer 矛盾）；修复需编辑 agent 上下文文档。
- 测试 DDL 与 V1 漂移：`lecturemapper-schema.sql` 的 `waitlist_entry` 缺 `UNIQUE(lecture_id, student_id)`、时间列为 `DATETIME` 而非 `DATETIME(6)`，三份测试 schema 互不一致；与既有「测试 DDL 漂移」同源。
- `joinwaitlist-schema.sql` 只建 3 张表却跑 `@SpringBootTest` 全量上下文，2-2/2-4 引入通知/审计/定时任务后会缺表；测试基础设施统一时处理。
- `register()` 未校验「已候补」，候补学生可直报留下孤儿候补行；2-2 `promoteOne()` 接入时存在唯一键冲突卡队首的连锁风险，属 2-2 互斥语义。
- `epic-2-context.md` 未定义 `front` 移入场景下 `joined_at` 语义（移入时间 vs 首次进入时间）；属 3-1 语义，需编辑上下文文档。
- 列表 `remaining` 的 `GREATEST(0, …)` 超容量裁剪无用例覆盖；当前无路径可超容量，3-1 容量调整时补。
- 顺序号/标量子查询仅 H2 MySQL 模式验证，无 Testcontainers/真实 MySQL 端到端（规则 19）；本机无 Docker，与 1-1/1-3 同源。
- 前端 `canJoinWaitlist` 依赖 `Date.now()` 做业务窗口判断（规则 15）；与 1-2/1-4 已 defer 的「客户端时钟」同源。

## Deferred from: code review of spec-2-2-cancel-promotion (2026-12-01)

- source_spec: `_bmad-output/implementation-artifacts/spec-2-2-cancel-promotion.md`
  summary: 清理 2-2 之前遗留的「学生已报名且仍在候补」孤儿行，并在补位时跳过已报名队首。
  evidence: 2-2 的 `register()` 已阻止新增孤儿行，但存量孤儿行若为队首，补位会撞 `UNIQUE(lecture_id, student_id)`（取消被 409 回滚、队首持续卡住），若取消者本人是队首则会被立即补回、取消失效；2-2 按批准口径只做互斥不做清理，需 2-3 幂等加固或一次性数据修复处理。

- source_spec: `_bmad-output/implementation-artifacts/spec-2-2-cancel-promotion.md`
  summary: 收敛测试基础设施：`cancelpromotion-schema.sql` 是 V1 的第三份简化副本，`registrationmapper-schema.sql` 的 `waitlist_entry` 仍用 `DATETIME` 而非 `DATETIME(6)`，H2 URL 继续硬编码在测试类。
  evidence: 与既有「测试 DDL 与 V1 迁移漂移」同源；2-2 为通知/审计表新增了第三份 schema，漂移面扩大，统一走 Flyway-on-H2 兼容化或 Testcontainers 时一并处理。

- source_spec: `_bmad-output/implementation-artifacts/spec-2-2-cancel-promotion.md`
  summary: 对真实 MySQL 跑一次「取消 + 补位 + 通知/审计 + 回滚」端到端验证。
  evidence: 本机无 Docker/DB 凭据，2-2 的 `FOR UPDATE` 队首锁、原子 DELETE 影响行数、通知/审计同事务回滚仅由 H2（MODE=MySQL）覆盖；与 1-1/1-3/2-1 的「无真实 MySQL 端到端」同源。

- 存量孤儿候补行（学生已报名且仍在候补）为队首时，补位 INSERT 撞 `UNIQUE(lecture_id, student_id)`，`DuplicateKeyException` 经 `GlobalExceptionHandler` 映射 409 `DUPLICATE_KEY`「资源已存在」，取消整体回滚、队首持续卡住；若取消者本人是队首则被立即补回、取消失效。2-2 只做互斥不清理，需 2-3 幂等加固或一次性数据修复。
- 测试 DDL 漂移扩大：`cancelpromotion-schema.sql` 为 V1 的第三份简化副本且缺 `idx_lecture_reg_deadline`/`idx_registration_lecture_id`/`idx_waitlist_lecture_id`/`idx_notification_user_id`/`idx_audit_log_lecture_id` 索引；`registrationmapper-schema.sql` 的 `waitlist_entry` 仍用 `DATETIME` 而非 `DATETIME(6)`；与既有「测试 DDL 与 V1 漂移」同源，统一走 Flyway-on-H2 兼容化或 Testcontainers 时处理。
- `audit_log.created_at` / `notification.created_at` 为 `DATETIME`（秒），而 `registration.registered_at` / `waitlist_entry.sort_ts` 为 `DATETIME(6)`；2-2 起同一 `now` 会写入两类列，2-5 按时间对账存在亚秒偏差。修复需新增迁移，超出 2-2「不新增迁移」边界。
- `register()` 在 `lockLectureById` 之前取 `now`，与 `cancelRegistration()`/`joinWaitlist()` 的「锁后取 now」不一致（1-3 既有代码，本故事未改该行；`registered_at` 轻微偏早，无用户可见影响）。

- source_spec: `_bmad-output/implementation-artifacts/spec-2-3-promotion-idempotency.md`
  summary: 非队首的历史孤儿候补行（已报名且仍在候补）未被 2-3 运行期自愈覆盖，仍会出现在顺序号展示中直到成为队首或 2-4 截止清空。
  evidence: 2-3 的 `promoteOne()` 只清理成为队首的孤儿行，`cancelRegistration()` 只清理取消者自己的脏行；其余存量脏行（2-2 之前 `register()` 未校验「已候补」造成）需一次性数据修复。2-2 遗留的「存量孤儿候补行」条目由此仅部分解决。
- source_spec: `_bmad-output/implementation-artifacts/spec-2-4-leave-waitlist-deadline-clearing.md`
  summary: FR-10「报名截止后 1 分钟内清空」与规则 16「每轮最多 20 场、fixedDelay 60s」在同时到期讲座超过 20 场时冲突，尾部场次要等到下一轮（超过 1 分钟）。
  evidence: 21 场到期用例即断言首轮清 20 场、次轮清第 21 场；单机课程规模下少见，但需求表述与规则上限口径不一致，需在产品/规则层决定（改为 best-effort 表述，或调整每轮上限/调度方式）。
- source_spec: `_bmad-output/implementation-artifacts/spec-2-5-waitlist-order-audit.md`
  summary: 2-3 的两处「无审计删除」路径（取消时清理取消者脏候补行、补位时孤儿自愈删行）不会被候补顺序回放感知，重建结果会把这些历史脏行“复活”。
  evidence: `cancelRegistration()` 与 `promoteOne()` 的清理只删行、不写审计（2-3 边界明确「孤儿清理不写通知/审计」）；2-5 回放只认 join/leave/clear/promote。只影响 2-2 之前的存量脏数据；补审计需改动 2-3 语义，属跨故事决定。
- source_spec: `_bmad-output/implementation-artifacts/spec-2-5-waitlist-order-audit.md`
  summary: 架构文档/ADR 仍以 `seq/cohort/sort_ts` 描述候补顺序还原，2-5 实际实现为「候补行 id 生命周期回放」，文档需同步。
  evidence: `architecture.md` 的 audit_log 说明未记录行 id 配对模型、对 `before`/`after` 单对象含 `id` 的依赖以及未知 action 忽略策略；修改规划文档超出本故事代码边界。
- source_spec: `_bmad-output/implementation-artifacts/spec-0-3-student-center.md`
  summary: 为 `registration`/`waitlist_entry` 补 `student_id` 索引，消除个人中心按学生查询的全表扫描。
  evidence: V1 仅建 `uq(lecture_id, student_id)` 与 `idx_*_lecture_id`，无法服务 `WHERE student_id = ?` 前缀；当前单机小数据量可接受，新增索引需 Flyway 迁移，与 0-3「不新增迁移」约束冲突，留待迁移治理统一处理。
- source_spec: `_bmad-output/implementation-artifacts/spec-0-3-student-center.md`
  summary: 抽取 `UserPrincipal.id()` 会话取用户的公共工具，消除 `LectureController` 与 `StudentCenterController` 的 `principalId` 私有方法重复。
  evidence: 两处实现逐字相同；抽取需改动既有 `LectureController`（本故事范围外），留待控制器层重构统一处理。
- source_spec: `_bmad-output/implementation-artifacts/spec-0-3-student-center.md`
  summary: 为个人中心通知列表增加分页或保留上限/清理策略，避免通知随补位与清空无限增长。
  evidence: `notification` 每场补位/清空写行且无清理机制，`findByUserId` 无 LIMIT；0-3 明确不做分页，属通知生命周期设计问题。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `audit_log.created_at` / `notification.created_at` 为秒精度 `DATETIME`，2-5 按 `at` 时点回放存在亚秒边界歧义。
  evidence: V1 中两列为 `DATETIME`，而 `registration.registered_at` / `waitlist_entry.sort_ts` 为 `DATETIME(6)`；修复需新增迁移，超出 0-1 基线迁移边界。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `promoteOne()` 写 promote 审计时 `seq` 固定为 1，与 join/leave/clear 的真实顺序号不一致。
  evidence: `LectureService.java:319`；2-5 回放不信任 `seq`，但审计表留下错误位置信息，会误导人工排查与未来按 seq 聚合；属 2-2/2-3 故事代码。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: README 仍称「登录鉴权在 0-2 实现」，未反映 0-2 之后已交付的登录、报名、候补等功能。
  evidence: `README.md:61` 的说明停留在 0-1 时点；由后续故事实现造成，非 0-1 变更缺陷。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `package-lock.json` 的 `resolved` 全部指向 `registry.npmmirror.com`，仓库无 `.npmrc` 说明镜像要求。
  evidence: lockfile 第 24 行；当前环境可构建，但在无法访问该镜像的评审机/CI 上 `npm ci` 会失败；换源非直接修正。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `epic-2-context.md` 与实现不一致（错误码缺 `LECTURE_NOT_FULL`/`ALREADY_REGISTERED`，顺序号可见性描述与实现不同）。
  evidence: 文档层冲突，修复编辑规划产物而非代码，需在下次上下文编译时统一。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `architecture.md` 的 `seq/cohort/sort_ts` 描述与 2-5「候补行 id 生命周期回放」实现不一致。
  evidence: `audit_log` 说明未记录行 id 配对模型与未知 action 忽略策略；修改规划文档超出本故事代码边界。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `AdminHome.vue` 的 `shanghaiWallClockToUtcIso()` 用浏览器本地字段构造上海墙钟，非 UTC+8 浏览器会把审计时点偏移 8 小时。
  evidence: `AdminHome.vue:250-258` 使用 `getFullYear()/getHours()` 等本地字段；属 2-5 功能，目标用户多为 UTC+8，非本故事缺陷。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `deferred-work.md` 台账格式不统一（部分为三字段，部分为裸 bullet）且无状态/负责人字段。
  evidence: 文件后半部分退化为裸条目；修复编辑 workflow 产物，属流程治理问题。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `create()` 在 `regOpenAt` 留空且 `startAt` 距当前不足 30 分钟时产生倒置的报名窗口（`regOpenAt > regDeadline`）。
  evidence: `LectureService.create:99-102` 将空 `regOpenAt` 置为 `now`，未校验 `startAt > now + 30min`；讲座发布后永远无法报名，属 1-1 故事。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: 登录成功后 `changeSessionId()` 的会话轮换没有测试断言，删除该行测试仍全绿。
  evidence: 验证缺口评审已确认 `src/test` 无 `changeSessionId` 命中；现有登录测试用全新 request，只断言会话存在与 SecurityContext，属 0-2 故事。

- source_spec: `_bmad-output/implementation-artifacts/spec-0-1-project-scaffold.md`
  summary: `LoginRequest`/`CreateLectureRequest` 的 `@Size` 上界校验分支零用例，超长输入不会被测试拦截。
  evidence: 验证缺口评审已确认 `src/test` 无 `repeat(`/超长输入用例；删除任一 `@Size` 不会有测试失败，属 1-1 故事。

- source_spec: `_bmad-output/implementation-artifacts/spec-3-2-export-csv.md`
  summary: 将 CSV 公式注入防护从 spec 指定的 `= + - @` 扩展到 OWASP 建议的 TAB（0x09）/CR（0x0D）及前导空白场景。
  evidence: `RegistrationExportService.sanitize` 仅判断首字符四个符号，spec 明确限定该范围；若 `user.name` 存在用户可写或外部导入路径，`\t=`/`\r=` 开头仍可能被 Excel 解析为公式；需先确认姓名数据来源，再决定是否扩围。

- source_spec: `_bmad-output/implementation-artifacts/spec-3-2-export-csv.md`
  summary: 为 `AdminHome.vue` 的报名名单导出交互补自动化测试。
  evidence: 仓库无前端测试框架（`package.json` 无 test 脚本），D-010 已确立范围外；缺失时若误删 `if (!res.ok)` 分支，会把错误 JSON 当 CSV 下载且 `npm run build` 仍通过。

- source_spec: `_bmad-output/implementation-artifacts/spec-3-3-audit-log.md`
  summary: 前端 `npm run build` 仅执行 `vite build`，不运行 `vue-tsc --noEmit`，TypeScript 类型错误不会阻断构建。
  evidence: `lecture-waitlist-front/package.json` 的 build 脚本为 `vite build`；本次新增 `AuditLogView`/`AuditLogPage` 接口与模板字段无静态类型校验，属预存在的前端构建配置问题。

- source_spec: `_bmad-output/implementation-artifacts/spec-4-1-admin-lecture-overview.md`
  summary: `AdminHome.vue` 的总览加载（挂载/刷新/发布后）没有请求序号，并发时旧响应可能覆盖新列表。
  evidence: 三条路径共用 `loadOverview()`，函数内无 `logRequestSeq` 式丢弃机制；连点刷新或发布与刷新交错时可复现，修法需新增请求序号状态，评审中定为低危后置。

- source_spec: `_bmad-output/implementation-artifacts/spec-4-1-admin-lecture-overview.md`
  summary: `AdminHome.vue` 的容量调整/候补审计请求无请求序号，上一场响应可能回填到已切换到的新讲座表单。
  evidence: `onResize`/`onAuditQuery` 只在按钮 loading 期间防重复点击，切行后旧请求仍会写 `resizeResult`/`auditResult`；属既有 tab 的预存在模式，修法需为两个流程各加序号丢弃。

- source_spec: `_bmad-output/implementation-artifacts/spec-4-1-admin-lecture-overview.md`
  summary: `README.md` 未补「讲座总览 → 三个入口」验收步骤，测试计数仍为 275（当前 44 类 / 289 例）。
  evidence: 故事 4.1 的 AC7 要求由 README 验收路径手工覆盖；本轮用户明确限定只改 4.1 代码文件，文档更新后置。

- source_spec: `_bmad-output/implementation-artifacts/spec-4-1-admin-lecture-overview.md`
  summary: `traceability.md` 未登记 4.1 作为 FR-11/FR-12/FR-13 的管理端入口。
  evidence: 追溯表故事列仍只有 2-5 / 3-1 / 3-2；4.1 不新增 FR，但作为三条 FR 的管理端入口应在追溯表可见，更新超出本轮显式文件范围。

- source_spec: `_bmad-output/implementation-artifacts/spec-4-1-admin-lecture-overview.md`
  summary: 为 `AdminHome.vue` 的讲座总览加载、三入口切 tab/预填、发布成功回显 id 补自动化测试。
  evidence: 仓库无前端测试框架（`package.json` 无 test 脚本），D-010 与 spec 均禁止引入；缺失时把 `openAudit` 的 tab 写错或删除 `await loadOverview()`，`npm run build` 仍会通过。
