# JVM 单元测试（test/jvm）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: test/jvm"` 查。
>
> Last distilled: 2026-12-06（HEAD = 279d525）

## Active

### D1: 规则层与磁盘层刻意不碰 Android API，才能用普通 JUnit 测

- **What**: `CacheCleaner`/`CacheStore`/`FileNameUtils`/`FileDigestUtils`/`StreamCopier`/`OperationRegistry` 只用 `java.io`/`java.security`；`MainActivity` 只做「在正确线程/时机调用它们」。测试用 JUnit 4 + `TemporaryFolder`，无 Robolectric/Mockito。
- **Why**: 本机不跑 Gradle、也不该为了单测引入 Robolectric；纯 JVM 测试快、稳、无设备依赖。
- **Tradeoffs**: 一旦被测类引入 `Context`，这些测试就必须先拆层或改 instrumentation。
- **Watch out**: 新增逻辑尽量放规则层；不要在 `CacheStore` 里图省事用 `File(cacheDir)` 之外的 Android API。
- **Source**: bcbe611、f2f61bc

### D2: 时间全部用固定 `now` 参数，不读系统时钟

- **What**: `CacheCleaner.shouldDelete(session, now)`、`CacheState.shouldCleanup(now, force)` 都由调用方传入毫秒；测试构造固定 `now`，mtime 用 `setLastModified`（设不进去就失败）。
- **Why**: TTL 边界用例不能随运行时刻漂移；时钟回拨分支也只能用固定值测。
- **Tradeoffs**: 生产调用方必须记得传真实时钟。
- **Watch out**: 不要改成 `System.currentTimeMillis()` 默认参数，会让边界断言变脆。
- **Source**: bcbe611

### D3: 用测试钉住「缓存目录名 ↔ FileProvider 配置」的耦合

- **What**: `CacheCleanerTest` 从工作目录向上找 `res/xml/file_paths.xml`，断言 `SHARED_DIR` 出现在 `<cache-path path>`、`STATE_DIR` 不出现；找不到文件直接失败（不用 `assumeTrue` 跳过）。
- **Why**: 这两个字符串分处代码与资源，改一个忘另一个会导致分享直接抛异常；必须有测试在 CI 拦住。
- **Tradeoffs**: 测试依赖 AGP 单测工作目录（一般是 `app/`），目录变化会报错而不是静默通过。
- **Watch out**: 移动 `file_paths.xml` 或改路径名要同步该用例与 `CacheStore` 注释。
- **Source**: bcbe611

### D4: 测试计数（90）是文档契约，增删必须三处同步

- **What**: README「构建」、CHANGELOG 对应版本、`docs/milestones.md` 都写 88；CI 实际条数不符时先查是否有测试被跳过/未被收集。
- **Why**: 数字是「验证强度」的公开承诺，也是 review 时的信号。
- **Tradeoffs**: 每次增删测试多一步文档同步。
- **Watch out**: 不要为了保持数字去合并测试；以实际条数为准同步文档。
- **Source**: 254ea49
