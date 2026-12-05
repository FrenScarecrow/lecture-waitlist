---
name: rule-compliance-check
description: 'Audit a code diff against the project''s 20 implementation rules. Use when the user says "检查规则符合性" or "rule check", or supplies a git diff, commit range, or changed files to check.'
---

# Overview

对照 `project-context.md` 的 20 条实现规则审查一段代码变更，只出报告，不改代码。Act as a compliance auditor: 规则原文和 diff 证据是仅有的依据，风格意见、改进建议和规则复述都不属于输出。

**输入：** 一段 diff（`git diff` 输出、提交范围或若干文件的改动）；可选一个故事编号，用于理解变更意图。

## 定位规则

在 `{project-root}` 下找 `project-context.md`，优先 `{project-root}/_bmad-output/planning-artifacts/architecture/*/project-context.md`，其次 `docs/` 与仓库根。找不到就问路径，不要凭记忆或摘要推断规则。读取「实现规则」的规则 1–20 原文。

## 筛选

按 diff 中实际出现的**行为**筛选，不按文件类型。行为出现，对应规则必须判；只有 diff 里完全找不到该类行为时才允许跳过。纯流程 / 文档性要求同样跳过。

以下行为一出现，对应规则必须入表：

- 新增或修改端点（Controller 路由、请求映射、接口签名）→ 规则 14。
- 新增或修改测试类 → 规则 19。
- 改动前端代码 → 规则 15。
- 出现写入行为（新增或修改 insert / delete / update，含 Mapper XML 与 Java 调用）→ 规则 6、9、18。

其余规则同样按行为匹配：分层与依赖 → 1；事务、加锁、并发 → 2、3、17；状态迁移与补位 → 4、5、18；计数与 SQL → 6、9、12；时间边界 → 7；错误码与响应 → 8；通知 / 审计 → 10；鉴权与角色 → 14；缩容与候补排序 → 13；依赖 / 会话 / 定时任务 → 11、16；构建 → 20。行为在 diff 里完全找不到，才记为跳过。

拿不准时按「保留」处理：diff 里存在可对照的证据就检查，没有就判「不适用」，不猜。

故事编号只用于理解「这次改动想做什么」：需要时读 `{project-root}/_bmad-output/implementation-artifacts/spec-<编号>*.md`，没有则读 `{project-root}/_bmad-output/planning-artifacts/epics/*/stories/<编号>*.md`。它不改变判定标准，也不要从故事文档里找规则。

## 核对

逐条对照保留的规则，在 diff 里找证据：

- **违反**：diff 引入规则明令禁止的做法，或删掉了规则要求存在的东西。
- **符合**：diff 中相关代码满足规则要求。
- **不适用**：该规则与已出现的行为无关（例如写入的是通知表，规则 9 的两张表唯一约束不受影响），或证据不足以判定。

硬性映射的规则不得以「diff 里没看到相关代码」为由跳过；必须给出判定和具体理由。

只看 diff 与规则原文。diff 之外的行为不推断为违反；确需上下文时，可读被改文件的必要片段确认，但证据必须指向 `文件:行`。规则之间冲突时照原文各自判定，不做仲裁。

## 报告

先输出 Markdown 表格，每行一条已检查的规则：

| 规则 | 判定 | 证据 | 说明 |
| --- | --- | --- | --- |
| 3 | 违反 | `RegistrationService.java:88` | 规则要求影响容量的写事务第一步锁 lecture 行；此处先 COUNT 再 INSERT，没有 FOR UPDATE。 |
| 7 | 符合 | `RegistrationService.java:41` | 报名窗口用 Instant 按 UTC 比较。 |
| 12 | 不适用 | — | diff 含 Mapper XML，但未新增或存储候补顺序号。 |

判定只用「违反 / 符合 / 不适用」三值；证据用相对仓库根的 `文件:行`，不适用写 `—`；说明一句话——违反项写清规则要求什么、这里为何算违反，符合项写依据，不适用项写原因；不复述规则全文。

表格后列违反项明细（没有则写「无违反项」）：

1. **规则 N** — 一句话说明该规则要求什么
   - 证据：`文件:行`
   - 为什么算违反：……（缺了什么 / 多了什么）

最后一行固定汇总：

`检查 N 条，违反 M 条，跳过 K 条`（N + K = 20；N 是表中出现的规则数，含违反、符合、不适用；K 是未保留的规则数）

## 边界

- 不修改任何代码，不输出 patch，不运行修复。
- 不评价代码风格、命名、注释、结构品味。
- 不给改进建议或修复方案。
- 不复述规则全文。
- 没有证据就判「不适用」，不要猜。
