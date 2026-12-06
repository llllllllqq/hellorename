package moe.hellorename

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多文件分享条数上限的测试（M-13）。
 *
 * 恶意/异常发送方可以带几千个 URI：旧实现全量进 Bundle（TransactionTooLarge）并逐个做
 * 多次 Binder 调用。上限本身必须能用普通 JUnit 直接钉住，而不是靠设备上手工试。
 */
class MultiSelectionTest {

    @Test
    fun `limit keeps a short list untouched`() {
        val items = listOf("a", "b", "c")
        assertEquals(items, MultiSelection.limit(items))
    }

    @Test
    fun `limit truncates a hostile list to the max`() {
        val items = (1..500).map { "content://share/$it" }
        val limited = MultiSelection.limit(items)
        assertEquals(MultiSelection.MAX_MULTI_URIS, limited.size)
        assertEquals(items.take(MultiSelection.MAX_MULTI_URIS), limited)
    }

    @Test
    fun `limit preserves the original share order`() {
        // 多文件按分享顺序保存：截断只能砍尾巴，不能改变保留项的先后
        val items = (1..150).map { "item$it" }
        assertEquals(listOf("item1", "item2", "item3"), MultiSelection.limit(items, max = 3))
    }

    @Test
    fun `limit handles empty lists and non positive maxima`() {
        assertEquals(emptyList<String>(), MultiSelection.limit(emptyList<String>()))
        assertEquals(emptyList<String>(), MultiSelection.limit(listOf("a"), max = 0))
        assertEquals(emptyList<String>(), MultiSelection.limit(listOf("a"), max = -1))
    }

    @Test
    fun `limit returns a copy when truncating so callers cannot alias the source`() {
        val items = (1..120).map { "uri-$it" }
        val limited = MultiSelection.limit(items)
        assertTrue("截断后必须是新列表（调用方会把它写进 Bundle/传给后台线程）", limited !== items)
        assertEquals(MultiSelection.MAX_MULTI_URIS, limited.size)
    }

    @Test
    fun `droppedCount reports only the overflow`() {
        assertEquals(0, MultiSelection.droppedCount(0))
        assertEquals(0, MultiSelection.droppedCount(MultiSelection.MAX_MULTI_URIS))
        assertEquals(MultiSelection.MAX_MULTI_URIS, MultiSelection.droppedCount(200))
        assertEquals(0, MultiSelection.droppedCount(10, max = 100))
    }
}
