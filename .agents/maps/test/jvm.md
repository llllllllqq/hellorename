# JVM 单元测试（test/jvm）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/test/jvm.md`。
>
> Verified: 2026-12-05（全量映射：通读 `app/src/test/java/moe/hellorename/` 5 个测试类、`qa.yml` 的 Unit tests 步骤、`app/build.gradle.kts` 的 test 依赖与 `file_paths.xml`；独立核验 10 条断言，全部 confirmed）
>
> Maintained: 2026-12-06（定点刷新：新增 MultiSelection/FilePathGuard 等 22 条，90 → 112）

## 职责

用纯 JVM JUnit 锁住「不碰 Android API 的规则层」：缓存清理规则与磁盘行为、文件名清洗/截断、校验值、流复制、操作代际、多文件截断与 documentId 路径校验。共 112 条（CacheCleanerTest 39、FileNameUtilsTest 44、FileDigestUtilsTest 7、FilePathGuardTest 6、MultiSelectionTest 6、StreamCopierTest 7、OperationRegistryTest 3），由 QA 的 `gradle test` 执行；条数由 `tools/count_check.py` 对照 milestones 门禁。

## 入口与关键类型

- 唯一自动入口是 `qa.yml` 的 `gradle test`；依赖只有 `junit:junit:4.13.2`（无 Robolectric/Mockito），被测类只用 `java.io`/`java.security` 层级 API。
- `CacheCleanerTest`：`CacheCleaner.shouldDelete`/`hasRoomFor`/`reserveBytes`/`maxBytesForUnknownStream`/`isNoSpace`，`CacheStore.cleanup`/`deleteAllExceptLive`/`snapshot`/标记读写/`newestFileMtime`/`sizeOf`/`newSessionName`，`CacheState` 的登记与清理节流。固定 `now` + `TemporaryFolder` 造 `shared/`、`shared-state/`。
- `FileNameUtilsTest`：`split`/`stripExt`/`sanitizeBase`/`sanitizeExt`/`buildFinalName`/`truncateUtf8`/`takeCodePoints`/`ellipsizeForToast`/`timestampBase`/`chooseSaveMime`/`extensionKey`，断言 `MAX_NAME_LENGTH`、`MAX_NAME_BYTES`、`MAX_EXT_LENGTH`。
- `FileDigestUtilsTest`：空文件/`abc` 的 MD5/SHA-1/SHA-256 已知向量、小写十六进制长度、进度回调、取消返回 null、`toHex` 补零、缺失文件抛 `IOException`。
- `StreamCopierTest`：`Outcome.OK/TOO_LARGE/FAILED/CANCELLED`、单次 0 读不算 EOF、持续 0 读不空转、写失败保留 `IOException`（调用方靠文案识别 ENOSPC）。
- `OperationRegistryTest`：`begin`/`invalidate`/`isCurrent`/`current`/`resetForTest` 的代际语义。

## 数据流 / 生命周期

`@Before` 建临时目录、`CacheState.resetForTest()` → 每个用例构造入参或造目录 → 断言规则/磁盘结果 → JUnit 关闭临时目录。`CacheCleanerTest` 用 `setLastModified` 造 mtime，`touch()` 设不进去就立刻失败；`locateFilePaths()` 从工作目录向上找 `res/xml/file_paths.xml`（AGP 单测工作目录一般是 `app/`），再用「`SHARED_DIR` 必须在 `<cache-path>`、`STATE_DIR` 不得出现」钉住与 FileProvider 的耦合。

## 依赖（入向 / 出向）

### 入向

- 生产类：`CacheCleaner`/`CacheStore`/`FileNameUtils`/`FileDigestUtils`/`StreamCopier`/`OperationRegistry`（`app/src/main/java/moe/hellorename/`）。
- `build/apk`：`testImplementation` 与 `test` task 配置。
- `qa.yml`：`gradle test` 失败即红。
- `res/xml/file_paths.xml`：被目录名一致性用例直接读取。

### 出向

- JUnit 4、JDK 的 `java.io`/`java.security`/`TimeZone`/`TemporaryFolder`；无 Android 运行时、无网络、无设备。

## 不变量与坑

- 88 是文档写死的数字（README「构建」、CHANGELOG 2.x、AGENTS）：增删用例同步 README/CHANGELOG（新流程还要 `docs/milestones.md`）。
- 规则层必须保持不 import `android.*`：一旦被测类引入 `Context`，这些测试就不能当 JVM 单测跑，需要先拆层。
- 时间一律用固定 `now`，别改成 `System.currentTimeMillis()`，否则 TTL 边界用例随运行时刻变脆。
- 目录名一致性用例故意不用 `assumeTrue`：找不到 `file_paths.xml` 就失败，资源移动会立刻暴露。
- `touch()` 失败直接断言失败：文件系统不支持改 mtime 要在这里报清楚，别让后续断言背锅。
- `chooseSaveMime` 测试放在 `FileNameUtilsTest`，但按 MODULES.md 该函数归 `app/save`：测试文件归属与模块边界不一致（分类差异）。
- 已知向量用例依赖固定输入（空文件、`abc`、`hello from instrumentation` 一类常量），改被测语义前先确认没有别处复用。

## 已知问题 / 技术债

- `CacheCleanerTest` 已 514 行/32 条，同时覆盖规则层与磁盘层，是最大测试文件；拆分时要保持 88 总数与文档同步。
- 未覆盖 `MainActivity`/`AboutActivity` 等 UI 逻辑，那些归 `test/instrumentation`。
- `locateFilePaths()` 的“向上找”对 AGP/IDE 工作目录变化敏感（失败信息已写明）。
- 根 AGENTS 要求改完跑 `python3 tools/agents_check.py`（QA 与发布 workflow 都会跑）：它只检查知识层结构，不跑这些单测；单测本身仍由 QA 的 `gradle test` 保证。

## 待验证

- QA 最近一次 `gradle test` 的真实通过情况（run id）未拉取，只按测试源与 workflow 判断。
- 当前 5 个测试类正好覆盖 6 个纯 JVM 生产类；后续若新增被测类，需确认仍满足「不碰 Android API」约定。
- `app/src/test` 没有测试资源目录；未来加 golden 文件会再次影响工作目录路径逻辑。
