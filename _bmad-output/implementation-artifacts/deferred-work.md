# 延迟工作（Deferred Work）

- source_spec: `_bmad-output/implementation-artifacts/spec-1-1-publish-lecture.md`
  summary: 让 `LectureMapper` 测试跑在真实 Flyway `V1__schema.sql` 上，消除 H2 手写副本与迁移的漂移风险。
  evidence: V1 含 `ENGINE/CHARSET/COLLATE/COMMENT/ROW_FORMAT` 等 H2（MODE=MySQL）不支持的语法，且本机无 Docker 无法走 Testcontainers/真实 MySQL；当前 `lecturemapper-schema.sql` 列映射忠实、但 V1 列变更会漏检，需一次测试基础设施决策（Flyway-on-H2 兼容化或引入 Testcontainers）。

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
