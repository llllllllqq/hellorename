# 源加载与复制（app/share-io）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/share-io.md`。
>
> Verified: 2026-12-05（全量映射：通读 `MainActivity` 的加载/复制/校验值段、`StreamCopier.kt`、`file_paths.xml` 与 Manifest 的 FileProvider；独立核验 12 条断言，全部 confirmed）
>
> Maintained: 2026-12-06（定点刷新：Provider 等待上限、快路径复用同一 PFD、哈希恢复只补算、复制上限走 `copyLimit`）

## 职责

把外部来源（content/file URI、多 URI、纯文本）变成 `cacheDir/shared/<会话>/` 的缓存副本：元数据、文件夹识别（不展开）、空间预检、复制、校验值回读，并定义 FileProvider 暴露的唯一路径。清理/命名规则归 `app/cache`/`app/naming`。

## 入口与关键类型

- 加载入口：`loadSource`/`loadMulti`/`loadText`，都先 `operations.begin()`+`cancelOperations()`+`releaseSessionDir()`，再设模式字段并进 IO。
- 元数据：`readSourceMeta`（`getType`+OpenableColumns，树 URI 转 document URI）、`readMultiMeta`/`scanMulti`、`queryDocumentMime`/`isDirectoryUri`/`isDirectoryMime`、`multiDisplayName`。
- 复制：`startCopy` → `ensureRoomThenCopy`（空间预检，不够先强制清理再复核；未知大小用 `maxBytesForUnknownStream`）→ `copyUriToFile`（`statSize>0` 才走 `tryFastCopy` 的 transferTo 并按 `statSize` 校验，否则走 `streamCopy`/`streamCopyFromUri`）→ `StreamCopier.copy`（64 KiB、硬上限、可取消、0 读保护）。
- 进度与代际：`onCopyProgress`/`onHashProgress`/`isStale`；`finishedGeneration`/`hashFinishedGeneration` 收尾复制/哈希阶段。
- 校验值：复制成功后 `FileDigestUtils.hashFile` 回读缓存文件；`showChecksums`/`hideChecksums`/`readChecksums`/`copyChecksumsToClipboard`。
- 文本落盘：`prepareTextFile`/`writeTextCache` 写 `_incoming.txt`（UTF-8 无 BOM、换行不改），复用单文件流程。
- 对外：`file_paths.xml` 只有 `cache-path name="shared" path="shared/"`；FileProvider `authorities=${applicationId}.fileprovider`、`exported=false`、`grantUriPermissions=true`。

## 数据流 / 生命周期

1. `loadSource`：主线程置 FILE，IO 查元数据；MIME 是文件夹 → 转 `loadText(uri, folder=true)`。
2. 单文件 `startCopy`：分配会话目录 → `_incoming<sanitizeExt(originalExt)>` → `CacheState.register` → IO `mkdirs`+预检+复制 → 成功回读校验值 → `copyDone=true`、按钮恢复。
3. 失败按 `CopyOutcome`（NO_SPACE/TOO_LARGE/SOURCE_UNAVAILABLE/FAILED）报错，删目标并 `releaseSessionDir`；哈希失败同样可重试。
4. `loadMulti`：IO `scanMulti`（全文件夹转文本、混合跳过文件夹）→ 写回三个列表并置 `copyDone=true`（长度必须一致）。
5. `loadText`：`mode=TEXT`、默认名 `timestampBase()`+`.txt`、`lockedExt=.txt`，再 `prepareTextFile`；协程回主线程先查 `operations.isCurrent(generation)`，旧代际只清自己的半成品。

## 依赖（入向 / 出向）

### 入向

- `app/entry`：调 `loadSource`/`loadMulti`/`loadText`。
- `app/save`：`prepareThenAct` 重试时调 `startCopy`；`prepareFinalFile` 在「旧名已交付」时调 `copyFile`。
- `app/cache`：`newSessionName` 生成会话名；`hasRoomFor`/`maxBytesForUnknownStream` 判断空间；登记与清理。

### 出向

- `app/naming`：`FileNameUtils.split`/`sanitizeExt`/`buildFinalName`。
- `app/digest`：`FileDigestUtils.hashFile`（唯一调用方）。
- `app/save`：`scanMulti`/`readMultiMeta` 用 `mimeForExtension`/`mimeForSaving` 规范化 MIME。
- 框架：`ContentResolver`、`DocumentsContract`、`FileProvider`、`StreamCopier`；无网络、无权限。

## 不变量与坑

- 复制目标只能是 `cacheDir/shared/<会话>/` 的直接子文件：`file_paths.xml` 只暴露这一层，放别处 `getUriForFile` 抛异常。
- 快路径只在 `statSize>0` 时用，且必须 `total == statSize`；失败后**不关 PFD**，用 `channel.position(0)` 在同一 fd 上从头流复制（只允许打开一次的 Provider 才不会丢源；`FileInputStream(pfd.fileDescriptor)` 不能提前 close）。
- 元数据读取、目录识别、打开源 PFD/流的调用都套 `withProviderTimeout`（独立 IO 协程 + 等待上限 + 迟到资源关闭）；`loadingMeta` 必须在 finally 复位，否则活会话永不释放。
- 复制成功后的哈希是 `hashCopiedFile`：首次计算与 `restoreSession` 的补算共用同一段逻辑，恢复时不再丢完整副本。
- 报 0/未知大小的流不能当空文件成功，必须读到 EOF；复制上限统一由 `CacheCleaner.copyLimit` 给出（已知大小按发送方声明值封顶，未知大小 `min(2GB, 可写空间-预留)`），写前再用 `statSize` 拦一次。
- 进度回调在 IO 线程：改 UI 必须 `runOnUiThread` 且先过 `isStale`；两个 finished 代际混用会覆盖完成态。
- `_incoming` 扩展名必须先 `sanitizeExt`（`originalExt` 来自对方 DISPLAY_NAME，可能含 `/ \ :`）。
- `scanMulti` 必须 IO 线程；`multiNames/multiMimes` 与 `multiUris` 长度必须一致，save 据此判断 `copyDone`。
- 文件夹不展开依赖「未申请 prefix 授权」：改回递归会 SecurityException；同 UID 的 instrumentation 测不出差异。

## 已知问题 / 技术债

- 文本落盘（`writeTextCache`）没有空间预检，磁盘满时只有通用失败提示。
- 哈希回读对每个文件全量读盘，大文件额外耗时（README 已列）。

- 卡死 Provider 的超时复位、只允许打开一次 Provider 的 PFD 复用都没有设备级用例；10 秒上限对慢 Provider 是否足够未取证。

## 待验证

- pipe 型/一次性打开的 Provider 端到端复制（`statSize=-1`、transferTo 少传）只有 `StreamCopier` 的 JVM 单测覆盖。
- 「会话目录必须是 `cacheDir/shared` 直接子目录」只有代码保证。
- OEM 对 content URI 读授权的回收时机未验证。
