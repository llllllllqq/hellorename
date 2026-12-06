# 发布链路（ci/release）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: ci/release"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: tag 触发发布，`versionName` 来自 tag、`versionCode` 来自 CI run number（带 floor）

- **What**: push `v*` tag → Release workflow；`NAME="${GITHUB_REF_NAME#v}"`，`CODE=$GITHUB_RUN_NUMBER` 且不低于 build.yml 里的 floor。非 tag 的手动构建退化成 `0.0.1-dev.<run>`。
- **Why**: tag 是人的声明（版本语义），run number 天然单调递增、能覆盖安装；floor 保证早期低 run number 的包也不会比历史版本低。
- **Tradeoffs**: tag 打错 = 版本号错，不可回滚（只能删 tag 重打，且要先问）。
- **Watch out**: 改版本号要同时改 `app/build.gradle.kts` 默认值、build.yml 的 floor 与其上方注释、CHANGELOG 段落；三处不一致会导致「本地默认版」和「发布版」不同。
- **Source**: da16d2e、aa06764

### D2: 发布必须有模拟器门禁，`needs: emulator-verify`

- **What**: Release workflow 的第一个 job 复用 `emulator-ui.yml`；`release` job `needs` 它，模拟器不过就不会构建/发布。
- **Why**: 零权限/单顶栏/深浅色/主流程这些行为 JVM 单测测不到；发布前必须真机环境跑过一遍。
- **Tradeoffs**: 每次发布多 10–20 分钟；模拟器偶发 boot 超时会拖慢发布。
- **Watch out**: 不要让发布 job 绕过 `needs`；临时用 `workflow_dispatch` 手动跑时也要先确认 emulator job 绿。
- **Source**: 6706c59

### D3: tag 构建缺少签名 Secrets 时直接失败，不退化成 debug 签名

- **What**: Release job 第一步检查四项签名 Secrets（keystore / store password / key alias / key password），缺任一就 `::error::` 退出；解码后把证书 SHA-256 传给 `qa_check.py` 校验。
- **Why**: debug 签名的包不能覆盖安装正式版，发布出去用户只能卸载重装；宁可不发。
- **Tradeoffs**: fork/本地手动触发无法直接发布（预期）。
- **Watch out**: QA workflow 允许缺 Secrets（fork PR 正常现象），会用 `--allow-debug-cert`；两条路径的期望值不同，别抄错。
- **Source**: da16d2e

### D4: Release notes 由 CHANGELOG 按 tag 抽取，抽不到退化成「见 CHANGELOG.md」

- **What**: `tools/changelog_notes.py <tag> CHANGELOG.md` 找 `## [x.y.z]` 段落；找不到时输出退化文案而不是让发布失败。发布时再附证书 SHA-256 与校验命令。
- **Why**: CHANGELOG 已是唯一人工维护的变更来源，重复写 notes 容易不一致；退化文案至少保证发布不阻塞。
- **Tradeoffs**: 段落标题写错时 notes 质量下降但不报错，需要发完人工看一眼。
- **Watch out**: `## [x.y.z]` 必须与 tag 去掉 `v` 后完全一致；日期不影响匹配。
- **Source**: 254ea49、aa06764

### D5: 发布前在 release job 内重跑单测与 Lint，tag 必须指向 main

- **What**: `build.yml` 的 `release` job checkout 用 `fetch-depth: 0`；tag 构建先用 `git merge-base --is-ancestor HEAD origin/main` 校验，再跑 `gradle test` + `lintRelease` + `lint_summary.py`，全绿才继续签名构建。
- **Why**: `qa.yml` 只在 main push / PR 触发，tag push 不跑 QA；旧 release job 只有结构自检 + 体检，红单测 / Lint 的提交也能签名发版。
- **Tradeoffs**: 发布耗时多 1–2 分钟；同一套测试命令在 QA 与 Release 两处重复，需要同步维护。
- **Watch out**: 改测试 / Lint 命令要两处一起改；tag 必须从已验证的 main 打（AGENTS §5）。
- **Source**: a061049

### D6: versionCode 从上一 Release 推导单调值，发布前补工具断言与常量门禁

- **What**: `Resolve version` 用 `gh release view` 读最新 Release 正文的 `versionCode: N`，交给 `tools/version_code.py` 取 `max(run, floor, previous+1)`；Publish 把该行写回正文（重跑旧 tag 缺行时只补这一行）；构建前断言 build-tools/aapt2/apksigner 存在，并跑 `facts_check.py`。
- **Why**: `GITHUB_RUN_NUMBER` 会因 workflow 改名/重跑旧 tag 回退，旧 floor 只能人工维护；缺工具时体检降级会让发布包跳过零权限/签名检查。
- **Tradeoffs**: Release 正文多一行；重跑旧 tag 会得到更大的 versionCode（覆盖旧资产）。
- **Watch out**: 首次没有该行的历史 Release 只能靠 floor；改 floor/默认值/CHANGELOG 三处要一致（facts_check 会拦）。
- **Source**: dee3f05
