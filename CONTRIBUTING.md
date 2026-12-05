# 贡献指南

先读 [`AGENTS.md`](AGENTS.md)（硬约束与知识闭环）和 README 的「已知限制」。本项目全程由 AI 开发，规则分两层：`AGENTS.md` 是宪法，`.agents/` 与 `docs/` 是实现细节。

## 硬约束（违反的 PR 不会合并）

- release 零权限、不联网、不修改源文件；
- 不加依赖，除非确实必要且不引入权限 / 网络；
- 不混淆、不 shrink（`optimization { enable = false }` 是刻意保留的）；
- 只跟随系统深浅色，全屏只有一个 56dp 顶栏；
- 所有文案进 `values/strings.xml` 与 `values-zh/strings.xml`，key 一一对应。

## 改代码前

1. 在 [`.agents/MODULES.md`](.agents/MODULES.md) 找到涉及的模块；
2. 读对应的 `.agents/maps/<模块>.md` 与 `.agents/decisions/<模块>.md`；
3. 再按需读源码，对要改的文件看一眼 `git log --oneline -10 -- <path>`。

## 构建与测试

发布构建和全部测试都在 GitHub Actions 上跑：push 到 `main` 或开 PR 会触发 QA（单测 → Lint 门禁 → 知识层结构自检 → 构建 → APK 体检）和 API 36 模拟器门禁；只有打 `v*` tag 才会发布。细节见 [`docs/milestones.md`](docs/milestones.md)、发版见 [`docs/release.md`](docs/release.md)。

测试条数写在 README 的「构建」一节和 `docs/milestones.md`；增删测试请同步这两处与 CHANGELOG。

## 提交信息

中文 + 前缀：`fix:` / `feat:` / `test:` / `docs:` / `release:` / `chore:`；一次提交只做一件事。非琐碎改动按 [`.agents/skills/commit-context/SKILL.md`](.agents/skills/commit-context/SKILL.md) 写 `MODULE:` 决策块，并检查是否需要刷新对应地图。

## 文档与「关于」页

`README.md`、`LICENSE`、`THIRD_PARTY_NOTICES.md`、`PRIVACY.md` 会在构建时由 `tools/md2html.py` 转成「关于」页的 HTML（Gradle 任务 `generateReadmeHtml`）。不要手改构建产物，也不要把 HTML 提交进仓库；改上面这些 Markdown 就够了。
