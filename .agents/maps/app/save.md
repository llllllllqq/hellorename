# 发送与保存（app/save）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/save.md`。
>
> Verified: 2026-12-05（全量映射：通读 `MainActivity` 的发送/改名/保存段与 `handedOutPaths` 全部读写点、`FileNameUtils.chooseSaveMime`；独立核验 12 条断言，全部 confirmed）
>
> Maintained: 2026-12-06（定点刷新：published 守卫、多文件临时授权、`saveTarget` 统一保存名/MIME）

## 职责

交付缓存副本：改名落盘（同目录 rename；旧名已交付则复制）、再分享、保存到 Downloads；维护「已交付路径禁止再动」的进程内集合与交付标记的写/回滚。缓存 TTL 归 `app/cache`，文件名规则归 `app/naming`。

## 入口与关键类型

- `onSendClicked`：FILE → `prepareThenAct`+`startShare`；TEXT → `forwardOriginalShare`（原样转发来源 Intent，不重新编码）；MULTI/NONE 无操作。
- `onSaveClicked`：FILE/TEXT → `prepareThenAct`+`saveViaMediaStore`（API 29+）/`saveViaSaf`（24–28）；MULTI → `saveMulti`。
- 公共前置：`prepareThenAct` 主线程取 `RenameSnapshot`（输入、`lockedExt`、`currentFile`、`sessionDir`、`handedOutPaths`），IO 跑 `prepareFinalFile`，再按 `Ready`/`NeedCopy`/`RenameFailed` 分派。
- 保存：`saveViaMediaStore`/`insertIntoDownloads`、`saveViaSaf`/`writeToUri`/`writeToUriWithMode`/`cleanupDocument`、多文件的 `saveMulti`/`runMultiSave`/`insertUriIntoDownloads`/`launchMultiTreePicker`/`saveUriToTree`。
- MIME：`mimeForSaving`/`resolveMime`（`FileNameUtils.chooseSaveMime`）；结果类型 `PrepareResult`/`SaveResult`/`WriteResult`。

## 数据流 / 生命周期

1. 发送单文件：`prepareThenAct` → `startShare`：先 `CacheStore.markDelivered`（写不进去直接不发），再建 chooser（`EXTRA_STREAM`+clipData、排除自己），`startActivity` 成功才 `handedOutPaths.add` 并 finish；失败/换代回滚标记。
2. 保存单文件（29+）：名字/MIME 先由 `FileNameUtils.saveTarget` 统一补规范扩展名，再写进 MediaStore Downloads（IS_PENDING 转正）；转正后立刻清 `pendingMediaUri` 并置 `published`，成功 `markDelivered`+`handedOutPaths.add`+finish，失败只回滚未转正的 pending 条目。
3. 保存单文件（24–28）：`saveViaSaf` 暂存 `savePendingFile`+`saveGeneration` 后弹 `ACTION_CREATE_DOCUMENT`，回调写目标；重建后 `savePendingFile` 从 Bundle 恢复、回调仍完成；结果失效时 `cleanupDocument` 删目标。
4. 多文件（29+）：`runMultiSave` 逐下标把源 URI 流式写进 Downloads（不过缓存、不写标记），`multiSaved` 记成功下标；全成功 Toast+finish，部分失败可补。
5. 多文件（24–28）：`ACTION_OPEN_DOCUMENT_TREE` 选目录后 `createDocument` 逐个写，重名先编号；目录只用本次临时授权，不申请/不持久化 URI 授权。
6. 文本/未知发送：不写文件，转发 `originalShareIntent`；缺失时用正文重建 `ACTION_SEND`。

## 依赖（入向 / 出向）

### 入向

- `app/entry`：按钮回调；`maybeRetryCopy`/`restore*` 与 `savePendingFile`/`wasSaving`/`handedOutPaths` 的保存恢复。
- `app/share-io`：`currentFile`/`sessionDir`/`copyDone`、`copyFile`、FileProvider 暴露的路径。
- `app/cache`：`markDelivered`/`clearDelivered`（先写标记、失败回滚）。
- `app/ui`：两个按钮、进度条、保存/失败文案。

### 出向

- `app/naming`：`FileNameUtils.split`/`buildFinalName`/`ellipsizeForToast`。
- 框架：`FileProvider`、`MediaStore`、`DocumentsContract`、`ContentResolver`；无网络、无权限。

## 不变量与坑

- 交付顺序不能反：先 `markDelivered` 再 `startActivity`；失败/换代必须 `clearDelivered`，否则白保温 24 小时或把死链交给对方。
- `handedOutPaths` 的路径永远不能再 rename/删除：改名到已交付旧名要 `copyFile` 留底，目标名已被交付则 `RenameFailed`。
- `handedOutPaths.add` 只在交付真正成功后：分享看 `startActivity` 是否启动、保存看写入结果；进程内集合+磁盘标记缺一不可（重启靠标记）。
- `prepareThenAct` 必须主线程读输入并快照，IO 只读快照；期间来新分享（代际变化）时结果作废。
- 弹 SAF/分享面板前必须 `currentState >= STARTED`，否则报「请回到应用继续」（后台不能弹）。
- MediaStore 路径 `update(IS_PENDING=0)` 返回 ≤0 也算失败并删条目；转正后立刻清 `pendingMediaUri` 并置 `published`，之后的取消/销毁只回滚未完成的 pending 条目（`deleteMedia` 前必须判 `published`），否则会把刚保存好的 Downloads 文件删掉。
- 多文件保存直接读源 URI：不写标记、不过缓存，`multiSaved` 只在内存/Bundle；进程被杀后重试会重写已成功项。
- 改名后扩展名变了按扩展名给 MIME；保留原扩展名时用 `chooseSaveMime` 防 MediaStore 追加 `.txt`。
- 保存前必须用 `saveTarget` 的 `(name, mime)` 同时喂 DISPLAY_NAME/MIME/Toast：无扩展名的 `README`+`text/plain` 会被 MediaStore 补成 `README.txt`，只改 Toast 或只改名字都会对不上；SAF 路径的 Toast 用 `savePendingName`。

## 已知问题 / 技术债

- `writeToUriWithMode` 手写流复制循环，与 `StreamCopier.copy` 重复（零读/取消逻辑两份），改一份易漏另一份。
- 保存到 Downloads 成功后仍 `markDelivered`，缓存多保温 24 小时（保存后缓存已无用）。
- 多文件 24–28 的重名查询与 `createDocument` 非原子，重名/并发靠 Provider 兜底。

## 待验证

- API 28 的 SAF 写入（`wt`→`w` 回退、取消清理、重建回调）只靠代码审查；CI 走 API 36 的 MediaStore。
- `EXTRA_EXCLUDE_COMPONENTS` 在 OEM chooser 上能否排除本应用，未验证。
