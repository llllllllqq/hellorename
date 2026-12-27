# 界面资源与视觉规则（app/ui）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/ui"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 只跟随系统深浅色，不提供自定义配色/开关

- **What**: 只用 `DayNight` 主题的默认白底黑字 / 黑底白字两套配色；没有颜色选择器、没有手动切换开关。
- **Why**: 工具类应用不该为配色增加设置面；系统深浅色是用户预期，跟随它最不容易出错，也避免维护多套主题资源。
- **Tradeoffs**: 用户不能微调颜色；OEM 主题可能影响观感。
- **Watch out**: 新增颜色必须同时定义 day/night（`values/colors.xml` + `values-night/`），否则某一模式会落到低对比度。
- **Source**: f307df6

### D2: 系统 ActionBar 关闭，全屏只有一个 56dp 顶栏

- **What**: 主题里 `windowActionBar=false` / `NoActionBar`；页面自己放一个 56dp 的 MaterialToolbar，标题只出现一次，顶栏与页面同色。
- **Why**: v1.3.0 曾出现上下两个标题；统一成一个工具栏后视觉干净，也能放右侧按钮（清空缓存、关于）。
- **Tradeoffs**: 每个页面都要自己处理 toolbar 与返回箭头。
- **Watch out**: 模拟器 UI 门禁断言「只有一个标题 + 顶栏高度 56dp」，改布局/主题会让 CI 直接红（见 `test/instrumentation`）。
- **Source**: f307df6、6706c59

### D3: edge-to-edge 由根布局让出 inset，不靠系统对话框式的全屏

- **What**: Android 15+ 强制 edge-to-edge；两个 Activity 都关掉系统 ActionBar、由根布局按状态栏/导航栏/IME 的 inset 加 padding，顶栏始终在状态栏下方。
- **Why**: targetSdk 36+ 下系统不再自动给内容让位；不处理 inset 会让顶栏被状态栏盖住、输入框被键盘遮住。
- **Tradeoffs**: 每个页面都要正确消费 insets；改根布局要同步改。
- **Watch out**: 不要在子 View 上乱加 `fitsSystemWindows`，会把两套 inset 逻辑叠加成双倍留白。
- **Source**: 6cfbc54、f2f61bc

### D4: 顶栏右侧只放两个按钮：清空缓存 + 关于/帮助

- **What**: 垃圾桶（二次确认后清空缓存）与问号（打开关于页）并排放在顶栏右侧，都是 48dp 点击区、`?attr/colorOnSurface` 着色、有 contentDescription。
- **Why**: 两个功能都低频但需要随手可达；放在顶栏不挤占主界面输入区。
- **Tradeoffs**: 顶栏右侧空间有限，再加按钮要重新考虑布局。
- **Watch out**: 按钮顺序（问号在垃圾桶左侧）和 48dp 点击区被 instrumentation 断言；文案进 `strings.xml`/`values-zh`。
- **Source**: 1d28ff9、155db9c

### D5: 关于页来源行不做可选中文本，改用 LinkMovementMethod 承接链接点击

- **What**: `activity_about.xml` 的 `aboutSource` 去掉 `android:textIsSelectable`；链接 span 与 `LinkMovementMethod` 由 `app/about` 的 `showSourceLine()` 在运行期注入。
- **Why**: 可选中文本会让 TextView 用 `ArrowKeyMovementMethod` 处理触摸，来源行里的仓库地址链接收不到点击。
- **Tradeoffs**: 来源行不能长按复制；链接化之后复制地址的需求可以由浏览器地址栏承担。
- **Watch out**: 布局注释里写明了原因，别再给 `aboutSource` 加回 `textIsSelectable`，否则链接静默失效（无测试红）。
- **Source**: 35dda6b
