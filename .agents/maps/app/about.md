# 关于 / 帮助页（app/about）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/about.md`。
>
> Verified: 2026-12-05（全量映射：通读 `AboutActivity`、`activity_about.xml`、Manifest 声明、`md2html.py`、Gradle 文档任务与 `AboutPageTest`；核验 11 条断言）
>
> Maintained: 2026-12-06（定点刷新：来源行仓库地址改为可点链接——`showSourceLine`/`RepoLink`、布局去掉 `textIsSelectable`、`AboutPageTest` 新增 1 条）

## 职责

顶栏问号进入的内置文档页：版本号、与版本同源的 README、MIT 全文、第三方许可与隐私声明。运行期只读 assets（`readme.html`，无 WebView 时退回 `readme.md`），用系统 WebView 渲染并注入主题色；JS、`file:`/`content:` 访问、DOM storage 全关，不联网。README→HTML 归 `build/docgen`，布局与文案归 `app/ui`。

## 入口与关键类型

- `AboutActivity`（`AppCompatActivity`）：唯一入口是 `MainActivity` 顶栏问号 `startActivity`；Manifest 里 `exported=false`、无 intent-filter，外部拉不起。
- `onCreate`：inflate `activity_about`、`applyEdgeToEdge`、`setSupportActionBar` + 返回箭头 + `about_title`、版本行（`about_version`/`versionName()`）与来源行（`showSourceLine`）、`showReadme`。
- `showSourceLine`：`SpannableString(getString(about_source))` → `Linkify.addLinks(WEB_URLS)` 认出 `github.com/...` → 换成本应用的 `ClickableSpan`（补成 `https`、点击走 `openExternally`）→ `setText(SPANNABLE)` + `LinkMovementMethod`。地址只在 strings 里维护一处。
- `showReadme`：`readAsset("readme.html")` 缺失则 `showMissing`；`WebView` 构造抛错则 `showPlainText(readme.md)`；正常路径设安全开关后 `loadDataWithBaseURL(null, themed(html), …)`。
- `shouldOverrideUrlLoading`：`http`/`https`/`mailto` 交 `openExternally`（系统 `ACTION_VIEW`），其余（页内 `#` 锚点、`about:blank`）返回 false 给 WebView。
- `themed`：替换 `{{THEME}}`/`{{BG}}`/`{{FG}}`/`{{MUTED}}`/`{{LINK}}`/`{{CODE_BG}}`/`{{BORDER}}` 为 Material 主题属性色（`#{6位}`，丢 alpha）；`versionName()` 读 `PackageManager`，失败返回空串。

## 数据流 / 生命周期

1. 点问号 → `AboutActivity` 启动 → `onCreate` 装配顶栏与版本 → 读构建期打进 `assets/` 的 HTML；CSS 颜色是 `{{...}}` 占位符，运行期用当前主题的 surface/onSurface/onSurfaceVariant/primary/surfaceVariant/outline 填，深浅色不需两套 HTML。
2. 页内 `#license`/`#third-party`/`#privacy` 锚点在 WebView 内跳转；GitHub 链接与来源行的仓库地址都走系统浏览器（`openExternally`），联网发生在浏览器。
3. 深浅色切换会重建 Activity 并重注颜色；返回箭头 `onSupportNavigateUp` 直接 `finish`。
4. 异常：HTML 缺失 → 提示没打包 README；无 WebView → README 原文等宽显示；外链打不开 → Toast `about_open_link_failed`。

## 依赖（入向 / 出向）

### 入向

- `app/entry`：`MainActivity` 的 `helpButton` 点击（`startActivity(Intent(this, AboutActivity::class.java))`）。
- `app/ui`：`activity_about.xml`、`about_*` 文案、`Theme.Hellorename`（必须 NoActionBar）、`ic_help`。
- `build/docgen`：`assets/readme.html` 与 `assets/readme.md`；占位符集合由 `tools/md2html.py` 定义，必须与 `themed` 同步。
- `test/instrumentation`：`AboutPageTest` 4 条（入口/返回、资产内容与无 `<img>`/`<script>`、顶栏与版本行、来源行链接）。

### 出向

- 系统 WebView、`androidx.appcompat`、`MaterialColors`、`PackageManager`、系统浏览器（`ACTION_VIEW`）；`assets/` 只读，无网络/权限/第三方库。

## 不变量与坑

- WebView 安全开关是硬约束：`javaScriptEnabled=false`、`domStorageEnabled=false`、`allowFileAccess=false`、`allowContentAccess=false`、缩放全关；`loadDataWithBaseURL(null, …)` 让页面没有 origin。别为「显示更完整」打开任何一项或改用 GitHub baseUrl。
- 只允许本地内联 CSS + 锚点：远程链接必须在 `shouldOverrideUrlLoading` 交给系统浏览器；其它 scheme 落到 WebView，靠两个 allow 开关兜底。
- 来源行的链接目标是 `Linkify` 从 `about_source` 文案里识别出来的：改文案里的域名/地址会直接改掉链接，两份 locale 要一起改；该行装 `LinkMovementMethod`，布局里**不能**再给 `aboutSource` 加 `android:textIsSelectable`（会抢走点击，链接失效）。
- 七个主题占位符必须全部替换：漏一个 CSS 就静默降级；`md2html.py` 只自检模板含全部 token，不检查 App 侧。
- 主题必须 AppCompat/Material3 系（`setSupportActionBar`、Material 颜色属性依赖它）；别给 AboutActivity 加 `configChanges`（尤其 `uiMode`），否则颜色停在旧主题。
- Manifest 的 `exported=false` + 无 intent-filter 是安全边界，别为测试加 filter；模拟器门禁用 UI 点击进页面。
- 版本号只读 `PackageManager`；README 是构建时快照，不会运行时更新。

## 已知问题 / 技术债

- `applyEdgeToEdge` 与 `MainActivity` 版本几乎重复（少 IME 分支）；门控与 inset 类型需同步改。
- `openExternally` 只捕获 `ActivityNotFoundException`，其它 `startActivity` 异常会让点击崩掉，概率低但无兜底。
- `versionName()` 失败返回空串，版本行渲染成「HelloRename 」（尾随空格）；`about_source` 的仓库地址仍硬编码在两个 locale 的 strings 里（链接目标由它派生，两份都要改）；运行期只判断 HTML 存在与否，不校验内容损坏。

## 待验证

- 无 WebView 设备上的 Markdown 兜底没有实测（CI 模拟器带 WebView）。
- 页内 `#license` 锚点在 `loadDataWithBaseURL(null, …)` 下的实际滚动未真机点过；测试只断言 HTML 里有 `href="#license"`。
- 来源行链接在 API 24–35 的点击路径没有断言（CI 只跑 API 36）。
- About 页在 API 35+ 的 inset/顶栏位置没有专门断言（只断言 56dp 与标题）。
