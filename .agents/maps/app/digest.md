# 文件校验值（app/digest）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/digest.md`。
>
> Verified: 2026-12-05（全量映射：通读 `FileDigestUtils`/`FileChecksums`，核对 `MainActivity` 的复制后回读、进度、失败清理、状态保存/恢复与展示调用点，以及 `FileDigestUtilsTest`、`MainActivityFlowTest` 的校验值用例；核验 10 条断言）

## 职责

对缓存里的最终文件做一次只读回读，同时算出 MD5 / SHA-1 / SHA-256 三个小写十六进制校验值，供用户与源文件比对、确认复制/写盘没有损坏。纯 `java.io` + `java.security`，不碰 Android API，只在 IO 线程调用。本模块只有算法；回读时机、进度节流、状态机与 UI 展示分属 `app/share-io`/`app/ui`。

## 入口与关键类型

- `FileChecksums(md5, sha1, sha256)`：不可变数据类，三个值都是小写十六进制；类本身不校验长度，长度约束在调用方与单测里。
- `FileDigestUtils.hashFile(file, cancelled, onProgress)`：`FileInputStream` + 64 KiB 缓冲区，一次顺序读同时更新三个 `MessageDigest`；`total` 取调用瞬间的 `file.length()`；每成功读一块回调 `onProgress(readTotal, total)`。
- `cancelled: () -> Boolean`：每块读之前检查，循环结束后再检查一次；为 true 时返回 null（调用方按「已取消」处理，不更新 UI）。
- 零读保护：连续 100 次读到 0 字节抛 `IOException("file read stalled…")`（普通文件不触发，防非阻塞/异常流空转）。
- `toHex(bytes)`：小写、定长（2×字节数），负字节按无符号展开，前导零不省略。

## 数据流 / 生命周期

本模块只负责「读文件 → 三个摘要 → 回调」；谁在什么时候调用、进度怎么节流、结果怎么展示，归 `app/share-io`（`startCopy`/`onHashProgress`/`showChecksums`）与 `app/ui`。

1. 调用方在 IO 线程对一个**已经完整写完**的文件调 `hashFile`；`cancelled` 由调用方提供（通常是代际校验），本模块每块读之前查一次。
2. `hashFile` 顺序读完整个文件，每成功读一块回调一次 `onProgress(已读, total)`；不节流、不切线程。
3. 正常结束返回 `FileChecksums`；被取消返回 `null`（不抛异常）；读失败抛 `IOException`。三种结果的分支处理与文件清理由调用方决定。
4. 校验值进 `onSaveInstanceState` 之后的恢复校验属 `app/entry`；`readChecksums` 的长度检查归 `app/share-io`。

## 依赖（入向 / 出向）

### 入向

- `app/share-io`：复制完成后的回读、进度节流（`onHashProgress`）、失败清理、`checksums` 状态、`readChecksums`、`copyChecksumsToClipboard`。
- `app/ui`：校验值区块布局（`checksumMd5`/`checksumSha1`/`checksumSha256`/`copyChecksumsButton`）与 `checksum_*` 文案。
- `test/jvm`：`FileDigestUtilsTest` 7 条（已知向量、二进制、进度、取消、`toHex`、缺文件抛 `IOException`）；`test/instrumentation` 的 `MainActivityFlowTest` 覆盖「展示且重建后仍在」。

### 出向

- 仅 `java.io`、`java.security.MessageDigest`；无 Android API、无网络、无第三方库。

## 不变量与坑

- 算的是**缓存副本**，不是源文件：调用点必须在复制完成之后、对外交付之前；复制未完成时算出的值与源文件不一致。
- 一次顺序读更新三个摘要，不要为三个值读三遍；也不要在 IO 线程之外调用（会卡主线程）。
- 「取消返回 null、失败抛 `IOException`」语义不同：调用方必须先判代际/存活，再把 null/异常当失败，否则取消也会删掉文件。
- 十六进制长度固定 32/40/64，是恢复状态的校验依据；`toHex` 必须保持小写且补零（`00010f10ff` 这类前导零不能省）。
- 取消只在 64 KiB 块之间生效，单块读取本身不可中断；超大文件的取消延迟上限是一次块读取时间。
- `total` 是调用瞬间的 `file.length()`；文件在计算期间被改动则进度与结果都不可信（当前调用顺序保证不会并发写）。

## 已知问题 / 技术债

- MD5/SHA-1 只用于兼容旧工具（界面推荐 SHA-256），三个摘要一次读盘算完（CPU 略高，但不额外读盘）。
- 回读是复制之外的一次完整读盘，大文件会明显推迟「可发送」时刻；README 已作为已知限制说明。
- `FileChecksums` 不校验格式，长度/字符集只在 `readChecksums` 与单测里把关；约束散在两处。

## 待验证

- 「取消/换代」路径中 `hashFile` 返回 null 后不删目标的边界只在代码层成立，没有 instrumentation 用例专门覆盖取消后的清理。
- 极端慢速存储上 64 KiB 块之间的取消延迟未实测。
