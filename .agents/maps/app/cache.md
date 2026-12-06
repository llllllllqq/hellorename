# 缓存与清理（app/cache）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/cache.md`。
>
> Verified: 2026-12-05（全量映射：通读 `CacheCleaner`、`CacheStore` 与 `MainActivity` 的调用点；独立核验 10 条断言，全部 confirmed）
>
> Maintained: 2026-12-06（定点刷新：`copyLimit` 已知大小封顶、冷启动强制清理每进程只一次）

## 职责

定义「缓存副本什么时候可以删」并执行删除：双 TTL（未交付 10 分钟 / 已交付 24 小时）、活会话排除、清理节流、空间预检（复制前）、手动清空。规则层（`CacheCleaner`）刻意不碰 Android API，磁盘层（`CacheStore`）只认 `java.io.File`，两者都能用普通 JUnit 测。

## 入口与关键类型

- `CacheCleaner`：纯函数规则。`Session(name, dirMtime, newestFileMtime, deliveredAt, live)` 与 `activityAt = max(dirMtime, newestFileMtime)`；`shouldDelete`（优先级：live > 已交付 > 未交付）；`reserveBytes`、`hasRoomFor`、`maxBytesForUnknownStream`；`isNoSpace`（按异常 message 关键词，最多追 5 层 cause）。
- `CacheState`：进程级状态。`register`/`unregister`/`livePaths`（清理前取快照）、`shouldCleanup(now, force)` 节流（默认 10 分钟，时钟回拨时重置基准并放行）、`resetForTest`。
- `CacheStore`：磁盘层。`SHARED_DIR = "shared"` / `STATE_DIR = "shared-state"`；`newSessionName`（毫秒时间戳 + 进程内会话号 + UUID）；`snapshot`/`cleanup`/`deleteAllExceptLive`；`newestFileMtime`/`sizeOf`（单次扫描上限 4096 项）；`markDelivered`/`clearDelivered`/`deliveredAt`；`Report(deleted, freedBytes, keptLive, keptFresh, failed)` 只用于日志/Toast。

## 数据流 / 生命周期

1. 复制前分配会话目录 `cacheDir/shared/<毫秒-会话号-UUID>/`，随即 `CacheState.register`（登记后清理不会碰它）。
2. 复制前的空间预检由 `app/share-io` 调 `CacheCleaner.hasRoomFor(writableSpace(dir), need)`；不够时先 `cleanupCache(force = true)` 再判一次，仍不够就报空间不足。`writableSpace` 在 API 26+ 取 `max(usableSpace, getAllocatableBytes)`，只查询不 allocate。
3. 清理触发点：冷启动（本进程首次强制，`CacheState.consumeColdStartForce()`；配置变更重建走节流）、复用界面收到新分享、新建复制会话（后两者按 10 分钟节流）、空间不足（强制）、右上角垃圾桶（强制但只保留活会话）。清理始终在 `Dispatchers.IO`。
4. `cleanup`：列出 `shared/` 条目 → 逐个 `describe` → `shouldDelete` → 删除并统计。只有「本次列到过、且确实已不在」的交付标记才会被 prune；`shared-state/` 里遗留的原子写 `.tmp` 文件超过 1 小时回收。
5. 发送/保存前由 `app/save` 写交付标记（临时文件 + `fsync` + `rename`）；启动分享面板失败或代际失效时回滚标记。写不进去就**不**发起分享。
6. 用户按 Home 后有 30 分钟后台宽限：宽限期内会话仍是 live；到期且没有复制/保存任务在跑才 `unregister`，之后由 10 分钟未交付 TTL 收走。从后台回来时 `maybeRetryCopy` 会在缓存被清掉后按原 URI 重试一次。

## 依赖（入向 / 出向）

### 入向

- `app/entry`：冷启动/新分享时触发清理、`onStop` 安排后台宽限、`onStart` 重试复制。
- `app/share-io`：分配会话目录、空间预检、复制中的 `CacheState` 登记。
- `app/save`：交付标记写入/回滚、交付成功后的 `handedOutPaths`。
- `app/ui`：垃圾桶按钮与确认框、清理结果 Toast 文案。
- `app/share-io` 的 `res/xml/file_paths.xml`：`shared/` 目录名必须与 `SHARED_DIR` 一致（`CacheCleanerTest` 有断言钉住）。

### 出向

- 仅 `java.io.File` 与 `java.util.UUID`（规则层/磁盘层）；`writableSpace` 用到 `StorageManager`（调用方在 `MainActivity`）。
- 无网络、无权限、无第三方依赖。

## 不变量与坑

- 活会话永远不删：`shouldDelete` 第一道闸是 `session.live`；手动清空另用 `protected` 集合（`livePaths` + `sessionDir` + `currentFile`/`savePendingFile` 的父目录）兜住「刚分配、还没登记」的瞬间。
- `activityAt` 必须取 `maxOf(dirMtime, newestFileMtime)`：目录 mtime 不反映「往已有文件里写内容」（大文件复制期间一直停在开始时刻），文件 mtime 不反映「同目录改名」。
- 交付时刻读不出来（`<= 0`）时**不能删**：宁可让系统按 `cacheDir` 配额回收，也不能让别人的 URI 变死链。
- `listFiles()` 返回 `null` 不等于空目录：`cleanup`/`deleteAllExceptLive` 此时直接放弃，否则会把所有交付标记当孤儿清掉。
- 标记只按「本次真列到过」的集合 prune，清理期间新建的会话标记不会被误删。
- 交付标记放在 `shared/` 之外：FileProvider 不该暴露状态文件，`shared/` 下也就只剩会话。
- 会话名必须带 UUID：同一毫秒的两次会话、或时钟回拨后重启进程的会话号碰撞，都会让两次复制共用一个 `_incoming<ext>`。
- 冷启动的「强制」只对本进程第一次 `onCreate` 生效：否则深/浅色、字体、语言变化都会全量扫 `shared/`；空间不足的强制清理不受影响。
- 空间数字不可信（`need <= 0` 或 `free <= 0`）时不拦复制，交给真实写入失败兜底；复制上限统一走 `CacheCleaner.copyLimit`：已知大小按发送方声明的字节数封顶（`SIZE` 由对方提供，可能谎报），未知大小才用「2 GB 与可写空间-预留取小」。

## 已知问题 / 技术债

- `sizeOf`/`newestFileMtime` 单次扫描最多 4096 项，超大目录的释放字节数会少报（只影响日志与 Toast，不影响删除正确性）。
- 手动清空会覆盖双 TTL：除当前会话外全删，可能让其他应用正在读取的旧分享失效（确认框已提示）。
- 空间不足触发的强制清理不区分「本次是否刚清理过」，极端情况下会连续清理两次（同一次复制内最多两次，可接受）。

## 待验证

- 时钟回拨 + 跨进程交付标记的组合行为只有单测覆盖（`CacheCleanerTest`），真机没有专门复现。
- 系统在清理期间回收 `cacheDir` 的竞态（`deleteRecursively` 返回 false）只按「删不掉就保留标记」兜底，未在真实低存储设备上验证。
