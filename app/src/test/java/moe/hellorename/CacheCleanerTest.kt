package moe.hellorename

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * 缓存清理的测试。
 *
 * 旧实现（Activity 里的 `cleanupOldSessions()`）根本没法测：规则、磁盘操作、生命周期混在一起，
 * 只能靠人肉在设备上攒 1 小时再看。现在规则在 [CacheCleaner]、磁盘层在 [CacheStore]，
 * 都用普通 JUnit + 临时目录直接测。
 */
class CacheCleanerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 固定的“现在”，避免测试依赖真实时钟 */
    private val now = 1_700_000_000_000L

    private lateinit var shared: File
    private lateinit var state: File

    @Before
    fun setUp() {
        shared = tmp.newFolder(CacheStore.SHARED_DIR)
        state = File(tmp.root, CacheStore.STATE_DIR)
        CacheState.resetForTest()
    }

    // ---------- shouldDelete：活会话优先 ----------

    @Test
    fun `live session is never deleted even if ancient`() {
        val session = CacheCleaner.Session(
            name = "1-1",
            dirMtime = 0L,
            newestFileMtime = 0L,
            deliveredAt = null,
            live = true,
        )
        assertFalse(CacheCleaner.shouldDelete(session, now))
    }

    @Test
    fun `registered session survives cleanup until it is released`() {
        val dir = session("1700000000000-1", dirMtime = now - 3 * 60 * 60 * 1000L)
        CacheState.register(dir)

        val kept = CacheStore.cleanup(shared, state, CacheState.livePaths(), now)
        assertTrue("活会话不能删", dir.exists())
        assertEquals(1, kept.keptLive)
        assertEquals(0, kept.deleted)

        // 界面销毁后撤掉登记（MainActivity.onDestroy），下一次清理才轮到它
        CacheState.unregister(dir)
        val cleaned = CacheStore.cleanup(shared, state, CacheState.livePaths(), now)
        assertFalse(dir.exists())
        assertEquals(1, cleaned.deleted)
    }

    // ---------- shouldDelete：未交付 ----------

    @Test
    fun `undelivered session is deleted only after its ttl`() {
        val fresh = CacheCleaner.Session("a", now - 60_000L, 0L, null, false)
        assertFalse(CacheCleaner.shouldDelete(fresh, now))

        val stale = CacheCleaner.Session(
            "b",
            now - CacheCleaner.UNDELIVERED_TTL_MS - 1L,
            0L,
            null,
            false,
        )
        assertTrue(CacheCleaner.shouldDelete(stale, now))
    }

    @Test
    fun `undelivered session with unknown mtime is deleted`() {
        // mtime 读不到（0）时，未交付目录留着只会白占空间
        val unknown = CacheCleaner.Session("x", 0L, 0L, null, false)
        assertTrue(CacheCleaner.shouldDelete(unknown, now))
    }

    @Test
    fun `old directory with a fresh file inside is not deleted`() {
        // 目录 mtime 只在子项增删/改名时更新，往文件里写内容不会更新它：
        // 只看目录 mtime 会把“正在慢慢复制的大文件”当成旧会话删掉
        val session = CacheCleaner.Session(
            name = "copying",
            dirMtime = now - 5 * 60 * 60 * 1000L,
            newestFileMtime = now - 1_000L,
            deliveredAt = null,
            live = false,
        )
        assertFalse(CacheCleaner.shouldDelete(session, now))
    }

    // ---------- shouldDelete：已交付 ----------

    @Test
    fun `delivered session is kept inside its ttl even if the directory looks old`() {
        val session = CacheCleaner.Session(
            name = "sent",
            dirMtime = now - 3 * 60 * 60 * 1000L,
            newestFileMtime = now - 3 * 60 * 60 * 1000L,
            deliveredAt = now - 2 * 60 * 60 * 1000L,
            live = false,
        )
        assertFalse("对方 App 可能还在读，不能按 1 小时删", CacheCleaner.shouldDelete(session, now))
    }

    @Test
    fun `delivered session is deleted after its ttl`() {
        val session = CacheCleaner.Session(
            name = "sent",
            dirMtime = now - 48 * 60 * 60 * 1000L,
            newestFileMtime = now - 48 * 60 * 60 * 1000L,
            deliveredAt = now - CacheCleaner.DELIVERED_TTL_MS - 1L,
            live = false,
        )
        assertTrue(CacheCleaner.shouldDelete(session, now))
    }

    @Test
    fun `delivered session with unreadable timestamp is kept`() {
        val session = CacheCleaner.Session("sent", 0L, 0L, deliveredAt = 0L, live = false)
        assertFalse("读不出交付时刻就不敢删，不能让别人的 URI 变成死链", CacheCleaner.shouldDelete(session, now))
    }

    // ---------- 空间预检 ----------

    @Test
    fun `hasRoomFor keeps a dynamic reserve`() {
        val need = 100L * 1024 * 1024
        // 剩余 ~100MB：预留 32MB，差 1 字节都不能放
        assertFalse(
            "刚好放得下也不行：必须留出预留量",
            CacheCleaner.hasRoomFor(need + CacheCleaner.SPACE_RESERVE_BYTES - 1L, need),
        )
        assertTrue(CacheCleaner.hasRoomFor(need + CacheCleaner.SPACE_RESERVE_BYTES, need))
        assertTrue("剩余空间读不到时不拦，交给写入失败兜底", CacheCleaner.hasRoomFor(0L, need))
        assertTrue("源大小未知时不拦", CacheCleaner.hasRoomFor(999L, -1L))
    }

    @Test
    fun `hasRoomFor lets a small file fit on a low storage device`() {
        // 旧实现硬要 32MB 预留：只剩 20MB 时连 1KB 都不让复制。
        // 动态预留最多拿剩余空间的 1/4，20MB 只预留 5MB。
        assertTrue(CacheCleaner.hasRoomFor(20L * 1024 * 1024, 1024L))
        assertEquals(5L * 1024 * 1024, CacheCleaner.reserveBytes(20L * 1024 * 1024))
        assertEquals(0L, CacheCleaner.reserveBytes(0L))
        assertEquals(8L * 1024 * 1024, CacheCleaner.reserveBytes(32L * 1024 * 1024))
    }

    @Test
    fun `unknown streams are capped by 2GB and by free space`() {
        assertEquals(
            CacheCleaner.MAX_UNKNOWN_STREAM_BYTES,
            CacheCleaner.maxBytesForUnknownStream(0L),
        )
        assertEquals(
            CacheCleaner.MAX_UNKNOWN_STREAM_BYTES,
            CacheCleaner.maxBytesForUnknownStream(100L * 1024 * 1024 * 1024),
        )
        // 20MB 可写：预留 5MB，最多复制 15MB
        assertEquals(15L * 1024 * 1024, CacheCleaner.maxBytesForUnknownStream(20L * 1024 * 1024))
        assertEquals(1L, CacheCleaner.maxBytesForUnknownStream(1L))
    }

    @Test
    fun `copyLimit caps known streams by the declared size`() {
        // SIZE 是发送方 Provider 报的：谎报成 1 字节时只能写 1 字节，不能退化成不限
        assertEquals(1L, CacheCleaner.copyLimit(1L, 100L * 1024 * 1024 * 1024))
        assertEquals(5L * 1024, CacheCleaner.copyLimit(5L * 1024, 1L))
        // 声明大于 2GB 的真实文件仍允许复制：已知大小没有 2GB 硬上限，只有空间预检
        assertEquals(
            5L * 1024 * 1024 * 1024,
            CacheCleaner.copyLimit(5L * 1024 * 1024 * 1024, 100L * 1024 * 1024 * 1024),
        )

        // 谎报 SIZE=1 的流：整块数据超过上限，直接 TOO_LARGE，一个字节都不写
        val output = ByteArrayOutputStream()
        val copy = StreamCopier.copy(
            ByteArrayInputStream(ByteArray(64 * 1024)),
            output,
            maxBytes = CacheCleaner.copyLimit(1L, 0L),
        )
        assertEquals(StreamCopier.Outcome.TOO_LARGE, copy.outcome)
        assertEquals(0, output.size())
    }

    @Test
    fun `copyLimit falls back to unknown stream rules`() {
        assertEquals(CacheCleaner.MAX_UNKNOWN_STREAM_BYTES, CacheCleaner.copyLimit(0L, 0L))
        assertEquals(15L * 1024 * 1024, CacheCleaner.copyLimit(-1L, 20L * 1024 * 1024))
    }

    @Test
    fun `isNoSpace recognises the usual messages`() {
        assertTrue(CacheCleaner.isNoSpace(IOException("ENOSPC (No space left on device)")))
        assertTrue(CacheCleaner.isNoSpace(IllegalStateException("write failed: no space left")))
        assertTrue(
            "原因藏在 cause 里也要认出来",
            CacheCleaner.isNoSpace(RuntimeException("copy failed", IOException("ENOSPC"))),
        )
        assertTrue(CacheCleaner.isNoSpace(IOException("There is not enough space on the disk")))
        assertTrue(CacheCleaner.isNoSpace(IOException("disk full")))
        assertTrue(CacheCleaner.isNoSpace(IOException("quota exceeded")))
        assertFalse(CacheCleaner.isNoSpace(IOException("connection reset by peer")))
        assertFalse(CacheCleaner.isNoSpace(IOException()))
    }

    // ---------- CacheStore 的磁盘行为 ----------

    @Test
    fun `cleanup deletes stale sessions and prunes their markers`() {
        val stale = session("1700000000000-1", dirMtime = now - 60 * 60 * 1000L)
        val fresh = session("1700000000000-2", dirMtime = now - 60_000L)
        assertTrue(CacheStore.markDelivered(state, stale.name, now - 48 * 60 * 60 * 1000L))

        val report = CacheStore.cleanup(shared, state, emptySet(), now)

        assertFalse(stale.exists())
        assertTrue(fresh.exists())
        assertEquals(1, report.deleted)
        assertEquals(1, report.keptFresh)
        assertEquals(0, report.failed)
        assertTrue("删除会话要算清释放了多少", report.freedBytes > 0L)
        assertNull("会话没了，交付标记也要跟着清掉，否则状态目录会一直涨", CacheStore.deliveredAt(state, stale.name))
    }

    @Test
    fun `cleanup keeps a session delivered two hours ago`() {
        val dir = session("1700000000000-3", dirMtime = now - 3 * 60 * 60 * 1000L)
        assertTrue(CacheStore.markDelivered(state, dir.name, now - 2 * 60 * 60 * 1000L))

        val report = CacheStore.cleanup(shared, state, emptySet(), now)

        assertTrue(dir.exists())
        assertEquals(1, report.keptFresh)
        assertEquals(0, report.deleted)
    }

    @Test
    fun `markDelivered and deliveredAt round trip through the marker file`() {
        assertNull("没有标记就是未交付", CacheStore.deliveredAt(state, "nope"))
        assertTrue(CacheStore.markDelivered(state, "1700000000000-9", now))
        assertEquals(now, CacheStore.deliveredAt(state, "1700000000000-9"))
        assertTrue("分享启动失败要能回滚标记", CacheStore.clearDelivered(state, "1700000000000-9"))
        assertNull(CacheStore.deliveredAt(state, "1700000000000-9"))
    }

    @Test
    fun `markDelivered is atomic and leaves no temp files`() {
        assertTrue(CacheStore.markDelivered(state, "atomic", now))
        val names = state.listFiles().orEmpty().map { it.name }
        assertEquals(listOf("atomic"), names)
        assertTrue("不能留下半个临时标记", names.none { it.endsWith(".tmp") })
    }

    @Test
    fun `cleanup does not delete a marker for a session it never listed`() {
        // 竞态：cleanup 列完目录之后，用户又完成了一次分享并写了新会话的标记。
        // 旧实现 prune 所有不在 remaining 里的标记，会把这条新标记删掉。
        val stale = session("1700000000000-1", dirMtime = now - 60 * 60 * 1000L)
        assertTrue(CacheStore.markDelivered(state, "brand-new-session", now))

        val report = CacheStore.cleanup(shared, state, emptySet(), now)

        assertFalse(stale.exists())
        assertEquals(1, report.deleted)
        assertNotNull(
            "清理开始后才出现的会话标记绝不能被误删",
            CacheStore.deliveredAt(state, "brand-new-session"),
        )
    }

    // ---------- 手动“清空缓存”：忽略 TTL，只保留活会话 ----------

    @Test
    fun `force clear keeps the live session and removes everything else`() {
        val live = session("live-session", dirMtime = now)
        CacheState.register(live)
        assertTrue(CacheStore.markDelivered(state, "live-session", now))
        val old = session("old-session", dirMtime = now - 2 * 24 * 60 * 60 * 1000L)
        assertTrue(CacheStore.markDelivered(state, "old-session", now))

        val report = CacheStore.deleteAllExceptLive(shared, state, CacheState.livePaths())

        assertEquals(1, report.deleted)
        assertEquals(1, report.keptLive)
        assertEquals(0, report.failed)
        assertTrue("活会话必须保留", live.exists())
        assertNotNull("活会话的交付标记必须保留", CacheStore.deliveredAt(state, "live-session"))
        assertFalse("其它会话即使刚交付也要删", old.exists())
        assertNull("被删会话的标记必须清掉", CacheStore.deliveredAt(state, "old-session"))
        assertTrue("释放字节数应大于 0", report.freedBytes > 0)
    }

    @Test
    fun `force clear removes orphan markers and temp files`() {
        val kept = session("kept", dirMtime = now)
        CacheState.register(kept)
        assertTrue(CacheStore.markDelivered(state, "kept", now))
        assertTrue(CacheStore.markDelivered(state, "gone-session", now))
        val temp = File(state, ".half-written.tmp").apply { writeText("1") }

        CacheStore.deleteAllExceptLive(shared, state, CacheState.livePaths())

        assertNotNull("活会话的标记必须保留", CacheStore.deliveredAt(state, "kept"))
        assertNull("没有对应目录的标记已经是孤儿", CacheStore.deliveredAt(state, "gone-session"))
        assertFalse(temp.exists())
    }

    @Test
    fun `force clear does not prune markers when the shared listing fails`() {
        assertTrue(CacheStore.markDelivered(state, "kept", now))
        val notADirectory = File(tmp.root, "not-a-directory").apply { writeText("x") }

        val report = CacheStore.deleteAllExceptLive(notADirectory, state, emptySet())

        assertEquals(0, report.deleted)
        assertNotNull(
            "读不到目录内容时不能把交付标记当成孤儿",
            CacheStore.deliveredAt(state, "kept"),
        )
    }

    @Test
    fun `cleanup does not prune markers when the shared listing fails`() {
        assertTrue(state.mkdirs() || state.isDirectory)
        assertTrue(CacheStore.markDelivered(state, "kept", now))
        // listFiles() 对普通文件返回 null；旧实现把它当成空目录，清空所有标记。
        val notADirectory = File(tmp.root, "not-a-directory")
        notADirectory.writeText("x")

        val report = CacheStore.cleanup(notADirectory, state, emptySet(), now)

        assertEquals(0, report.deleted)
        assertNotNull(
            "读不到目录内容时不能把交付标记当成孤儿",
            CacheStore.deliveredAt(state, "kept"),
        )
    }

    @Test
    fun `stale atomic-write temp files are cleaned but fresh ones are kept`() {
        assertTrue(state.mkdirs() || state.isDirectory)
        val oldTemp = File(state, ".old.123.tmp").apply { writeText("1") }
        touch(oldTemp, now - 2 * 60 * 60 * 1000L)
        val freshTemp = File(state, ".fresh.456.tmp").apply { writeText("2") }
        touch(freshTemp, now)

        CacheStore.cleanup(shared, state, emptySet(), now)

        assertFalse(oldTemp.exists())
        assertTrue("刚写的临时标记可能还在 rename 途中，不能删", freshTemp.exists())
    }

    @Test
    fun `markDelivered rejects path like session names`() {
        assertFalse(CacheStore.markDelivered(state, "../escape", now))
        assertFalse(CacheStore.markDelivered(state, "", now))
        assertFalse(CacheStore.clearDelivered(state, "../escape"))
    }

    @Test
    fun `delivered time comes from marker content not its mtime`() {
        // 标记的 mtime 会被文件系统/备份工具改动，内容才是我们写下的交付时刻
        assertTrue(state.mkdirs() || state.isDirectory)
        val marker = File(state, "s1")
        marker.writeText((now - 100_000L).toString())
        touch(marker, now)
        assertEquals(now - 100_000L, CacheStore.deliveredAt(state, "s1"))
    }

    @Test
    fun `deliveredAt falls back to marker mtime and never claims a bogus time`() {
        assertTrue(state.mkdirs() || state.isDirectory)
        val marker = File(state, "broken")
        marker.writeText("not-a-number")
        touch(marker, now)

        val fallback = CacheStore.deliveredAt(state, "broken")
        assertNotNull("标记内容坏了也必须仍然算「已交付」，否则会被当成未交付提前删掉", fallback)
        // 拿到 0（完全读不出）或 mtime（“刚刚”）都不该被判定成可删
        assertFalse(
            CacheCleaner.shouldDelete(
                CacheCleaner.Session("broken", 0L, 0L, fallback, live = false),
                now,
            ),
        )
    }

    @Test
    fun `stray files in the shared dir are cleaned by the same rules`() {
        // 老版本可能在 shared/ 下留下散落文件：不是目录也不能永远赖着
        val stray = File(shared, "leftover.tmp")
        stray.writeText("x")
        touch(stray, now - 60 * 60 * 1000L)
        val current = File(shared, "fresh.tmp")
        current.writeText("y")
        touch(current, now - 1_000L)

        val report = CacheStore.cleanup(shared, state, emptySet(), now)

        assertFalse(stray.exists())
        assertTrue(current.exists())
        assertEquals(1, report.deleted)
        assertEquals(1, report.keptFresh)
    }

    @Test
    fun `newestFileMtime looks into nested directories`() {
        val dir = File(shared, "1700000000000-4")
        assertTrue(dir.mkdirs())
        val nested = File(dir, "deep")
        assertTrue(nested.mkdirs())
        File(dir, "old.bin").writeText("a")
        touch(File(dir, "old.bin"), now - 1_000L)
        File(nested, "new.bin").writeText("bb")
        touch(File(nested, "new.bin"), now)

        assertEquals(now, CacheStore.newestFileMtime(dir))
        assertEquals(3L, CacheStore.sizeOf(dir))
    }

    @Test
    fun `snapshot reflects live and delivered state`() {
        val live = session("1700000000000-5", dirMtime = now)
        session("1700000000000-6", dirMtime = now)
        assertTrue(CacheStore.markDelivered(state, "1700000000000-6", now - 1000L))

        val snapshot = CacheStore.snapshot(shared, state, setOf(live.absolutePath)).associateBy { it.name }

        assertEquals(true, snapshot.getValue("1700000000000-5").live)
        assertNull(snapshot.getValue("1700000000000-5").deliveredAt)
        assertEquals(false, snapshot.getValue("1700000000000-6").live)
        assertEquals(now - 1000L, snapshot.getValue("1700000000000-6").deliveredAt)
    }

    // ---------- 会话名与节流 ----------

    @Test
    fun `session names stay unique within the same millisecond`() {
        // 只用时间戳 + 会话号时，进程重启/时钟回拨后仍可能撞上旧目录；UUID 后缀把概率降到可忽略。
        val first = CacheStore.newSessionName(now, 1, token = "aaaa")
        val second = CacheStore.newSessionName(now, 1, token = "bbbb")
        assertEquals("1700000000000-1-aaaa", first)
        assertTrue(first != second)
        val random = CacheStore.newSessionName(now, 1)
        assertTrue(random.startsWith("1700000000000-1-"))
        assertTrue(random.length > "1700000000000-1-".length)
    }

    @Test
    fun `cleanup is throttled but force bypasses the throttle`() {
        assertTrue("冷启动必须清理", CacheState.shouldCleanup(now, force = true))
        assertFalse("紧接着的第二个触发点要被节流", CacheState.shouldCleanup(now + 1_000L, force = false))
        assertTrue(
            CacheState.shouldCleanup(now + CacheCleaner.MIN_CLEANUP_INTERVAL_MS + 1L, force = false),
        )
        assertTrue("空间不足时的强制清理不受节流限制", CacheState.shouldCleanup(now, force = true))
    }

    @Test
    fun `clock rollback does not throttle cleanup forever`() {
        assertTrue(CacheState.shouldCleanup(now, force = true))
        // 系统时钟被回拨：旧实现 now - lastCleanupAt 为负数，会一直判定“还没到间隔”。
        assertTrue(CacheState.shouldCleanup(now - 60_000L, force = false))
        // 回拨后基准被重置，紧接着的普通触发仍然按正常间隔节流
        assertFalse(CacheState.shouldCleanup(now - 59_000L, force = false))
    }

    @Test
    fun `cold start force cleanup runs only once per process`() {
        // 配置变更（深浅色/字体/语言）也会走 onCreate：只有本进程第一次需要强制全量清理，
        // 后续 recreate 必须回到 10 分钟节流，否则每切一次主题就全量扫一遍 shared/。
        assertTrue("进程第一次 onCreate 必须强制清理", CacheState.consumeColdStartForce())
        assertFalse("同进程的 recreate 不能再次强制清理", CacheState.consumeColdStartForce())
        CacheState.resetForTest()
        assertTrue("resetForTest 之后（等价于新进程）重新获得一次强制清理", CacheState.consumeColdStartForce())
    }

    // ---------- 恢复：完整副本判定（M-16） ----------

    @Test
    fun `complete copy requires matching size when the source size is known`() {
        val file = File(shared, "payload.bin").apply { writeBytes(ByteArray(16)) }
        assertTrue(CacheStore.hasCompleteCopy(file, 16L))
        assertFalse("大小不符说明复制被截断，不能当成完整副本", CacheStore.hasCompleteCopy(file, 17L))
    }

    @Test
    fun `complete copy accepts any non empty file when the source size is unknown`() {
        val file = File(shared, "payload.bin").apply { writeBytes(ByteArray(3)) }
        assertTrue("SIZE 报不出来（-1）时只能退回“非空”下限", CacheStore.hasCompleteCopy(file, -1L))
        assertTrue(CacheStore.hasCompleteCopy(file, 0L))
    }

    @Test
    fun `empty or missing files are not complete copies`() {
        val empty = File(shared, "empty.bin").apply { writeBytes(ByteArray(0)) }
        assertFalse("空文件可能是复制刚被打断，重新复制更稳", CacheStore.hasCompleteCopy(empty, -1L))
        assertFalse(CacheStore.hasCompleteCopy(empty, 0L))
        assertFalse(CacheStore.hasCompleteCopy(null, 10L))
        assertFalse(CacheStore.hasCompleteCopy(File(shared, "gone.bin"), 10L))
    }

    @Test
    fun `a directory is not a complete copy`() {
        val dir = File(shared, "some-dir").apply { mkdirs() }
        assertFalse(CacheStore.hasCompleteCopy(dir, -1L))
    }

    // ---------- 与 FileProvider 配置的耦合 ----------

    @Test
    fun `shared dir name matches the file provider paths`() {
        // 两处硬编码必须一致：不一致时 FileProvider 会在分享那一刻才抛 IllegalArgumentException，
        // 光看代码看不出来，所以这里刻意**不**用 assumeTrue 跳过——找不到文件就该失败。
        val paths = locateFilePaths()
        assertNotNull("找不到 res/xml/file_paths.xml（单元测试的工作目录变了？）", paths)
        val xml = paths!!.readText()

        assertTrue(
            "CacheStore.SHARED_DIR 必须与 file_paths.xml 里的 <cache-path> 一致",
            xml.contains("path=\"${CacheStore.SHARED_DIR}/\""),
        )
        assertFalse("状态目录不该被 FileProvider 暴露", xml.contains(CacheStore.STATE_DIR))
    }

    /**
     * 从工作目录逐级往上找 file_paths.xml。
     * AGP 单元测试的工作目录是模块目录（app/），但从仓库根跑时也要能找到。
     */
    private fun locateFilePaths(): File? {
        val candidates = listOf(
            "src/main/res/xml/file_paths.xml",
            "app/src/main/res/xml/file_paths.xml",
        )
        var dir: File? = File("").absoluteFile
        repeat(4) {
            val current = dir ?: return null
            for (relative in candidates) {
                val candidate = File(current, relative)
                if (candidate.isFile) return candidate
            }
            dir = current.parentFile
        }
        return null
    }

    /** 造一个会话目录：目录和里面的文件都设成 [mtime] */
    private fun session(name: String, dirMtime: Long, fileName: String = "payload.bin"): File {
        val dir = File(shared, name)
        assertTrue(dir.mkdirs())
        val file = File(dir, fileName)
        file.writeText("payload")
        touch(file, dirMtime)
        touch(dir, dirMtime)
        return dir
    }

    /**
     * 改 mtime 并断言成功：测试环境不支持的话要立刻在这里说清楚，
     * 而不是让后面的“该删/不该删”断言莫名其妙地失败。
     */
    private fun touch(file: File, mtime: Long) {
        assertTrue("测试环境不支持修改 mtime：${file.absolutePath}", file.setLastModified(mtime))
    }
}
