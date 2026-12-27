# 模拟器门禁（ci/emulator）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: ci/emulator"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 用 GitHub 托管的 API 37 AVD 跑 instrumentation，作为发布硬门槛

- **What**: `emulator-ui.yml` 通过 `reactivecircus/android-emulator-runner` 起 API 37（`api-level: 37` + `system-image-api-level: 37.0`）x86_64 模拟器，执行 `connectedDebugAndroidTest`；QA 与 Release（`needs`）都复用这个 workflow。
- **Why**: 零权限、单顶栏、深浅色、主流程这些行为只在真实 Android 运行时成立；本机不跑 Gradle，云端 AVD 是唯一可重复的设备验证。
- **Tradeoffs**: 每次 10–20 分钟；GitHub runner 偶发 boot 超时；API 37 镜像对 KVM 权限有要求（workflow 里先 udev 放开）；门禁只覆盖 API 37 默认 AVD，旧系统和 sw≥600dp 大屏不在门禁内。
- **Watch out**: 门禁不过绝不发布；不要用 `continue-on-error` 或跳过 job 的方式绕过。
- **Source**: 6706c59

### D2: 截图前重装 debug APK

- **What**: instrumentation 跑完会卸载被测应用；`emulator_ui_check.sh` 截图前先 `adb install` 重新安装 debug APK，再启动主界面截图。
- **Why**: 否则截图会拍到「应用不存在」或桌面，evidence artifact 失去意义。
- **Tradeoffs**: 多一次安装，几秒钟。
- **Watch out**: 重装后要确认前台确实是本应用（脚本里有校验），否则截图可能拍到启动器。
- **Source**: a2835bb

### D3: 关键 UI 断言用真实点击 + UI dump 解析，不靠注入状态

- **What**: `emulator_ui_check.sh` 用 `uiautomator dump` 解析 resource-id 定位顶栏按钮，`input tap` 走真实点击路径进入关于页，再断言 `aboutVersion` 等节点存在；同时上传浅色/深色/关于页截图与 UI 层级。
- **Why**: instrumentation 可以绕过真实点击（直接调 Activity），而分享面板/顶栏是用户真实路径；dump 解析能证明「这个按钮真的在界面上、点得到」。
- **Tradeoffs**: 脚本依赖 resource-id 与界面文案，改布局/文案要同步。
- **Watch out**: 解析用 Python `xml.etree`（stdlib），不要引额外依赖；tap 坐标按 dump 出的 bounds 计算，不要写死。
- **Source**: a2835bb、155db9c

### D4: 门禁只覆盖关键路径，其余分支靠单测/人工，必须写清楚

- **What**: 模拟器覆盖顶栏/深浅色/关于页/主流程/多文件/文本/未知兜底/文件夹转文本；`wt` 回退、240 字节截断、取消清理、API 28 的 SAF 写入等不覆盖，记录在 `docs/milestones.md` 的「验证盲区」。
- **Why**: 让「门禁绿」的含义精确：它证明关键路径，不证明所有分支；否则容易拿绿当全量正确。
- **Tradeoffs**: 盲区需要人工验证或单测补。
- **Watch out**: 新增功能若落在盲区，提交说明里要写「怎么验的」，不要默认门禁覆盖。
- **Source**: 6706c59、f2f61bc
