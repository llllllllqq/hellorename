# 发版

**只有用户明确说「发版 / 发布 / 打个 tag」才做。** 用户说「只分析」就只分析，不动代码、不提交、不打 tag。

## 0. 前置检查

```bash
git fetch origin
git log --oneline HEAD..origin/main   # 必须无输出
git status -sb                        # 工作区干净，且不在 behind
gh run list --limit 5                 # 最近一次 QA 必须是 success
```

本地落后就先 rebase 到 `origin/main`，重跑 CI，绿了再继续。

## 1. 版本号三处必须一致

| 位置 | 改什么 |
| --- | --- |
| `app/build.gradle.kts` | `appVersionName` 默认值、`appVersionCode` 默认值（本地/非 tag 构建用） |
| `.github/workflows/build.yml` | 注释里列出的历史版本、`if [ "$CODE" -lt N ]` 的 floor（覆盖安装的最低 versionCode） |
| `CHANGELOG.md` | 新增 `## [x.y.z] - YYYY-MM-DD`（把 `Unreleased` 提升成版本段；没有 `Unreleased` 就直接新增） |

`versionName` 由 tag 去掉 `v` 得到；`versionCode` 由 `tools/version_code.py` 取 `max(run number, floor, 上一 Release 正文 versionCode + 1)`，发布完成后会写回 Release 正文。**tag 打错 = 版本号错**，发布前先 `git log`。

`tools/facts_check.py` 会在 QA 与 Release 里校验上述三处与 `docs/milestones.md` 的「关键常量」表一致；不一致直接红，别再靠肉眼。

## 2. 提交、push、等 QA

```bash
# 显式列出发版文件，不要用 git add -A：.verify/ 里的分析产物只能留在本地
git add app/build.gradle.kts .github/workflows/build.yml CHANGELOG.md
git commit -m "release: x.y.z"                 # 一次只做发版这一件事
git push origin main
gh run list --limit 3                          # QA + emulator 都绿
```

## 3. 打 tag 触发发布

```bash
git tag -a vX.Y.Z -m "X.Y.Z"
git push origin vX.Y.Z
```

Release workflow 先 `needs: emulator-verify`（模拟器门禁），过了才构建/签名/体检/发布；模拟器不过不会有 Release。

## 4. 等发布并校验产物

```bash
gh release download vX.Y.Z -D .verify/vX.Y.Z
(cd .verify/vX.Y.Z && sha256sum -c SHA256SUMS.txt)

$HOME/Android/Sdk/build-tools/36.0.0/aapt2 dump badging .verify/vX.Y.Z/*.apk \
  | grep -E "^package|targetSdk|uses-permission"
$HOME/Android/Sdk/build-tools/36.0.0/apksigner verify --print-certs .verify/vX.Y.Z/*.apk
```

期望：

- `versionName` 与 tag 一致（去掉 `v`）；`versionCode` 由 `tools/version_code.py` 取 `max(run number, floor, 上一 Release 正文 versionCode + 1)`，不低于 run number/floor 且严格大于上一发布（不保证等于 run number，也不是从 tag 推导）；
- `targetSdk 37`、`minSdk 24`；
- 唯一权限 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`；
- 证书 SHA-256 为发布密钥 `3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca`（不是 debug 证书）；
- APK 内含 `assets/readme.html`（≥ 8 KB）与 `assets/readme.md`；`AboutActivity exported=false`。

校验产物放 `.verify/`，不要留在仓库里。

## 5. Release notes 的抽取规则

`tools/changelog_notes.py <tag> CHANGELOG.md` 按 tag 从 CHANGELOG 抽段落：标题必须能匹配 `## [x.y.z]`（脚本也容忍 `## vx.y.z` / `## x.y.z`，但不要依赖这个宽容），否则会退化成「见 CHANGELOG.md」。发版前确认新段落存在且日期正确。

## 6. 发布后

- 把新的证书/包信息/产物大小补进 `docs/milestones.md`（带版本号，旧值保留）；
- 如果这次发版改了模块行为，按 `.agents/skills/map-module/SKILL.md` 刷新对应地图；
- 不重写已发布历史、不移动已推送的 tag；要删 tag 必须先问用户。

## 7. release ≠ tag

用户说「删掉 1.6.0 的 release」只删 GitHub Release（`gh release delete v1.6.0 --yes`），tag 保留；删 tag、重写已发布历史必须先问。
