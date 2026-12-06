# Modules

模块注册表。`.agents/maps/`、`.agents/decisions/` 与提交信息里的 `MODULE:` 决策块都以这里的 ID 为索引键；
ID 里的 `/` 映射为子目录（`app/cache` → `.agents/maps/app/cache.md`）。
一个文件里的不同职责可以分属不同模块，条目末尾写明边界归属，避免两张地图说法冲突。

## 产品代码（app/）

- `app/entry` — `MainActivity` 的 Activity 生命周期、四类入口与模式分派：`app/src/main/java/moe/hellorename/MainActivity.kt` 中的 `onCreate`、`onNewIntent`、`onSaveInstanceState`、`onStart`/`onStop`/`onDestroy`、`applyEdgeToEdge`、`handleShareIntent`/`handleViewIntent`、`collectAllUris`/`collectText`/`buildTextPayload`/`describeIntent`、`restoreSession`/`restoreMulti`/`restoreText`，以及 `app/src/main/AndroidManifest.xml` 里 `MainActivity` 的声明与六条 `intent-filter`（MAIN、SEND、SEND_MULTIPLE、VIEW×3）；`ShareMode` 状态机、`singleTop` 复用、配置变更重建后的状态恢复、入口优先级与「同一进程里再来一个分享」的处理。布局文件归 `app/ui`，复制/改名/保存/清理算法分别归 `app/share-io`/`app/save`/`app/cache`。
- `app/share-io` — 源加载与复制管线：`MainActivity.kt` 中的 `loadSource`/`loadMulti`/`loadText`、`prepareTextFile`/`writeTextCache`（文本落盘）、`readSourceMeta`/`readMultiMeta`/`scanMulti`/`queryDocumentMime`/`isDirectoryUri`/`multiDisplayName`、`startCopy`/`ensureRoomThenCopy`/`copyUriToFile`/`tryFastCopy`/`streamCopy`/`copyFile`/`outcomeFor`、进度与代际校验 `onCopyProgress`/`onHashProgress`/`isStale`、校验值展示与复制 `showChecksums`/`hideChecksums`/`readChecksums`/`copyChecksumsToClipboard`；`StreamCopier.kt`；`app/src/main/res/xml/file_paths.xml` 与 Manifest 里的 `FileProvider` 声明（`cacheDir/shared/` 是唯一对外暴露的路径）。`FileDigestUtils.kt` 归 `app/digest`，但调用方是本模块。
- `app/save` — 发送与保存到下载：`MainActivity.kt` 中的 `onSendClicked`/`forwardOriginalShare`/`prepareThenAct`/`startShare`、`onSaveClicked`/`saveMulti`/`saveUriToTree`/`saveViaMediaStore`/`saveViaSaf`、`finishWithToast`，以及 `handedOutPaths`（已交出去的路径禁止再 rename/删除）、交付标记的写入与回滚调用点。保存 MIME 推断 `FileNameUtils.chooseSaveMime`/`mimeForSaving` 也归本模块（其余名字处理归 `app/naming`）。
- `app/cache` — 缓存规则与磁盘操作：`CacheCleaner.kt`（TTL、活会话、空间预留、`isNoSpace`）与 `CacheStore.kt`（会话命名、扫描/清理、交付标记原子写、状态目录），以及 `MainActivity.kt` 里的调用点（会话登记/注销、`shouldCleanup` 节流、冷启动与空间不足时的强制清理、手动清空按钮）。`shared/` 目录名与 `file_paths.xml` 的耦合由 `CacheStore` 的注释钉住。
- `app/naming` — 文件名处理：`FileNameUtils.kt` 中除保存 MIME 以外的部分——拆分/清洗（非法字符、bidi、C0/C1）、UTF-8 字节截断（240 B）、扩展名锁定与 12 字符上限、时间戳默认名、Toast 省略。`chooseSaveMime`/`mimeForSaving` 归 `app/save`。
- `app/digest` — 校验值计算：`FileDigestUtils.kt`（`FileChecksums`、`hashFile` 的 MD5/SHA-1/SHA-256 单次回读、零读保护、`toHex`）。
- `app/ui` — 界面资源与视觉规则：`app/src/main/res/` 下的布局（`activity_main.xml`、`activity_about.xml`）、`values*`（字符串/主题/颜色）、图标与 drawable；`xml/file_paths.xml` 归 `app/share-io`。另含顶栏 56dp、系统 ActionBar 关闭、深浅色两套默认配色、Android 15+ edge-to-edge 的 inset 约定。`applyEdgeToEdge` 的代码分属 `app/entry`/`app/about`；资源与规则归本模块，CI 的 UI 门禁见 `test/instrumentation`。
- `app/about` — 关于/帮助页：`AboutActivity.kt`（WebView 加固、主题色注入、README 锚点与远程链接分流、来源行的仓库地址链接 `showSourceLine`、资产缺失兜底、版本号读取）；`activity_about.xml` 归 `app/ui`，README→HTML 的生成管线归 `build/docgen`。

## 构建与发布（build/、ci/）

- `build/docgen` — 构建期文档生成：`app/build.gradle.kts` 里的 `androidComponents` 接线与 `GenerateReadmeHtmlTask`、`tools/md2html.py`、`app/build/generated/readme/` 产物与 `assets/readme.html`/`assets/readme.md` 约定、输入文档（`README.md`/`LICENSE`/`THIRD_PARTY_NOTICES.md`/`PRIVACY.md`）的自检规则。Gradle 文件其余部分归 `build/apk`。
- `build/apk` — APK 构建配置：`app/build.gradle.kts` 的版本号/applicationId/签名/`optimization { enable = false }`/依赖与 SDK 级别，根 `build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`、`keystore.properties.example`；仓库没有 Gradle wrapper，CI 用 `gradle/actions` 安装固定版本。
- `ci/qa` — 日常门禁：`.github/workflows/qa.yml`、`tools/qa_check.py`（APK 出厂体检）、`tools/lint_summary.py`（Lint 门禁）；QA 构建用 `.debug` 包名后缀与 `--expect-package` 约定。
- `ci/emulator` — 云端模拟器门禁：`.github/workflows/emulator-ui.yml`、`.github/scripts/emulator_ui_check.sh`（API 36 AVD、重装 debug APK、UI dump/tap、截图与报告 artifact）。被测的 instrumentation 代码归 `test/instrumentation`。
- `ci/release` — 发布链路：`.github/workflows/build.yml`（`needs: emulator-verify`、签名 Secrets 校验、构建/体检/创建 Release）、`tools/changelog_notes.py`（按 tag 从 CHANGELOG 抽 release notes）、`versionName`/`versionCode` 的来源约定。发版操作步骤见 `docs/release.md`。

## 测试（test/）

- `test/jvm` — JVM 单元测试：`app/src/test/java/moe/hellorename/`（88 条）与「纯 `java.io` 规则层可单测」的约定；不依赖 Android 框架。
- `test/instrumentation` — 设备测试与门禁用例：`app/src/androidTest/java/moe/hellorename/`（24 条）与 `app/src/debug/`（`TestFolderProvider`、debug manifest 的 `MANAGE_DOCUMENTS` 仅限 debug）。包含顶栏 56dp、深浅色、关于页、主流程与同 UID 陷阱的取证说明。

## 文档与知识层（docs/、.agents/）

- `docs` — 人类可读文档与对外声明：`README.md`、`CHANGELOG.md`、`CONTRIBUTING.md`、`SECURITY.md`、`PRIVACY.md`、`THIRD_PARTY_NOTICES.md`、`LICENSE`，以及 `docs/`（`design.md`、`milestones.md`、`tooling.md`、`release.md`、`rounds/`）；README 同时是「关于」页的构建输入（生成管线归 `build/docgen`）。
- `knowledge-loop` — 横向关注点：本文件、`AGENTS.md`、`.agents/maps/`、`.agents/decisions/`、`.agents/skills/`、`docs/milestones.md`、`tools/agents_check.py`；规定改动前读什么、提交时写什么、地图/决策如何维护，以及结构自检怎么跑。
