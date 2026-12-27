# 模拟器 UI 门禁（ci/emulator）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/ci/emulator.md`。
>
> Verified: 2026-12-05（全量映射：通读 `emulator-ui.yml`、`emulator_ui_check.sh`、`qa.yml`/`build.yml` 的调用点与 `app/src/androidTest/` 三个测试类；独立核验 11 条断言，全部 confirmed）
>
> Maintained: 2026-12-27（定点刷新：AVD 升到 API 37.0，平台/镜像包名均为 android-37.0）

## 职责

在 GitHub 托管的 API 37.0 AVD 上跑 `connectedDebugAndroidTest`，再以浅色/深色各做一次「主界面截图 → 点问号进关于页 → 截图」的取证；任何一步失败都非 0 退出。它是 QA 的并行 job，也是 Release 的硬前置门禁（`needs: emulator-verify`）。

## 入口与关键类型

- `emulator-ui.yml`：只有 `on: workflow_call`，没有 push/PR/dispatch；job `emulator` 限时 30 分钟。步骤：checkout → JDK 17 → setup-gradle 9.6.0 → udev 放开 `/dev/kvm` → `gradle --version` → `reactivecircus/android-emulator-runner@v2`（`api-level: '37.0'`，平台/镜像包均 `android-37.0`，x86_64、关动画、`-no-window`）执行脚本 → 上传证据。
- 测试跑完后有 `Instrumentation test count gate`（`tools/count_check.py --android`，与实际条数/文档比对）。
- `emulator_ui_check.sh`（`set -euxo pipefail`）：先 `gradle --no-daemon connectedDebugAndroidTest`；再从 `app/build/outputs/apk/debug/app-debug.apk` 重装 debug 包并 `pm path moe.hellorename` 验活。
- `capture`：`cmd uimode night no|yes` → force-stop → `am start -W -n moe.hellorename/.MainActivity` → 截图 → `uiautomator dump` → 断言层级含 `package="moe.hellorename"` → 内嵌 Python 按 `resource-id` 以 `:id/helpButton` 结尾的节点取 bounds 中心点击 → 截图 → 断言含 `resource-id="moe.hellorename:id/aboutVersion"` → 返回。失败先落 logcat。
- 证据：`app/build/reports/ui/` 的截图/UI dump/logcat；workflow 另传测试报告，`if: always()`。

## 数据流 / 生命周期

`qa.yml` 与 `build.yml` 各有一个 `emulator-verify` job 复用本 workflow；`build.yml` 的 `release` 用 `needs` 依赖它。顺序：起 AVD → 跑 24 条 instrumentation（源码归 `test/instrumentation`）→ 测试结束应用被卸 → 重装 → 浅色取证 → 深色取证 → 失败即整条 workflow 失败、Release 不再构建。

## 依赖（入向 / 出向）

### 入向

- `ci/qa` 与 `ci/release`：两个调用方，后者以 `needs` 挡住发布。
- `test/instrumentation`：24 条用例、`AndroidJUnitRunner`、debug APK 包名。
- `app/ui`：56dp 顶栏、深浅色、`helpButton`/`aboutVersion` 的 id 是断言对象。
- `build/apk`：debug variant 的 applicationId 是 `moe.hellorename`，不带 `.debug`（后缀只在 QA 的 release 构建里由 `-PapplicationIdSuffix` 注入）。

### 出向

- GitHub 托管 runner 的 KVM/x86_64、emulator-runner、Android SDK API 37 镜像（包名 `android-37.0`）；`upload-artifact` 存证据。无外部服务与凭据。

## 不变量与坑

- 门禁契约是「失败 = 阻止发布」：脚本新增步骤不能吞错；`dump_ui` 的 `|| true` 后必须用 `test -s` 兜底。
- 必须重装 debug APK：`connectedAndroidTest` 结束会卸载被测应用，否则 `am start` 起不来、截图只拍到桌面。
- `APP_ID` 固定 `moe.hellorename`：改 `applicationIdSuffix` 注入方式时必须同步脚本。
- 关于页 `exported=false`，不能 `am start`，只能点问号；改 `helpButton` 的 id 会让脚本红。
- 56dp/配色断言在 `ThemeUiTest`，脚本只保证「界面起来且进得去关于页」；截图仅证据、不做像素断言。
- 上传路径 `app/build/reports/androidTests/` 是 AGP 报告约定，路径变了证据会静默缺失（`if-no-files-found: warn` 不失败）。
- API 37 的平台包和系统镜像包都带 minor 版本（`platforms;android-37.0` / `system-images;android-37.0;...`）；runner 会用 `api-level` 拼两者，必须写 `'37.0'`，写 `37` 会尝试安装不存在的 `android-37`（首次 API 37 CI 即因此失败）。

## 已知问题 / 技术债

- 只覆盖 API 37 默认 AVD（未指定 `sw≥600dp` 平板 profile）：API 36 及以下运行时、API 28 的 SAF 保存、`transferTo` 少传回退、取消/截断都无设备门禁；也不覆盖 `sw≥600dp` 大屏/桌面窗口（targetSdk 37 的大屏方向/尺寸行为需另行验证）。
- 只有 `workflow_call`，不能单独手动重跑，只能重跑 QA/Release。
- 调用方与 reusable workflow 各装一次 JDK/Gradle。
- 浅/深色切换与点击之间靠 `sleep(2/3)` 等 UI 生效，慢 runner 有 flake 风险。

## 待验证

- 实际 CI 运行记录（卸载/重装、首帧耗时）未拉取；本机禁止跑 Gradle，未实测。
- AGP 9 下 `app/build/reports/androidTests/`、`androidTest-results/connected/` 的实际路径未核对（上传缺失只 warn 不失败）。
- 模拟器 runner `v2` 与 Gradle 9.6/AGP 9 的兼容性只由 workflow 声明，未在本机验证。
