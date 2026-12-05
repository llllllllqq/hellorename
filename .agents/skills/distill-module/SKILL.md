---
name: distill-module
description: >-
  Distill `.agents/decisions/<module>.md` from the `MODULE:` Decision blocks recorded in git
  history. Use when a module's decision file is missing or stale, when the user asks to
  distill/refresh decisions, or when git log shows decisions not yet summarized.
---

# 决策蒸馏（distill-module）

把 git 历史里的决策块压成一份「当前共识」快照。**git 历史是唯一真相源**，决策文件只是派生视图；不复制历史，不重写历史。

## 输入与输出

- 输入：`git log --all --grep="MODULE: <id>"` 到出的提交（正文里的 `# Decisions` 块）。
- 输出：`.agents/decisions/<id>.md`（ID 里的 `/` 映射为子目录）。
- 配对：同 ID 的 `.agents/maps/<id>.md` 是「现状」，决策文件只回答「为什么」。

## 步骤

1. 确认模块 ID 在 `.agents/MODULES.md` 里；收集全部决策提交：
   ```bash
   git log --all --oneline --grep="MODULE: <id>"
   git log --all --format='%H %s' --grep="MODULE: <id>"
   ```
   需要看正文时 `git show <sha> --stat` / `git show <sha>`（只读，不改历史）。
2. 逐条读 `# Decisions` 块：`WHY / ALTERNATIVES / CHOSEN / TRADEOFFS / RISKS / SUPERSEDES`。只使用提交里真实存在的内容；提交里没写理由的，不要替它编一个。
3. 合并成「Active」决策列表：
   - 编号 `D1 / D2 …` **稳定且永不重编号**；新增只能往后排，删除的编号保留空位或标 superseded，不得复用；
   - 被新决策替换的旧条目移到 `## Superseded`，新条目写 `- **Supersedes**: Dn（<一句话>，<sha>）`；
   - 同一决策被多次修改时，只保留最终 CHOSEN，演进链放在 Superseded/来源里。
4. 每条决策固定字段（照 `.agents/decisions/app/cache.md` 的样板）：`What` / `Why` / `Tradeoffs` / `Watch out` / `Source`（引入或最后一次实质修改的 sha，不带 `path:line`）。
5. 文件头固定：
   ```markdown
   # <中文名>（<id>）Decisions
   
   > 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: <id>"` 查。
   >
   > Last distilled: YYYY-MM-DD（HEAD = <短 sha>）
   ```
6. 决策超过约 30 条时，提议拆分：顶部 `## Constraint index` 一行一条压缩约束，正文只保留 `## Active (full detail)` 里近期/细微的条目；被压缩掉的全文用 `git show <sha>:<path>` 指回历史，不重复存档。**先问用户再拆。**
7. 人工写的批注（不是从 git 蒸馏出来的内容）合并时保留；与历史冲突时保留人工批注并加 `> 人工批注，待确认`。

## 规则

- 不改写历史：纠错靠新提交 + `SUPERSEDES`，不 amend/rebase/delete。
- 不编造决策 ID、理由、取舍；不确定的写「待确认」，不要当既定事实。
- 决策文件不写现状细节（那是地图的事）和变更日志。
- 蒸馏完跑 `python3 tools/agents_check.py`；`Last distilled` 记录**蒸馏时的基线 HEAD**（可以是旧提交，不要求等于当前 HEAD）与日期，格式必须匹配检查器。
- 不提交、不 push，除非用户明确要求；提交时按 `commit-context` 把本次蒸馏作为 `knowledge-loop` 模块的记录。
