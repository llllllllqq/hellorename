# 知识闭环（knowledge-loop）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/knowledge-loop.md`。
>
> Verified: 2026-12-05（全量映射：通读 `AGENTS.md`、`.agents/MODULES.md`、四个 `SKILL.md`、`docs/` 与 `tools/agents_check.py`；核验 12 条断言）
>
> Maintained: 2026-12-06（定点刷新：期望模块清单、蒸馏基线 git 校验、过期 warning、测试计数/关键常量门禁）

## 职责

维护「AI 每次会话先读什么、改完写回什么」的索引层，让每次会话不必把整个仓库塞进上下文：模块注册表（索引键）→ 地图（现状）→ 决策（理由）→ 技能（工作流）→ 结构自检（机械防线）。与产品代码解耦，纯 Markdown + 一个标准库 Python 脚本。

## 入口与关键类型

- `AGENTS.md`：宪法。第 0 节知识闭环（读什么、写什么），第 1 节硬约束，第 5 节多机维护与发版，第 6 节入口索引。
- `.agents/MODULES.md`：17 个模块 ID，每个一行「路径/边界 + 一句话职责」；`/` 映射为子目录。
- `.agents/maps/<id>.md`：固定七段模板 + 引言块（静态快照声明、决策链接、`Verified` 行）；不含行号。
- `.agents/decisions/<id>.md`：`Active` 决策列表（`D1…` 稳定编号、`What/Why/Tradeoffs/Watch out/Source`）+ `Last distilled` 行；可选，不是每个模块都有。
- `.agents/skills/<name>/SKILL.md`：`commit-context`、`map-module`、`distill-module`、`fable-mind`；YAML frontmatter（`name` 与目录同名 + `description`），DSH 会扫描 `.agents/skills/` 并出现在技能目录里（本仓库已实测）。
- `docs/milestones.md`：跨变更参考（测试计数、门禁、flaky、取证条件、发布事实）；`docs/rounds/` 冻结历史。
- `tools/agents_check.py`：结构自检（索引一致性、七段标题与顺序、`Verified`/`Last distilled(HEAD)` 行、体积预算、禁止行号引用），并校验：注册表解析非空、ID 集合与 `.agents/modules.expected` 一致、`Last distilled` 的 sha 真实存在且是 HEAD 祖先（需完整历史）、`Verified` 超过 180 天 warning。
- `tools/count_check.py` / `tools/facts_check.py`：测试条数、关键常量与版本号的一致性门禁（分别归 `ci/qa` 与 `docs` 的资产）。

## 数据流 / 生命周期

1. **任务开始**：`MODULES.md` 定位模块 → 读对应 `maps` + `decisions` → 只展开回答具名问题所需的源码 → 对要改的文件看 `git log`。
2. **任务结束**：行为变化导致地图失效 → `map-module` 定点/全量刷新；非琐碎改动 → `commit-context` 写 `MODULE:` 决策块；被替换的决策加 `SUPERSEDES`；未修问题进地图的「技术债/待验证」。
3. **定期**：`distill-module` 用 `git log --all --grep="MODULE: <id>"` 把提交里的决策压成 `decisions/<id>.md`，`Last distilled` 记录 HEAD。
4. **结构变更**（新增/拆分模块）：先写地图并验证 → 再登记 `MODULES.md` → 同步 `decisions`/交叉引用 → 跑自检 → QA。
5. **CI**：`.github/workflows/qa.yml`（Lint 门禁后）与 `.github/workflows/build.yml`（checkout 后）都跑 `python3 tools/agents_check.py`；QA 还跑 count/facts 门禁。checkout 必须 `fetch-depth: 0`（蒸馏基线校验需要完整历史），失败即对应 workflow 红。

## 依赖（入向 / 出向）

### 入向

- 所有模块：任何改动都可能让某张地图/某条决策失效。
- `.github/workflows/qa.yml` 与 `.github/workflows/build.yml`：调用 `tools/agents_check.py`。
- `README.md` / `CONTRIBUTING.md` / `docs/*`：链接到 `.agents/` 作为维护入口。
- DSH 运行时的技能扫描：从 `.agents/skills/` 发现四个技能。

### 出向

- 无网络、无权限、无第三方依赖；`agents_check.py` 只用 Python 标准库。
- 依赖 git（读历史）与 CI（跑检查），只读。

## 不变量与坑

- **ID 是索引键**：改名/拆分必须同步 `MODULES.md`、`maps/`、`decisions/` 和所有交叉引用；checker 会因孤儿文件或缺失地图失败。
- 地图只写现状、不放 `path:line`（行号会漂移）；决策只写理由、不写现状；`docs/rounds/` 冻结，不再追加。
- 单张地图 ≤ 8 KB（>80% 警告）；`MODULES.md` ≤ 16 KB；决策文件 ≤ 8 KB 的建议上限。
- 技能目录名必须与 frontmatter `name` 一致，否则 DSH 的技能目录会错位或加载失败。
- `docs/milestones.md` 的测试计数必须与 README/CHANGELOG 一致（当前 JVM 88 / instrumentation 23）；改测试要三处同步。
- 知识层会被 agent 直接读取：不要放敏感信息、密钥、大段日志或构建产物。

## 已知问题 / 技术债

- `agents_check.py` 只检查「结构、体积、标题、行号引用、索引一致性」，**不核对地图断言是否与代码一致**——那需要 `map-module` 的研究/核验流程。
- `decisions/` 已覆盖全部 17 个模块（与 `maps/` 一一对应）；但 2.4.0 之前没有决策块约定，早期 17 份决策是一次性手写、`Source` 指向的旧提交里没有 `# Decisions`，无法按蒸馏流程复核。
- 地图的 `Verified` 日期靠人/agent 自觉维护，checker 只验证格式与 180 天新鲜度，不验证「是否真的核验过」。

## 待验证

- 其他 IDE/agent（非 DSH）是否也自动扫描 `.agents/skills/`；不会的话需要在入口文档里显式写「加载 SKILL.md」。
- QA 中新增自检步骤后的首次真实运行结果（本次提交后确认绿）。
