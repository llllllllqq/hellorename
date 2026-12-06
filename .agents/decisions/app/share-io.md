# 源加载与复制（app/share-io）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/share-io"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 收到分享立刻复制到自己的缓存，之后只碰副本

- **What**: 单文件复制到 `cacheDir/shared/<会话>/_incoming.<ext>`；改名只是同目录 rename。源 URI 的 `content://` 授权是临时且不可转发的，复制后不再依赖源 App。
- **Why**: 源 App 随时可能被杀、授权随时失效；不复制就无法改名（改名本质是换个名字重新提供同一份数据），也不能把临时授权交给下一个 App。
- **Tradeoffs**: 多一份缓存副本；大文件复制耗时，需要进度与空间预检。
- **Watch out**: 绝不修改源文件；缓存副本必须落在 `shared/`（FileProvider 唯一暴露目录），否则分享会抛异常。
- **Source**: e294851、254ea49

### D2: `transferTo` 只在 `statSize > 0` 时走，并校验字节数；否则流复制

- **What**: 打开 PFD 后先读 `statSize`：>0 才用 `FileChannel.transferTo` 快路径，并用字节数校验；==0 不用「空文件」快路径，统一读流到 EOF；<0（pipe 型 Provider）直接复用已打开的 PFD 做 64 KiB 流复制。快路径校验不符就丢掉半成品改走流复制。
- **Why**: `transferTo` 允许少传甚至返回 0；只有已知大小才能判断「传完没有」。pseudo-file 报 0 但可能有内容，pipe 型 Provider 没有可重开的路径。
- **Tradeoffs**: 两条复制路径要各自维护；大文件多一次 stat。
- **Watch out**: 不能把「传输返回 0」当成功；任何一条路径都不能把不完整文件当成功。
- **Source**: 254ea49、4543b13

### D3: 校验值在复制完成后对缓存文件回读一次，不边复制边算

- **What**: 复制成功后另起一次完整回读，单 pass 同时算 MD5/SHA-1/SHA-256；计算期间发送/保存按钮禁用并显示进度。
- **Why**: 边复制边算会把「读到的字节」和「写下的字节」混在一起，源端断续时无法区分；回读校验的是最终缓存文件，且可和源文件手工对比。
- **Tradeoffs**: 大文件多一次读盘时间。
- **Watch out**: 回读结果与「当前文件」绑定；再次改名/换会话后必须清空，否则会展示旧文件的校验值。
- **Source**: 4328435

### D4: 异步操作带代际 token，旧任务回来只能清理自己的半成品

- **What**: `OperationRegistry` 在「新分享、重置、重建」时换代；复制/校验任务回到主线程后先 `isCurrent(generation)`，不当前就只清理自己的临时产物，不更新 UI、不写交付标记、不 finish。
- **Why**: 旧实现在新分享进来后仍可能被旧协程更新界面/关掉 Activity，是 v1.3.1 审计里的真实缺陷。
- **Tradeoffs**: 每条异步路径都要传/检查 generation，漏一处就回到旧行为。
- **Watch out**: 换代点必须覆盖 `onCreate`、`onNewIntent`、状态恢复、重置/清空；`CancellationException` 的清理要用 `NonCancellable`。
- **Source**: f2f61bc

### D5: 文件夹分享不展开，按纯文本处理

- **What**: `SEND`/`SEND_MULTIPLE` 里的文件夹不再递归读取，把它的 URI/路径当文本走 TEXT 模式（可改名、可存 `.txt`、可原样转发）；多选里混文件夹跳过并提示数量。
- **Why**: `ACTION_SEND` 默认只授予那一个 URI，子项是另外的 URI，跨应用拿不到（需要 `FLAG_GRANT_PREFIX_URI_PERMISSION` 或 SAF 树授权）；强行递归在真机上必然失败，且本应用不申请存储权限。
- **Tradeoffs**: 文件夹内容不能直接转存，用户需要多选文件或打包。
- **Watch out**: 同 UID 的 instrumentation 测不出跨应用授权差异；这条结论只能靠真机/平台文档，不能拿单测绿当证据。
- **Source**: cc4bfd5、3d1d605

### D6: 阻塞的 Provider 调用用「等待上限 + 迟到资源回收」而不是 withTimeout

- **What**: `withProviderTimeout(timeoutMs, onLateResult) { … }` 把阻塞调用放进独立 IO 协程，等待方 `withTimeoutOrNull` 到点放弃；迟到返回的 PFD/InputStream 在 `invokeOnCompletion` 里关闭。用于元数据读取、目录识别、打开源 PFD/流；`loadingMeta` 一律 `try/finally` 复位。
- **Why**: Binder 调用不响应协程取消，`withTimeout` 在调用返回前不会抛；旧实现一旦撞上永久阻塞的 Provider，只维护 `loadingMeta=true`，活会话永不释放。
- **Tradeoffs**: 卡住的线程无法真正中断（仍留在系统调用里），只能保证界面/状态恢复；10 秒上限对慢 Provider 可能偏紧。
- **Watch out**: 新增 Provider 调用必须走这个封装；等待方被取消的路径上迟到资源可能未关闭（量级有界，已注释）。
- **Source**: bcce41c

### D7: 快路径失败复用同一个 PFD，哈希阶段重建只补算校验值

- **What**: `copyUriToFile` 只 `openFileDescriptor` 一次，快路径失败后 `channel.position(0)` 用同一 fd 从头流复制；`CacheStore.hasCompleteCopy` 判定缓存里已有完整副本，恢复时只重跑 `hashCopiedFile`，不再 `startCopy` 新目录。
- **Why**: 对只允许打开一次的 Provider，二次 open 会把本来能读的源变成不可用；哈希阶段配置变更会把完整副本丢进 10 分钟 TTL 再复制一份，峰值占用翻倍。
- **Tradeoffs**: 恢复判定依赖 `sourceSize`（有校验值时优先信校验值）；pipe 型 Provider 谎报 SIZE 时 `position(0)` 会按失败处理。
- **Watch out**: `FileInputStream(pfd.fileDescriptor)` 不能 `use {}` 提前关（会连带关 fd）；`hashCopiedFile` 与 `startCopy` 必须共用同一段哈希逻辑。
- **Source**: bcce41c
