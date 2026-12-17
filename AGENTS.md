# AGENTS.md

给在本仓库里干活的 agent（以及未来接手的人）。本项目全程由 AI 开发：**根目录的这份文件只放硬约束与协作规则**，
实现细节在 `.agents/`（模块地图与决策）和 `docs/`（设计、计数、发版、工具）。动手前先读第 0 节。

一句话产品：**接收系统分享 → 改名 → 再分享/保存的零权限小工具**。任何改动都不能破坏「零权限 + 不改源文件 + 不联网」。

## 0. 知识闭环：先读摘要，再按需读源码

### 动手前

1. 用 `.agents/MODULES.md` 找出本次改动涉及的所有模块（ID 里的 `/` 映射为子目录）。
2. 只读这些模块的 `.agents/maps/<模块>.md` 和 `.agents/decisions/<模块>.md`（没有决策文件就跳过）；
   **不要加载无关模块的文件**。输出被截断时用分段读取补齐，不要当作已读。
3. 源码只展开到能回答一个**具名问题**为止；行为、改动边界、约束、验证路径都清楚就停。
4. 对将要改的文件跑 `git log --oneline -10 -- <path>`；近期相关提交（含 `MODULE:` 决策块）用 `git show` 看。
5. 多机维护：先 `git fetch origin` 并比较 `origin/main`（见第 5 节）。

### 完成任务后

- 实现改动让某张地图失效时，按 `.agents/skills/map-module/SKILL.md` 做定点刷新（影响有界）或全量刷新；
  技能不可用就**明确报告「地图已过期」**，不要假装没事。
- 非琐碎改动用 `.agents/skills/commit-context/SKILL.md` 提交；决策块必须填
  `MODULE / WHY / ALTERNATIVES / CHOSEN / TRADEOFFS / RISKS`，替换旧决策时加 `SUPERSEDES`。
- 决策文件缺失或明显过期时用 `.agents/skills/distill-module/SKILL.md` 从 `MODULE:` 决策块蒸馏；
  大改或连续返工前先读 `.agents/skills/fable-mind/SKILL.md` 的开工仪式与失败模式清单。
- 没修的问题/技术债写进对应地图的「已知问题 / 技术债」或「待验证」，修好就移除；值得长期记住的坑写进「不变量与坑」。
- 跨变更的参考信息（测试计数、门禁、已知 flaky、取证条件、发布产物摘要）放 `docs/milestones.md`。
- 改完跑 `python3 tools/agents_check.py` 做结构自检（QA 与发布 workflow 也会跑；坏掉的索引/超限地图会直接失败）。

## 1. 硬约束（违反就不要提交）

1. **release 零权限**。APK 里只允许 androidx 自用的 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`
   （signature 级、不对外授权）。禁止 `INTERNET`、存储、悬浮窗等任何权限；`tools/qa_check.py` 会因此直接失败。
2. **不联网**。不新增网络代码、上报、崩溃收集、统计 SDK。
3. **不改源文件**。收到分享先复制到 `cacheDir/shared/<会话>/`，之后改名/分享/保存都只碰缓存。
4. **不混淆、不 shrink**。`optimization { enable = false }` 是刻意保留的（AGP 9 新 DSL），别顺手打开。
5. **AGP 9 内置 Kotlin**：不要再 `apply("org.jetbrains.kotlin.android")`；KGP 版本固定在根 `build.gradle.kts` 的 buildscript classpath。
6. **不加依赖**，除非确实必要且不引入权限/网络；优先用框架 API。
7. `app/src/debug/AndroidManifest.xml` 里的 `MANAGE_DOCUMENTS` 只属于 debug 测试 provider，绝不能出现在 main manifest。
8. **不在本地跑 Gradle、不在本机打包**（不下载 Gradle/依赖）。构建、测试、发布全部走 GitHub Actions。
9. 所有工具缓存放仓库内已忽略的目录（`.android-user/`、`.tooling/`、`.verify/`），禁止写 `/tmp`（沙箱里每条命令独立，缓存不保留）。

## 2. 代码与 UI 约定（摘要）

- 注释用中文，说明「为什么」而不是「做了什么」；提交信息中文 + 前缀 `fix:` / `feat:` / `test:` / `docs:` / `release:` / `chore:`，一次提交只做一件事。
- 文案进 `values/strings.xml`（英文默认）与 `values-zh/strings.xml`，key 一一对应；禁止硬编码中文。
- 主题只跟随系统深浅色：白底黑字 / 黑底白字，不加配色开关；系统 ActionBar 必须关闭，全屏只有一个 56dp 顶栏（CI 门禁）。
- 发送/保存成功后 Toast + 自动 `finish()`；chooser 用 `EXTRA_EXCLUDE_COMPONENTS` 排除自己。
- 纯文本/未知模式「发送」原样转发来源 Intent、不重新编码；保存固定 UTF-8 无 BOM。多文件只能保存；文件夹按纯文本处理。
- 缓存清理绝不能碰当前正在用的会话（`CacheState` + 交付标记）。这些规则的实现细节都在 `.agents/maps/` 对应地图里，改之前先读。

## 3. 证据与查文档

- 结论必须有证据：贴 run id、关键日志、命令输出。不允许没有验证就说「应该没问题」。
- 不确定的 Android API / 平台行为（权限、Manifest 语义、insets、SAF、JobScheduler 等）必须先查官方文档或 AOSP 源码再回答。
- 结论区分四类证据：**官方文档事实 / AOSP 框架源码事实 / 真机取证 / 推断**；OEM 行为（MIUI/HyperOS 等）只能标「推断」并给取证命令。
- `android` CLI、`curl` 落盘、gh 缓存等环境约定见 `docs/tooling.md`。

### CI 等待与取证（省 token）

- **等待用一次长等待，不轮询**：用 `gh run watch <run-id> --exit-status --compact` 一次等到底；
  未完成时放到后台，用一次长超时等待收结果（本运行时为 `job_output(wait=true)`）。
  禁止按分钟反复 `sleep N; gh run view/list`（例如 `sleep 55; gh run view`）。
- **失败只看失败附近**：先定位失败的 job/step，再只取该 step 失败处的日志片段；
  整份日志先落盘 `.verify/` 再用 grep/分段读取，不把整份日志塞进上下文。
- **终态后批量取证**：CI 到达终态后，用**一条**命令一次取齐 jobs、测试统计、Release 与
  APK 证据（sha256/大小/versionCode 等），不要一项一项来回查。

## 4. 提交、历史与边界

- 不提交 APK、`*.jks`、`keystore.properties`、`local.properties`、`.verify/` 里的分析产物；`.android-user/`、`.tooling/`、`.verify/` 已在 ignore 列表，别改。
- 不 force push、不重写已发布的 tag、不动 `main` 历史。
- 用户说「只分析 / 先别改」时：只读代码、查文档，给结论和取证命令，不动代码不提交。
- 测试计数：JVM **112** 条、API 36 instrumentation **24** 条（`tools/count_check.py` 在 CI 里对照 `docs/milestones.md` 校验）。增删测试后同步 README 与 CHANGELOG，并更新 `docs/milestones.md`。

## 5. 多机维护与发版

本项目在多台机器上同时维护，本地 `main` 可能落后于远端。**禁止在旧基线上改完就直接合并 / 发版。**

1. 动手前先 `git fetch origin`，比较 `origin/main`：
   ```bash
   git fetch origin
   git log --oneline HEAD..origin/main   # 有输出 = 本地落后，先处理
   ```
2. 有差异就把工作分支 **rebase 到 `origin/main`**（或明确合并），解决冲突后重新跑 CI，绿了再继续。
3. 推送 `main` 之前再 fetch 一次，确认没有新提交（`git status -sb` 不显示 `behind`）再 push；被抢先就重复第 2 步。
4. 打 tag 前确认 `HEAD == origin/main` 且 CI 已绿；tag 只打在已推送、已验证的提交上，发现落后先 rebase 重跑 CI 再打 tag。
5. **只有用户明确说「发版 / 发布 / 打个 tag」才做。** 发版步骤、版本号三处一致性、产物校验命令见 `docs/release.md`。
6. release ≠ tag：用户说「删掉 x.y.z 的 release」只删 Release（tag 保留）；删 tag、重写已发布历史必须先问。

## 6. 入口索引

| 想看什么 | 去哪里 |
| --- | --- |
| 模块注册表（所有知识文件的索引键） | `.agents/MODULES.md` |
| 某个模块「现在怎么运作」 | `.agents/maps/<模块>.md` |
| 某个模块「为什么这么设计」 | `.agents/decisions/<模块>.md` |
| 提交/地图/蒸馏/纪律四个工作流 | `.agents/skills/*/SKILL.md` |
| 架构总览与数据流 | `docs/design.md` |
| 测试计数、CI 门禁、flaky、取证条件 | `docs/milestones.md` |
| 环境、缓存、`android docs`、常用命令 | `docs/tooling.md` |
| 发版与产物校验 | `docs/release.md` |
| 待办 / 外部评审吸收清单（未排期） | `docs/backlog.md` |
| 历史轮次（冻结，不再更新） | `docs/rounds/` |
