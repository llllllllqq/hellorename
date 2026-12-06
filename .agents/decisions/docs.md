# 文档与对外声明（docs）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: docs"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: README 是唯一产品说明，同时作为「关于」页的构建输入

- **What**: 功能清单、已知限制、构建/签名说明都写在 `README.md`；构建时同一份内容转成关于页 HTML。不在仓库里另维护一份「关于页文案」。
- **Why**: 一处维护、两处使用（GitHub 仓库页 + App 内关于页），永远不会出现「App 里说的和 README 不一样」。
- **Tradeoffs**: 改 README 会同时改 App 内展示；README 里面向开发者的长段落会进 App。
- **Watch out**: 改 README 后要重新构建才能看到关于页变化；关于页不加载图片（徽章不显示），别在 README 里依赖图片传达关键信息。
- **Source**: 155db9c

### D2: 开源应用该公布的声明拆成独立文件

- **What**: `LICENSE`（MIT）、`THIRD_PARTY_NOTICES.md`（组件清单 + Apache-2.0 全文）、`PRIVACY.md`（数据与网络声明）、`SECURITY.md`（漏洞报告与安全边界）、`CONTRIBUTING.md`（贡献规则）。前四个进关于页，后两个留仓库根。
- **Why**: 每份声明的读者和更新节奏不同；合并成一个大文件既难读也容易漏更新。隐私与第三方许可必须能在 App 内离线查看。
- **Tradeoffs**: 文件多，新增依赖时要同步第三方许可清单。
- **Watch out**: 新增依赖/权限/网络行为时，PRIVACY 与 NOTICES 必须同步，否则等于虚假声明。
- **Source**: 155db9c

### D3: 文档按「读者 + 时效」分层，不混写

- **What**: `README`/`CHANGELOG` 面向用户与发布；`docs/design.md` 给维护者的架构总览；`docs/milestones.md` 放跨变更参考（计数/门禁/flaky）；`docs/tooling.md` 环境命令；`docs/release.md` 发版；`docs/rounds/` 冻结历史；`.agents/` 放 AI 用的地图与决策。
- **Why**: 不同性质的信息归宿不同，混在一起会让 AI 读到过期或互相矛盾的内容；分层后每份文件都有明确的更新时机。
- **Tradeoffs**: 文件变多，需要入口索引（`AGENTS.md` 第 6 节）避免找不到。
- **Watch out**: 不要把现状写进 rounds，不要把历史写进地图，不要把操作步骤写进决策文件。
- **Source**: 9f70044

### D4: 测试计数与门禁事实同时记在 README 和 milestones

- **What**: README「构建」一节写用户能看到的测试条数；`docs/milestones.md` 记录详细的计数、门禁、flaky、盲区与发布事实，两者必须一致。
- **Why**: README 是用户/贡献者入口，需要一眼看到规模；milestones 是跨变更参考，需要更细且不干扰 README 可读性。
- **Tradeoffs**: 两处同步，改测试要同时改。
- **Watch out**: 计数以 CI 报告实际条数为准；不一致时先查是不是有测试被跳过。
- **Source**: 9f70044

### D5: 关键常量与版本号收敛到 `docs/milestones.md` 的一张表，`facts_check.py` 对照代码

- **What**: 「关键常量（唯一来源）」表维护 TTL、2GB 上限、240B、56dp、versionName/versionCode；`tools/facts_check.py` 解析代码常量与 `app/build.gradle.kts`/`build.yml`/CHANGELOG，并抽查 README/PRIVACY/地图的复述；QA 与 Release 都跑。
- **Why**: 同一事实写在 3–8 个文件里且没有一致性门禁（M-4/M-5），改代码后文档静默漂移；外部评审也指出「三处一致」当时已被违反。
- **Tradeoffs**: 表里仍是人工维护，但漂移会在 CI 立刻暴露；文档复述抽查依赖固定写法（匹配不到会报错）。
- **Watch out**: 改版本号仍要三处一起改；新增关键常量请同时加表行与代码提取规则。
- **Source**: dee3f05
