# 需求追溯索引

本文件是索引，不是新证据：每一条都指向仓库中已有的 PRD、ADR、故事、spec 与测试。生成于 2026-12-06，由既有产物汇总，用于评审时按 `FR → ADR → 故事 → 验收标准 → 测试` 逐跳核对。

追溯链的原始出处：需求见 `_bmad-output/planning-artifacts/prds/prd-lecture-waitlist-2026-11-22/prd.md`；ADR 见同目录 `architecture/.../architecture.md`；故事与 FR 覆盖见 `epics/.../epics.md` 的 FR Coverage Map 与各故事 frontmatter；实现与评审记录见 `_bmad-output/implementation-artifacts/spec-*.md`。

## 一、功能需求（14 条）

测试类均位于 `lecture-waitlist-backend/src/test/java/com/lecturewaitlist/`，括号内为该类的用例数。

| FR | 需求 | ADR | 故事 | 实现 spec | 测试类（用例数） | 代表用例 |
| --- | --- | --- | --- | --- | --- | --- |
| FR-1 | 账号密码登录 | ADR-008 | F-2 | spec-0-2 | AuthControllerSliceTest(5)、AuthSecurityTest(12) | `AuthSecurityTest#loginStoresSecurityContextInSession` |
| FR-2 | 两类角色与鉴权 | ADR-008 | F-2、F-3 | spec-0-2、spec-0-3 | AuthSecurityTest(12)、StudentCenterControllerTest(9) | `AuthSecurityTest#studentAccessingAdminApiReturns403` |
| FR-3 | 发布讲座（截止时间派生） | ADR-004、ADR-011 | 1-1 | spec-1-1 | LectureControllerTest(20)、OperationAuditWriteTest(2) | `LectureControllerTest#publishLectureReturns200AndDerivesRegDeadline` |
| FR-4 | 浏览列表与实时余量 | ADR-004、ADR-011 | 1-2 | spec-1-2 | LectureListControllerTest(8)、LectureMapperTest(16) | `LectureListControllerTest#listReturns200WithDerivedRemainingAndPublishedStatus` |
| FR-5 | 报名讲座（不超卖、不双占） | ADR-004、ADR-005 | 1-3 | spec-1-3 | LectureRegisterControllerTest(14)、RegistrationConcurrencyTest(1)、RegistrationMapperTest(7) | `RegistrationConcurrencyTest#hundredThreadsCompeteForLastSeatOnlyOneWins` |
| FR-6 | 取消报名（释放名额） | ADR-004、ADR-005 | 1-4 | spec-1-4 | LectureCancelControllerTest(14)、CancelPromotionServiceTest(11) | `LectureCancelControllerTest#cancelSuccessReturns200AndDeletesRegistration` |
| FR-7 | 满员提示与主动加入候补 | ADR-004、ADR-005、ADR-007 | 2-1 | spec-2-1 | JoinWaitlistControllerTest(15)、JoinWaitlistServiceTest(2) | `JoinWaitlistControllerTest#joinWaitlistReturnsDerivedSeqNumber` |
| FR-8 | 取消触发直接补位 | ADR-005、ADR-006、ADR-007、ADR-009 | 2-2 | spec-2-2 | CancelPromotionServiceTest(11)、CancelPromotionRollbackTest(1) | `CancelPromotionServiceTest#cancelWithWaitlistPromotesHeadAndWritesNotificationAndAudit` |
| FR-9 | 补位幂等与重复触发防护 | ADR-004、ADR-006 | 2-3 | spec-2-3 | PromotionIdempotencyServiceTest(11)、PromotionAtomicConsumeTest(2)、CancelPromotionConcurrencyTest(4) | `PromotionIdempotencyServiceTest#duplicateTriggerOfSameSlotPromotesOnlyOnce` |
| FR-10 | 退出候补与报名截止清空 | ADR-006、ADR-009、ADR-011 | 2-4 | spec-2-4 | LeaveWaitlistControllerTest(8)、LeaveWaitlistServiceTest(10)、WaitlistClearSchedulerTest(7)、WaitlistClearExpiredSkipTest(4)、LeaveAndClearRollbackTest(2) | `WaitlistClearSchedulerTest#schedulerClearsExpiredLecturesWithNotificationsAndAuditsButSkipsUnexpired` |
| FR-11 | 候补顺序审计与可还原 | ADR-004、ADR-007 | 2-5、4.1 | spec-2-5、spec-4-1 | WaitlistAuditControllerTest(7)、WaitlistAuditServiceTest(15)、WaitlistAuditRoundTripTest(5)、WaitlistMapperTest(12) | `WaitlistAuditServiceTest#reconstructsCurrentOrderByCohortThenSortTsThenRowId` |
| FR-12 | 容量调整（扩容补位、缩容转入候补） | ADR-005、ADR-006、ADR-007、ADR-009 | 3-1、4.1 | spec-3-1、spec-4-1 | CapacityAdjustmentControllerTest(8)、CapacityAdjustmentServiceTest(11)、CapacityAdjustmentConcurrencyTest(1) | `CapacityAdjustmentServiceTest#shrinkMovesLatestRegistrationsToFront` |
| FR-13 | 报名名单导出（CSV） | ADR-012 | 3-2、4.1 | spec-3-2、spec-4-1 | RegistrationExportControllerTest(6)、RegistrationExportServiceTest(8) | `RegistrationExportServiceTest#prefixesFormulaInjectionCharactersWithSingleQuote` |
| FR-14 | 关键操作日志 | ADR-004 | 3-3 | spec-3-3 | AuditLogControllerTest(8)、AuditLogQueryServiceTest(8)、AuditLogMapperTest(3)、OperationAuditWriteTest(2)、OperationAuditRollbackTest(2) | `AuditLogQueryServiceTest#cursorReturnsOnlyOlderRowsAndNullWhenLastPage` |

支撑故事 F-1（工程脚手架）不承载业务 FR，对应 ADR-001 / ADR-002 / ADR-003 / ADR-010，由 `ScaffoldSmokeTest`（3 个用例）与 README 的构建启动步骤覆盖。

## 二、非功能需求（4 条）

| NFR | 指标 | 测试证据 |
| --- | --- | --- |
| NFR-1 并发正确性 | 并发争抢最后一个名额时只有一人成功；有效报名数不超过容量 | `RegistrationConcurrencyTest#hundredThreadsCompeteForLastSeatOnlyOneWins`；`CancelPromotionConcurrencyTest#twoConcurrentTriggersForSameSlotPromoteExactlyOnce`；`CapacityAdjustmentConcurrencyTest#twoConcurrentExpansionsPromoteOnlyOnce`；`PromotionAtomicConsumeTest#atomicConsumeZeroRowsDoesNotInsertPromotedRegistration` |
| NFR-2 补位正确性 | 按候补顺序补位、同一空位只补一人、重复触发不二次补位、可审计还原 | `PromotionIdempotencyServiceTest#duplicateTriggerOfSameSlotPromotesOnlyOnce`、`#orphanHeadIsDeletedAndNextCandidatePromoted`；`CancelPromotionServiceTest#promoteOrdersBySortTsWithinCohort`、`#promoteBreaksSortTsTiesById`；`WaitlistAuditRoundTripTest#promoteWrittenBeforeJsonRemovesPromotedWaitlistRow`、`#resizeShrinkWrittenMovedJsonRoundTripsThroughReplay` |
| NFR-3 补位时延 | 取消事务提交即完成补位，不依赖后台任务 | `CancelPromotionServiceTest#cancelWithWaitlistPromotesHeadAndWritesNotificationAndAudit`：单次调用内同时断言报名行、通知与审计写入 |
| NFR-4 部署与环境 | 单机部署、零外部依赖、一条命令启动 | `StartupHealthTest#productionContextStartsAndReportsUp`（完整上下文零外部服务启动并报告 UP）；`SchedulingWiringTest#productionContextRegistersWaitlistClearTask`；`ScaffoldSmokeTest#seededAdminPasswordMatches`、`#seededStudentPasswordMatches`；运行路径见 README「构建」「启动」与「验收路径」三节 |

## 三、两条 FR 的逐条验收标准映射

评审抽查通常只看两条 FR。这里给出 FR-5 与 FR-12 的完整映射，其余 12 条按第一张表的两跳（故事 → 测试类）即可定位。

### FR-5 报名讲座（故事 1.3，spec-1-3）

| AC | 验收标准 | 测试证据 |
| --- | --- | --- |
| 1 | 有空位时报名成功，报名数 +1 | `LectureRegisterControllerTest#registerSuccessReturns200AndWritesDirectRegistration` |
| 2 | 达到容量后拒绝，返回 `LECTURE_FULL` | `LectureRegisterControllerTest#registerFullReturns409LectureFull` |
| 3 | 同一学号重复报名被拒绝，返回 `ALREADY_REGISTERED` | `LectureRegisterControllerTest#registerDuplicateReturns409AlreadyRegistered` |
| 4 | 报名窗口外拒绝，返回 `REG_WINDOW_CLOSED` | `#registerBeforeWindowReturns409RegWindowClosed`、`#registerAfterDeadlineReturns409RegWindowClosed`、`#registerDeadlineExactlyAtNowReturns409RegWindowClosed` |
| 5 | 写事务第一步 `SELECT … FOR UPDATE` 锁 `lecture` 行 | 代码：`LectureService#register` 首条 SQL 为 `lockLectureById`（`LectureService.java:162`）；行为证据：`RegistrationConcurrencyTest#hundredThreadsCompeteForLastSeatOnlyOneWins`（若锁失效，100 个互异学号会各插一行） |
| 6 | 100 并发抢最后一个名额，成功数恰好 1 | `RegistrationConcurrencyTest#hundredThreadsCompeteForLastSeatOnlyOneWins` |
| 7 | 唯一键冲突映射为 `ALREADY_REGISTERED`，不抛 500 | `LectureRegisterControllerTest#duplicateKeyOnInsertReturns409AlreadyRegistered` |
| 8 | 写入 `first_entered_at = registered_at`，`source = direct` | `LectureRegisterControllerTest#registerSuccessReturns200AndWritesDirectRegistration` |

### FR-12 容量调整（故事 3.1，spec-3-1）

| AC | 验收标准 | 测试证据 |
| --- | --- | --- |
| 1 | 扩容即时补位，按候补顺序补至 `min(新容量, 原报名数 + 候补数)` | `CapacityAdjustmentServiceTest#expandWithWaitlistPromotesInQueueOrder` |
| 2 | 满员后未加入候补者不被自动补入 | `CapacityAdjustmentServiceTest#expandWithoutWaitlistOnlyChangesCapacity` |
| 3 | 缩容后报名数 = 新容量，超出者转入候补并收到通知 | `CapacityAdjustmentServiceTest#shrinkMovesLatestRegistrationsToFront` |
| 4 | 移出者排在现有候补之前，`cohort = front`、`sort_ts = first_entered_at` | `CapacityAdjustmentServiceTest#shrinkMovedRowsPrecedeExistingNormalWaitlist` |
| 5 | 缩容不产生空位、不触发补位 | `CapacityAdjustmentServiceTest#shrinkNotOverCapacityOnlyChangesCapacity`（断言通知数为 0） |
| 6 | 窗口为 [发布时间, 开始前 60 分钟]，越界返回 `CAPACITY_WINDOW_CLOSED` | `#resizeWithinWindowBoundarySucceeds`、`#resizeAfterCapacityWindowReturns409WithoutChanges`、`#resizeStartedLectureReturns409` |
| 7 | 写事务第一步锁 `lecture` 行 | `CapacityAdjustmentConcurrencyTest#twoConcurrentExpansionsPromoteOnlyOnce` |
| 8 | 扩容补位复用唯一入口 `promoteOne()` | 代码：`LectureService#resizeCapacity` 循环调用 `promoteOne`（`LectureService.java:318`）；评审记录见 spec-3-1 的 Review Triage Log 第 5、19 条 |
| 9 | 补位者收到站内通知（同事务） | `CapacityAdjustmentServiceTest#shrinkMovesLatestRegistrationsToFront`（断言通知行数与文案） |
| 10 | 固定 `Clock` 到开始前 61 / 59 分钟分别成功与拒绝 | `#resizeWithinWindowBoundarySucceeds`、`#resizeAfterCapacityWindowReturns409WithoutChanges` |
| 11 | `sort_ts` 读 `first_entered_at`，不查 `audit_log` | `CapacityAdjustmentServiceTest#shrinkMovesLatestRegistrationsToFront`；取舍见 decision-log D-005 |

## 四、已知断点与口径说明

1. **ADR-012 是追溯补录的。** 报名名单导出的两项实质取舍（近似快照、CSV 公式注入防护）在 2026-12-04 的 3-2 规格评审中已经确定，记录在 decision-log D-013 与 spec-3-2 的 Design Notes；ADR-012 于 2026-12-06 补写进 architecture.md，用词与决策内容未变，故它在 Git 历史中的出现晚于故事实现。补录解决的是「FR-13 在 architecture.md 中没有落点」这一断点，不改变任何代码。
2. **实现方式型 AC 用「代码 + 并发用例」共同证明。** 例如 FR-5 的 AC5、FR-12 的 AC7 断言的是「锁是事务第一条语句」，无法用黑盒用例直接观察，只能用并发用例的「恰好 1 行」间接证明。这一点在 spec 的 Design Notes 中已说明。
3. **测试运行在 H2（MODE=MySQL）而非真实 MySQL InnoDB。** 该偏离的取舍与代价见 decision-log D-016 与 `deferred-work.md`：行锁语义在 H2 上有近似，真实 InnoDB 的端到端并发未验证。
4. **前端无自动化测试。** 前端交互由手工验收覆盖，属已登记的取舍（D-010、deferred-work 的 VG1 项），不是遗漏。
5. **会话记录不入库。** Claude Code 的会话存于 `~/.claude/projects`，Trae 存于客户端本地，作为 decision-log 的原始依据而非仓库产物（见 README「AI 使用声明」）。
6. **交付后修订 4.1 不新增 FR。** 4.1 作为 FR-11（候补顺序审计）、FR-12（容量调整）、FR-13（报名名单导出）的管理端入口，展示全部讲座（含已结束）与 id，并预填三个操作 tab；原 14 条 FR 的覆盖关系不变。实现见 `spec-4-1`，测试见 `AdminLectureOverviewControllerTest`、`AdminLectureOverviewServiceTest` 与 `LectureMapperTest`。

## 五、复核方式

```bash
# 全量后端测试（H2 内存库，无需 MySQL）
cd lecture-waitlist-backend && mvn test

# 抽查某条 FR 的全部落点
grep -rn "FR-12" _bmad-output/planning-artifacts/epics/*/stories/
grep -rn "CapacityAdjustment" lecture-waitlist-backend/src/test/java/com/lecturewaitlist/
```
