# 发布链路（ci/release）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/ci/release.md`。
>
> Verified: 2026-12-05（全量映射：通读 `build.yml`、`changelog_notes.py`、`qa.yml` 的签名/版本处理、`app/build.gradle.kts` 的版本默认值与签名接线、CHANGELOG 顶部结构；独立核验 12 条断言，全部 confirmed）
>
> Maintained: 2026-12-27（定点刷新：v2.4.4 实发 31→32 已验证、实际产物/证书与 Publish 回写）

## 职责

把 `v*` tag 变成带签名的 GitHub Release：先过模拟器门禁，再校验签名 Secrets、解析版本、`assembleRelease`、APK 体检、生成校验和与 notes、创建/覆盖 Release；`workflow_dispatch` 只构建不发布。

## 入口与关键类型

- `build.yml`：`push tags ['v*']` + `workflow_dispatch`，`contents: write`，`concurrency: release-<ref>`（不取消进行中的发布）。job `emulator-verify`（复用 `emulator-ui.yml`）与 `release`（`needs`）。`release` 的 checkout 用 `fetch-depth: 0`，之后依次跑 `Verify tag is on main`、`agents_check.py`、`facts_check.py`、`Unit tests`/`Android Lint`/`Lint gate`、`Require Android build-tools`（aapt2/apksigner 必须可执行，M-8），全绿才继续。
- `Require signing secrets`：四项 Secrets（keystore / store password / key alias / key password）任一为空即失败。
- `Decode signing keystore`：base64 → `$RUNNER_TEMP/release.jks`，`keytool` 取首个 `SHA256:` 去冒号转小写，输出 `cert`/`file`；还依赖 `SIGNING_STORE_PASSWORD`、`SIGNING_KEY_ALIAS`。管道 `set -euo pipefail`，解析不出指纹直接 `exit 1`（空指纹会让证书一致性检查静默跳过）。
- `Resolve version`：tag 时 `versionName` = tag 去 `v`，否则 `0.0.1-dev.<run>`；`versionCode` 由 `tools/version_code.py` 取 `max(run number, floor 32, 上一 Release 正文 versionCode + 1)`；注释记录历史 tag→run 映射。Publish 会把 `versionCode: N` 写回 Release 正文供下一次推导。
- `Build release APK`：`assembleRelease -PversionName -PversionCode`，签名四件套走环境变量。
- `Collect APK`：`dist/hellorename-<ver>.apk` + `SHA256SUMS.txt`。
- `QA check APK`：`tools/qa_check.py`（归 `ci/qa`），带 `--expect-version-name`、`--expect-cert-sha256`。
- `Publish`：仅 tag；`changelog_notes.py "$TAG" CHANGELOG.md ... || true`，拼接证书指纹与校验命令；已有 Release 则 `upload --clobber`，否则 `create`。
- `changelog_notes.py`：去 `v`，正则匹配 `## [x.y.z]`/`## vx.y.z`/`## x.y.z`，收到下一个 `## ` 为止；抽不到就打印「见 CHANGELOG.md」并返回 0。

## 数据流 / 生命周期

tag 推送 → checkout（完整历史）→ tag→main 校验 → 结构/常量自检 → JDK/Gradle → 单测/Lint 门禁 → build-tools 断言 → 校验 Secrets → 算证书指纹 → 解析 name/code（单调 versionCode）→ 构建 → 收集 + 校验和 → `qa_check --require-tools` → 上传 artifact（retention 7 天）→ 若 tag 是 `refs/tags/v*` 则抽 notes、补 `versionCode:` 行并创建/覆盖 Release。`release` 在 `emulator-verify` 绿后才开始；dispatch 无 tag，构建 + 体检后停。

## 依赖（入向 / 出向）

### 入向

- `ci/emulator`：`needs` 前置，不通过不发布。
- `build/apk`：`-PversionName`/`-PversionCode`、签名配置、`applicationId`；`keystore.properties.example` 是本地字段说明。
- `ci/qa`：`qa_check.py` 的期望值（包名、versionName、证书、v2/v3 签名）。
- `docs`：`CHANGELOG.md` 是 notes 唯一来源；README 记录版本约定与 Secrets 表。
- Secrets：`SIGNING_KEYSTORE_BASE64`/`SIGNING_STORE_PASSWORD`/`SIGNING_KEY_ALIAS`/`SIGNING_KEY_PASSWORD`。

### 出向

- GitHub Release（APK + `SHA256SUMS.txt` + notes）与 Actions artifact；runner 的 `keytool`、`gh`（`GH_TOKEN: github.token`）。无第三方上传。

## 不变量与坑

- **tag 就是 versionName**：tag 打错版本号就错；发布前必须 `HEAD == origin/main`、CI 绿、`git log` 确认。
- `versionCode` = `max(run number, floor, 上一 Release 正文 versionCode + 1)`；每次发版同步 `app/build.gradle.kts` 默认值、`build.yml` floor/注释、`docs/milestones.md` 常量表与 `CHANGELOG.md`。
- CHANGELOG 标题不被正则匹配时 notes 退化成「见 CHANGELOG.md」，**不报错**；脚本异常也被 `|| true` 吞。
- Secrets 四件套必须齐全：`Require` 在构建前统一校验，缺任何一个都会明确报错。
- 证书指纹由 keystore 现算并与 `qa_check` 对比；换密钥要先改预期（README 里的 SHA-256 也要同步）。
- Release 已存在时 `upload --clobber` 只换资产，不更新 notes/标题。
- 重跑同一 tag 会按 previous+1 抬高 versionCode，但 Publish 只在正文缺 `versionCode:` 行时补写，已有行不更新；2026-12-20 重发 v2.4.3 时出现 APK versionCode=31、正文仍为 30，已人工把正文改到 31；2026-12-27 新 tag v2.4.4 发布时正文缺该行，Publish 正常写入 `versionCode: 32`。

## 已知问题 / 技术债

- notes 失败被静默吞掉（`|| true` + 空正文回退），发版说明质量无门禁。
- 版本号「三处一致」仍要人工一起改，但 `facts_check.py` 会拦漂移；versionCode 已由上一 Release 推导，不再依赖人工抬 floor。
- Notes 抽取失败仍被 `|| true` 静默吞掉（未在本轮 P0–P2 范围内）。
- README 已说明「tag 构建缺 Secrets 直接失败、QA 无 Secrets 退回 debug 签名」；本 workflow 与 Gradle 的 debug 回退行为一致（Gradle 在无签名配置时回退 debug，Release job 在缺 keystore 时提前失败）。
- `workflow_dispatch` 的 `0.0.1-dev.<run>` 预演不覆盖发布路径（Publish 跳过）。

## 待验证

- `keytool` 在 JDK 17 下输出格式（取首个 `SHA256:` 行）在 v2.4.2/v2.4.3/v2.4.4 发布里已验证。
- versionCode 单调推导的「上一 Release + 1」路径已在 v2.4.3 重发（previous=30 → 31）验证；v2.4.4 由 floor 32 与 previous+1 同为 32（run number 31）得到 32，不能单独区分二者；下一次正式版发布仍以届时 Release 正文为准。
- release APK 的包名/权限/签名等体检细节归 `ci/qa` 地图，本图只记调用契约。
