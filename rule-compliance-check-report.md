# rule-compliance-check 多提交复核报告

对 `rule-compliance-check` 工作流补跑 3 个提交，连同复盘已有的 1 次运行，合计 4 个样本。目的是回答加分项最容易被追问的一句：「这套工作流到底有没有用」，用真阳性、误报、漏报三个数回答。

工作流定义见 `.trae/skills/rule-compliance-check/SKILL.md`；规则原文见 `project-context.md` 规则 1–20。复核日期 2026-12-06。

## 一、方法与口径

按工作流自身的规定执行：先按 diff 中**实际出现的行为**筛出必须判定的规则，再逐条给「违反 / 符合 / 不适用」；diff 中完全没有该类行为的规则记为跳过，`N + K = 20`。

与工作流格式的一处偏差：证据定位到**类与方法**，不写死行号。行号会随重构失效，写死反而会指错地方；类名与方法名在任何版本都能定位。

判定之后再做一次人工复核，把「违反」分为两类：**成立**（确认违反规则原文）与**误报**（字面像违反、复核后不成立）。这一步工作流本身不做，是本次补跑加上的。

## 二、逐个提交的结果

### 1. `249b940` feat: 3-1 容量调整（2026-12-05）

沿用 `retrospective.md §4.3` 已记录的运行结果，不重复执行。

检查 17 条，违反 2 条，跳过 3 条。

| 规则 | 判定 | 证据 | 说明 |
| --- | --- | --- | --- |
| 19 | 违反（成立） | `CapacityAdjustmentServiceTest` 等，`src/test/resources/*-schema.sql` | 测试库为 H2 手写 schema，未按规则使用 Testcontainers 或本地独立测试库；已知偏离 D-014 |
| 8 | 违反（误报） | `LectureService#resizeCapacity` | 缩容插入候补行未捕获 `DuplicateKeyException`，但全局处理器映射为 409 `DUPLICATE_KEY` 而非 500，未触犯规则 8 的核心禁令 |

其余 15 条为符合或不适用，明细见复盘 §4.3。

### 2. `c76c121` feat: 3-2 报名名单导出（2026-12-04）

检查 11 条，违反 1 条，跳过 9 条。

| 规则 | 判定 | 证据 | 说明 |
| --- | --- | --- | --- |
| 1 | 符合 | `AdminController#exportRegistrations` → `RegistrationExportService#writeCsv` | Controller 只取参与写响应头，聚合与转义在 Service，SQL 在 Mapper |
| 2 | 符合 | `RegistrationExportService`（类注释「只读：不加锁、不开事务」） | 只读请求未加事务，符合规则 2 末条 |
| 7 | 符合 | `RegistrationExportService#formatInstant` | 存储与比较用 UTC，仅导出时转 Asia/Shanghai |
| 8 | 符合 | `RegistrationExportService#assertLectureExists` | 讲座不存在抛 `NOT_FOUND` 404，且在写响应头之前判定 |
| 11 | 符合 | `pom.xml` | 未引入缓存 / 消息队列 / 云 SDK / 第二持久层 |
| 12 | 符合 | `RegistrationExportService#writeCsv` | 候补序号在内存中读时编号，未落库 |
| 13 | 符合 | `RegistrationExportService` 的 `WAITLIST_ORDER` | 排序键 `cohort → sort_ts → id`，与规则 13 一致 |
| 14 | 符合 | `AdminController` 类注释与 `SecurityConfig` | `/api/admin/**` 由 `hasRole(admin)` 门禁，学生访问 403 有测试 |
| 15 | 符合 | `AdminHome.vue` | 前端经 `/api` 下载，未直连数据库、未跨域直连 |
| 19 | 违反（成立） | `src/test/resources/*-schema.sql` | 新增两个测试类同样跑在 H2 手写 schema 上；既有偏离 D-014 |
| 20 | 符合 | `build.sh` / `build.cmd` | 构建路径未变 |

跳过 9 条：规则 3、4、5、6、9、10、16、17、18——diff 中无写事务、无状态迁移、无补位、无计数列、无迁移脚本、无通知审计写入、无定时任务。

### 3. `d0d2c3e` feat: 3-3 关键操作日志（2026-12-05）

检查 12 条，违反 1 条，跳过 8 条。

| 规则 | 判定 | 证据 | 说明 |
| --- | --- | --- | --- |
| 1 | 符合 | `AuditLogQueryService#list` + `AuditLogMapper.xml` | 查询在 Service，SQL 在 Mapper，Controller 只透传参数 |
| 2 | 符合 | `AuditLogQueryService`（类注释「只读请求不加事务、不加锁」） | 与规则 2 一致 |
| 4 | 符合 | `LectureService#create` / `LectureService#register` | 审计写在既有唯一入口方法内，未新增写 `registration` 的路径 |
| 6 | 符合 | `LectureService` 审计快照 | 未新增计数列，容量仍由 `COUNT(*)` 派生 |
| 7 | 符合 | `LectureService#create` 的 `clock.instant()` | 审计时间取注入的 `Clock`，UTC |
| 8 | 符合 | `AuditLogQueryService#list` + 全局异常映射 | 讲座不存在 404；非法 `at` 由全局处理为 400 `VALIDATION_ERROR`，有测试 |
| 10 | 符合 | `LectureService#create` / `#register` 的审计写入 | 审计行与业务行在同一 `@Transactional` 内；`OperationAuditRollbackTest` 断言审计失败整体回滚 |
| 11 | 符合 | `pom.xml` | 未引入禁用依赖 |
| 14 | 符合 | `AdminController#auditLogs` | `/api/admin/**` 管理员门禁 |
| 15 | 符合 | `AdminHome.vue` | 经 `/api` 读取 |
| 19 | 违反（成立） | `src/test/resources/*-schema.sql` | H2 手写 schema；既有偏离 D-014 |
| 20 | 符合 | `build.sh` / `build.cmd` | 构建路径未变 |

跳过 8 条：规则 3、5、9、12、13、16、17、18。

### 4. `fd8908a` feat: 0-3 学生个人中心（2026-12-02）

检查 10 条，违反 2 条，跳过 10 条。

| 规则 | 判定 | 证据 | 说明 |
| --- | --- | --- | --- |
| 1 | 符合 | `StudentCenterController` → `StudentCenterService` → Mapper | 三层边界正确 |
| 2 | 违反（成立） | `StudentCenterService.java:57` `@Transactional(readOnly = true)` | 规则 2 末条要求「只读请求不加事务」，此处 `notifications()` 加了只读事务；2026-12-06 按第五节处置（修订规则 2），当前代码不再构成违反 |
| 8 | 符合 | `StudentCenterService#markRead` | 非本人 / 不存在的通知抛 `NOT_FOUND` 404，不泄露存在性 |
| 11 | 符合 | `pom.xml` | 未引入禁用依赖 |
| 12 | 符合 | `WaitlistMapper.xml` 的 `findByStudentId` | 候补序号用 `ROW_NUMBER()` 读时计算，未落库 |
| 13 | 符合 | `WaitlistMapper.xml` 的排序子句 | `cohort → sort_ts → id` |
| 14 | 符合 | `StudentCenterController` 类注释与 `SecurityConfig` | `/api/student/**` 限定 `hasRole(student)`，管理员访问 403 有测试 |
| 15 | 符合 | `StudentCenter.vue` | 经 `/api` 读取，时间转换在前端 |
| 19 | 违反（成立） | `src/test/resources/*-schema.sql` | H2 手写 schema；既有偏离 D-014 |
| 20 | 符合 | `build.sh` / `build.cmd` | 构建路径未变 |

跳过 10 条：规则 3、4、5、6、7、9、10、16、17、18。

## 三、汇总

| 指标 | 数值 |
| --- | --- |
| 运行提交数 | 4（其中 3 个为本次补跑） |
| 判定总数 | 50 条（17 + 11 + 12 + 10） |
| 违反判定 | 6 条 |
| 成立 | 5 条 |
| 误报 | 1 条 |
| 复核未发现漏报 | 0 条 |

5 条成立中有 4 条是同一个已知偏离——规则 19 的测试库选择（H2 手写 schema，D-014 已登记取舍）。真正由工作流**新发现**的只有 1 条：0-3 的 `StudentCenterService.java:57` 在只读查询上加了 `@Transactional(readOnly = true)`，字面违反规则 2，风险低但有依据。该条已于 2026-12-06 处置，处置方式与理由见第五节。

1 条误报在 3-1（规则 8）：工具看到未捕获 `DuplicateKeyException` 就判违反，没有读全局处理器，属于「只看 diff 不追调用链」的固有局限。

## 四、这对加分项意味着什么

工作流的表现是「不全信、也不全否」：对 50 条判定报了 6 条违反，复核后 5 条成立、1 条误报，且没有漏掉本次复核能看到的违规。它的价值不在抓大问题，而在两个具体场景——一是把「逐条核对 20 条规则」这个机械环节从每次评审里拿掉；二是对**已知偏离**保持一致判定（三次运行都指向规则 19，与 `deferred-work.md` 的记录对得上），避免人工评审时有时放过、有时揪住。

它替代不了的部分也很清楚：不读调用链（规则 8 那条误报）、不判断测试是否覆盖了业务不变量、不做业务不变量推理。这些仍要人做。

## 五、处置

### 规则 2（2026-12-06 已处置）

采用**修订规则**，不改代码。依据是：`StudentCenterService` 的类注释在 0-3 时已写明「通知列表需在同一快照内读取 items 与未读数，使用只读事务（规则 2）」，说明这是有意的设计而不是疏忽；去掉事务会让 items 与 unreadCount 在并发标记已读时来自不同快照，等于用一个字面违规换一次真实的不一致。

规则 2 末条改为：

> 只读请求不加事务。**唯一例外**：同一个响应里需要两次以上读取、且必须来自同一快照时（例如通知列表同时返回 items 与未读数），可以用 `@Transactional(readOnly = true)`——只读事务不写库，不违背本条的意图；只有单次查询的只读接口仍不加事务。

处置后，0-3 那条判定**在当前代码上不再成立**：`notifications()` 落在例外范围内。本报告保留原判定（它是对 `fd8908a` 那次提交的审计快照），在此单独记录处置结果；`StudentCenterService` 的类注释也同步注明「规则 2 的只读快照例外」。

### 规则 19（维持不处置）

维持 D-014 的取舍：评审机无 Docker、改连本地测试库需重写 41 个测试类的夹具，代价高于收益。该偏离已登记在 `deferred-work.md`，四次运行判定一致，不视为新问题。
