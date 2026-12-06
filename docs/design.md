# 架构总览

本文给新维护者/AI 一个「先看这里」的全局视图；每个模块的现状细节在 `.agents/maps/`，设计理由在 `.agents/decisions/`，不要在这里重复。

## 一分钟理解

HelloRename 是零权限的改名中转站：

```
系统分享/打开方式(content:// 或文本)
        │
        ▼
MainActivity 解析入口 ──► 复制到 cacheDir/shared/<会话>/_incoming.<ext>
        │                         │（之后同目录 rename，零字节拷贝）
        ▼                         ▼
   改名/校验值              FileProvider 对外提供真实文件名
        │                         │
        ├── 发送 ──► 系统分享面板（chooser 排除自己）──► 目标 App
        └── 保存 ──► MediaStore(API 29+) / SAF(API 24–28) ──► Downloads
```

三条不变量贯穿全局：**零权限**（不需要任何系统权限，只处理系统交给它的 URI）、**不改源文件**（全流程只操作缓存副本）、**不联网**。

## 目录结构

```
AGENTS.md                  # 宪法：硬约束 + 知识闭环 + 发版红线（只放规则，不放细节）
README.md                  # 产品说明（同时是「关于」页的构建输入）
.agents/
  MODULES.md               # 模块注册表：所有地图/决策/提交决策块的索引键
  maps/<模块>.md            # 「现在怎么运作」的静态快照（不含行号、不写历史）
  decisions/<模块>.md       # 「为什么这么设计」的快照（从 git 历史蒸馏）
  skills/                  # commit-context / map-module / distill-module / fable-mind
docs/
  design.md                # 本文件：架构总览
  milestones.md            # 测试计数、CI 门禁、已知 flaky、取证条件
  tooling.md               # 环境、缓存、android docs、常用命令
  release.md               # 发版步骤与产物校验
  rounds/                  # 历史轮次（冻结，只归档不再更新）
app/src/main/              # 产品代码（Kotlin，viewBinding，无 Compose）
  java/moe/hellorename/    # 8 个 Kotlin 文件：MainActivity、AboutActivity + 6 个纯 JVM 规则类，见 MODULES.md
  res/                     # 布局/主题/文案（默认英文，中文在 values-zh）
  assets/                  # 不提交；构建时生成 readme.html / readme.md
app/src/test/              # JVM 单测（112 条）
app/src/androidTest/       # 仪器测试（24 条，发布前模拟器门禁）
app/src/debug/             # 仅测试用的 DocumentsProvider + debug manifest
tools/                     # md2html / qa_check / lint_summary / changelog_notes / agents_check
.github/workflows/         # qa.yml（日常）/ emulator-ui.yml（模拟器）/ build.yml（发布）
```

产品代码与 AI 协作设施在目录层面分开：`.agents/` + `docs/` 是与源码解耦的「索引 + 摘要 + 决策」层，改代码前读它，不必把整个仓库塞进上下文。

## 代码分层

`MainActivity` 约 3200 行，是唯一的大文件；它按职责被切成几个模块（同一文件内的函数归属见 `MODULES.md`）：

| 层次 | 模块 | 职责 |
| --- | --- | --- |
| 入口层 | `app/entry` | Activity 生命周期、四类 Intent 解析、`ShareMode` 状态机、状态保存/恢复 |
| 数据层 | `app/share-io` | 加载源、复制到缓存、进度/代际、校验值 |
| 名字层 | `app/naming` | 清洗、扩展名、UTF-8 截断 |
| 出口层 | `app/save` | 发送 chooser、MediaStore/SAF 保存、交付标记、保存 MIME |
| 回收层 | `app/cache` | 双 TTL、活会话排除、清理与空间预检 |
| 支撑 | `app/digest` / `app/ui` / `app/about` | 摘要算法、界面资源、关于页 |

纯 JVM 的规则层（`CacheCleaner`/`CacheStore`/`FileNameUtils`/`FileDigestUtils`/`StreamCopier`/`OperationRegistry`）刻意只用标准库、不碰 Android API，所以能用普通 JUnit 直接测；`MainActivity` 只负责「在正确的线程、正确的时机调用它们」。

## 「关于」页的文档管线

`README.md`、`LICENSE`、`THIRD_PARTY_NOTICES.md`、`PRIVACY.md` 是构建输入：

1. Gradle 任务 `generateReadmeHtml`（`build/docgen`）在构建时调用 `tools/md2html.py`；
2. 纯标准库 Markdown → HTML，注入页内锚点（MIT / 第三方许可 / 隐私），并做自检（标题/代码块/表格行数、不得出现 `<img>`/`<script>`）；
3. 产物 `assets/readme.html` + `assets/readme.md` 打进 APK，**绝不提交、不要手改**；改上面四个 Markdown 就会自动重转；
4. `AboutActivity` 用系统 WebView 加载本地 HTML（JS、`file:`/`content:` 访问、DOM storage 全关），主题色在运行时注入；README 里的远程链接交给系统浏览器。页面顶部的仓库地址在运行期由 `Linkify` 从 `about_source` 文案识别、换成可点链接，点击同样交给系统浏览器（不联网、不加权限）。

所以「关于」页展示的永远是**构建时那个提交**的文档，离线、可点、与版本同源。改 README 会同时改变 App 内的关于页。

## 构建与发布链路

```
push main / PR ──► QA: gradle test → count_check → lintRelease（lint_summary 门禁）→ agents_check → facts_check → assembleRelease(.debug) → qa_check.py
                └─► emulator-ui: API 36 AVD connectedDebugAndroidTest + 截图/UI dump
push v* tag ─────► emulator-verify（needs）──► tag→main 校验 → agents_check/facts_check → 单测/Lint 门禁 → 构建/签名/体检 ──► 创建 Release（versionName 来自 tag，versionCode 取 run/floor/上一 Release 的单调最大值）
```

- 本地不跑 Gradle、不产包；所有验证靠 GitHub Actions（见 `docs/milestones.md`）。
- 发布是「模拟器门禁 + tag→main 校验 + 单测/Lint 门禁 + 结构/常量自检 + APK 体检」五道闸门：任何一项不过都不会产出 Release。
- `versionName` 来自 tag（去 `v`），`versionCode` 用 CI run number（有 floor），详见 `docs/release.md`。

## 下一步读什么

- 改某个模块前：`.agents/MODULES.md` → 对应 `maps/` → 对应 `decisions/`；
- 想知道现在测了什么/门禁盯什么：`docs/milestones.md`；
- 想跑命令/查文档：`docs/tooling.md`；
- 想发版：`docs/release.md`。
