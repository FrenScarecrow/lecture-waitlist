---
title: '3-2 报名名单导出'
type: 'feature'
created: '2026-12-04'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: '77a42656ac096a6c3de3dad3f121dd5d147ae0b7'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** FR-13 未实现：管理员无法一键导出名单，只能人工核对；导出的文件还需保证 Excel 直接打开中文不乱码，并能核对候补顺序。

**Approach:** 新增只读 `RegistrationExportService` 聚合报名/候补/用户数据，按已确认口径流式写出带 UTF-8 BOM 的 CSV；新增 `GET /api/admin/lectures/{id}/registrations.csv` 附件下载接口；`AdminHome.vue` 增加「报名名单导出」卡片。

## Boundaries & Constraints

**Always:**

- 只读：不加锁、不开事务（规则 2）；`/api/admin/**` 仅管理员（规则 14），学生 403、匿名 401。
- 响应：`Content-Type: text/csv;charset=UTF-8`、`Content-Disposition: attachment; filename="lecture-{id}-registrations.csv"`；正文首字节为 UTF-8 BOM（`EF BB BF`），随后表头与行，行分隔 `CRLF`。
- 导出范围：报名者 + 候补者合并名单；列固定为 `学号,姓名,状态,报名时间,候补顺序`，状态取 `报名` / `候补`；报名者在前按报名时间升序，候补者按读时顺序号升序在后；时间列一律 UTC→Asia/Shanghai、格式 `yyyy-MM-dd HH:mm:ss`（规则 7/15）。
- 字段转义：含 `,`、`"`、CR/LF 的字段用双引号包裹，内部 `"` 双写；空值输出空串；字段首字符为 `=`、`+`、`-`、`@` 时前置单引号 `'` 防 Excel 公式注入（先防注入，再按需加引号）。
- 数据与库一致：报名者取 `registration`，候补者取 `waitlist_entry`，学号/姓名经 `user` 表；候补顺序为读时队列位置（`(cohort, sort_ts, id)`），不落库（规则 12）。
- 讲座不存在 → 404 `NOT_FOUND`，且在写响应头前判定；无数据 → 200 + BOM + 表头。
- 前端用 `fetch` + `response.blob()` 下载，失败解析 `{code,message}` envelope 并提示；沿用 `AdminHome` 卡片样式。

**Never:**

- 不写任何业务行/审计；不改表结构或 Flyway 迁移；不做 3.1 容量调整、3.3 日志页。
- 不导出 `password_hash`、`role` 等敏感/无关列；不做分页、不做筛选参数。
- 不用内存拼接整表字符串；直接写 `OutputStream`。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 有报名无候补 | 讲座 3 名报名者 | 3 行，报名时间升序，候补顺序为空 | N/A |
| 有候补 | 报名 2 人 + 候补 3 人 | 报名行在前（状态=报名）；候补行按顺序号 1..3（状态=候补） | N/A |
| 空名单 | 讲座无报名、无候补 | 200，仅 BOM + 表头 | N/A |
| 特殊字符 | 姓名含逗号/引号/换行 | 双引号包裹、内部引号双写，Excel 列不串 | N/A |
| 讲座不存在 | id 不存在 | 不写响应体 | 404 `NOT_FOUND` |
| 已结束讲座 | `end_at < now` | 仍可导出（无窗口限制） | N/A |
| 越权 | 学生 / 匿名 | 不泄露数据 | 403 `FORBIDDEN` / 401 `UNAUTHORIZED` |

</frozen-after-approval>

## Code Map

- 新增 `.../service/RegistrationExportService.java` -- `assertLectureExists(id)`（`LectureMapper.findById`，空 → 404）+ `writeCsv(id, OutputStream)`：读 `registrationMapper.findByLectureOrdered`、`waitlistMapper.findByLectureOrdered`、`userMapper.findByIds`，按报名者（报名时间升序）→ 候补者（顺序号升序）排序并写 BOM/表头/行；CSV 转义与 Asia/Shanghai 格式化在本类内完成。
- `.../mapper/RegistrationMapper.java` + XML -- 新增 `findByLectureOrdered(lectureId)`：`WHERE lecture_id=? ORDER BY registered_at, id`。
- `.../controller/AdminController.java` -- 新增 `GET /lectures/{id}/registrations.csv`：先 `assertLectureExists` → 设响应头 → 调 `writeCsv(id, response.getOutputStream())`；不返回 envelope。
- `.../mapper/WaitlistMapper.java` 现有 `findByLectureOrdered`、`.../mapper/UserMapper.java` 现有 `findByIds`、`.../mapper/LectureMapper.java` 现有 `findById` -- 直接复用，不改。
- `src/views/AdminHome.vue` -- 新增「报名名单导出」卡片：讲座 id + 导出按钮；`fetch` 成功取 blob 下载，失败读 JSON envelope 提示。
- 测试：新增 `RegistrationExportServiceTest`（H2 + `cancelpromotion-schema.sql` + `usermapper-schema.sql`，覆盖矩阵/转义〔含公式注入前缀 `'`〕/时区/空名单/404）、`RegistrationExportControllerTest`（`@WebMvcTest(AdminController.class)`，校验 BOM 字节、响应头、200/404/403/401）、`RegistrationMapperTest` 增排序用例。

## Tasks & Acceptance

**Execution:**
- [x] `.../service/RegistrationExportService.java` -- 聚合数据、排序、CSV 转义与时区格式化、流式写出 -- FR-13 核心
- [x] `.../mapper/RegistrationMapper.java` + XML -- `findByLectureOrdered` -- 报名行读取
- [x] `.../controller/AdminController.java` -- `GET /lectures/{id}/registrations.csv` -- 管理员下载入口
- [x] 测试类 -- 服务矩阵、控制器字节/响应头契约、mapper 排序 -- 覆盖 I/O 矩阵
- [x] `AdminHome.vue` -- 导出卡片与 blob 下载 -- 管理员可一键导出

**Acceptance Criteria:**
- Given 管理员导出某讲座名单，when 下载完成，then 文件以 `EF BB BF` 开头、Excel 打开中文无乱码，字段与库内一致。
- Given 名单含候补者，when 导出，then 候补行的报名时间列为空，候补顺序列必须有值（按读时队列位置从 1 递增）。
- Given 姓名含逗号/引号/换行，when 导出，then 每行 CSV 列数不变、Excel 正确分列。
- Given 讲座不存在 / 学生访问 / 匿名访问，then 404 / 403 / 401。
- Given 管理员在页面输入讲座 id 并点击导出，when 成功，then 浏览器下载 CSV；失败时显示后端错误文案。

## Implementation Notes

- `RegistrationExportService.writeCsv` 依次只读 `RegistrationMapper.findByLectureOrdered`（`registered_at, id` 升序）、`WaitlistMapper.findByLectureOrdered`（`(cohort, sort_ts, id)` 与读时队列同口径）、`UserMapper.findByIds`，服务内再按同一口径显式排序，保证顺序确定；先写 `EF BB BF`，再用 `BufferedWriter` 逐行写表头/报名行/候补行，行分隔 `CRLF`，不拼整表字符串、不关闭响应流。
- 转义：空值 → 空串；首字符 `= + - @` 先前置 `'`，再对含 `,`、`"`、CR/LF 的字段加双引号并把内部 `"` 双写；时间列 `Instant` 经 `Asia/Shanghai` 格式化为 `yyyy-MM-dd HH:mm:ss`，候补行报名时间留空。
- `AdminController GET /lectures/{id}/registrations.csv` 先 `assertLectureExists`（404 在设置响应头前抛出）→ 设 `Content-Type: text/csv;charset=UTF-8`、`Cache-Control: no-store` 与 `Content-Disposition: attachment; filename="lecture-{id}-registrations.csv"` → 写 `response.getOutputStream()`；写流/取数失败且未提交时 `response.reset()` 后重抛，保证错误以 JSON envelope 返回；成功不返回 envelope。
- 既有 `@WebMvcTest(AdminController.class)` 的 `AuthSecurityTest`/`LectureControllerTest`/`WaitlistAuditControllerTest` 补 `@MockitoBean RegistrationExportService`。
- 前端 `AdminHome.vue` 新增「报名名单导出」卡片：讲座 id + 导出按钮，原生 `fetch` 取 `blob` 触发下载；失败解析 `{code,message}` envelope 并透传文案。
- 测试：`RegistrationExportServiceTest`(8，矩阵/转义/公式注入/时区/空名单/已结束讲座/404)、`RegistrationExportControllerTest`(5，BOM 字节/响应头/200/404/403/401/写流失败 reset)、`RegistrationMapperTest`(+1 排序)。
- 验证：后端 `mvn test` 234 tests、0 failures、0 errors、0 skipped；前端 `npm run build` 成功，产物写入后端 `static/`。

## Spec Change Log

## Review Triage Log

| # | 来源 | 位置 | 发现 | 判定 | 证据 / 处置 |
|---|------|------|------|------|-------------|
| 1 | blind-hunter | `AdminController.java` writeCsv 调用处 | 写流中断后全局异常仍尝试写 JSON，客户端可能得到截断 CSV | medium | 已确认：响应头在 `writeCsv` 前设置，异常由 `handleUnexpected` 兜底。patch：未提交时 `response.reset()` 后重抛 |
| 2 | edge-case-hunter | `AdminController.java` 设置响应头处 | 取数异常发生在响应头之后，500 envelope 带 attachment 头被当 CSV 下载 | medium | 与 #1 同根因。patch 合并处理 |
| 3 | edge-case-hunter | `AdminController.java` 设置响应头处 | 同上：应先取数再设头 | medium | 与 #2 同一问题；用 `reset()` 方案最小修复，不重构服务签名 |
| 4 | blind-hunter | `RegistrationExportService.sanitize` | 只覆盖 `= + - @`，漏 TAB/CR 触发字符 | low | 代码与用户批准的四个字符规则一致；用户名无应用内写入口，未证明可达。defer 记录 OWASP 扩展 |
| 5 | edge-case-hunter | `RegistrationExportService.sanitize` | TAB + `=` 可绕过公式注入防护 | low | 与 #4 同根因。defer |
| 6 | blind-hunter | `AdminController.java` 响应头 | 含学号/姓名的响应无 `Cache-Control: no-store` | low | 个人数据下载应禁缓存；patch 补一行响应头 |
| 7 | blind-hunter | `RegistrationExportService.writeCsv` | 报名/候补不去重，同一学生可出现两次且无测试固定 | false | Design Notes 已明确接受该近似快照取舍；I/O 矩阵未要求去重 |
| 8 | blind-hunter | `RegistrationExportService` 排序比较器 | 排序规则在 SQL 与 Java 双写，存在漂移风险 | low | spec Implementation Notes 明确服务内再排序以保证确定性；规则 12/13 固定口径，未演示漂移。拒绝 |
| 9 | blind-hunter | `assertLectureExists` / `writeCsv` | 丢弃 `Lecture`、存在 TOCTOU、4 次独立查询 | false | 无删除讲座接口，竞态不可达；分次只读查询是 spec 明示的取舍 |
| 10 | blind-hunter | `RegistrationExportService.writeCsv` | 列表与用户全量载入，不是真流式 | false | spec 仅禁止整表字符串拼接；按讲座规模需 join/排序，行仍直接写流 |
| 11 | blind-hunter | `V1__schema.sql` registration 索引 | 缺 `(lecture_id, registered_at)` 复合索引 | low | spec Never 禁止改表结构/迁移；单讲座名单规模小。拒绝 |
| 12 | blind-hunter | `RegistrationExportControllerTest` | 缺非数字 id、越权无 CSV 字节、写流异常用例 | false | 非数字 id 已由 `GlobalExceptionHandler` 映射 400；403/401 断言 JSON envelope 即证明无 CSV 数据；写流异常并入 #1 patch |
| 13 | blind-hunter | `RegistrationExportServiceTest` | 缺 `\r`、同学生双表、promoted、候补 id 兜底用例 | low | 矩阵"换行"由 `\n` 覆盖；promoted 不影响导出列；候补排序有 `WaitlistMapper` 同口径测试。拒绝 |
| 14 | blind-hunter | `AdminHome.vue` 下载释放 | `URL.revokeObjectURL` 紧跟 `click()` 同步执行，可能取消下载 | low | 部分浏览器需延迟释放；patch 延迟释放 |
| 15 | blind-hunter | `AdminHome.vue` 文件名 | 前端硬编码下载名，忽略 `Content-Disposition` | false | 文件名由 spec 固定且前后端一致；解析响应头增加复杂度 |
| 16 | blind-hunter | `AdminHome.vue` 请求方式 | 裸 `fetch` 绕过 `request()` | false | spec 明确要求 `fetch` + `blob()`；失败已解析 envelope 文案 |
| 17 | blind-hunter | `AdminHome.vue` 交互反馈 | 无成功提示、修改 id 不清错误 | low | 下载本身即反馈；错误在下次点击开始时清空。拒绝 |
| 18 | blind-hunter | `epic-3-context.md` CSV 字段 | 字段清单缺"状态"，与 spec 不一致 | false | 原文为"字段含…"，非穷举；spec 的 5 列已获用户确认 |
| 19 | blind-hunter | `sprint-status.yaml` 约束 6 | 约束 6 与 2-4 已 done 矛盾 | false | 该约束为用户在 3.1 暂缓时明确要求写入，状态已知，非本故事引入 |
| 20 | blind-hunter | `sprint-status.yaml` 3-2 | 仍为 in-progress，应为 review | false | step-05 会按 sync-sprint-status 更新为 review；评审时点尚未执行 |
| 21 | blind-hunter | spec Verification 测试数 | 205/233/254 三个数字矛盾 | false | `mvn test` 实测 233；254 含 `@TestConfiguration` 计数；205 为计划时预期；且规则禁止通过改 spec 修复 |
| 22 | verification-gap | `AdminHome.vue` 导出流程 | 前端导出流程无自动化验证 | medium | 仓库无前端测试框架，deferred-work D-010 已定范围外；defer 新条目 |
| 23 | edge-case-hunter | `AdminHome.vue` 下载释放 | `revokeObjectURL` 同步释放 | low | 与 #14 同根因；patch 合并 |
| 24 | blind-hunter | `deferred-work.md` H2 schema 条目 | 漂移消费者清单未含新增测试类 | low | 本次新增 `RegistrationExportServiceTest` 使用手写 schema；patch 补类名 |
| 25 | blind-hunter | `RegistrationExportService.sanitize` | 前导空格 + `=` 可能绕过 | low | 与 #4 同根因；未证明 Excel 会把前导空格当公式。defer |

## Design Notes

- **为什么先判存在再写**：CSV 直接写响应流，一旦开始写就无法再返回 JSON 错误；`assertLectureExists` 在设响应头前抛 404，保证统一 envelope。
- **为什么用读时队列位置作候补顺序**：与 `findByLectureOrdered` 的 `(cohort, sort_ts, id)` 同口径，不新增落库字段（规则 12）。
- **为什么时间转 Asia/Shanghai**：CSV 是展示层产物；规则 7/15 要求展示层转本地时区。
- **导出是近似快照（接受的取舍）**：该接口按规则 2 不加事务，依次跨 `registration`、`waitlist_entry`、`user` 三次只读查询；极端并发下（导出期间发生报名/取消/补位/清空/容量调整）可能出现跨表不一致，例如同一学生同时出现在报名行与候补行、或报名数与候补数之和与某一时刻不完全对应。CSV 用于人工核对与线下沟通，不承担强一致对账职责；如需严格快照，应改为只读事务或单条 UNION 查询，本次不做。

## Verification

**Commands:**
- `cd lecture-waitlist-backend && mvn test` -- expected: 新增导出用例全绿，既有 205 tests 不回归
- `cd lecture-waitlist-front && npm run build` -- expected: 构建成功且产物落入后端 `static/`

**Manual checks (if no CLI):**
- 浏览器登录管理员，输入讲座 id 导出；用 Excel 打开，确认中文、列、候补顺序均正确；学生账号调用接口返回 403。
