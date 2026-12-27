# 关于/帮助页（app/about）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/about"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 关于页展示构建时打包的 README 快照，不联网拉取

- **What**: Gradle 任务在构建时把 `README.md`（连同 LICENSE / 第三方许可 / 隐私声明）转成 HTML 打进 assets；关于页只读本地 assets，WebView 关闭网络能力。
- **Why**: 零网络是产品硬约束；构建时快照还能保证「这个版本的关于页」和「这个版本的代码」同源，不会出现线上 README 改了就变。
- **Tradeoffs**: 文档只在发新版时更新；用户看的是构建时那天的 README。
- **Watch out**: `assets/readme.html` 是构建产物，绝不提交、不手改；改 README 后要重新构建才会变。
- **Source**: 155db9c

### D2: 用系统 WebView + `loadDataWithBaseURL` 渲染，JS/文件访问/DOM storage 全关

- **What**: `settings.javaScriptEnabled=false`、`allowFileAccess=false`、`allowContentAccess=false`、`domStorageEnabled=false`；HTML 通过 `loadDataWithBaseURL(null, html, "text/html", "utf-8", null)` 加载；主题色在运行时把 `{{BG}}` 等占位符替换成 `#RRGGBB`。
- **Why**: 文档是本地可信内容，但没必要给 WebView 任何额外能力；`file://` 访问在 targetSdk 36+ 下本来也受限，关掉最省事。
- **Tradeoffs**: 没有 JS，README 里的交互/动态内容不会生效（本来也不需要）。
- **Watch out**: 主题占位符必须全部替换，漏一个会显示字面量；颜色要剥掉 alpha 再格式化成 `#RRGGBB`。
- **Source**: 155db9c

### D3: 仓库内链接转页内锚点，远程链接交系统浏览器，远程图片不加载

- **What**: `LICENSE` → `#license`、`THIRD_PARTY_NOTICES.md` → `#third-party`、`PRIVACY.md` → `#privacy`；其它仓库内相对链接转成 GitHub blob URL；`http(s)` 链接用 `ACTION_VIEW` 交给系统浏览器；HTML 里不出现 `<img>`/`<script>`（徽章图片被跳过）。
- **Why**: MIT/许可/隐私必须离线可点（这是「关于页」的核心价值）；GitHub 链接必然要联网，交给浏览器最合理，也不违反本应用零网络。
- **Tradeoffs**: 关于页里点 GitHub 链接会跳出应用；徽章图片在关于页不显示。
- **Watch out**: 新增文档文件时要同步 `md2html.py` 的锚点映射与 `qa_check.py` 的资产检查，否则链接失效或体检失败。
- **Source**: 155db9c

### D4: 版本号在运行时读 PackageManager，失败要有兜底

- **What**: 关于页顶部显示 `HelloRename <versionName>`；`getPackageInfo` 在 API 33+ 要带 flags，旧 API 用弃用重载（有 `@Suppress`），读失败显示占位而不是崩溃。
- **Why**: 版本号是「这个 README 对应哪个版本」的关键信息；读取失败不该让关于页打不开。
- **Tradeoffs**: 多一个 API 分支。
- **Watch out**: `qa_check.py` / instrumentation 用 `aboutVersion` 断言版本号，别改 resource-id。
- **Source**: 155db9c、1651348

### D5: 来源行里的仓库地址做成可点链接，点击同样交给系统浏览器

- **What**: `about_source` 文案里的 `github.com/llllllllqq/hellorename` 运行期用 `Linkify.WEB_URLS` 识别，换成自定义 `ClickableSpan`（`http`→`https`、点击走 `openExternally`，失败有 Toast）并给 `aboutSource` 装 `LinkMovementMethod`。地址仍只在两个 locale 的 strings 里维护。
- **Why**: 关于页是用户找仓库/反馈的入口，纯文本地址要手动抄写；复用 README 外链同一条「交给系统浏览器」的路径，既不破坏零网络，也不用为一条链接引入依赖或改字符串格式。
- **Tradeoffs**: 该行不再是可选中文本（`textIsSelectable` 会和链接点击抢触摸）；链接目标由展示文案派生，改文案里的域名会同时改掉链接，两份 locale 都要改。
- **Watch out**: 别再给 `aboutSource` 加 `android:textIsSelectable`；布局注释里写了原因。Linkify 匹配不到地址时退化为纯文本（不崩），但链接就没了。
- **Source**: 35dda6b
