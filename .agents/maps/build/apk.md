# APK 构建配置（build/apk）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/build/apk.md`。
>
> Verified: 2026-12-05（全量映射：读根 `build.gradle.kts`、`settings.gradle.kts`、`gradle.properties`、`app/build.gradle.kts` 非 docgen 部分、`keystore.properties.example`、`.gitignore`，对照三个 workflow 与 CI run 47522179436 日志；核验 14 条断言，全部 confirmed）
>
> Maintained: 2026-12-27（定点刷新：compileSdk/targetSdk 37；v2.4.4 默认版本 2.4.4/32、floor 32）

## 职责

定义 APK 身份/版本/签名/SDK/构建特性/依赖与工具链版本；无 wrapper，CI 用 `gradle/actions` 装 Gradle 9.6.0。docgen/CI 分别归 `build/docgen`/`ci/*`。

## 入口与关键类型

- 根 `build.gradle.kts`：`buildscript` 固定 KGP 2.4.21；`com.android.application` 9.4.1 `apply false`；仓库 google/mavenCentral。
- `settings.gradle.kts`：`pluginManagement`（google/mavenCentral/gradlePluginPortal）；`dependencyResolutionManagement` 设 `FAIL_ON_PROJECT_REPOS`；`include(":app")`。
- `gradle.properties`：JVM/编码、parallel/caching、`useAndroidX`、`nonTransitiveRClass`、`buildconfig=false`。
- `app/build.gradle.kts`（除 `androidComponents`）：签名来源、版本号/applicationId、`android {}`（compileSdk/targetSdk 37、minSdk 24、签名配置/`optimization`/compileOptions 17/viewBinding/lint/packaging）、`kotlin { compilerOptions }` JVM 17、dependencies。
- `keystore.properties.example`：本地签名模板（4 个 key），被 `.gitignore` 忽略。
- 缺签名四件套时 `logger.warn` 列出缺项（回退 debug 签名的行为不变，但日志里必须可见）。

## 数据流 / 生命周期

1. 配置期读根 `keystore.properties`，每个 key 用 `secret(propKey, envKey)` 回退到 `SIGNING_STORE_FILE`/`_STORE_PASSWORD`/`_KEY_ALIAS`/`_KEY_PASSWORD` 这组 env；4 个全齐才建 release signingConfig（v1/v4=false、v2/v3=true），否则 release 用 debug 签名。debug signingConfig 同样显式设 v1/v4=false、v2/v3=true，保证无 Secrets 的 PR QA 也过 v2/v3 体检。
2. 版本与包名：`-PversionName`（默认 2.4.4）、`-PversionCode`（默认 32）、`-PapplicationIdSuffix`（默认空）→ `applicationId = "moe.hellorename$suffix"`；namespace 固定（Activity 名不变），FileProvider authority 为 `${applicationId}.fileprovider`。
3. `assembleRelease` 产出 `app/build/outputs/apk/release/app-release.apk`；release 的 `optimization { enable = false }` ⇒ 不混淆/不 shrink。QA 传 `.debug` 后缀与 `0.0.1-dev.<run>`，Release 只传 tag 版本。
4. lint 在 Gradle 侧放行（`abortOnError=false`、`checkReleaseBuilds=false`），`assembleRelease` 不跑 lint；门禁在 `ci/qa` 的 `lintRelease` + `lint_summary.py`。

## 依赖（入向 / 出向）

### 入向

- `ci/qa`：`gradle test/lintRelease/assembleRelease`、`-P` 覆盖、签名 env。
- `ci/release`：`-PversionName`/`-PversionCode`（floor 32 在 `build.yml`）与签名 Secrets。
- `ci/emulator`：`assembleDebug`/`connectedDebugAndroidTest`、`testInstrumentationRunner`；`build/docgen` 共用同一 Gradle 文件。

### 出向

- 所有变体 APK；`qa_check.py` 校验包名/SDK/权限/签名；`AboutActivity` 从 `PackageManager` 读 versionName。

## 不变量与坑

- `optimization { enable = false }` 是刻意保留的（AGP 9 新 DSL），别顺手打开；打开会改变 APK 组成并需同步地图。
- 不再 apply `org.jetbrains.kotlin.android`：AGP 9 内置 Kotlin 提供 `kotlin {}` 扩展；KGP 只在根 buildscript classpath 改。
- `FAIL_ON_PROJECT_REPOS`：依赖仓库只能写在 `settings.gradle.kts`，模块里加 `repositories` 会配置失败。
- `-PapplicationIdSuffix` 只改 applicationId、不改 namespace；改 namespace 会让 `qa_check.py` 的 Activity 期望与 QA 的 `--expect-package` 同时失效。
- 无 Secrets 时 release 退化 debug 签名是刻意兜底；证书一致性只有带 `--expect-cert-sha256` 的路径才校验。
- 版本号三处同步：`app/build.gradle.kts` 默认值、`CHANGELOG.md`、`build.yml` floor（32），并由 `tools/facts_check.py` 机械核对；`qa_check.py` 只把 versionCode 记 INFO。
- `buildconfig=false`：没有 BuildConfig，不要新增 `BuildConfig.*` 引用；版本号只能走 `PackageManager`。
- minSdk 24 要求 v2 签名，release 与 debug 两条 signingConfig 的方案配置都与 `qa_check.py` 的 v2/v3 断言耦合，别单独关。
- core-ktx 当前 1.18.0；1.19+ 要求 compileSdk 37（当前已满足）。依赖升级与平台升级分开验证，不要顺手改运行时依赖。

## 已知问题 / 技术债

- `gradle.properties` 的 `buildconfig=false` 在 AGP 9 已废弃：CI 日志每次告警，可删但先确认无 `BuildConfig` 引用。
- 本机禁止跑 Gradle，配置只能由 CI 验证；本地构建要自装 Gradle 9.6.0（README 已写）。

## 待验证

- AGP 9.4.1 + Gradle 9.6.0 + JDK 17 的兼容性只由 CI 绿证明；KGP 2.4.21 在「AGP 内置 Kotlin」下的实际编译版本未本地验证（CI 日志的 Kotlin 版本行无法区分 Gradle 嵌入 Kotlin 与 app 编译器）。
- AGP 升级后 `optimization{}` 是否仍等价于不 minify/shrink，需复核 AGP 文档。
