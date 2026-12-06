# 发送与保存（app/save）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/save"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 保存到下载：API 29+ 走 MediaStore，API 24–28 走 SAF，全程零权限

- **What**: 单文件/多文件在 Android 10+ 用 `MediaStore.Downloads` 直写；Android 7–9 用 `ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT_TREE` 让用户选位置，再逐个创建文档。多文件先保存成功的下标记下来，部分失败后重试只补没成功的。
- **Why**: 写自己新建进 `Downloads` 的文件在 scoped storage 下不需要权限，保住「零权限」卖点；老系统退回系统选择器只多一次确认，也不用申请 `WRITE_EXTERNAL_STORAGE`（那会让 QA 权限门禁失败）。
- **Tradeoffs**: 两条保存路径、两种 UI 流程；SAF 目录选择在多文件时多一步。
- **Watch out**: MediaStore 的 `text/plain` 只映射到 `txt`，保存必须显式给 MIME，否则 `.ini` 会变 `.ini.txt`（见 D3）。
- **Source**: 3905050、a9f5d4c

### D2: 分享面板启动之前先写交付标记，写失败就不分享

- **What**: `startShare` 先把 `CacheStore.markDelivered` 写进 `shared-state/`，成功后才 `startActivity(chooser)`；写不进去就报错、不分享。启动失败或代际失效时回滚标记。
- **Why**: 旧实现先弹面板再写标记，进程在中间被杀/磁盘满时，目标 App 拿到的 URI 没有跨进程保护，下次清理会把它变成死链。写不进去时宁可不发，也不把死链交给对方。
- **Tradeoffs**: 用户在分享面板里取消时，这份缓存仍按已交付保温 24 小时。
- **Watch out**: 标记写入成功但 `startActivity` 失败/被取消时必须回滚，否则白白保温 24 小时；回滚用 `NonCancellable`。
- **Source**: f2f61bc

### D3: 保存 MIME 按扩展名推断，避免 MediaStore 改写后缀

- **What**: `chooseSaveMime`：来源 MIME 的规范扩展名与实际扩展名冲突时，按实际扩展名推断；`.ini` 等非标准扩展名显式给 `text/plain` 之外的合适 MIME。
- **Why**: `MediaStore` 会按 MIME 的规范扩展名补后缀，导致 `config.ini` 落盘成 `config.ini.txt`。
- **Tradeoffs**: 极端自定义后缀可能拿不到精确 MIME，只能退回 `application/octet-stream`（部分 App 会拒收，界面有提示）。
- **Watch out**: 改扩展名会同时改变对外声明的 MIME，这是设计内行为；保存路径与分享路径用的是同一套推断，别只改一边。
- **Source**: 00b7f54

### D4: 已经交出去的路径不允许再 rename/删除，再次改名改成复制

- **What**: 进程内 `handedOutPaths` 记录已经交给分享面板的路径；这些文件再改名时复制成新文件而不是 rename，缓存清理也以交付标记保护它们。
- **Why**: `content://` URI 一旦交给目标 App，对方可能正在异步读；同目录 rename 会让它读到不存在的路径，delete 更会让 URI 变死链。
- **Tradeoffs**: 多留一份副本（直到 TTL 回收）。
- **Watch out**: `handedOutPaths` 是进程内的，重启后只剩磁盘上的交付标记；两条保护都要在。
- **Source**: f2f61bc

### D5: chooser 排除自己 + 成功 Toast + 自动 finish

- **What**: 发送用 `Intent.createChooser` 并给 `EXTRA_EXCLUDE_COMPONENTS` 排除 `MainActivity`；发送/保存成功后 Toast 提示并 `finish()`。
- **Why**: 不排除自己时用户可能把文件再分享回本应用，形成循环；不自动关闭则分享面板背后留着一个可被再次选中的界面。
- **Tradeoffs**: 用户无法在分享后继续改同一个文件（要重新分享）。
- **Watch out**: 多文件只允许保存、不允许发送；纯文本/未知模式的「发送」是转发来源 Intent，不经过缓存文件。
- **Source**: 3905050、3d1d605

### D6: 保存成品一旦转正就不可回滚

- **What**: MediaStore 条目 `IS_PENDING=0` 之后立刻清 `pendingMediaUri` 并置 `published`；`saveViaMediaStore` 的取消/异常分支只在 `!published` 时 `deleteMedia`，`onDestroy` 的 `cancelOperations` 也只会看到还没转正的条目。交付标记写失败只记日志。
- **Why**: 旧实现在 `markDelivered`（含 `fd.sync`）期间被取消或 Activity 销毁时，会把已经进 Downloads 的成品删掉——用户看到「已保存」却找不到文件。转正后的条目属于用户，不该由清理逻辑回滚。
- **Tradeoffs**: 转正到置 `published` 之间有一个极窄窗口（几个指令）；这个窗口的竞态留给后续真机取证，正常情况下主线程读取 `pendingMediaUri` 时已经清空。
- **Watch out**: 任何新的保存/取消路径都应该复用「转正即清 pending + published 守卫」这组约束；`deleteMedia` 的调用点必须先确认条目没转正。
- **Source**: 279d525

### D7: 多文件目录选择只用临时授权，不申请永久授权

- **What**: Android 7–9 的 `ACTION_OPEN_DOCUMENT_TREE` 不再带 `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`，也不再 `takePersistableUriPermission`；目录授权只在本次保存使用。
- **Why**: 永久读写授权与应用「零权限」的产品承诺冲突，而且全仓库没有任何后续读取该目录的代码，申请了只会长期持有用户目录权限（接近系统上限后还会抛异常）。
- **Tradeoffs**: 若未来要做「记住上次保存目录」，需要重新评估授权方式，而不是悄悄恢复 persistable 标志。
- **Watch out**: 保存循环里 `createDocument`/`openOutputStream` 必须在同一 Activity 结果回调的授权窗口内完成；不要因为「怕失败」加回 persistable 标志。
- **Source**: 279d525

### D8: 保存前统一补规范扩展名，Toast / DISPLAY_NAME / MIME 三者一致

- **What**: `FileNameUtils.saveTarget(displayName, mime, canonicalExt)` 在「名字完全没有扩展名」时补 MIME 的规范扩展名；MediaStore 与 SAF 都用它，SAF 额外把最终标题记进 `savePendingName`（随 Bundle 恢复）供 Toast 使用。
- **Why**: MediaStore 会按 MIME 给无扩展名的 `DISPLAY_NAME` 补后缀（`README`+`text/plain` → `README.txt`），旧实现 Toast 报补之前的名字；SAF 路径也各说各话。
- **Tradeoffs**: 无扩展名文件会显式补 `.txt` 等后缀（与系统行为一致，只是名字提前确定）；MIME 表没登记的扩展名不猜。
- **Watch out**: 有扩展名时仍走 `chooseSaveMime`，不要用 `saveTarget` 覆盖扩展名冲突逻辑。
- **Source**: bcce41c
