# 知识闭环（knowledge-loop）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: knowledge-loop"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 引入 appine 式的「模块注册表 + 地图 + 决策 + 技能」知识层

- **What**: 在根目录建 `AGENTS.md`（宪法）与 `.agents/`（`MODULES.md`、`maps/`、`decisions/`、`skills/`），把项目知识从「一个大 AGENTS.md + README」拆成按模块索引的独立文件。
- **Why**: 项目全程 AI 开发，旧 AGENTS.md 已 15 KB 且混着现状、历史、操作细节；每次会话读全文既费 token 又容易被过时描述误导。按模块索引可以「只读相关」。
- **Tradeoffs**: 多了一套需要维护的文件与流程；地图/决策会过期，需要 `map-module`/`distill-module` 保持新鲜。
- **Watch out**: 地图只写现状、决策只写理由、rounds 冻结——三类信息混在一起就退化成旧的 AGENTS.md。
- **Source**: 9f70044（参考 mthli/appine 的结构，未复制其内容/许可文本）

### D2: 渐进展开：先读摘要，再按需读源码，读到够用就停

- **What**: `AGENTS.md` 规定：先 `MODULES.md` 定位模块 → 只读相关 `maps`/`decisions` → 源码只展开到回答具名问题 → 对要改的文件看 `git log`。
- **Why**: 治「一上来把一堆文件全读进来」的坏习惯；上下文有限，摘要层比源码便宜且稳定。
- **Tradeoffs**: 摘要可能过时，必须配「地图失效就报告」的规则；首次建地图成本高。
- **Watch out**: 摘要与源码冲突时以源码为准，并把差异写进地图「技术债」，不要反过来信摘要。
- **Source**: 9f70044

### D3: 用标准库脚本做机械自检，接入 QA 与 Release

- **What**: `tools/agents_check.py` 校验：注册表与 `maps/`/`decisions/` 的索引一致性、地图七段标题与顺序、`Verified`/`Last distilled(HEAD)` 行、体积预算、`path:line` 引用；`qa.yml`（Lint 门禁后）与 `build.yml`（checkout 后）都执行。
- **Why**: 「注意别写太长」「记得更新索引」靠自觉必然失效；模型可机械检查的约束才可靠，坏索引会让对应 workflow 直接红。
- **Tradeoffs**: 多一个 CI 步骤与脚本维护成本；只能查结构，查不了断言的正确性。
- **Watch out**: 新增/拆分模块后忘记登记会被 CI 抓住；不要为了过检查把地图删成空壳。
- **Source**: 9f70044

### D4: 四个技能放在 `.agents/skills/`，由运行时自动发现

- **What**: `commit-context`（提交时写结构化决策）、`map-module`（维护地图）、`distill-module`（从 git 历史蒸馏决策）、`fable-mind`（行为纪律）。frontmatter 的 `name` 与目录名一致。
- **Why**: 把「怎么做」从规则里拆出来，按需加载；DSH 会扫描该目录并出现在技能目录，验证过可用。
- **Tradeoffs**: 技能是操作说明而非强制；不读技能的 agent 仍可能跳过流程。
- **Watch out**: 其他 IDE/agent 未必自动发现，入口文档要能指向具体 SKILL.md。
- **Source**: 9f70044

### D5: 历史轮次与旧分析归档到 `docs/rounds/`，不再放根目录

- **What**: `AUDIT_v1.3.1.md`、`FIX_PLAN_v1.3.2.md` 移入 `docs/rounds/` 并加冻结索引；日常决策走提交决策块，不再往 rounds 追加。
- **Why**: 根目录只留活跃文档；历史报告里的行号/旧函数名会漂移，需要明确标注「冻结、别照它改代码」。
- **Tradeoffs**: 归档文件里的链接/位置可能失效，属于预期。
- **Watch out**: 不要把 rounds 当成当前设计依据；现状看 `.agents/maps/`。
- **Source**: 9f70044

### D6: 结构自检从「查格式」升级为「查得到、查得全、查得动」

- **What**: `.agents/modules.expected` 期望清单 + 注册表 0 条即 FAIL + 整模块删除可发现；`Last distilled` 的 sha 用 git 校验存在且是 HEAD 祖先（浅克隆给出明确 FAIL）；`Verified` 超过 180 天 warning；`--max-bytes` 不可自调；required docs 覆盖构建输入。
- **Why**: 旧 checker 在「注册表格式漂移」与「整模块删除」两种常见改动下 exit 0 空转，蒸馏基线也从不校验，导致知识层自身可信度无法证明。
- **Tradeoffs**: CI 必须 `fetch-depth: 0`；增删模块要同步期望清单。
- **Watch out**: 本地 tarball/浅克隆跑 checker 会 FAIL（提示已写清），不要据此判断仓库坏了。
- **Source**: dee3f05
