# 构建期文档生成（build/docgen）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: build/docgen"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 用标准库 Python 自写 Markdown→HTML，不引入第三方库

- **What**: `tools/md2html.py` 只依赖 Python 标准库，支持项目用到的子集（标题、段落、列表、代码块、行内代码、链接、粗斜体、表格、引用）；在构建时由 Gradle 任务调用。
- **Why**: 「尽可能少加依赖」是硬约束；README 的 Markdown 子集固定，没必要为它引入完整解析器，也避免构建环境多装东西。
- **Tradeoffs**: 不支持的语法会退化成纯文本；脚本要自己维护。
- **Watch out**: 改 README 用了新语法（如嵌套列表、HTML 块）时先确认脚本支持，否则关于页会缺内容。
- **Source**: 155db9c

### D2: HTML 在构建时生成，产物绝不提交

- **What**: `GenerateReadmeHtmlTask` 把结果写到 `app/build/generated/readme/<variant>/`，再由 AGP 9 的 `variant.sources.assets.addGeneratedSourceDirectory` 并入 assets；同时复制一份 `assets/readme.md` 作为兜底原文。
- **Why**: 产物随输入文档变化，提交它必然和 README 不同步；AGP 9 的 variant API 是官方推荐做法（旧 `sourceSets` 不接受 Provider srcDir）。
- **Tradeoffs**: 每次构建多一步 Python 调用。
- **Watch out**: `assets/readme.html`/`readme.md` 不进 git；`qa_check.py` 会检查它们在 APK 里存在且内容完整。
- **Source**: 155db9c

### D3: 转换脚本做自检，构建失败优于悄悄产出坏文档

- **What**: 脚本统计源文件与产物的 h2 / 代码围栏 / 表格行数并断言一致；拒绝 `<img>`/`<script>`；`qa_check.py` 再从 APK 侧二次校验（大小、关键段落、无图片/脚本）。
- **Why**: 文档转换是「看起来对但可能缺内容」的典型场景；让构建失败能保证坏文档不会进包。
- **Tradeoffs**: README 结构大改可能触发自检失败，需要同步脚本计数逻辑。
- **Watch out**: 自检是「源/产物一致」而不是「内容正确」；改 README 语义仍需人工看一眼关于页。
- **Source**: 155db9c

### D4: 关于页的输入文档范围固定为四个文件

- **What**: 输入是 `README.md`、`LICENSE`、`THIRD_PARTY_NOTICES.md`、`PRIVACY.md`；`build.gradle.kts` 把它们声明为任务输入，改任何一个都会重跑转换。
- **Why**: 这四个文档是「开源应用该公开的东西」的最小集合（说明、许可、第三方组件、隐私）；固定范围让输入输出可预测。
- **Tradeoffs**: 新增要展示的文档要改脚本参数、任务输入和关于页锚点。
- **Watch out**: `SECURITY.md`/`CONTRIBUTING.md` 不在其中（面向开发者，放仓库根即可），别误以为它们会出现在 App 里。
- **Source**: 155db9c

### D5: 表格/链接/转义共用一套判定，坏输入直接构建失败

- **What**: `_split_row`/`_is_delimiter_row`/`_is_table_start`/`_is_table_row` 同时供渲染与 `check_source_counts` 使用（支持无前导竖线、`\|` 转义、代码围栏内不误判）；`_link` 加 scheme 白名单（http/https/mailto/tel/锚点/仓库相对路径），其它 scheme 报错并构建失败；占位符自检改成「模拟 themed() 替换后查 `{{` 残留」；URL 允许成对括号。
- **Why**: 旧实现渲染与自检各用一句 `startswith("|")`，无前导竖线的 GFM 表格两边一起漏、静默压成段落；`javascript:`/`data:` 链接与列数不一致的表格也会悄悄进 APK 资产。
- **Tradeoffs**: 新增两类「坏输入才炸」的构建失败；以后引入新 scheme 要显式加白名单。
- **Watch out**: 改表格判定要同时看渲染与计数两条路径；现有 README 的输出必须保持不变（已逐字节对比）。
- **Source**: fe09b70
