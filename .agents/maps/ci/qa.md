# 日常门禁（ci/qa）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/ci/qa.md`。
>
> Verified: 2026-12-05（全量映射：读 qa.yml、qa_check.py、lint_summary.py，对照 emulator-ui.yml/build.yml/app build，核验 CI run 47522179436 日志；15 条断言 confirmed）
>
> Maintained: 2026-12-06（定点刷新：agents_check 硬化、count/facts 门禁、--require-tools、PR 不注入签名 Secrets）

## 职责

main push / PR / 手动触发时跑 JVM 单测、Lint（脚本门禁）、构建 `.debug` release APK 并做出厂体检（`qa_check.py`）；并行跑模拟器 UI 门禁；发布归 `ci/release`，那边自己再跑体检。

## 入口与关键类型

- `.github/workflows/qa.yml`：`qa` job（Test + Lint + APK check）与 `emulator-verify`（`uses: ./emulator-ui.yml`）。
- `tools/qa_check.py`：APK 体检。从 `ANDROID_HOME`/`ANDROID_SDK_ROOT` 按版本元组找最新 build-tools 的 `aapt2`/`apksigner`；缺工具默认降级 WARN，传 `--require-tools` 时直接 FAIL。
- `tools/count_check.py`：实际 JUnit / instrumentation 条数对 `docs/milestones.md` 的「当前测试计数」，并抽查 README/AGENTS/地图的复述（M-12/M-4）。
- `tools/facts_check.py`：TTL/2GB/240B/56dp/versionName/versionCode 与代码常量、构建配置一致（M-4/M-5）。
- `tools/agents_check.py`：结构自检 + 蒸馏基线 git 校验 + 期望模块清单（需完整历史）。
- `tools/lint_summary.py`：Lint XML → 摘要 + 门禁，Fatal/Error 即失败；报告缺失也失败。

`qa_check.py` 的检查项（分组）：

- zip：无 `keystore.properties`/`local.properties`/`*.jks|keystore|p12|pepk`；manifest/dex/arsc 齐；`assets/readme.html`（>8192 B、含 `<h2`/MIT/Apache-2.0/`id="privacy"`、无 `<img>/<script`）与 `readme.md`；native 库/强制硬件仅 WARN。
- badging：包名=`--expect-package`、给了 `--expect-version-name` 才比；minSdk 24、targetSdk 36；除 `*.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` 外权限 FAIL（`uses-permission` 与 `uses-permission-sdk-23` 都算）；无 `application-debuggable`。
- manifest：`MainActivity` exported/singleTop、SEND/SEND_MULTIPLE/VIEW/MAIN+LAUNCHER、VIEW 显式 `content`+`*/*`；`AboutActivity` 不导出无 filter；FileProvider 名/authority/exported=false/grantUriPermissions=true/FILE_PROVIDER_PATHS；自用权限 signature 位。
- 签名：apksigner verify 通过、v2/v3=true；证书 SHA-256 可读，给了 `--expect-cert-sha256` 必须相等（显式传空串判 FAIL）；debug 证书需 `--allow-debug-cert`。

## 数据流 / 生命周期

1. 触发后 `qa` 与 `emulator-verify` 并行，QA 总状态两项都要绿。
2. `qa` 顺序：`gradle test` → `count_check.py`（JVM 条数）→ `gradle lintRelease` → `lint_summary.py` → `agents_check.py` → `facts_check.py` → 可选解码 keystore → `gradle assembleRelease -PversionName=0.0.1-dev.${run} -PversionCode=${run} -PapplicationIdSuffix=.debug` → `qa_check.py --expect-package moe.hellorename.debug --expect-version-name … --require-tools`（+ `--expect-cert-sha256` 或 `--allow-debug-cert`）→ 上传 qa-report。
3. 签名：`pull_request` 事件直接跳过解码并把签名相关 env 置空（PR 一律 debug 证书 + `--allow-debug-cert`）；其它事件有 `SIGNING_KEYSTORE_BASE64` 才解码，四项 Secrets 必须齐全，keytool 取证书 SHA-256，解析为空直接失败。
4. 任一 step 非零即 job 红（qa_check 任一 FAIL 退出 1，WARN 不拦）；lint_summary/agents_check/qa_check 都写 `GITHUB_STEP_SUMMARY`。

## 依赖（入向 / 出向）

### 入向

- Git 事件（main push/PR/dispatch）与签名 Secrets。
- `build/apk`（Gradle 版本、`-P` 覆盖、`applicationIdSuffix`、签名 env、lint DSL）、`build/docgen`（`assets/readme.*`）、`test/jvm`、`ci/emulator`、`knowledge-loop`（`tools/agents_check.py`）。

### 出向

- `ci/emulator`（`uses:`）、GitHub Checks / Step Summary / qa-report artifact。
- `ci/release` 不消费本 workflow：tag 由它触发，只 `needs` 模拟器，并在 release job 内自己跑 `gradle test`/`lintRelease`/`agents_check.py`/`qa_check.py`。

## 不变量与坑

- QA 构建必须带 `.debug` 后缀：否则与正式包同名，`qa_check.py` 的包名/authority 期望也要同步改；`--expect-package` 决定 provider authority（`<pkg>.fileprovider`），忘传即误报。
- `qa_check.py` 的期望值（包名、SDK、四个 action、AboutActivity、FileProvider、assets、权限、v2/v3、证书）必须与 manifest/代码/docgen 同步。
- Lint 门禁靠 `lint_summary.py` 退出码；Gradle 的 `abortOnError=false` 只保证报告能生成，脚本拿不到报告也返回 1。
- 知识层结构自检（`agents_check.py`）也在 QA 链路里：只有 error 拦（退出 1），warning 放行；改索引/地图后它红了会阻塞 QA。
- 证书一致性只在有 `--expect-cert-sha256` 时校验；fork PR 走 `--allow-debug-cert` 不算发布校验。
- 禁止本地跑 Gradle；emulator-verify 也是 QA 的一部分（模拟器红则 QA 红，内部归 `ci/emulator`）。

## 已知问题 / 技术债

- versionCode 只记 INFO 不校验；QA 的 `-PversionCode=${GITHUB_RUN_NUMBER}` 可能小于 release floor（单调性/floor 只在 `ci/release`）。
- minSdk/targetSdk 解析失败、native 库、强制硬件特性只是 WARN，门禁放过。
- 无 Secrets 时签名门禁放行 debug 证书且不比对（fork PR 有意；发布 workflow 要求 Secrets 齐全）；keytool 已加 `pipefail`、空指纹直接失败，不再退化成跳过。
- tag 发布不消费 QA workflow：release job 自己跑 test/lint/agents/facts/qa_check，不依赖 QA 的 run 状态（tag 必须指向 main 由 Release 自己校验）。
- lint 报告与 APK 路径硬编码，改变体名/构建类型要同步 workflow。

## 待验证

- fork PR 的实际签名路径依赖 Secret 配置；本机无法验证「无 Secret 必退回 debug 签名」。
- 本轮 QA run 46 PASS/0 FAIL/0 WARN/12 INFO，aapt2/apksigner 缺失的降级路径未被触发。
