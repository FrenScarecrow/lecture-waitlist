# test-artifacts 说明

这个目录是 BMAD 默认给测试计划、测试报告、覆盖率等产物留的位置。本项目没有另外生成测试报告，测试代码和测试证据都在下面这些地方，本文件只做索引。

## 测试在哪

- 后端测试代码：`lecture-waitlist-backend/src/test/java/`
- 测试数据库：H2 内存库（MODE=MySQL）+ `src/test/resources/*-schema.sql` 手写建表
- 前端：没有自动化测试，按根目录 `README.md` 的「验收路径（5 步）」手工覆盖

## 怎么跑

```bash
cd lecture-waitlist-backend
mvn test
```

预期末行：`Tests run: 289, Failures: 0, Errors: 0, Skipped: 0`，随后 `BUILD SUCCESS`。当前共 44 个测试类，其中 288 个业务与契约用例、1 个启动可用性用例。

## 测试证据在哪

- `retrospective.md §3.2`：NFR-1～NFR-4 与具体测试方法的对应表
- `_bmad-output/implementation-artifacts/spec-*.md`：每个故事的验收标准和 Review Triage Log
- 根目录 `README.md` 的「测试」和「验收路径」两节：运行方式与手工验收步骤
- `_bmad-output/implementation-artifacts/deferred-work.md`：H2 与真实 MySQL 的漂移、前端无自动化测试等已知取舍

## 关键测试类

| 测试类 | 证明什么 |
| --- | --- |
| `RegistrationConcurrencyTest` | 百线程抢最后一个名额，只有一人成功，报名数不超过容量 |
| `CancelPromotionConcurrencyTest` | 同一空位被并发触发补位，只补一人 |
| `CapacityAdjustmentConcurrencyTest` | 两个并发扩容只触发一次补位 |
| `PromotionIdempotencyServiceTest` | 重复触发不二次补位，孤儿队首自愈 |
| `PromotionAtomicConsumeTest` | 原子消费 0 行时不插入补位报名 |
| `WaitlistAuditRoundTripTest` | 补位/缩容写入的审计能回放还原队列 |
| `StartupHealthTest` | 完整生产上下文在无外部服务时启动并报告 UP |
| `AdminLectureOverviewServiceTest` | 4.1 讲座总览的三态、计数、排序 |

## 已知边界

- H2 只覆盖业务逻辑和并发语义，不等同于真实 MySQL InnoDB；该偏离见 D-014 和 `deferred-work.md`。
- 前端没有自动化测试框架，交互由手工验收覆盖；该取舍见 D-008。
