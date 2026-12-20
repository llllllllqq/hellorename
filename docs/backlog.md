# 待办：外部评审吸收清单（2026-12-06）

> 状态：**除 L-11 外全部关闭**。P0 随 v2.4.2、P1/P2 随 v2.4.3（tag `c267541`，Release run `47596158666`）修复；L-11 只做了「精确依赖版本 + Dependabot 盯 Action」这一半（lockfile/verification-metadata 需要在 CI 里跑 Gradle 生成，模拟器镜像 revision 也不在 `android-emulator-runner` 的输入面里）。本表保留作为复查清单：以后回归时按行重跑对应门禁/用例。
>
> 2026-12-20：按用户要求删除 `.github/dependabot.yml`，关闭常规版本更新 PR；保留 Dependabot alerts 与 Automatic dependency submission 做安全告警。下文 L-7/L-11 里「Dependabot 盯 Action/版本更新」的旧表述以此为准。
>
> 来源：[`docs/rounds/v2.4.1-peer-review.md`](rounds/v2.4.1-peer-review.md)（外部同行评审原文，审计基线 `dd17500`，即 v2.4.1 发布前）。本文件是「待办」，不是现状快照；现状看 `.agents/maps/`。
>
> 判定口径：`✅` 已抽查代码/配置属实 · `⚠️` 部分属实或前提已变（备注里写清） · `❓` 只有报告描述、我还没逐条复核。行号以评审基线为准，产品代码在 2.4.1 没改，行号大体仍可用；文档/测试计数/版本号已经变了。

## 0. 辩证结论（先看）

报告整体**可信**：我抽查了 30 条左右（`.gitignore`、workflow、`tools/*.py`、`MainActivity` 关键路径、地图/决策），绝大多数结论成立，且报告自己区分了「已记录问题」与「新发现」。

需要辩证看的三点：

1. **基线是 `dd17500`（v2.4.1 之前）**。少数前提已经变化：测试计数已 24 不是 23；versionCode 默认/floor 已从 20 → 27；2.4.1 起新提交开始写 `# Decisions` 并蒸馏。但报告指出的**结构性**问题（人工三处同步、run number 无单调性、决定文件历史来源不可复核）依然在。
2. **少量「严重」项依赖威胁模型边缘**：S-5 需要恶意 `ContentProvider` 谎报 `SIZE`；M-11 的 `javascript:`/`data:` 链接在 JS 关闭下不可直接利用，属防御纵深。它们值得修，但顺序可以排在 S-6/M-14/S-3 之后。
3. **报告没提但同样成立的一点**（我顺手发现）：`.verify/` 只是靠本机 `.git/info/exclude` 才没被提交，`/tmp` 禁写策略下其它机器克隆后就会暴露；S-1 因此比报告写的更值得先修。

**建议顺序**：S-6 保存被删 → S-3 发布无测试门禁 → S-5 2GB 可绕过 → M-14 永久目录授权 → S-1 `.gitignore` → S-4/M-7/M-8 门禁 fail-open → M-1/M-2 知识层自检空转 → 其余。

## 1. P0：安全 / 用户数据 / 发布可信度

| # | 项 | 判定 | 核对结果 | 建议 |
| --- | --- | --- | --- | --- |
| S-6 | 保存成功后 Activity 销毁会删掉已发布的 Downloads 文件 | ✅ 已修（279d525） | `SaveResult.Success` 分支先 `markDelivered(source)` 再做 Toast；`pendingMediaUri` 到 `finally` 才清。此时 `onDestroy` → `cancelOperations()` → `saveJob.cancel()`，`catch (CancellationException)` 和 `onDestroy` 的 `deleteMedia(media)` 都会删掉已 `IS_PENDING=0` 的成品；界面还会提示「上次保存被中断」 | 成功拿到 `out` 后立刻清 `pendingMediaUri`/标记 `delivered=true`，`deleteMedia` 前判 delivered；补一条「保存成功瞬间 recreate」的设备用例 |
| S-3 | 发布链路不跑单测 / Lint，tag 可以指向任意提交 | ✅ 已修（a061049） | `build.yml` 的 `release` job 步骤只有 checkout → 结构自检 → JDK/Gradle → Secrets → keystore → 版本 → 构建 → 体检 → 发布；没有 `gradle test` / `lintRelease`。`qa.yml` 只 `push: branches: [main]` + PR，tag 不触发 | 二选一：release job 内补 test+lint，或让 tag push 触发 QA 且 `needs: qa`；再加「tag 必须指向 main 且该 sha QA 绿」校验 |
| S-5 | 谎报 `OpenableColumns.SIZE` 可绕过 2GB 上限写满存储 | ✅ 已修（279d525） | `need > 0L` 时 `maxBytes = -1L`，`StreamCopier` 把 `-1` 当 `Long.MAX_VALUE`；`need` 来自发送方 Provider 的 `SIZE`，`hasRoomFor(free, 1)` 必然过 | 已知大小也设上限（`min(2GB, free - reserve)`，或至少 `min(need, 2GB)`）；补 `need > 0` 路径的单测（`CacheCleanerTest` 只测了纯函数） |
| M-14 | 多文件保存永久持有用户目录读写授权 | ✅ 已修（279d525） | 目录选择回调里 `takePersistableUriPermission(tree, READ or WRITE)`；全仓库无 `releasePersistableUriPermission`；`docs/rounds/v1.3.2-fix-plan.md` 只要求删了单文件路径 | 删调用与 `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`；确认 `openOutputStream` 只靠临时授权就够 |
| S-1 | `.gitignore` 没有 `.verify/`，四处文档说已忽略 | ✅ 已修（a061049） | `.gitignore` 只有 `.tooling/`、`.gradle-home/`、`.android-user/`；本机靠 `.git/info/exclude` 的 `.verify/` 才干净。`AGENTS.md` §1.9/§4、`docs/tooling.md`、`commit-context` 技能都声称已忽略；`docs/release.md` 的发版步骤用 `git add -A` | `.gitignore` 加 `.verify/`；发版步骤改用显式 `git add <路径>` |
| S-4 | 零权限门禁漏 `uses-permission-sdk-23` | ✅ 已修（a061049） | `qa_check.py` 的 manifest 树只找 `uses-permission`，badging 正则也只匹配 `uses-permission:` | 两侧同时查 `uses-permission-sdk-23`；并把「权限列表为空」与「解析失败」区分开 |
| M-7 | 空指纹让证书一致性门禁整条消失 | ✅ 已修（a061049） | `build.yml` / `qa.yml` 的 keytool 管道没有 `pipefail`；`DIGEST` 为空时传 `--expect-cert-sha256 ""`，`if expect_cert:` 为假，只比较 DN 里有没有 "Android Debug" | `set -o pipefail`；解析空指纹直接失败；`qa_check.py` 把空字符串与未提供区分 |

## 2. P1：CI / 工具 / 知识层可信度

| # | 项 | 判定 | 核对结果 | 建议 |
| --- | --- | --- | --- | --- |
| M-1 | 蒸馏基线停在 bootstrap，checker 不校验 | ✅ 已修（dee3f05） | `DISTILLED_RE` 只做正则，sha 不校验存在/祖先/落后；`decisions/` 多数仍是 `HEAD = 9f70044`（about/ui/test/instrumentation 已随 2.4.1 前移） | checker 校验 `Last distilled` 的短 sha 在历史里存在且是祖先；知识层改动提交必须同时蒸馏对应模块 |
| M-2 | `agents_check.py` 在两种改动下空转 exit 0 | ✅ 已修（dee3f05） | `if entries:` 包住全部检查；`MODULE_RE` 要求严格 `` - `id` — desc ``，格式漂移 → `PASS: 0 个模块`；没有期望模块清单，整模块删除只 warning | 注册表解析 0 条即 FAIL；维护期望模块 ID 清单（或最小数量）；`PATH_LINE_RE` 也用于 decisions |
| M-8 | 工具缺失时关键门禁降级 WARN 且 exit 0 | ✅ 已修（dee3f05） | `qa_check.py` 找不到 build-tools/aapt2/apksigner 时只 `add(WARN)`，只有 FAIL 才返回 1；发布链路没有「build-tools 必须存在」前置；`find_build_tools` 用字符串排序挑最新（`9.0.0` 会排在 `36.0.0` 前） | 发布模式对「工具缺失」判 FAIL；build.yml 先断言 aapt2/apksigner 存在；按版本元组排序 |
| M-9 | versionCode = run number，无单调性门禁 | ✅ 已修（dee3f05） | 2.4.1 已把 floor 20 → 27、注释补 v2.4.0/26；但默认值 27 仍低于已发布的 28，workflow 改名/重跑会让 run number 回退 | 用「已发布最大值 + 1」派生，或加 CI 校验「新 versionCode > 所有已发布 tag 的 versionCode」 |
| M-5 | 版本号三处一致当前被违反 | ✅ 已修（dee3f05） | 2.4.1 修了 20/20 的漂移；根因（三处手写：`build.gradle.kts` 默认值、`build.yml` floor/注释、CHANGELOG）仍在，且 2.4.1 之后默认 27 又落后于已发布 28 | 见 M-9；`docs/release.md` 的「三处一致」改成脚本化校验 |
| M-4 | 同一事实写进 3–8 个文件，无一致性门禁 | ✅ 已修（dee3f05） | 计数/TTL/2GB/版本号多处重复（报告列了出处）；地图原则是「现状」，决策 `What` 里却放了 10 分钟/24 小时/2GB 等现状数字 | 计数、TTL、2GB、versionCode 收敛到单一来源（`docs/milestones.md`），其余文件引用；checker 可选做引用一致性检查 |
| M-3 | 地图断言过期（knowledge-loop 说 decisions 只覆盖部分） | ✅ 已修（fe09b70） | `maps/knowledge-loop.md` 仍写「decisions 只覆盖部分模块」，实际 17/17 全覆盖；checker 不查断言 | 定点刷新该地图；在「已知问题」里保留「checker 不核对断言」的提醒 |
| M-11 | `md2html.py` 表格丢失静默通过、占位符自检是死代码 | ✅ 已修（fe09b70） | 渲染与自检都用 `line.lstrip().startswith("\|")`，无前导竖线的 GFM 表格两边一起漏；`THEME_TOKENS` 检查的是 `TEMPLATE` 自身拼出的页面，恒真 | 表格判定抽公共函数，并检测「像表格但缺前导竖线」的输入；删掉占位符死检查；`_link` 加 scheme 白名单（防御纵深） |
| M-12 | 测试计数没有门禁 | ✅ 已修（dee3f05） | `qa.yml` 只 `gradle test`，不解析报告条数；`emulator_ui_check.sh` 也不校验 instrumentation 条数；而 88/24 写在多处 | 从 JUnit/CTest XML 解析条数并与 `docs/milestones.md` 的期望值比对，不一致即红 |
| M-6 | 模块边界靠 `MODULES.md` 条目末尾手写归属，已互相越界 | ✅ 已修（本轮 docs 提交） | 抽查到 `applyEdgeToEdge` 确实同时归 `app/entry`/`app/about`；`digest` 地图的数据流段、`chooseSaveMime` 测试归属需要再逐条核对 | 复查时按报告列表逐项对照 `MODULES.md` 与地图；必要时把归属收窄成「唯一 owner + 调用方」 |
| M-10 | 三个 workflow 无 `concurrency`，`release`/`qa` 无 timeout | ✅ 已修（dee3f05） | 只有 `emulator-ui.yml` 有 30 分钟；连推两个 tag 会并发 `gh release create` / `--clobber` | 三个 workflow 加 `concurrency`（同一 tag 串行）+ 合理 `timeout-minutes` |
| L-5 | `distill-module`/`fable-mind` 在 AGENTS 没有入口 | ✅ 已修（本轮 docs 提交） | AGENTS 只提到 `map-module` 与 `commit-context`；蒸馏没有触发条件，其它 agent 未必扫描 `.agents/skills/` | AGENTS §0 补两个技能入口；或把「定期蒸馏」写进发版后清单 |
| L-6 | PR 上注入生产签名 Secrets | ✅ 已修（dee3f05） | `qa.yml` 在 `pull_request` 上跑 keystore 解码；同仓分支 PR 代码可读 | 加 `environment:` 审批门，或 PR 上只用 debug 证书（fork 现在就是 `--allow-debug-cert`） |
| L-7 | Action 全部浮动 major tag，发布 job 持有 write + Secrets | ✅ 已修（dee3f05） | `actions/checkout@v7` 等都不是 SHA pin；无 Dependabot | 至少给 `build.yml` 的发布 job 的 Action 钉 SHA；开 Dependabot |
| L-9 | lint 门禁 fail-open 默认值 | ✅ 已修（dee3f05） | `lint_summary.py` 用 `issue.get("severity", "Warning")` | 未知 severity 判 Error/FAIL |
| L-10 | QA 侧 keytool 只校验 `KEYSTORE_BASE64` | ✅ 已修（dee3f05） | `qa.yml` 只判 `KEYSTORE_BASE64` 非空，其它三项空 → keytool 失败 → 退化成 `--allow-debug-cert` | QA 侧也四项全查，或直接跑同一段校验脚本 |
| L-11 | 无 wrapper/lockfile/verification-metadata，产物不可复现 | ⚠️ 部分修复（本轮 docs 提交） | 仓库无 wrapper，依赖版本写在 build 文件里；`emulator-ui.yml` 的 `target: default` 拉最新镜像；2.4.0 重发后 APK SHA 变化可印证 | 已做：依赖版本全部精确固定（无动态版本）+ Dependabot 盯 Actions；未做：lockfile/verification-metadata（需要在 CI 里跑一次 `gradle --write-locks`/生成元数据再提交）、模拟器镜像 revision 固定（action 不暴露该输入） |
| S-2 | 决策文件「从 git 历史蒸馏」不成立 | ✅ 已修（本轮 docs 提交） | bootstrap 的 17 份 decisions 是一次手写（引用 31 个旧 commit 的 `Source`，那些提交没有决策块）；不过 2.4.1 起新提交已开始写 `# Decisions` 并蒸馏（`35dda6b`、`95cfab0`） | 历史 17 份标注「由提交标题 + 当时分析推断，非蒸馏结果」；新改动继续走 `# Decisions` → 蒸馏 |
| L-4 | 知识层无过期机制；无 `## Superseded` 实例 | ✅ 已修（dee3f05） | 17 份 decisions 都只有 `## Active`；地图 `Verified` 只校验格式 | 给地图加「Verified 超过 N 个月在 CI 里 warning」；真正出现替换时走 `SUPERSEDES` |

## 3. P2：产品代码中/轻 + 文档小错

| # | 项 | 判定 | 核对结果 | 建议 |
| --- | --- | --- | --- | --- |
| M-13 | `multiUris` 无条数上限，Bundle 可爆 | ✅ 已修（bcce41c） | `onSaveInstanceState` 原样写 `multiUris/multiNames/multiMimes/multiSaved`；文本有 `MAX_TEXT_STATE_CHARS` 保护，多文件没有；`MULTI_LIST_LIMIT = 8` 只管显示 | 进 Bundle 前截断并在 UI 提示「超过 N 个只处理前 N 个」，或只存会话标识 |
| M-15 | Provider 调用无超时，`loadingMeta` 卡住活会话不释放 | ✅ 已修（bcce41c） | 全文件 grep 无 `withTimeout`；元数据/`query`/`openFileDescriptor` 都是裸 Binder 调用；具体卡住路径复核时按报告行号再读 | 给 loader 协程加 `withTimeout`（例如 10s），超时按加载失败处理并复位 `loadingMeta` |
| M-16 | 哈希阶段配置变更丢弃完整副本并重新复制 | ✅ 已修（bcce41c） | `currentFile == null || checksums == null → copyDone = false` 已核对；`startCopy` 是否 `releaseSessionDir` 新目录需要再读 | 恢复时若缓存文件完整，只重跑 `hashFile`，不重新复制 |
| M-17 | 无扩展名保存时 MIME 被 MediaStore 追加后缀 | ✅ 已修（bcce41c） | `chooseSaveMime` 里 `if (key.isEmpty()) return source`（返回源 MIME）；`resolveMime` 同路径 → MediaStore 按 MIME 自动补 `.txt`，Toast 与实际文件名不一致 | 无扩展名时按 `mimeForSaving` 选规范扩展名，或界面上提示会被补后缀 |
| L-12 | IO 线程调用 `getString` | ✅ 已修（bcce41c） | 复制进度回调注释明说来自 IO 线程，`getString` 在 `runOnUiThread` 之前调用（1600 行）；1613 行在 `runOnUiThread` 内，报告把两处并列略宽 | 在 IO 线程用 `applicationContext.getString` 或把字符串解析移到主线程 |
| L-13 | 每次 `onCreate` 都强制全量清理 | ✅ 已修（bcce41c） | `startCleanup(force = true)` 在 `onCreate`；`shouldCleanup(force=true)` 跳过 10 分钟节流，而 `uiMode`/`fontScale`/`locale` 变化都会重建 | 仅进程内首次创建强制，重建走节流 |
| L-14 | debug DocumentsProvider 未校验 documentId | ✅ 已修（bcce41c） | `fileFor(id) = File(root, id.removePrefix("root/"))`，`root/../../databases/x` 可逃出 `cacheDir`；仅 debug + `MANAGE_DOCUMENTS` | `canonicalPath` 前缀校验 |
| L-15 | `tryFastCopy` 吞 `Throwable` 后完整重读源 | ✅ 已修（bcce41c） | 报告称 `catch (_: Throwable) { complete = false }`；需再读确认回退是否重复打开源 | 只吞可恢复异常；对「只允许打开一次」的 Provider 记录已读取字节，避免二次打开 |
| L-16 | 签名四件套缺项静默回退 debug | ✅ 已修（bcce41c） | 这是 `build/apk.md` 记录的刻意兜底；与 M-7 叠加时 release 包可能 debug 签名且无告警 | 发布走 CI（四项强制）；本地 release 缺签名时至少 WARNING |
| L-1 | `docs/tooling.md`「点目录都被 ignore」不实 | ✅ 已修（fe09b70） | `.agents/`、`.github/`、`.gitignore` 都被跟踪 | 改成「只有 `.tooling/`、`.android-user/`、`.gradle-home/`、`.verify/` 忽略」 |
| L-2 | `docs/design.md` 规则层清单/协作者数量对不上 | ✅ 已修（fe09b70） | 规则层清单漏了 `OperationRegistry`；「7 个协作者」与 8 个 Kotlin 文件的实际拆分需按 `MODULES.md` 再核 | 按 `MODULES.md` 重写这两句 |
| L-3 | `PRIVACY.md` 缓存规则漏 30 分钟宽限 | ✅ 已修（fe09b70） | 只写「未交付 10 分钟、已交付 24 小时」，没写「离开界面 30 分钟内不计未交付」 | 补一句，与 README/地图一致 |
| L-8 | artifact 无 `retention-days`（含签名 APK） | ✅ 已修（dee3f05） | 三个 workflow 的 `upload-artifact` 都没设 | QA 报告 7–14 天，含 APK 的 artifact 更短 |

## 4. 复查时的注意

1. 先 `git log --oneline -5` 确认没有新的发布/知识层变更，再 `python3 tools/agents_check.py`。
2. 报告行号基于 `dd17500`；产品代码（`MainActivity`/`CacheStore`/`StreamCopier`/`FileNameUtils` 等）在 2.4.1 没动，行号大体可用；`AboutPageTest`、`README`、`AGENTS` 的计数已变（88/24）。
3. 修完一条：补测试/门禁 → 按 `.agents/skills/map-module` 定点刷新地图 → 按 `.agents/skills/commit-context` 提交（写 `# Decisions`）→ 回到本表改状态并写提交 hash。
4. 报告附录 A 的「已核查无问题」不需要处理；附录 B 的「仓库已记录」继续由 `docs/milestones.md`「已知 flaky 与验证盲区」与各地图「已知问题 / 技术债」维护，不要重复记到本表。
