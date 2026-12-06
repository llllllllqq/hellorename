# 日常门禁（ci/qa）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: ci/qa"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: QA 用 `.debug` 包名 + dev 版本号构建 release APK

- **What**: `assembleRelease -PversionName=0.0.1-dev.<run> -PversionCode=<run> -PapplicationIdSuffix=.debug`；`qa_check.py` 带 `--expect-package moe.hellorename.debug --expect-version-name …`。
- **Why**: QA 包和正式包同时装在手机上不冲突；版本号避开正式号段，避免被误当发布包。
- **Tradeoffs**: FileProvider authority 随包名变化，期望值必须一起传。
- **Watch out**: 忘了 `--expect-package` 会让 qa_check 按正式包名误报；改后缀要同步期望与 `qa_check.py`。
- **Source**: 254ea49

### D2: Lint 门禁用脚本 + 退出码，而不是 Gradle `abortOnError`

- **What**: Gradle 侧 `abortOnError=false` 保证报告总能生成；`tools/lint_summary.py` 解析 XML，Fatal/Error 即失败、报告缺失也失败。
- **Why**: 需要「汇总 + 门禁」两份输出；Gradle 直接 abort 时拿不到可读摘要。
- **Tradeoffs**: 多一个脚本与硬编码报告路径。
- **Watch out**: 改 lint 报告名/变体名要同步脚本；CI 里要让 `lintRelease` 的失败也传到门禁（`if: always()`）。
- **Source**: 5b6c2be、254ea49

### D3: APK 出厂体检（qa_check.py）是硬门禁，覆盖零权限/身份/资产/签名

- **What**: 校验包名、版本、minSdk/targetSdk、唯一权限（`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；`uses-permission` 与 `uses-permission-sdk-23` 两侧都查）、`MainActivity` 四条 action + `AboutActivity` 不导出、FileProvider、`assets/readme.*` 内容、v2/v3 签名、证书 SHA-256、无密钥残留；缺 aapt2/apksigner 时相关检查降级 WARN。
- **Why**: 这些正是「零权限 / 不联网 / 可覆盖安装」卖点的可验证边界；任何一项被破坏都不该发版。
- **Tradeoffs**: 期望值与 manifest/代码/docgen 强耦合，改任何一边都要同步体检脚本。
- **Watch out**: 体检脚本失败会阻止发布；不要为了让 CI 绿去放宽期望，先判断是不是功能真的变了。
- **Source**: 254ea49、f48da2e

### D4: fork PR 没有签名 Secrets 时放行 debug 证书（仅自测）

- **What**: 有 `SIGNING_KEYSTORE_BASE64` 才解码 keystore 并取证书 SHA-256；没有时输出空 cert，`qa_check.py` 用 `--allow-debug-cert`。
- **Why**: fork 拿不到 Secrets，但 QA 仍应验证构建与体检；不能因此把所有人的 PR 卡死。
- **Tradeoffs**: 该路径不校验证书与发布密钥一致，不能当发布校验。
- **Watch out**: 发布 workflow 走另一条路（缺 Secrets 直接失败）；不要把 QA 的放宽逻辑带到发布。
- **Source**: da16d2e

### D5: 证书指纹解析失败必须失败，不能退化成「跳过一致性检查」

- **What**: build/qa 两处 keytool 管道都 `set -euo pipefail`，解析出的 `DIGEST` 为空直接 `exit 1`；`qa_check.py` 收到显式空 `--expect-cert-sha256` 判 FAIL，不再是静默跳过。
- **Why**: 旧实现 `DIGEST` 为空时给 `qa_check` 传空串，`if expect_cert:` 让「证书与发布密钥一致」整条检查消失，只剩 DN 是否含 "Android Debug" 的弱判断——门禁静默失效比放宽更危险。
- **Tradeoffs**: 口令 / alias 配置错误会直接挡住发布，需要修环境而不是绕过。
- **Watch out**: QA 的「无 Secrets」分支（fork PR）仍保留 `--allow-debug-cert`，不要把发布侧的要求混进那条分支。
- **Source**: a061049

### D6: 把「可机械校验的知识层/计数/常量」全接进 QA，并按事件隔离 Secrets

- **What**: `agents_check.py` 硬化（0 模块 FAIL、`.agents/modules.expected` 集合比对、`Last distilled` sha 必须是 HEAD 祖先、decisions 也查行号、`--max-bytes` 不可自调、`Verified` 过期 warning）；新增 `count_check.py`（JVM/instrumentation 条数与文档复述）与 `facts_check.py`（关键常量/版本号唯一来源）接入 QA；`qa_check --require-tools`；PR 事件跳过 keystore 解码并把签名相关 env 置空，一律 `--allow-debug-cert`。
- **Why**: 旧 QA「跑了测试但不核对条数」「知识层解析失败会 PASS 0」「同仓 PR 代码可读到生产 keystore」，这些都是门禁/隔离层面的可绕过点。
- **Tradeoffs**: QA 需要完整 git 历史（fetch-depth: 0）并多两个 python 步骤；PR 不再验证生产签名链路。
- **Watch out**: 测试条数/关键常量改动先同步 `docs/milestones.md`，否则门禁按设计变红。
- **Source**: dee3f05
