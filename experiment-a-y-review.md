# 实验 A · Y 组评审记录（原文）

来源：Trae 客户端该次评审会话的输出，由组内导出。评审日期 2026-12-05，对象为 `feature/registration-transfer` 分支（提交 `85a1091`）。

评审模式 `no-spec`（未使用故事卡），Acceptance Auditor 层已跳过；Blind Hunter、Edge Case Hunter、Verification Gap 三层均正常返回。两个新测试类已本地实跑通过（`mvn -q "-Dtest=RegistrationTransferServiceTest,TransferRegistrationControllerTest" test`，exit 0）。

汇总：`decision-needed` 0，`patch` 5，`defer` 3，`rejected` 10，合计 18 条。

---

## Patch（5）

### P1 · 转让写定时语义无任何断言（medium）

`LectureService.java:347-348` 明确要求受让人 `registered_at = first_entered_at = now`；成功用例 `RegistrationTransferServiceTest.java:66-109` 只断言行数、`student_id`、`source`、通知文案和审计片段，全文没有对这两个时间列的查询或断言。

验证演示：把 `firstEnteredAt` 改成转让人旧值，现有全部用例仍通过；受让人会在「我的中心」显示为转让人当初的报名时间，审计快照也会带错时间。

修复：在成功用例中直接 `SELECT registered_at, first_entered_at` 并断言等于固定 `NOW`。

### P2 · 转让「审计/通知失败整体回滚」无测试（medium）

`LectureService.java:297-387` 依赖规则 10 / ADR-009 的同事务原子性；仓库对 `create/register`、`cancelRegistration`、`leaveWaitlist/clearExpiredWaitlist` 都有专门回滚测试，但 `transferRegistration` 没有任何回滚用例，其失败用例都在首次写入前抛错。

验证演示：去掉 `@Transactional` 或让审计独立事务，现有测试全部通过；真实运行时审计失败会留下「转让人报名已删、受让人报名已插、通知已发」的半条记录，硬删除后失去审计还原依据。

修复：仿照 `CancelPromotionRollbackTest.java` 新增 `RegistrationTransferRollbackTest`，让 `AuditLogMapper`（或 `NotificationMapper`）抛错后断言业务行全部回滚。

### P3 · 新增写路径没有并发验证（medium）

转让是 `registration` 表的第 4 条写路径，却缺少与 `RegistrationConcurrencyTest.java`、`CancelPromotionConcurrencyTest.java` 同规格的验证。当前正确性完全依赖「事务第一条 SQL 锁 lecture 行」，但没有任何测试会在该锁被移除 / 重构时失败。建议至少覆盖：两个转让人并发转给同一受让人（恰好 1 成功、1 得 `TARGET_ALREADY_REGISTERED`）、转让与取消并发（不产生双占）。

补充：`DuplicateKeyException` 兜底分支（`LectureService.java:349-353`）在「所有 insert 都持 lecture 行锁」的前提下不可达，属最后防线；并发测试应锁定锁串行化语义，而不是试图触发该分支。

### P4 · 受让学号缺少长度校验（low）

`TransferRegistrationRequest.java:10` 只有 `@NotBlank`，而 `user.username` 是 `VARCHAR(50)`（前端 `maxlength="50"`）。直接调 API 传超长学号会穿过 Bean Validation，最终返回 404 `TARGET_NOT_FOUND` 而非 422。修复：补 `@Size(max = 50)`。

### P5 · 转让弹窗回车可重复提交（low）

`StudentHome.vue:119` 的 `@keyup.enter="submitTransfer"` 不检查 `transferSubmitting`；请求进行中连按回车会并发发出多个 POST。`StudentHome.vue:266-296` 的按钮 `:loading` 只挡点击不挡回车。第二个请求会因「未报名该讲座」返回 404，成功提示后紧跟误导性错误。修复：函数入口加 `if (transferSubmitting.value) return`。

## Defer（3）

### D1 · 新增第 4 条 registration 写路径，未同步规则 4 的硬性白名单（medium）

`project-context.md` 规则 4 规定 `registration` / `waitlist_entry` 的增删只能走 `register()`、`cancelRegistration()`、`joinWaitlist()`、`leaveWaitlist()`、`promoteOne()`、`resizeCapacity()`；`transferRegistration` 直接执行 delete + insert，是规则未列出的第 7 条写路径。代码行为本身正确（锁行、同事务、审计通知齐全），但使「强制规则」与实现不一致：后续按规则 4 排查 / 扩展状态迁移的开发者或智能体会漏掉 transfer，或误判代码违规。修复方向是更新规则 4（及规则 5 旁注：转让不产生空位、不触发补位），属规则文档变更，故 defer。

### D2 · 新 source/action/错误码未同步权威文档（low）

`architecture.md:202` 仍写 `source`（direct/promoted）；`V1__schema.sql:36` 列注释仍为 `direct | promoted`；`spec-3-3` 动作清单未含 `transfer`；`project-context.md` 规则 8 错误码表未列 `TARGET_NOT_FOUND` / `TARGET_ALREADY_REGISTERED` / `TARGET_WAITLISTED` / `INVALID_TRANSFER_TARGET`。注：Blind Hunter 所称「`Registration` 类头注释未同步」不成立——`source` 枚举已在本次更新。V1 已发布不可改，仅改注释也需新迁移，故 defer。

### D3 · 转让无需受让人确认、不可撤销（maybe-false，若为需求缺失则为 medium）

`LectureService.java:297-387` 允许任何已报名学生仅凭学号把名额强制转给他人：受让人无确认 / 拒绝环节，转出方无法撤回，受让人已在候补时直接 409，前端文案也未提示「不可撤销 / 须为在读学生」。无 spec 可判定这是否违背产品意图——需要产品确认「是否要求受让人确认或可撤回」才能定级；若答案为「需要」，则升为 medium。

## Rejected（10）

- 缺少 transfer 的 spec/story/sprint 记录 — false：用户明确声明本次无故事卡，且「缺规格」不是代码缺陷。
- 转让人 `findById` 返回 null 导致 NPE — false：代码库没有任何删除 / 禁用用户的写路径，用户行来自迁移且只读；已认证转让人必然存在。该查询也被成功用例真实覆盖。
- 转让人残留脏候补行未清理 — false：转让后转让人已不是报名者，残留候补行是合法候补身份；cancel 路径清理是因为同事务 `promoteOne` 会立即自补，转让不调 `promoteOne`。
- 空值校验重复且发生在加锁后 — false：`@NotBlank` 只覆盖 HTTP 边界，Service 直接调用仍需自校验；空白检查是纯内存操作，不违反「首条 SQL 锁行」，锁持有代价可忽略。
- `UserMapper.findById` 缺 Mapper 测试 — false：成功用例通过真实 `UserMapper` 调用 `findById`，并用通知文案断言了 sender 的姓名 / 学号（`RegistrationTransferServiceTest.java:426-428`）。
- Controller 测试未覆盖 `NOT_FOUND` 等错误码 — false：全局处理器按 `BizException` 自带的 status/code 通用映射；`NOT_FOUND` 的控制器映射已在 `LectureCancelControllerTest.java:119-136` 覆盖，本次已覆盖 409/422 两类。
- 转让成功后「我的中心」不刷新 — low：组件自带「刷新」按钮；这是所有既有操作共有的模式，且首次进入 lazy tab 会加载正确数据，不是本次引入的缺陷。
- 审计 `after` 缺受让方姓名 / 学号 — false：既有审计快照约定就是只带 `studentId`（register/promote/cancel 均如此），`after` 已含受让方 `studentId`，审计行 `actor_id` 为转让人。
- 测试 schema 缺 `UNIQUE(username)`，与生产漂移 — low：既有 `usermapper-schema.sql` 同样未建该唯一键，属测试夹具既有风格；测试不依赖重复学号。
- 取消与转让按钮未互斥 — low：后端以 lecture 行锁串行化，先完成者成功、后到者得到明确 404；并发点击概率低，修复需跨按钮状态联动，收益不足。
