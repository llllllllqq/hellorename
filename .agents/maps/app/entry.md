# 入口与模式分派（app/entry）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/entry.md`。
>
> Verified: 2026-12-05（全量映射：通读 `MainActivity` 生命周期/入口解析/恢复三段与 `AndroidManifest.xml`；独立核验 12 条断言，全部 confirmed）
>
> Maintained: 2026-12-06（定点刷新：多文件 100 条上限与恢复提示、哈希恢复判定、启动清理只强制一次）

## 职责

决定 Intent 属哪类入口（MAIN/SEND/SEND_MULTIPLE/VIEW）、进哪个 `ShareMode`、调哪个加载函数，并负责重建后的会话恢复。复制/改名/保存/清理算法归 `app/share-io`/`app/save`/`app/cache`，布局归 `app/ui`。

## 入口与关键类型

- 生命周期：`onCreate`（无 savedInstanceState 时解析启动 Intent；绑定按钮与 `setInput`/`applyExtLock` 等输入辅助）、`onNewIntent`（`singleTop` 复用）、`pickFile`（空态「选择文件」→ `loadSource`）；`applyEdgeToEdge` 仅 API 35+。
- `handleShareIntent`：VIEW 转 `handleViewIntent`；MAIN 只保证空态；其它 action 按未知请求转储。SEND/SEND_MULTIPLE 按 content/file URI 数分派：>1 → `loadMulti`，==1 → `loadSource`，其余 → 文本/未知兜底。
- `handleViewIntent`：无 data → 未知转储；content/file → `loadSource`；其它 scheme（显式启动的 http 等）→ URI 当纯文本。
- 解析辅助：`collectAllUris`（clipData + `EXTRA_STREAM` 原始值）、`collectText`（`EXTRA_TEXT` → clipData text）、`buildTextPayload`、`describeIntent`、`isSupportedFileUri`、`hasLoadedState`。
- 恢复：`onSaveInstanceState` 写一组 `KEY_*`；`restoreSession`/`restoreMulti`/`restoreText` 按 `KEY_MODE` 分派，路径必须过 `isSessionDir`/`isUnderSharedRoot`。文本只在 ≤ `MAX_TEXT_STATE_CHARS` 时进 Bundle。
- `ShareMode`：`NONE`/`FILE`/`MULTI`/`TEXT`；`showEmptyState` 归零并 `operations.begin()`。
- Manifest：`exported=true`、`singleTop`、`configChanges` 覆盖方向/尺寸/键盘；六条 filter：MAIN、SEND、SEND_MULTIPLE、VIEW×3（两条通配 MIME+一条 content 兜底）。

## 数据流 / 生命周期

1. 冷启动：`onCreate` → `applyEdgeToEdge` → `restoreSession` 或 `handleShareIntent` → `startCleanup(force=true)`；清理须在恢复之后，否则会删掉刚恢复的会话。
2. 栈顶复用：`onNewIntent` → `setIntent` → 节流清理（force=false）→ `handleShareIntent`；新分享由 share-io `load*` 换代取消旧任务。
3. 重建：恢复会话；缓存里已有完整副本（`CacheStore.hasCompleteCopy`）但缺校验值时只补跑哈希、不重新复制，文件缺失/大小不符才走 `startCopy`；复制完成但 `wasSaving` 为真时只提示「保存被中断」，不重放保存。深浅色/语言/字体变化不在 `configChanges` 里，会重建走同一恢复路径。
4. 后台/销毁：`onStop`（非重建、非 finish）交 `app/cache` 做 30 分钟宽限；`onStart` 取消宽限、重登记活会话、非首次启动 `maybeRetryCopy`；`onDestroy` 先 `operations.invalidate()` 再 `cancelOperations()`（清半成品），最后 `CacheState.unregister`。

## 依赖（入向 / 出向）

### 入向

- 系统：launcher / 分享面板 / 文件管理器经 filter 拉起。
- `app/share-io`：`loadSource`/`loadMulti`/`loadText` 建会话（本模块只做分派与状态字段）。
- `app/save`：按钮回调与 `savePendingFile`/`wasSaving`/`handedOutPaths` 的保存恢复。
- `app/cache`：触发清理、活会话登记/注销、后台宽限。

### 出向

- `app/ui`：`ActivityMainBinding` 的各控件与校验值区。
- `app/about`：顶栏问号 `startActivity(AboutActivity)`。
- 框架：`Intent`/`Bundle`/`WindowCompat`/`OperationRegistry`；无网络、无权限。

## 不变量与坑

- `onCreate` 的清理必须在恢复之后：顺序颠倒会删掉刚恢复的会话；且只在**本进程第一次** `onCreate` 强制（`CacheState.consumeColdStartForce`），配置变更重建走节流清理。
- 多文件 URI 列表上限 100（`MultiSelection`）：`loadMulti` 入口、`restoreMulti`、`scanMulti` 三处截断，`multiDropped` 进 Bundle 并在状态栏提示；三个列表与 `multiSaved` 下标必须一起截断。
- `onNewIntent` 必须 `setIntent`，清理与解析都不能省（只解析不清理会让旧会话占缓存）。
- 恢复只认 `cacheDir/shared/<会话>/` 下的文件；校验不过就当没恢复，否则拿不到 FileProvider URI。
- `onDestroy` 先 `operations.invalidate()`：迟到协程只许清自己的半成品，不许更新 UI/写标记/finish。
- VIEW 三条 filter 不能合并（同一 `intent-filter` 里多个 `<data>` 是「与」）；SEND 的 filter 绝不能加 scheme。
- `hasLoadedState` 把输入框里的字也算状态，决定 MAIN 重进是否清空。
- `showEmptyState` 把 `lockedExt` 设为 `""`（锁定到无扩展名）而非 `null`；空态无文件所以无影响，改空态时别当成「可编辑」。
- VIEW 的 `http(s)` 不会经 Manifest 进来，但显式启动仍可能送进来，按链接文本处理。

## 已知问题 / 技术债

- SEND 同时带文件+文本时正文被丢弃（文件数为 0 才走文本兜底）。
- 超长文本（>100000 字符）不进 Bundle：重建只靠缓存文件，缓存被清只剩「文本已过期」。

- 恢复时「只补哈希、不重新复制」的路径没有 recreate 设备用例（只有 JVM 的 `hasCompleteCopy` 与代码审查）。

## 待验证

- 「关于页在栈顶时收到分享会新建 MainActivity、两活会话并存」按 `singleTop` 推断，未取证。
- `file://` VIEW 复制失败报「源文件不可用」只有 README 描述，无真机记录。
- OEM（HyperOS/MIUI）对 VIEW 候选的裁剪只能算推断（见 README）。
