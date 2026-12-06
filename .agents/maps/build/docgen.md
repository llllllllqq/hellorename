# 构建期文档生成（build/docgen）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/build/docgen.md`。
>
> Verified: 2026-12-05（全量映射：读 `app/build.gradle.kts` 的 `androidComponents`/`GenerateReadmeHtmlTask`、`tools/md2html.py`、`AboutActivity` 消费点、`qa_check.py` assets 断言与 CI run 47522179436 日志；本地实跑 `md2html.py`；核验 14 条断言，全部 confirmed）
>
> Maintained: 2026-12-06（定点刷新：表格判定共用、scheme 白名单、`\|`/URL 括号、占位符自检改残留检查）

## 职责

构建期把 4 个输入文档转成「关于」页的 `assets/readme.html` 与兜底 `assets/readme.md`；产物不入库、不手改；转换器自检（结构 + 无 `<img>`/`<script>`）失败即构建失败。

## 入口与关键类型

- `app/build.gradle.kts` 的 `androidComponents.onVariants`：每个变体注册 `GenerateReadmeHtmlTask`，任务名 = `generateReadmeHtml` + 首字母大写变体名（CI 日志可见 Release/Debug 两个任务）。
- `GenerateReadmeHtmlTask`：输入 `readme`/`license`/`notices`/`privacy`/`converter`（均 `@InputFile`），输出 `@OutputDirectory` = `app/build/generated/readme/<variant.name>/`；执行 `python3 tools/md2html.py`（传 4 个文档路径与 `--out`），失败/空产物都抛 `GradleException`，最后把 README 原文复制为 `readme.md`。
- 接线：`variant.sources.assets?.addGeneratedSourceDirectory(readmeTask, GenerateReadmeHtmlTask::outputDirectory)`，由 AGP 并入变体 assets 并自动建立任务依赖；没有 `sourceSets`/手写 `dependsOn`。
- `tools/md2html.py`：`Converter` 只实现仓库用到的 Markdown 子集；`TEMPLATE` 内联 CSS 并留 7 个主题占位符；`check_source_counts` 校验 h2/代码块/表格行数；`IN_PAGE_ANCHORS` 把 `LICENSE`→`#license`、`THIRD_PARTY_NOTICES.md`→`#third-party`、`PRIVACY.md`→`#privacy`，其余相对链接转 `REPO` 绝对地址；README 徽章与远程图片整条丢弃。

## 数据流 / 生命周期

1. 配置阶段为每个变体注册任务；改 5 个输入（4 文档 + 转换器）任一都会重跑对应变体任务。
2. `merge<Variant>Assets` 依赖该任务；渲染 README（丢首个 h1）并自检，追加 `#license` MIT 全文与 `#third-party`/`#privacy` 两段（各自自检），填模板 `{{BODY}}`；全通过才落盘 `readme.html`，再复制 `readme.md`。
3. 产物进 APK 的 `assets/`；CI 的 `qa_check.py` 断言两个文件存在、HTML >8192 字节且含 `<h2>`/MIT/Apache-2.0/`id="privacy"`、无 `<img>`/`<script>`。
4. 运行期 `AboutActivity.showReadme()` 读 `assets/readme.html`，`themed()` 替换 7 个 `{{…}}` 为主题色后 `loadDataWithBaseURL(null, …)`；WebView 创建失败退回 `readme.md` 纯文本，HTML 资产缺失显示「此构建没有打包 README」。

## 依赖（入向 / 出向）

### 入向

- `docs`：4 个输入 Markdown 是唯一事实来源。
- `build/apk`：同一 Gradle 文件的其余配置；构建机 PATH 的 `python3`（workflow 无 setup-python）；AGP 9 variant sources API 与 Gradle 任务图。

### 出向

- `app/about`：消费 `assets/readme.html`/`readme.md`，遵守 7 个主题占位符契约。
- `ci/qa`、`ci/release`：`qa_check.py` 的 assets 断言；tag 构建打包该提交里的文档。

## 不变量与坑

- 必须用 `variant.sources.assets?.addGeneratedSourceDirectory(task, task::outputDirectory)`；不要改回 `sourceSets`/手写 `dependsOn`/旧生成目录 API。该属性可空（`?.`），null 时不接线，只能靠 qa_check 抓。
- 产物绝不提交：`assets/readme.html`、`assets/readme.md` 只在 `app/build/` 下生成，手改会被下次构建覆盖。
- 自检是结构计数不是内容完整性：整行空表格行（渲染时被跳过）会让行数对不上而构建失败；不支持的 Markdown 语法会静默降级。改文档后可在本地跑 `python3 tools/md2html.py …` 验证（不需要 Gradle）。
- `--notices`/`--privacy` 在脚本里是可选参数，但 Gradle 任务与 `qa_check.py`（`id="privacy"`）都依赖它；删掉要等 CI 才炸。
- 7 个模板占位符必须与 `AboutActivity.themed()` 的替换 key 一一对应：自检方式是在脚本里模拟 themed() 替换后检查页面无 `{{...}}` 残留（不是检查 TEMPLATE 自己）。
- 表格判定（`_is_table_start`/`_is_table_row`/`_split_row`）同时供渲染与结构计数使用：支持无前导竖线、`\|` 转义、代码围栏内不误判；疑似表格但列数不一致会构建失败。
- `_link` 只放行 `http/https/mailto/tel`、页内锚点与仓库相对路径；其它 scheme（`javascript:`/`data:`）记录文件/行后构建失败，且不写入产物。
- 远程图片/徽章被有意丢弃（零网络），不要加回图片。

## 已知问题 / 技术债

- 依赖构建机 PATH 的 `python3`，无版本固定；换 runner 镜像可能断。
- `REPO` 硬编码 `https://github.com/llllllllqq/hellorename`，迁移后相对链接会指错。
- 日志的标题/代码块/表格行是累计值（本地 10/6/32 vs README 9/5/27），别拿它对照 README。
- `qa_check.py` 的 8192 字节阈值硬编码；当前产物约 45 KB。

## 待验证

- `variant.sources.assets` 在所有 AGP 9 配置下是否恒非 null（本机无法跑 Gradle）。
- 增量构建是否只重跑被改变体的任务（应由 Gradle 输入输出保证，未逐条确认）。
