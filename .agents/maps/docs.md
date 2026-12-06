# 文档与对外声明（docs）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/docs.md`。
>
> Verified: 2026-12-05（全量映射：通读根目录 7 份文档、`docs/` 的 `design.md`/`milestones.md`/`tooling.md`/`release.md`/`rounds/` 索引、`tools/agents_check.py`、`tools/md2html.py`/`changelog_notes.py` 与 `qa.yml`/`build.yml` 的消费点；独立核验 12 条断言，全部 confirmed）
>
> Maintained: 2026-12-06（定点刷新：v2.4.3 发布事实、计数 112/24、`docs/backlog.md` 全部关闭）

## 职责

维护产品说明、版本历史、开源合规与协作规则，并作为构建输入喂给「关于」页与 Release notes。`docs/` 放架构、里程碑、工具、发版、待办（`backlog.md`）与冻结的历史轮次；它与 `.agents/` 构成 AI 协作层，结构一致性由 `tools/agents_check.py` 在 QA 里检查。

## 入口与关键类型

- 根目录：`README.md`（产品说明与仓库结构索引；关于页正文与测试计数来源）、`CHANGELOG.md`（版本段 `## [x.y.z] - 日期` + `### Added/Changed/Fixed/Testing`，无 `Unreleased`）、`CONTRIBUTING.md`（两层规则与知识层入口）、`SECURITY.md`（报告入口与安全边界）、`PRIVACY.md`、`THIRD_PARTY_NOTICES.md`、`LICENSE`（后四份是构建输入）。
- `docs/`：`design.md`（架构/分层/关于页管线/构建发布链路）、`milestones.md`（计数 112/24、关键常量表、CI 门禁、v2.4.3/v2.4.2/v2.4.1/v2.4.0 发布事实、flaky/取证）、`tooling.md`（不本地跑 Gradle、缓存、`android docs`、自检命令）、`release.md`（版本号三处、versionCode 单调推导、tag、产物校验、notes 规则）；`facts_check.py` 以 milestones 的「关键常量」表为唯一来源、`rounds/`（冻结历史，含 2026-12-06 评审原文）；`backlog.md` 是用户明确要求「先记录、之后再处理」的外部评审吸收清单（未排期，处理完把行改完成态）。
- 消费方：`build/docgen` 的 `generateReadmeHtml` 生成 `assets/readme.html`/`readme.md`；`ci/qa` 的 `qa_check.py` 断言 html、`agents_check.py` 检查知识层；`ci/release` 的 `changelog_notes.py` 按 tag 抽 notes；`app/about` 渲染产物。

## 数据流 / 生命周期

改文档 → 构建触发 `generateReadmeHtml` → `md2html.py` 转换并自检（H2/代码块/表格行数一致、无 `<img>`/`<script>`、LICENSE 含 MIT）→ 失败即构建失败 → 进 APK → 关于页离线渲染。发版按 `docs/release.md`：同步版本号三处 → push main 等 QA → 打 `v*` tag → Release 抽 notes。知识层改完跑 `agents_check.py`（QA 也跑）。

## 依赖（入向 / 出向）

### 入向

- `build/docgen`：构建输入与自检规则；`app/about`：锚点（`#license`/`#third-party`/`#privacy`）与版本行。
- `ci/qa`：`qa_check.py` + `agents_check.py`；`ci/release`：`changelog_notes.py` 与权威发版步骤 `docs/release.md`。
- `knowledge-loop`：根 `AGENTS.md` 第 0 节与入口索引、`.agents/MODULES.md`；`test/instrumentation` 的 `AboutPageTest` 断言打包内容。

### 出向

- 构建期 python3 + `tools/md2html.py`；QA 期 `tools/agents_check.py`；发布期 GitHub Release notes；读者（仓库/关于页/Release）。无运行时网络请求。

## 不变量与坑

- README/LICENSE/NOTICES/PRIVACY 是构建输入：改了 APK 内容就变；`assets/readme.html`/`readme.md` 是生成物，不提交不手改。
- `agents_check.py` 硬约束：docs 五份必需文件（design/milestones/tooling/release/rounds README）缺一即失败；地图首行格式、七个固定二级标题、禁 `path:line`、单图 ≤8 KB；新增/改名文档同步各索引。
- CHANGELOG 标题必须匹配 `## [x.y.z]`；`changelog_notes.py` 容忍 `## vX.Y.Z`/`## X.Y.Z`，但抽不到就退化成「见 CHANGELOG.md」，**且不报错**。
- 测试计数（JVM 88、instrumentation 23）要同步 README「构建」、CHANGELOG 对应版本、`docs/milestones.md` 三处。
- 关于页零网络靠 `qa_check.py` 与 `AboutPageTest` 双门禁：文档引入 `<img>`/`<script>` 会让构建/CI 红；README 徽章会被转换器整条丢弃。
- `docs/release.md` 的产物校验期望（证书 SHA-256、唯一权限、`readme.html` 体积、`AboutActivity`）是发版人工核对标准。
- PRIVACY 的零权限/零网络声明必须与合并后 manifest 一致，`ci/qa` 的权限断言是最终裁决。

## 已知问题 / 技术债

- CHANGELOG 当前无 `Unreleased` 段属预期：`docs/release.md` 允许直接新增版本段。
- `docs/rounds/` 归档里的行号/旧函数名会随代码漂移；`rounds/README.md` 已声明不要照它改代码。
- `docs/milestones.md` 的「已验证发布事实」（证书 SHA-256、`readme.html` 体积、产物校验结论）靠发版后人工更新，没有脚本校验。

## 待验证

- `docs/rounds/` 下两份归档正文未读完（只核对了索引与开头），其历史结论不参与本图判断。
- `docs/milestones.md` 的 v2.4.0 发布事实（证书、`readme.html` 42,749 B 等）来自项目记录，未复核。
- README 里 `.agents/…` 链接转 GitHub 绝对地址依赖 `tools/md2html.py` 的链接修复；已在本地跑 `md2html.py` 验证生成链接正确，尚未在完整构建里验证。
