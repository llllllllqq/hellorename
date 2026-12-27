# 设备测试与门禁（test/instrumentation）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/test/instrumentation.md`。
>
> Verified: 2026-12-05（全量映射：通读 `app/src/androidTest/` 3 个测试类、`app/src/debug/` 的 provider 与 debug manifest、`emulator_ui_check.sh` 调用方式，并对照 AOSP `ContentProvider` 的权限检查；独立核验 12 条断言，全部 confirmed）
>
> Maintained: 2026-12-27（定点刷新：模拟器门禁升到 API 37）

## 职责

守 API 37 模拟器上的主流程与 UI 契约：复制/改名/发送/保存、配置重建、文本/多文件/未知兜底、校验值、清空缓存、关于页、56dp 顶栏与深浅色。共 24 条（MainActivityFlowTest 18、AboutPageTest 4、ThemeUiTest 2）；`app/src/debug/` 的 `TestFolderProvider` 与 debug manifest 只服务这里。

## 入口与关键类型

- 入口：`emulator_ui_check.sh` 跑 `gradle connectedDebugAndroidTest`，由 `emulator-ui.yml` 的 API 37 AVD 执行；QA/Release 复用。
- `MainActivityFlowTest`（`@RequiresApi(Q)`）：`ActivityScenario` + Espresso 覆盖 SEND 复制与重建、`ACTION_MAIN` 重进不清空、畸形 `EXTRA_STREAM`/`Parcelable[]`、文本模式、VIEW（带/无 type、文件夹）、filter 解析面不接管 `http(s)`、多文件只保存、文件夹纯文本、文本/链接/未知存为无 BOM `.txt`、清空缓存留活会话、校验值跨重建。
- `AboutPageTest`：问号在垃圾桶左侧、点击进入 `AboutActivity`；断言 `assets/readme.html` 含 MIT/Apache/`third-party`/`privacy` 锚点、无 `<img>`/`<script>`，`readme.md` 存在；关于页 56dp 与版本行；来源行恰好一个 `ClickableSpan`（文字就是仓库地址）、装了 `LinkMovementMethod`、`onClick` 不崩。
- `ThemeUiTest`：切浅/深色后断言 `supportActionBar == null`、标题唯一、56dp、纯色黑白；API 35+ 走 edge-to-edge（根 `paddingTop` = `toolbar.top`），低版本断言 `toolbar.top == 0` 与状态栏色。
- `waitForResumed`：`ActivityLifecycleMonitorRegistry.getActivitiesInStage(Stage.RESUMED)` 必须在 `runOnMainSync` 里调、轮询 5 秒按类型找——`ActivityScenario` 不提供“等另一个 Activity”。
- `FilePathGuard`（在 `app/src/main`，只被 debug provider 用）：documentId 结构与 canonical path 双校验，越界按文档不存在；JVM 用例归 `test/jvm`。
- `TestFolderProvider`：debug-only `DocumentsProvider`，authority `${applicationId}.testfolder`、`exported=true`、`MANAGE_DOCUMENTS`；在 `cacheDir` 造 `share-root/a.txt`、`sub/b.txt`。

## 数据流 / 生命周期

`@Before` 清 `CacheState` 与两份缓存目录；用例用 `FileProvider.getUriForFile` 造源或直接造 Intent → `ActivityScenario` 启动 → 轮询按钮可用（20 秒上限）→ 保存类按 `DISPLAY_NAME` 轮询 MediaStore 并清理。`connectedAndroidTest` 结束后应用被卸，脚本重装再截图。

## 依赖（入向 / 出向）

### 入向

- `app/entry`/`app/share-io`/`app/save`/`app/cache`/`app/about`/`app/ui`：被测行为、资源 id、`R.string.*` 与主题；`build/apk`：`AndroidJUnitRunner` 与 androidx.test/espresso。
- `app/src/debug`：provider 与 `MANAGE_DOCUMENTS`（仅 debug 合并）；`build/docgen`：`assets/readme.*` 是断言对象；`ci/emulator` 是唯一执行路径。

### 出向

- Android API 37（MediaStore、DocumentsProvider、`AppCompatDelegate`）与 `app/src/main` 的字符串/资源；无网络、无第三方测试库。

## 不变量与坑

- **同 UID 陷阱**：instrumentation 与被测 App 同 UID，`TestFolderProvider` 又在小包内；AOSP `ContentProvider.enforceReadPermissionInner` 对 `isSameApp(uid, myUid)` 直接返回 `PERMISSION_GRANTED`，`MANAGE_DOCUMENTS` 也拦不住。这些用例绿≠跨应用 URI 授权成立；文件夹分享在真机跨应用必然失败，跨应用授权结论必须真机取证。
- 别拿“文件夹能列子项”当行为证据：`folderShare_isTreatedAsPlainText` 断言的是 URI 当文本可改名/保存/转发；`queryChildDocuments`/`openDocument` 已无消费方。
- 这里跑 debug variant，包名 `moe.hellorename`；QA 的 release 构建才带 `.debug` 后缀，脚本/断言里手写的包名是硬编码。
- 断言硬编码英文默认文案（`Unrecognized share request`、`plain text`）与默认校验值（`hello from instrumentation` 的三组哈希）：改默认文案或测试源内容会直接让门禁红。
- `AboutPageTest` 同 UID 启动 `exported=false` 的关于页；不代表外部可拉起，`ci/emulator` 只能点问号。
- 新增 onNewIntent 用例需用 `it.intent = originalIntent` 收尾，否则 `close()` 超时。

## 已知问题 / 技术债

- `TestFolderProvider` 类注释仍写「验证文件夹递归展开」，与 2.1.0 后的纯文本行为不符。
- 只跑 API 37 默认 AVD（未指定 `sw≥600dp` 平板 profile）：API 36 及以下运行时、API 28 SAF 保存、`transferTo` 回退、取消以及 `sw≥600dp` 大屏/桌面窗口均无设备覆盖。
- 轮询依赖 `Thread.sleep`（慢 runner 有 flake 风险）；保存类崩溃会在设备上留 MediaStore 文件。

## 待验证

- CI 实际通过/耗时（run id）未拉取，仅按源码与脚本判断。
- 模拟器上 `cmd uimode night` 与 Espresso 主题切换的稳定性只有 CI 记录能证明。
- 同 UID 结论用的 AOSP 源码是本地缓存快照，未核对与目标 Android 版本一致。
