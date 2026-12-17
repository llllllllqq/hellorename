# 工具与环境

本文件记录「在这台机器/这个沙箱里怎么干活」。只写操作方式，不写项目约束（约束在 `AGENTS.md`）。

## 硬规则：不在本地跑 Gradle

本机不下载 Gradle、不下载依赖、不产包。构建、单元测试、Lint、模拟器、发布全部走 GitHub Actions：

```bash
gh run list --limit 5
gh run watch <run-id> --exit-status --compact    # 一次阻塞到底；DSH 可后台运行，用长超时 job_output(wait=true) 收结果
# 失败时先看 job/step 摘要，再只取失败 step 的日志落盘，grep/read 失败附近片段；不要把整份日志读进上下文
gh run view <run-id> --json jobs --jq '.jobs[] | {name, conclusion}'
gh run view <run-id> --log-failed > .verify/run-<id>-failed.log
grep -n -C 5 -E "FAIL|error" .verify/run-<id>-failed.log
```

CI 到终态后用一条命令批量取 jobs、测试统计、Release 和 APK 证据（sha256/大小/versionCode），不要逐项往返；
等待期间不要按分钟 `sleep N; gh run view/list` 轮询（见 `AGENTS.md` 第 3 节）。

`gh` 若遇到 `~/.cache` 只读，给单条命令加缓存目录（逐条内联，不要 `export`）：

```bash
GH_CONFIG_DIR=$PWD/.tooling/gh-config \
XDG_STATE_HOME=$PWD/.tooling/gh-state \
XDG_CACHE_HOME=$PWD/.tooling/gh-cache \
gh run list --limit 5
```

## 缓存目录（禁止写 `/tmp`）

沙箱里每条命令是独立 shell，`/tmp` 不保留。所有缓存放仓库内、已被 ignore 的目录：

| 目录 | 放什么 |
| --- | --- |
| `.android-user/` | `android` CLI 本体 + 官方文档知识库（约 290 MB，重下很费流量） |
| `.tooling/` | 其它工具缓存（gh config/state/cache） |
| `.verify/` | 临时分析产物、下载的 APK、网页/AOSP 源码快照 |

`.` 开头的目录并非都在 `.gitignore` 里：被忽略的只有 `.tooling/`、`.gradle-home/`、`.android-user/`、`.verify/` 这类本地缓存目录；`.agents/`、`.github/` 是仓库内容，必须跟踪。别改 ignore 列表，也别往缓存目录里提交任何东西。

## 查 Android 官方文档

不确定平台行为就先查，不准凭印象。`android` CLI 需要可写 HOME，逐条内联：

```bash
# 1) 搜索，拿 kb:// URL
HOME=$PWD/.android-user ANDROID_USER_HOME=$PWD/.android-user/.android \
  android docs search "ACTION_OPEN_DOCUMENT_TREE directory access"

# 2) 取全文（只接受 kb:// 地址；kb://android/reference/... 常取不到，别重试）
HOME=$PWD/.android-user ANDROID_USER_HOME=$PWD/.android-user/.android \
  android docs fetch kb://android/training/data-storage/shared/documents-files > .verify/saf.md
```

参考页 / AOSP 源码用 `curl` 落盘再读：

```bash
curl -sSL "https://developer.android.com/reference/android/content/Intent" -o .verify/intent.html
curl -sS "https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/content/ContentProvider.java?format=TEXT" \
  | base64 -d > .verify/ContentProvider.java
```

## 读代码的约定

优先用 agent 运行时的 `read` / `grep` / `glob`（带行号、按文件分组、遵守忽略规则）。这只是运行时约定，不是仓库限制：本机也有 `rg`、`find`、`cat`，人类或别的 agent 随便用。删除、移动文件前先确认绝对路径。

## 结构自检与静态检查

```bash
python3 tools/agents_check.py        # 模块注册表/地图/决策的索引与格式自检（QA 与发布 workflow 也会跑）
python3 -m py_compile tools/*.py     # 工具脚本语法检查（不下载依赖）
python3 tools/qa_check.py app/build/outputs/apk/release/app-release.apk \
  --expect-cert-sha256 3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca
# 没有 build-tools 时，依赖 aapt2/apksigner 的检查会跳过并 WARN
```

发布产物校验命令见 `docs/release.md`。

## 常用 git 操作

```bash
git fetch origin
git log --oneline HEAD..origin/main     # 本地是否落后（多机维护必看）
git status -sb
git log --oneline -10 -- <path>         # 改文件前看近期历史
git log --all --grep="MODULE: <模块>"    # 查某个模块的决策记录
```

提交信息与决策块格式见 `.agents/skills/commit-context/SKILL.md`。
