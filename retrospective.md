# 项目复盘

本文件记录讲座报名与候补系统在四周开发后的度量与实验结论。按课程要求包含：度量表、实验 A 的结论、实验 B 的影响分析。

## 一、实验 A：规划深度对照实验

### 1.1 实验设计

同一操作者、同一台机器、同一模型（DeepSeek V4.1 Flash），同一天完成两条难度相当的故事。

实验组 X 为故事 3.1「容量调整」，走完整 BMAD 路径：PRD、architecture 与 ADR、project-context、故事卡一并交给构建流程，经规格确认、实现、三层评审后收口。

对照组 Y 为组内新增需求「报名转让」，在干净会话中仅凭一段业务描述实现，不提供 PRD、架构文档、project-context 或故事卡。

难度相当的判断依据：两者都在 `lecture` 行锁保护下修改报名集合；都必须在同一事务内写通知与审计；都存在真实的并发冲突点（X 为扩容与并发报名争同一空位，Y 为受让方并发报名撞唯一约束）；都不新增表或迁移。

### 1.2 度量表

| 指标 | X（3.1 容量调整） | Y（报名转让） |
| --- | --- | --- |
| 平均单故事会话轮数 | 1 | 1 |
| 代码评审首轮通过率 | 不通过（3 条需修，全部 low） | 不通过（5 条需修，其中 3 条 medium） |
| 违反 project-context 的次数 | 0 | 2（规则 4 写路径白名单、规则 8 错误码表） |
| 与 ADR 冲突的实现次数 | 0 | 1（ADR-004 数据模型：`source` 枚举仅定义 direct/promoted） |
| 返工故事数 | 0 | 不适用（对照组代码未合并） |

补充数据：X 耗时约 54 分钟，人工介入 1 次；Y 实现阶段 10 分 15 秒，人工介入 0 次。X 评审共 23 条发现、接受 3 条；Y 评审共 18 条发现、接受 5 条、另 3 条 deferred。

### 1.3 结论：三个问题

**两条路径的五项指标差多少。** 会话轮数相同，首轮通过率相同（都未通过）。真正的差异在缺陷的严重度分布：X 接受的 3 条全部是 low（无障碍标记、两处测试补漏）；Y 接受的 5 条中有 3 条 medium，且性质一致——转让这条写路径没有任何能证明其正确性的测试：受让人报名时间语义无断言、事务回滚无用例、并发无验证。此外 Y 违反了两条 project-context 规则和一处数据模型约定，X 为零。

**差异主要来自哪一类上下文。** 主要来自项目规约。Y 的问题集中体现为「不知道该遵守什么」而不是「不会写」：它实现了锁行、同事务、通知与审计，这些从现有代码里能模仿到；但它不知道 `registration` 表的写路径存在白名单（规则 4），于是直接写了第七条路径；也不知道错误码必须落在约定表内（规则 8），于是自造了四个新错误码。需求类上下文的差异体现在测试的针对性上——X 有验收标准，测试按 AC 逐条写；Y 自拟测试，覆盖面看着完整，实际避开了时间语义、回滚和并发这三个最容易出错的点。架构类差异只有一处，即 `source` 枚举未同步，影响最小。

**差异乘以 12 个故事是否抵得上规划的投入。** 按本项目的投入方式，规划成本主要是一次性的固定成本（简报、PRD、架构、20 条规则、故事拆分），单故事增量很小。单条故事上，Y 比 X 少花约 44 分钟，但多出 3 条 medium 缺陷和 2 处规则偏离；若每条 medium 修复按 20–30 分钟估算，加上规则同步与返工，Y 的实际总成本高于 X。把这一差距乘以 12 条故事，规划在本项目条件下净收益为正。

但需要明确：这个结论基于每组各一条故事、无随机化，只能作为本项目条件下的判断，不能推广为一般规律。真正可靠的收益不是工时，而是缺陷的类型——规划拦住的是「不一致」和「缺少证据」这类问题，而不是「写不出来」。

### 1.4 已知局限

1. 代码注释中残留大量「规则 n」「ADR-00n」引用（48 个 Java 文件中有 41 个、共 113 行）。Y 组在阅读现有代码时会获得一部分隐性上下文，测出的差距是保守下限。
2. Y 组在 X 组完成后启动，代码库已包含 3.1 的实现。Y 可从中吸收实现模式（例如锁序与事务结构），该偏差方向同样使结论偏保守。
3. Y 组的提示词比预定方案多出三条业务补充：双方通知、记录操作日志、写测试。这三条本应通过 ADR-009 与 project-context 获得，实际由自然语言直接提供，削弱了「无上游产物」的纯度，使 Y 的起点优于设计初始值。
4. Y 组评审因无故事卡跳过验收层，实际评审强度低于 X 组，该差异使 Y 的首轮通过率偏高。
5. Y 组通过指令与工作范围约束排除上游产物，未采用物理隔离，并以会话记录与代码改动范围作为核验依据。
6. 每组样本量为 1，无随机化与重复实验，结论仅适用于本项目条件。

## 二、实验 B：变更影响分析

按课程安排，第 3 周应接收一条变更需求并于当天提交影响分析。本组在收到课程通知后，**任课老师后续确认实验 B 无需执行**（2026-12-05 确认），因此本节不提交影响分析。

为避免仓库中留存未完成的分析草稿造成误读，相关临时提案已删除，正文不涉及变更内容。

## 三、项目整体度量

### 3.1 交付规模

15 个故事（12 业务 + 3 支撑）全部完成；后端 50 个 Java 源文件、42 个测试类、275 个测试方法（统计口径：`src/test/java` 下带 `@Test` 的方法数，与 `mvn test` 的 Tests run 合计一致；不含实验 A 对照组分支的两个测试类）；前端 3 个视图；仓库共 90 余次提交（截至 2026-12-06 收尾），其中 `sprint-status.yaml` 单独提交 46 次，构成过程证据。

复核命令：`grep -rE '^\s*@Test\b' lecture-waitlist-backend/src/test/java | wc -l`（测试方法数）、`git log --oneline | wc -l`（提交数）、`git log --oneline -- _bmad-output/implementation-artifacts/sprint-status.yaml | wc -l`（状态提交数）。这些数字会随代码与提交继续变化，引用时以命令输出为准。

### 3.2 NFR 与测试证据的对应

| NFR | 指标 | 证据 |
| --- | --- | --- |
| NFR-1 并发正确性 | 并发争抢最后一个名额时只有一人成功；有效报名数不超过容量 | `RegistrationConcurrencyTest#hundredThreadsCompeteForLastSeatOnlyOneWins`（百线程抢一个名额）；`CancelPromotionConcurrencyTest#twoConcurrentTriggersForSameSlotPromoteExactlyOnce`（同一空位并发触发只补一次）；`CapacityAdjustmentConcurrencyTest#twoConcurrentExpansionsPromoteOnlyOnce`（并发扩容不超补） |
| NFR-2 补位正确性 | 按候补顺序补位、同一空位只补一人、重复触发不二次补位、可审计还原 | `PromotionIdempotencyServiceTest#duplicateTriggerOfSameSlotPromotesOnlyOnce`、`#orphanHeadIsDeletedAndNextCandidatePromoted`；`PromotionAtomicConsumeTest#atomicConsumeZeroRowsDoesNotInsertPromotedRegistration`；`CancelPromotionServiceTest#promoteOrdersBySortTsWithinCohort`、`#promoteBreaksSortTsTiesById`；`WaitlistAuditRoundTripTest#promoteWrittenBeforeJsonRemovesPromotedWaitlistRow`、`#resizeShrinkWrittenMovedJsonRoundTripsThroughReplay` |
| NFR-3 补位时延 | 取消事务提交即完成补位，不依赖后台任务 | `CancelPromotionServiceTest#cancelWithWaitlistPromotesHeadAndWritesNotificationAndAudit`：一次取消调用内同时断言报名行变更、通知与审计写入，补位与取消在同一事务内完成 |
| NFR-4 部署与环境 | 单机部署、零外部依赖、一条命令启动 | `StartupHealthTest#productionContextStartsAndReportsUp`：完整生产上下文在无任何外部服务的条件下启动并报告 `UP`；`SchedulingWiringTest#productionContextRegistersWaitlistClearTask`：定时任务随上下文自动注册；`ScaffoldSmokeTest`：统一 envelope 与 seed 账号；真实部署路径（MySQL + 一条命令构建启动）由 README「构建」「启动」与「验收路径」5 步覆盖 |

### 3.3 过程数据

规划产物（简报、PRD、架构、20 条规则、史诗拆分）集中在第 1 周完成，此后每条故事的增量输入只有故事卡与既有文档。评审在每个故事内闭环：首轮均未一次通过，逐条处置记录在各 spec 的 Review Triage Log 中，判定标准为「是否影响可验收性、是否可运行时触发」，不满足其一即判误报或范围外。

决策日志共 16 条，其中否决 8 条、实质修改 6 条、接受偏离 1 条（D-016）、选题 1 条，全部指向具体 FR/NFR/ADR。

## 四、加分项：自定义规则检查工作流

### 4.1 动机

项目有 20 条 project-context 强制规则，每次代码评审都要让智能体重读规则再逐条对照。这一步重复性高、上下文开销大，且依赖智能体自觉，容易漏检——评审时仍会出现「代码看着没问题、但某条规则其实没被满足」的情况，需要人工补查。

### 4.2 实现

用 bmb 模块的 `bmad-workflow-builder` 构建 `rule-compliance-check` 工作流，产物为单个 `SKILL.md`（73 行、1600 tokens，无外部脚本），位于 `.trae/skills/rule-compliance-check/`。触发词为「检查规则符合性」，输入为一段 diff 或文件路径，输出固定四列表格（规则｜判定｜证据｜说明）加汇总行。判定只有「违反 / 符合 / 不适用」三值，证据必须落到 `文件:行`，且不修改代码、不给修复建议。

筛选逻辑经过一次修正：初版按「文件类型是否出现」决定跳过，试跑时漏判了规则 14（新增端点）与规则 19（新增测试），改为按「行为是否出现」筛选——新增端点必判规则 14、新增测试必判 19、改前端必判 15、出现写行为必判 6/9/18。

### 4.3 实际效果

对 3-1 提交（`249b940`）运行，17 条规则入表、3 条跳过，报出 2 条违反：

- 规则 19（测试数据库）：判定成立。项目实际使用 H2 内存库与手写 schema，未按规则使用 Testcontainers 或本地独立测试库，与 `deferred-work.md` 中已记录的缺口一致，说明工具判定与人工记录可对齐。该偏离的取舍记录为 D-016。
- 规则 8（错误码）：判定不成立。缩容插入候补行时虽未捕获 `DuplicateKeyException`，但全局处理器将其映射为 409 `DUPLICATE_KEY` 而非 500，未触犯规则 8 的核心禁令；且该路径在报名与候补互斥不变量下不可达。

即：对已知存在一处偏离的提交，工作流检出 1 条真、1 条假，无误报新问题、无漏报已知问题。

在此基础上又补跑了 3 个提交（3-2 导出、3-3 日志、0-3 学生中心），逐条判定见 `rule-compliance-check-report.md`。四个样本合计 50 条判定、6 条违反：成立 5 条（其中 4 条是同一已知偏离，即规则 19 的测试库选择）、误报 1 条（3-1 的规则 8，工具未追全局处理器）、复核未发现漏报。补跑另发现 1 条此前没有记录的偏差：0-3 的 `notifications()` 在只读查询上加了 `@Transactional(readOnly = true)`，字面违反规则 2，风险低，处置建议见报告第五节。

### 4.4 能力边界

工作流只对照规则原文与 diff，不做业务不变量推理，因此会把「代码不可达但字面违规」的路径报出来（规则 8 那一条即属此类）；也无法发现测试覆盖不足、事务回滚缺失这类不体现在 diff 形态上的问题。它替代的是评审中「逐条核对规则」这个机械环节，不替代设计判断。
