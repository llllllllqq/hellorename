# 设备测试与门禁（test/instrumentation）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: test/instrumentation"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 用 instrumentation 覆盖 JVM 测不到的真实运行时行为

- **What**: 三个测试类共 24 条：`MainActivityFlowTest`（分享→复制→改名→recreate 恢复、MAIN 重进、异常 EXTRA_STREAM、`Parcelable[]`、多文件、文本、未知兜底、文件夹转文本等）、`AboutPageTest`（入口/返回、资产内容、顶栏与版本行、来源行链接）、`ThemeUiTest`（56dp 单标题、深浅色）。
- **Why**: Activity 生命周期、`singleTop` 复用、Inspe 恢复、真实 intent 解析只有设备上才成立；这些正是历史 bug（H1–H12）的集中地。
- **Tradeoffs**: 只能跑在模拟器/真机（CI 的 API 36 AVD），比 JVM 单测慢且偶发 flake。
- **Watch out**: 断言里硬编码了英文默认文案与测试源内容哈希；改文案/测试数据会直接红，需同步断言。
- **Source**: f2f61bc、155db9c

### D2: 测试专用 DocumentsProvider 只存在于 debug 变体

- **What**: `app/src/debug/` 的 `TestFolderProvider`（`${applicationId}.testfolder`）配合 debug manifest 的 `MANAGE_DOCUMENTS`，用来模拟文件夹/子文档结构；main manifest 不含它。
- **Why**: 文件夹分享需要真实 DocumentsProvider 行为才能测；但正式包绝不能带这个权限/provider。
- **Tradeoffs**: 只有 debug 构建能跑这些用例；正式包的相关结论仍需真机。
- **Watch out**: `qa_check.py` 断言 main manifest 无 `MANAGE_DOCUMENTS`；别把 provider 挪到 main。
- **Source**: 7343779、fe41a73

### D3: 清醒认识「同 UID 直通」——instrumentation 绿 ≠ 跨应用授权成立

- **What**: `TestFolderProvider` 与被测 App 同 UID；AOSP `ContentProvider.enforceReadPermissionInner()` 对同 UID 直接返回 `PERMISSION_GRANTED`，`MANAGE_DOCUMENTS` 也拦不住。所以文件夹递归、URI 转发等跨应用授权行为，instrumentation 测不出真实差异。
- **Why**: 若把 instrumentation 绿当授权结论，会在真机上翻车（文件夹分享就是这样被否掉的）。
- **Tradeoffs**: 这类行为只能真机取证 + 平台文档，验证成本高。
- **Watch out**: 涉及 `grantUriPermission`/prefix 授权的改动，提交说明里必须写「怎么真机验的」。
- **Source**: cc4bfd5、3d1d605

### D4: 生命周期相关断言在主线程序列里轮询 `ActivityLifecycleMonitorRegistry`

- **What**: 需要拿到当前 Activity 时，在 `runOnMainSync` 里轮询 `ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)`，而不是靠 `ActivityScenario` 的隐式状态。
- **Why**: `onNewIntent`/recreate 后旧引用失效；轮询 RESUMED 是官方推荐拿到「当前真实实例」的方式。
- **Tradeoffs**: 轮询需要超时与失败信息，否则卡死。
- **Watch out**: `@Before`/`@After` 里要清理场景，避免上一个用例的 Activity 泄漏到下一个。
- **Source**: 0fd4f9e

### D5: debug DocumentsProvider 用 `FilePathGuard` 校验 documentId

- **What**: `FilePathGuard.resolveUnderRoot(root, documentId)` 做结构与 canonical path 双校验，`TestFolderProvider.fileFor` 返回 `File?`，越界当文档不存在；guard 放 `app/src/main` 以便 JVM 测试。
- **Why**: documentId 来自外部 URI，旧实现 `File(root, id.removePrefix("root/"))` 可被 `root/../../databases/x` 逃出 `cacheDir`；debug 变体虽受 `MANAGE_DOCUMENTS` 保护，但不该留这种样板。
- **Tradeoffs**: 多一个生产类（只被 debug 代码使用）。
- **Watch out**: 新增 DocumentsProvider 一律走这个 guard，不要再手写 `File(root, relative)`。
- **Source**: bcce41c
