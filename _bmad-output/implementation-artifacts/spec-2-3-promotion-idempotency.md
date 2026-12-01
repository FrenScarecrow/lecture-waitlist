---
title: '2-3 补位幂等与重复触发防护'
type: 'feature'
created: '2026-12-01'
status: 'done'
route: 'dispatch'
review_loop_iteration: 0
context:
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/architecture.md'
  - '{project-root}/_bmad-output/planning-artifacts/architecture/architecture-lecture-waitlist-2026-11-22/project-context.md'
baseline_commit: 5a87dfde35ad0c8a4e3a18bf71fff8a629a1bcef
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 2-2 的 `promoteOne()` 每次调用都补一人，没有「确有 1 个空位」的守卫，同一空位被重复触发（重试、重复请求、扩容重放）会二次补位、超容量。2-2 之前遗留「已报名且仍在候补」的孤儿行若在队首，补位 `INSERT registration` 撞 `UNIQUE(lecture_id, student_id)`，取消整体回滚、队首永久卡住；取消者本人是队首时取消后被立即补回、取消失效。

**Approach:** `promoteOne()` 加「无空位即返回」的幂等守卫（锁内 `COUNT(registration) ≥ capacity` 则不取向、不写行），每次仍只补 1 人；孤儿行运行期自愈：队首已报名时删该脏候补行并取下一位，`cancelRegistration()` 删报名后同步删取消者自己的脏候补行，避免自补。补位保持取队首 + 原子消费 + `promoted` 报名 + 通知/审计同事务。

## Boundaries & Constraints

**Always:**

- 写事务第一步 `SELECT … FOR UPDATE` 锁 `lecture` 行（规则 3/17）；`promoteOne()` 不加 `@Transactional`，须由已持锁事务调用，3-1 复用（规则 5）。
- 幂等守卫先于取向：`countByLecture(lectureId) >= capacity` 返回 `false`，不消费、不写任何行。
- 每次调用最多补 1 人；调用方按释放的空位数各调一次（取消 = 1 次）；`DELETE … WHERE id=? AND lecture_id=?` 影响行数 ≠ 1 时返回 `false`（规则 18）。
- 孤儿自愈：队首 `studentId` 已有 registration 时，删除该 waitlist 行（影响行数 ≠ 1 → 返回 `false`）后继续取新队首。
- `cancelRegistration()` 删报名行后、补位前，删除取消者自己的 waitlist 行（互斥不变量：同讲座同一学生不能既报名又候补）。
- 成功补位写 1 条 `registration(source='promoted', first_entered_at=候补行 sort_ts)` + 1 条补位通知 + 1 条 `action='promote'` 审计，同事务（规则 10/ADR-006/009）。
- 队首排序键 `(cohort, sort_ts, id)` 不变；时间一律 UTC、经注入 `Clock`（规则 7/19）。

**Never:**

- 不新增 Flyway 迁移、不改 V1/V2 与 `uq_registration`/`uq_waitlist`（规则 9 兜底）。
- 不新增错误码；`DuplicateKeyException` 保持全局 409 兜底；孤儿清理不写通知/审计。
- 不改前端、Controller/API 契约与 `joinWaitlist()`。
- 不实现 3-1 扩容、2-4 退出/截止清空、2-5 审计查询。

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|--------------|---------------------------|----------------|
| 空位存在、队首正常 | `COUNT < capacity`，队首未报名 | 消费队首 → promoted 报名 + 通知 + promote 审计各 1 条，返回 `true` | N/A |
| 重复触发同一空位 | 空位已补（`COUNT = capacity`） | 返回 `false`；不消费、不写报名/通知/审计 | 幂等守卫 |
| 孤儿队首 | 队首已报名且仍在候补 | 删脏候补行 → 取下一位补入；取消成功 | 唯一约束不可达 |
| 取消者本人是孤儿队首 | 取消者有 registration + waitlist | 删其脏候补行 → 不补回本人 → 补下一位 | 互斥不变量 |
| 无候补 / 原子消费 0 行 | 队列空 / 队首已被消费 | 返回 `false`，不 `INSERT` | 规则 18 |
| 多空位同时释放 | N 个取消并发 / N 个候补 | 按 `(cohort, sort_ts, id)` 补 N 人，无重无漏，N 条审计 + N 条通知 | N/A |

</frozen-after-approval>

## Code Map

- `.../service/LectureService.java` -- `promoteOne()`（255-329）加空位守卫与孤儿循环；`cancelRegistration()`（188-240）删报名后清理取消者候补行再补位；更新 javadoc。
- `.../mapper/WaitlistMapper.java` + `mapper/WaitlistMapper.xml` -- 新增 `deleteByLectureAndStudent(lectureId, studentId)` 返回影响行数；复用 `selectHeadForUpdate`/`deleteByIdAndLecture`。
- `.../mapper/RegistrationMapper.java` + XML -- 复用 `countByLecture`/`countByLectureAndStudent`，不改。
- `.../common/GlobalExceptionHandler.java` -- 不改，`DuplicateKeyException` 409 兜底保留。
- 既有测试语义不变，仅确认通过：`CancelPromotionServiceTest`、`PromotionAtomicConsumeTest`、`CancelPromotionRollbackTest`、各 `@WebMvcTest` 切片（mock 接口新增方法无需改动）。
- 新增 `.../PromotionIdempotencyServiceTest.java`：@SpringBootTest + H2 MODE=MySQL + 真实 Mapper + `@Sql("/cancelpromotion-schema.sql")`；`.../CancelPromotionConcurrencyTest.java` 增 3 并发取消用例；`.../WaitlistMapperTest.java` 增 `deleteByLectureAndStudent` 用例。
- 前端 `src/views/StudentHome.vue` -- 不改。

## Tasks & Acceptance

**Execution:**

- [x] `.../service/LectureService.java` -- `promoteOne()` 加空位守卫与孤儿自愈循环；`cancelRegistration()` 补位前删除取消者候补行 -- 幂等加固 + 不双占
- [x] `.../mapper/WaitlistMapper.java` + `mapper/WaitlistMapper.xml` -- 新增 `deleteByLectureAndStudent`（返回影响行数）-- 取消时清理脏行
- [x] `.../PromotionIdempotencyServiceTest.java` -- 覆盖 I/O 矩阵、孤儿队首/取消者孤儿、重复触发、多空位顺序、promoted 记录↔promote 审计↔通知 1:1、唯一约束拒绝重复行 -- 服务集成验证
- [x] `.../CancelPromotionConcurrencyTest.java` -- 3 个并发取消 + 3 个候补：恰补 3 人、顺序正确、各 3 条审计/通知 -- NFR-2/规则 19
- [x] `.../WaitlistMapperTest.java` -- `deleteByLectureAndStudent` 影响行数与 `lecture_id` 守卫用例 -- Mapper 切片

**Acceptance Criteria:**

- Given `COUNT < capacity` 且队首未报名，when `promoteOne()`，then 消费队首并写 promoted 报名/通知/审计各 1 条，返回 `true`。
- Given 单一空位被重复触发两次（模拟重试），when 完成，then 仅 1 条补位记录、仅 1 位候补者被补入，第二次返回 `false`（规则 19）。
- Given 3 个取消并发且恰有 3 个候补，when 全部完成，then 3 人按 `(cohort, sort_ts, id)` 补入，3 条 promote 审计 + 3 条通知，无重无漏。
- Given 队首是孤儿行，when 取消触发补位，then 取消成功、无 409 `DUPLICATE_KEY`、下一名候补被补入。
- Given 取消者本人是孤儿队首，when 取消，then 取消者不被立即补回。
- Given 原子消费影响行数为 0，when 补位，then 不 `INSERT registration`、返回 `false`（规则 18）。
- Given 核查代码与迁移，when 检查，then `promoteOne()` 仍是唯一补位入口、守卫在讲座行锁内、`uq_registration`/`uq_waitlist` 未改动。

## Implementation Notes

- 实现完成，5 项任务全绿。`promoteOne()` 锁内先做幂等守卫（`registrationMapper.countByLecture(lectureId) >= lecture.getCapacity()` → `false`，不取向、不消费、不写行），再循环取队首；队首学生已有 `registration`（孤儿脏行）时删除该候补行（影响行数 ≠ 1 → `false`）后继续取新队首；每次调用仍最多补 1 人，成功路径写 promoted 报名 + 通知 + promote 审计（同事务，未改）。
- `cancelRegistration()` 删报名行后、补位前调用新增的 `waitlistMapper.deleteByLectureAndStudent(lectureId, studentId)` 清理取消者自己的脏候补行（影响行数 0 = 无脏行，属正常；不写通知/审计），避免取消者作为队首被立即补回。
- `WaitlistMapper` 新增 `deleteByLectureAndStudent`（XML 精确匹配 `lecture_id + student_id`，返回影响行数）；`RegistrationMapper`、Flyway 迁移、Controller/API、`joinWaitlist()` 与前端均未改。
- 新增 `PromotionIdempotencyServiceTest`（11 用例）：有空位补队首、无空位守卫不消费、重复触发同一空位只补一次、孤儿队首删脏行后补下一位、取消者本人是孤儿队首不被补回、取消清理只删取消者自己的非队首脏行（lectureId≠studentId）、连续两个孤儿队首循环清理、全孤儿队列返回 false 且不写任何行、多空位按 `(cohort, sort_ts, id)` 顺序补入且报名↔审计↔通知 1:1、无候补返回 false、测试 schema 镜像的唯一约束仍拒绝重复行（V1 未改）。
- `CancelPromotionConcurrencyTest` 增 3 并发取消 + 3 候补用例（front 优先、normal 按 `sort_ts`，恰补 3 人、3 条 promote 审计 + 3 条通知且逐人精确匹配、无重无漏）与同一空位双触发争抢用例（恰一 true 一 false，仅 1 条报名/通知/审计）；`WaitlistMapperTest` 增 `deleteByLectureAndStudent` 影响行数与 `lecture_id` 守卫用例。既有补位测试语义不变、全部通过。
- 验证：评审修复前后端全量 138 tests、0 failures（隔离副本 `mvn clean package` BUILD SUCCESS；工作区 `clean` 被已运行的后端进程占用 target jar 阻断，未终止该进程）；修复后定向运行 `PromotionIdempotencyServiceTest`（11）+ `CancelPromotionConcurrencyTest`（4）共 15 tests 通过，全量由协调方复验。前端 `npm run build` 成功（无源码改动，回归）。
- 残余风险：仅 H2（MODE=MySQL）验证，无真实 MySQL 端到端；运行期自愈只覆盖成为队首的孤儿行，非队首历史脏行仍留待数据修复（已登记 deferred-work）；`promoteOne()` 仍依赖调用方事务持 `lecture` 行锁。
- 评审补丁后协调方全量复验：后端 `mvn test` 142 tests、0 failures、0 errors、0 skipped（`PromotionIdempotencyServiceTest` 11、`CancelPromotionConcurrencyTest` 4、`WaitlistMapperTest` 8）；前端 `npm run build` 成功。工作区 `mvn clean package` 仍被用户已运行的后端进程锁 jar 阻断（未终止该进程），隔离副本 `clean package` 已 BUILD SUCCESS。

## Spec Change Log

## Review Triage Log

- BH1 接口注释仍称 `waitlist_entry` 增删只经 `joinWaitlist()`/`promoteOne()`，与 `cancelRegistration()` 新删除路径矛盾 — low — 核实 `WaitlistMapper.java:9-11` 原文属实、`LectureService.java:218` 新增删除调用；契约过期会误导后续维护者。patch：注释补第三写路径。
- BH2 `promoteOne()` 返回 false 多义、3-1 无法区分「补完/被守卫拒绝」 — false — javadoc 已列明空位守卫、无候补、消费 0 行三种 false；布尔契约「true=补入」未变，3-1 只需知道是否补到人。
- BH3 守卫用调用方 capacity 快照、无运行期锁校验 — false — 3-1 未实现；当前唯一调用方 `cancelRegistration()` 在持锁事务内传入锁后读到的 lecture；javadoc 已写明须在持锁事务内调用；COUNT ≥ capacity 属脏数据时拒绝补位是正确行为。
- BH4 守卫先于取向致满员时跳过孤儿自愈；「孤儿队首无下一位」无测试 — low — 「满员不清理」是 spec 的「守卫先于取向、不消费」规定，非缺陷；但「删完孤儿无候选 → 返回 false」分支确实无用例。patch：并入 V2 用例。
- BH5 `while(true)` 无迭代上限、无日志 — false — 每次循环删除一行、队列有限即终止；无证据表明孤儿规模会造成可感知阻塞，加日志/上限属新增复杂度。
- BH6 取消路径丢弃删除影响行数、SQL 无 LIMIT — false — `uq_waitlist` 保证 (lecture_id, student_id) 至多一行，>1 不可达；0 行即无脏行，属正常。
- BH7 孤儿清理无审计/通知/日志，2-5 无法追溯 — false — 冻结边界明确「孤儿清理不写通知/审计」，且候补加入本就无审计行，未丢失可审计事实；清理对象是无效状态。
- BH8 deferred-work 未更新、非队首孤儿未落盘 — low — 2-2 遗留条目被 2-3 部分解决，残余（非队首历史孤儿）只在 spec 残余风险；补一条 deferred 记录。
- BH9 缺「同一空位并发触发」用例 — low — AC1 明确「并发/重复触发」，现有仅顺序重复与不同空位并发；守卫在锁内被争抢时未验证。patch：新增两线程抢同一空位用例。
- BH10 取消清理仅测「脏行即队首且 lectureId=studentId=1」布局 — low — 与 V1 同根因，合并补丁。
- BH11 唯一约束用例断言测试 schema 匿名 UNIQUE 而非 V1 具名约束 — low — 属实（`cancelpromotion-schema.sql:30,41` 为匿名 UNIQUE），V1 未改由 diff 证明；测试注释名不副实。patch：改注释口径。
- BH12 第四个测试类逐字复制夹具 — low — 与 2-2 评审同口径：抽取公共 fixture 属新增抽象，非直接修正；拒绝。
- BH13 并发用例仅断言通知总数、未按用户断言 — low — 通知错发时会话仍绿；补 per-user 断言属直接测试补强。patch。
- BH14 spec Verification 与实际执行口径不一致 — low — 实际已在工作区 `mvn test` 138 tests 全绿、隔离副本 `clean package` 通过；工作区 clean 被用户已运行的后端进程锁 jar 阻断（未擅自杀进程）；修复即改 spec Verification，按规则拒绝。
- BH15 Code Map 行号过期 — low — 属实（`promoteOne()` 实际 255、`cancelRegistration()` 188）；修复即改 spec，按规则拒绝；评审后另行同步。
- EC1 `capacity` 为 null 时 NPE — false — `Lecture.capacity` 虽为 `Integer`，V1 为 `capacity INT NOT NULL`，`promoteOne()` 的 lecture 均来自锁行读取，无 null 可达路径。
- V1 取消清理键/位置未验证（交换参数或只传 lectureId 仍全绿）— low — 验证缺口层已复现（交换 `deleteByLectureAndStudent` 参数后 25 用例仍全绿）。patch：新增 lectureId≠studentId 且脏行非队首用例。
- V2 连续多个孤儿仅单次自愈仍全绿 — low — 验证缺口层已复现（循环只处理一个孤儿后，第二个孤儿被补入撞 `uq_registration`，取消回滚）。patch：新增两连续孤儿 + 无候选分支用例。
- V3 接口注释过期 — low — 与 BH1 同根因，合并处理。

## Design Notes

- 空位守卫放在 `promoteOne()` 内：调用方无法区分「本次释放的空位」与「上次已补的空位」；讲座行锁下 `COUNT(*)` 是权威有效数（规则 6/ADR-004），守卫即幂等落点，3-1 复用同一语义。
- 单次只补 1 人保持规则 5 的接口形态；取消调 1 次，3-1 扩容按新增空位数循环调用。
- 唯一约束仍是最后防线：锁内预检使正常路径不撞约束，撞上仍由全局 409 兜底（规则 8/9）。

## Verification

**Commands:**

- `cd lecture-waitlist-backend && mvn clean package` -- expected: BUILD SUCCESS，新增幂等/孤儿/并发用例通过
- `cd lecture-waitlist-front && npm run build` -- expected: 构建成功（无前端改动，回归）
