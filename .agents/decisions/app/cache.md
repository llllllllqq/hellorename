# 缓存与清理（app/cache）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/cache"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 双 TTL —— 未交付 10 分钟，已交付 24 小时

- **What**: 未交付会话从「最后一次活动」起 10 分钟回收；已交付会话从交付时刻起保温 24 小时。另加 30 分钟后台宽限，宽限期内会话保持 live。
- **Why**: 交付出去的 `content://` URI 在对方任务存活期间一直有效（可能异步上传、稍后再次转发）；未交付的没有任何第三方持有，留着只占空间。
- **Tradeoffs**: 已交付缓存多占 24 小时；宽限期让「离开再回来」可用，但清理不及时。
- **Watch out**: 交付时刻读不出来时必须保守保留，不能当 0 处理。
- **Source**: bcbe611（旧实现统一 1 小时，会删掉对方正在读的文件）

### D2: 交付标记落盘，且放在 `shared/` 之外

- **What**: `cacheDir/shared-state/<会话>` 存交付时刻毫秒值；写入用「临时文件 + fsync + 原子 rename」，分享面板启动失败/代际失效时回滚。
- **Why**: 内存里的已交付集合一重启就没了；进程在写一半被杀会留下空标记，导致「未交付」被误判成「已交付」而多留 24 小时或反之。
- **Tradeoffs**: 多一次 fsync 与一次文件操作；`shared-state/` 需要独立清理规则。
- **Watch out**: 标记目录绝不能放进 `shared/`（FileProvider 会对外暴露）；`listFiles()` 为 null 时必须放弃清理，不能当空目录。
- **Source**: bcbe611

### D3: 活会话登记 + 清理节流，清理一律带排除集

- **What**: 进程级 `CacheState` 记录正在用的会话目录；所有清理路径都传排除集。冷启动/空间不足强制清理，其余触发点至少间隔 10 分钟。
- **Why**: 旧实现靠「onCreate 里先清理再建会话」的调用顺序侥幸避开当前会话，任何额外调用点都会删掉正在用的文件；每次分享全盘扫描也浪费 IO。
- **Tradeoffs**: 多一份进程级可变状态（有 `resetForTest`）；节流会让刚产生的垃圾晚 10 分钟才被收走。
- **Watch out**: 清理开始前取一次 live 快照即可——清理期间新注册的会话一定很新，TTL 会留下它。
- **Source**: bcbe611

### D4: 动态空间预留与未知大小流上限

- **What**: 预留 `min(32 MiB, 剩余/4)`；未知大小流上限 `min(2 GiB, 可写空间 - 预留)`；可写空间在 API 26+ 取 `max(usableSpace, getAllocatableBytes)`。
- **Why**: 固定要求 32 MiB 会让只剩 20 MiB 的设备连 1 KB 文件都复制不了；`usableSpace` 不计可清理缓存会误报；未知大小的 pipe 流不设上限能把设备填满。
- **Tradeoffs**: 空间极紧张时仍可能写失败，靠写入异常兜底；`getAllocatableBytes` 在个别 ROM 上可能抛异常，已退回裸空间。
- **Watch out**: 数字不可信（`<= 0`）时不要拦复制——拦住一次可用路径比失败一次更糟。
- **Source**: 7ac6c23、bcbe611

### D5: 手动清空是用户显式意图，不受 TTL 约束，但绝不碰活会话

- **What**: 垃圾桶按钮二次确认后 `deleteAllExceptLive`，只保留 live 集合与「刚分配未登记」的当前会话/待保存文件父目录；完成后 Toast 报告释放字节数。
- **Why**: 用户说「现在清掉」时不该被保温规则拦住；但删掉正在用的会话会让当前界面立即失效。
- **Tradeoffs**: 可能让别的应用正在读取的旧分享变死链（确认框已提示），这是用户要的效果。
- **Watch out**: 保护集必须包含 `sessionDir`、`currentFile`、`savePendingFile` 的父目录，不能只信 `livePaths`。
- **Source**: 1d28ff9（按钮）、bcbe611（排除集）

### D6: 已知大小也按声明值封顶，不再退化成「不限」

- **What**: `CacheCleaner.copyLimit(declaredBytes, freeBytes)`：`declaredBytes > 0` 时直接返回声明值，否则走 `maxBytesForUnknownStream`；复制路径统一用它，`StreamCopier` 超限返回 `TOO_LARGE`，该文件按复制失败处理。
- **Why**: `OpenableColumns.SIZE` 完全由发送方 Provider 提供，谎报成 1 字节再狂发数据时，旧实现给 `-1`（`Long.MAX_VALUE`），一次分享就能写满内部存储；真实文件大小与声明值一致，正常保存不受影响。
- **Tradeoffs**: 大小声明不准的 Provider（例如枚举时与实际读取时不一致）会从「能保存」变成「复制失败」，属于有意的安全取舍。
- **Watch out**: 不要为了兼容个别 Provider 把上限放大回无界；需要兼容时用固定小余量，并补单测。
- **Source**: 279d525

### D7: 冷启动强制清理每个进程只做一次

- **What**: `CacheState.consumeColdStartForce()` 用进程级标记只放行第一次；`MainActivity.onCreate` 的 `startCleanup(force = …)` 用它的返回值，配置变更重建走普通 10 分钟节流。
- **Why**: `onCreate` 在深浅色/字体/语言变化时都会跑，旧实现每次都强制全量扫 `shared/`，等于每切一次主题就扫一次盘。
- **Tradeoffs**: 进程被杀后带 `savedInstanceState` 重建不再强制清理（符合「本进程只强制一次」）。
- **Watch out**: 空间不足触发的强制清理必须继续用 `force=true`，不受这个标记影响。
- **Source**: bcce41c
