# 里程碑与验证参考

记录跨变更仍然成立的事实：测试计数、CI 门禁、已知 flaky、取证条件。**不要在这里写单个模块的现状**（那是 `.agents/maps/` 的职责），也不要写历史流水（那是 `docs/rounds/`）。

## 当前测试计数

| 套件 | 数量 | 位置 | 跑在哪 |
| --- | --- | --- | --- |
| JVM 单元测试 | **112** | `app/src/test/java/moe/hellorename/` | QA（`gradle test`） |
| API 37 instrumentation | **24** | `app/src/androidTest/java/moe/hellorename/` | emulator-ui（`connectedDebugAndroidTest`） |

增删测试后必须同步：README「构建」一节、CHANGELOG 对应版本、本表。计数以 CI 报告里的实际条数为准——数不对说明有测试被跳过或没被收集。

## 关键常量（唯一来源）

这些数字只在这里维护；代码常量由 `tools/facts_check.py` 对照本表校验，README / 地图 / PRIVACY 只复述。
改代码常量或改表后若不一致，QA 会直接红（M-4 的「同一事实多处写」由此变成可验证）。

| 事实 | 值 | 代码来源 |
| --- | --- | --- |
| 未交付缓存 TTL | 10 分钟 | `CacheCleaner.UNDELIVERED_TTL_MS` |
| 已交付缓存 TTL | 24 小时 | `CacheCleaner.DELIVERED_TTL_MS` |
| 后台宽限（离开界面后多久开始算未交付） | 30 分钟 | `MainActivity.BACKGROUND_GRACE_MS` |
| 未知大小流复制上限 | 2 GB | `CacheCleaner.MAX_UNKNOWN_STREAM_BYTES` |
| 文件名 UTF-8 上限 | 240 B | `FileNameUtils.MAX_NAME_BYTES` |
| 扩展名长度上限 | 12 字符 | `FileNameUtils.MAX_EXT_LENGTH` |
| 顶栏高度 | 56dp | `res/values/dimens.xml` |
| versionName | 2.4.4 | `app/build.gradle.kts` 默认值 |
| versionCode | 32 | `app/build.gradle.kts` 默认值与 `build.yml` floor |

## CI 门禁（三道）

1. **QA**（push `main` / PR）：`gradle test` → `tools/count_check.py` 计数门禁 → `lintRelease` + `tools/lint_summary.py` 门禁 → `tools/agents_check.py` 知识层结构自检 → `tools/facts_check.py` 常量/版本号校验 → `assembleRelease`（`.debug` 包名）→ `tools/qa_check.py --require-tools` 体检。
2. **emulator-ui**（QA 与发布共用）：API 37 AVD（镜像 `37.0`，x86_64，`default` target）跑 instrumentation（24 条，跑完由 `count_check.py` 核对条数）；覆盖顶栏 56dp/单标题/深浅色、关于页（含来源行仓库链接）、主流程、多文件、文本、未知兜底、文件夹转文本。测试后上传 grep 截图与 UI dump 作为 artifact。
3. **Release**（push `v*`）：checkout 后先校验 tag 指向 `main`、跑知识层结构自检，`needs: emulator-verify`；然后自己跑 `gradle test` + `lintRelease` + Lint 门禁（tag 不触发 QA，这是硬门禁），签名 Secrets 必须齐全（缺了直接失败），构建/体检/发布；Release notes 由 `tools/changelog_notes.py` 按 tag 从 CHANGELOG 抽取。

CI 固定环境：JDK 17、Gradle 9.6.0（`gradle/actions/setup-gradle` 安装，仓库无 wrapper）、AGP 9.4.1、Kotlin 2.4.21、compileSdk/targetSdk 37、minSdk 24。模拟器：API 37（镜像 `37.0`）、`x86_64`、`-no-window -gpu swiftshader_indirect -no-snapshot`，KVM 由 workflow 开权限。

## 已验证的发布事实

### v2.4.4（2026-12-27）

- Release：https://github.com/llllllllqq/hellorename/releases/tag/v2.4.4（APK 5,987,807 B + `SHA256SUMS.txt` 88 B；当前 latest）
- tag `v2.4.4` = `577b891`；Release workflow run `52038859310`（workflow run number 31）：模拟器 job 2m48s、发布 job 2m53s；tag→main、结构自检、常量门禁、单测 112、Lint 门禁、build-tools 断言、模拟器 24 条、`qa_check --require-tools` 全部通过
- `versionName 2.4.4`、`versionCode **32**`（run number 31；floor 32；上一 Release 正文 versionCode=31；Publish 已写回 `versionCode: 32`）
- `minSdk 24`、`targetSdk 37`；唯一权限 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；`AboutActivity exported=false`
- APK SHA-256 `24ca5f85e44e4187d6cb4b8ed4320043aae38e80e6ac2437d8551a9f9cf1ff89`（`sha256sum -c`、aapt2 badging、apksigner 均通过）；证书仍是 `3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca`
- `assets/readme.html` 47,178 B、`assets/readme.md` 24,337 B；`qa_check --require-tools` 46 PASS / 0 FAIL / 0 WARN
- 发布前 QA run `52038497342`：JVM **112** / API 37 instrumentation **24** 全绿（0 失败）；Release workflow 的模拟器门禁也覆盖 24 条

### v2.4.3（2026-12-06，2026-12-20 重发）

- Release：https://github.com/llllllllqq/hellorename/releases/tag/v2.4.3（APK 5,987,735 B + `SHA256SUMS.txt` 88 B）
- tag `v2.4.3` = `c267541`；Release workflow run `47596158666`：tag→main、结构自检、常量门禁、单测 112、Lint 门禁、build-tools 断言、模拟器 24 条、`qa_check --require-tools` 全部通过（本轮新增门禁首次在正式发布路径生效）
- `versionName 2.4.3`、`versionCode **30**`（run number 30；floor 30；上一 Release 正文尚无 `versionCode:` 行，previous=0 走 floor 兜底；Publish 已写回 `versionCode: 30`，下一次会走 +1 路径）
- `minSdk 24`、`targetSdk 36`；唯一权限 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；`AboutActivity exported=false`
- APK SHA-256 `d3a702fa083699c9a22c556bdad7366a788052e95c63ca5ff92a5ab0964c8be0`（`sha256sum -c`、aapt2 badging、apksigner 均通过）；证书仍是 `3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca`
- `assets/readme.html` 47,082 B、`assets/readme.md` 24,263 B；dex 里能查到本轮新增符号（`MultiSelection`、`withProviderTimeout`、`saveTarget`、`consumeColdStartForce`、`FilePathGuard`、`hashCopiedFile`）
- QA run `47595782206`：JVM **112** / API 36 instrumentation **24** 全绿（0 失败），count/facts 门禁均通过
- 2026-12-20 重发：重跑原 Release workflow（run `47596158666` attempt 2，tag 仍指向 `c267541`）；`versionName` 保持 2.4.3，`versionCode` 按单调规则由 30 变成 **31**（previous=30 → +1）。APK 5,987,735 B 覆盖上传、`SHA256SUMS.txt` 同步更新；新 APK SHA-256 `34c926c697b0a6ac8da927a83a4bf2eb885d437b89548ad7862574db8816c702`，下载后 `sha256sum -c` 通过，`qa_check --require-tools` 46 PASS / 0 FAIL，v2/v3 签名与发布密钥证书一致均通过；Release 正文的 `versionCode` 已同步为 31

### v2.4.2（2026-12-06）

- Release：https://github.com/llllllllqq/hellorename/releases/tag/v2.4.2（APK 5,975,607 B + `SHA256SUMS.txt` 88 B）
- tag `v2.4.2` = `6a47579`；Release workflow run `47592695304`：tag→main 校验、单测 90、`lintRelease` + Lint 门禁、结构自检、模拟器 24 条、4 个签名 Secrets、APK 体检全部通过（新增的发布前门禁首次在正式发布路径生效）
- `versionName 2.4.2`、`versionCode **29**`（run number，floor 29）；`minSdk 24`、`targetSdk 36`；唯一权限 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；`AboutActivity exported=false`
- APK SHA-256 `41f4a77b9bc39de12966ca31c381115362ed9d63746e3cb3f49ae58fd5ca9cf5`（下载后 `sha256sum -c`、aapt2 badging、apksigner 均通过）；证书仍是 `3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca`
- `assets/readme.html` 45,954 B、`assets/readme.md` 23,353 B
- dex 里能查到本次修复的符号（`copyLimit`、`mark delivered threw after save`），且不再引用 `takePersistableUriPermission`
- 发布前 QA run `47592352022`：JVM **90** / API 36 instrumentation **24** 全绿（0 失败）

### v2.4.1（2026-12-06）

- Release：https://github.com/llllllllqq/hellorename/releases/tag/v2.4.1（APK 5,975,103 B + `SHA256SUMS.txt` 88 B）
- tag `v2.4.1` = `00735b4`；Release workflow run `47590397677`（`needs: emulator-verify`、知识层自检、4 个签名 Secrets、体检全绿）
- `versionName 2.4.1`、`versionCode **28**`（run number，floor 27）；`minSdk 24`、`targetSdk 36`；唯一权限 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；`AboutActivity exported=false`
- APK SHA-256 `c283221b5a61b5fe50ad337e390f66f72c4c3059a23996157424f94ed6e874b5`（下载后 `sha256sum -c`、aapt2 badging、apksigner 均通过）；证书仍是 `3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca`
- `assets/readme.html` 45,524 B、`assets/readme.md` 23,086 B（README 随 2.4.1 文案更新）
- QA run `47589992867` 的模拟器证据：24 条 instrumentation 全绿（`AboutPageTest` 4 条，含来源行链接用例）

### v2.4.0（2026-12-03，2026-12-05 重发）

- Release：https://github.com/llllllllqq/hellorename/releases/tag/v2.4.0
- 证书 SHA-256：`3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca`（发布密钥，不是 debug 证书；`qa_check.py` 的期望值）
- `targetSdk 36`、`minSdk 24`；APK 内唯一权限 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`
- `assets/readme.html` 42,749 B（构建产物，随 README 变化）
- `AboutActivity exported=false`、无 intent-filter
- `sha256sum -c SHA256SUMS.txt` 通过
- 2026-12-05 重发：重跑原 Release workflow（run 47088036705 attempt 2），versionCode 保持 **26**、versionName/证书不变；重构建后 APK SHA-256 变为 `dbe743acd266a8a223ada9a87f1b55b8c1ab119d0d7d4fb5401479d56c92646a`（原 `b0c94e0b…c6ebb2`），`SHA256SUMS.txt` 已覆盖，下载后 `sha256sum -c`、aapt2 badging、apksigner 均通过；关于页仍是 tag 版 README（`assets/readme.html` 42,749 B、不含后续新增的「仓库结构」一节）。

这些值会随版本变化：发布后把新的证书/包信息补到这里，旧值不用删（带版本号即可）。

知识层结构的机械自检（`tools/agents_check.py`）已随 QA 与 Release 上线：索引不一致 / 地图缺段、乱序或超预算 / 行号引用 / 决策头格式错误都会让对应 workflow 直接红。

## 已知 flaky 与验证盲区

- **同 UID 陷阱**：`app/src/debug` 的 `TestFolderProvider` 与被测 App 同 UID，`ContentProvider.enforceReadPermissionInner()` 对同 UID 直接放行。instrumentation 绿**不代表**跨应用 URI 授权成立；涉及跨应用授权的行为必须真机取证，取证命令见 README「已知限制」。
- **`wt` 回退 / 240 字节截断 / 取消清理 / API 28 的 SAF 写入**：只有 JVM 单测或代码审查覆盖，模拟器门禁不覆盖这些分支；改动它们要人工验证并写进提交说明。
- **设备门禁只覆盖 API 37 默认 AVD**（未指定 `sw≥600dp` 平板 profile）：API 36 及以下运行时、API 28 的 SAF 保存等仍无设备覆盖；也不覆盖 `sw≥600dp` 大屏/桌面窗口，targetSdk 37 的大屏方向/可调整大小行为需另行验证。
- **首次 Android 模拟器启动**：GitHub runner 上偶发 boot 超时（30 分钟 job 上限）；重跑通常能过，连续失败再查 `emulator-ui.yml` 的 KVM 步骤。
- **Provider 卡死/超时、PFD 复用、多文件 >100、无扩展名保存名**：只有 JVM 逻辑测试或代码审查覆盖，模拟器门禁不覆盖；改动这些路径要人工验证并写进提交说明。
- **Lint 门禁**：`lint_summary.py` 对 `lintRelease` 的 XML 结果做门禁，报告路径写死 `app/build/reports/lint-results-release.xml`；改报告名/变体名会让门禁读不到结果而失败。

## 取证条件（写结论时用）

- 模拟器/真机截图、UI dump、instrumentation 报告都在 Actions artifact `emulator-ui-evidence`（本地复现时在 `app/build/reports/ui/`，不要提交）。
- OEM 行为（MIUI/HyperOS 等）只能标「推断」，取证用 `adb logcat`、`adb shell dumpsys activity activities`、`adb shell cmd package query-activities`。
- 文档/源码结论分四类记录：官方文档事实 / AOSP 框架源码事实 / 真机取证 / 推断——引用要能点开（markdown 链接）。
