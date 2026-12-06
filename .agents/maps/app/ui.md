# 界面资源与视觉规则（app/ui）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/ui.md`。
>
> Verified: 2026-12-05（全量映射：通读 `res/`、两个布局、Manifest theme、两 Activity 的 inset/Toolbar 与 `ThemeUiTest`/`AboutPageTest`；核验 14 条断言）
>
> Maintained: 2026-12-06（定点刷新：来源行链接、新增 3 条多文件/超时文案）

## 职责

拥有 `app/src/main/res/`（`xml/file_paths.xml` 归 `app/share-io`）与视觉硬规则：跟随系统的黑白两套配色、Material3 NoActionBar 主题、固定 56dp 顶栏、两个布局、全部文案（英文默认 + `values-zh`）、图标，以及 Android 15+ edge-to-edge 下根布局让出系统栏/刘海的结构。`applyEdgeToEdge` 代码属 `app/entry`/`app/about`，本模块只有资源与规则。

## 入口与关键类型

- 主题 `Theme.Hellorename`：父 `Theme.Material3.DayNight.NoActionBar`，把主要 Material 颜色属性与 `android:colorBackground`/`windowBackground`/`statusBarColor`/`windowLightStatusBar` 映射到自定义颜色与 `is_light_theme`，不为深色另建主题。
- 颜色 `values`/`values-night` 成对（白底黑字 / 黑底白字），`brand_*` 也走黑白，`status_error` 深浅不同，`ic_launcher_background` 只在 `values`；两套 `bools.xml` 只有 `is_light_theme`；`dimens.xml` 只有 `top_bar_height = 56dp`（刻意不用 `?attr/actionBarSize`）。
- 布局：`activity_main.xml`（顶栏、帮助/清空缓存两个 48dp 触摸区、输入与操作区、进度、校验值区、警示语，外层 `ScrollView`）、`activity_about.xml`（56dp `Toolbar` + 版本行 + 来源行 + `readmeContainer`；来源行不是可选中文本，链接由 `AboutActivity.showSourceLine` 注入）。
- 文案：`values/strings.xml`（英文默认）与 `values-zh/strings.xml`，93 个 `string` + 3 个 `plurals`，key 一一对应；中文 `plurals` 只有 `other`。
- 图标：`ic_help`/`ic_delete`（24dp vector，用 `app:tint="?attr/colorOnSurface"`）；启动图标 `mipmap-anydpi-v26/ic_launcher`（前景+单色+背景色）与 API 24/25 的 `mipmap/ic_launcher` `layer-list` 退化版。

## 数据流 / 生命周期

1. Manifest 在 `application` 挂 `Theme.Hellorename`，两 Activity 共用；深浅色只由系统 `uiMode` + `values-night` 决定，无应用内开关。
2. 两 Activity 在 `setContentView` 后调各自 `applyEdgeToEdge`（代码归 `app/entry`/`app/about`，这里只记视觉规则；改 inset 逻辑去那两张地图）：仅 API ≥ 35 才 `WindowCompat.setDecorFitsSystemWindows(false)`，再按 `systemBars() | displayCutout()` 给根布局设 padding；`MainActivity` 底部取 `max(bars.bottom, ime.bottom)` 配合 `adjustResize`，`AboutActivity` 无 IME 分支。顶栏始终 56dp，状态栏区域由根布局 padding 让出。
3. `MainActivity` 的 `Toolbar` 是普通 View（`app:title` 写死应用名、未 `setSupportActionBar`，故 `supportActionBar == null`）；`AboutActivity` 才 `setSupportActionBar` 并开返回箭头。系统 ActionBar 由 NoActionBar 保证不存在；深浅色切换会重建 Activity（`uiMode` 未声明 `configChanges`）。

## 依赖（入向 / 出向）

### 入向

- `app/entry`/`app/about`：两个 Binding 字段与布局 ID 绑定；inset 由各自 `applyEdgeToEdge` 施加。
- `app/share-io`/`app/save`/`app/cache`：大量 `R.string.*` 状态/Toast/确认框文案。
- `test/instrumentation`：`ThemeUiTest`/`AboutPageTest` 是本模块 CI 门禁（56dp/单标题/黑白配色）。

### 出向

- `com.google.android.material`、`androidx.appcompat`、`androidx.core` 控件、系统 `?android:attr/*`；无自定义字体/位图/第三方库。

## 不变量与坑

- 主题必须 NoActionBar（两 Activity 都是 `AppCompatActivity`）：恢复系统 ActionBar 会出现第二个标题。
- 顶栏固定 56dp，不改 `?attr/actionBarSize`、不加 elevation/分割线；CI 断言高度恰好 56dp 且背景纯色。
- 只允许白底黑字 / 黑底白字两套配色：颜色只放 `values`/`values-night` 同名资源，控件颜色走 `?attr/colorOnSurface` 等主题属性，不写死。
- 文案 key 两份一一对应（93 个 string + 3 个 plurals、带参占位符一致）；布局/代码禁止硬编码文案；`plurals` 按 name 对应不按 quantity。
- 图标 vector 的 `fillColor` 只是占位黑，颜色靠 `app:tint`；复用时必须自给 tint，否则深色可能看不见。
- edge-to-edge 仅 API ≥ 35 由代码接管：根布局 padding 已让出系统栏/刘海，子 View 别再重复 padding；API < 35 走主题属性，改配色两条路径要一起改。
- `MainActivity` 的 Toolbar 不是 ActionBar，`AboutActivity` 的才是；`xml/file_paths.xml` 归 `app/share-io`。

## 已知问题 / 技术债

- `status_nothing_shared` 两种语言都定义，却没有代码/布局引用（死文案）。
- 状态栏配色有两条来源（主题属性与 API ≥ 35 的 `applyEdgeToEdge`）；`ThemeUiTest` 的 `statusBarColor` 断言只在 SDK < 35 执行。
- `values-zh` 的 `plurals` 只有 `other`（英文有 `one`/`other`），新增复数文案容易只改英文。

## 待验证

- RTL（`supportsRtl="true"`）布局镜像未在 CI 验证；RTL 语言回退英文文案但布局镜像。
- 大字体（`fontScale`）下 `activity_main` 是否截断未验证；深浅色截图靠人工复核。
