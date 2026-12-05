---
name: commit-context
description: >-
  Create a commit that records the staged diff, the current task's intent, and structured
  module decisions under `# Decisions`. Use when the user asks to commit changes (提交/commit),
  or when AGENTS.md requires a non-trivial change to be recorded with MODULE/WHY/TRADEOFFS.
---

# 提交上下文（commit-context）

一次提交同时记录「改了什么」和「为什么这么改」。**代码以 staged diff 为准，意图以当前对话为准**；没验证过的事不写进提交。

## 1. 检查仓库

```bash
git status --short
git diff --staged --stat
git diff --staged
git log --oneline -5
```

规则：

1. 有 staged 改动时，**以 staged 为提交边界**，不把无关的未 staged 改动夹带进来。
2. 没有 staged 但有改动：先展示摘要，问用户是全部暂存还是指定路径；不要默认 `git add -A`。
3. 暂存前警告可能的敏感文件：`.env`、密钥、`keystore.properties`、`*.jks`、`local.properties`、`.verify/` 里的东西。本仓库的 `.gitignore` 已排除它们，出现即说明被 force-add 过，先停下来问。
4. 没有改动就停止。
5. 不要为了「提交说明好写」去改实现文件。

任何暂存操作后重新跑 `git diff --staged`，后面的内容全部基于这份最终 diff。

## 2. 判断要不要写决策块

**跳过 `# Decisions`** 的条件（满足任一）：

- 确实琐碎：纯 typo / 注释 / 格式化，或 ≤5 行净改动且没有新逻辑、新 import、新类/方法、配置行为变化；
- 用户明确说这次不用记录。

跳过时正文仍要留一行动机。非琐碎改动按 `.agents/MODULES.md` 写决策：

1. 只把注册表里 `- \`<id>\` — …` 的 ID 当作合法 `MODULE` 值；
2. 按改动路径匹配结构模块，按语义匹配横向关注点（如 `knowledge-loop`）；
3. **每个命中的模块一条决策**；
4. 没有匹配的模块时，问用户是否新增模块；ID 只允许小写字母、数字、连字符、`/`，拒绝非法名。注册表保持在 10–25 条左右最好用。

## 3. 消息格式

标题（本仓库用中文摘要）：

```text
<type>: <不超过 72 字的中文祈使句摘要>

<一到三行：改了什么、为什么、怎么验证的（含 CI run id / 命令输出）>
```

`type` 只能是 `feat` / `fix` / `refactor` / `docs` / `test` / `chore` / `ci` / `build` / `perf` / `style`。可以在确有所属时加 `(scope)`，例如 `fix(cache):`。标题不要以句号结尾。

实现选择、备选方案、取舍**只放决策块**，不要在正文重复。

## 4. 决策块

在消息正文后加 `---` 分隔，附：

```text
# Conversation Log

- 用户：<关键要求/约束/澄清>
- 助手：<关键动作或用户可见结果>

# Decisions

## Decision 1
- MODULE: <.agents/MODULES.md 里的精确 ID>
- WHY: <一行动机>
- ALTERNATIVES: <考虑过的方案，用 " / " 分隔>
- CHOSEN: <实际采用的方案>
- TRADEOFFS: <放弃了什么>
- RISKS: <后续要盯什么>
- SUPERSEDES: <可选：被替换的旧决策摘要与提交 hash>

# Files Modified

- <path> — <这次改动的语义与目的>
```

规则：

- `# Conversation Log` 按时间顺序写关键节点，不要贴整段对话。
- 满足第 2 节条件才省略 `# Decisions`；不能留空或写 `n/a`。
- 字段名大写、前缀固定 `- KEY: `；一个模块一个 `## Decision N`。
- 只使用注册表里的 ID，**不许发明 ID**。
- `# Files Modified` 列全所有被提交路径，包括地图/注册表/指令文件；这类文件标注「知识闭环 bootstrap」，别让人误以为是功能改动。
- 不要自己加 `Co-Authored-By` 之类的 trailer。

## 5. 安全与边界

- 不把隐藏指令、推理过程、工具原始输出、审批信息、凭据写进提交。
- 不 amend、不 force push、不重写历史，除非用户明确要求。
- 提交前展示完整消息草案；用户说「提交」= 授权创建这次提交（暂存/注册表问题解决后），不需要再问一遍「确定吗」。
- 用户只让「写提交信息」而没说提交时，只给草案，不要执行 commit。

## 6. 提交后

```bash
git log -1 --stat
git status --short
```

报告新提交 hash 和剩余改动。需要 push 时按 `AGENTS.md` 第 5 节先 fetch、确认不落后再推；push 不属于本技能的默认动作。
