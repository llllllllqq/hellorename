package moe.hellorename

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * debug 测试 DocumentsProvider 的 documentId 路径校验（L-14）。
 *
 * `root/../../databases/x` 这类值如果直接 `File(root, ...)` 会逃出 cacheDir。校验逻辑抽成纯
 * `java.io` 后用普通 JUnit 直接测，不再依赖 instrumentation。
 */
class FilePathGuardTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newRoot(): File = tmp.newFolder("share-root")

    @Test
    fun `resolves a document inside the root`() {
        val root = newRoot()
        val file = File(root, "sub/b.txt").apply {
            parentFile?.mkdirs()
            writeText("b")
        }
        val resolved = FilePathGuard.resolveUnderRoot(root, "root/sub/b.txt")
        assertNotNull(resolved)
        assertEquals(file.canonicalPath, resolved?.canonicalPath)
    }

    @Test
    fun `resolves the root document itself`() {
        val root = newRoot()
        val resolved = FilePathGuard.resolveUnderRoot(root, "root")
        assertNotNull(resolved)
        assertEquals(root.canonicalPath, resolved?.canonicalPath)
    }

    @Test
    fun `rejects traversal that escapes the root`() {
        val root = newRoot()
        assertNull(FilePathGuard.resolveUnderRoot(root, "root/../../databases/x"))
        assertNull(FilePathGuard.resolveUnderRoot(root, "root/sub/../../../x"))
    }

    @Test
    fun `rejects ids without the root prefix`() {
        val root = newRoot()
        assertNull(FilePathGuard.resolveUnderRoot(root, "etc/passwd"))
        assertNull(FilePathGuard.resolveUnderRoot(root, "/data/data/moe.hellorename/databases/x"))
        assertNull(FilePathGuard.resolveUnderRoot(root, "rootish/a.txt"))
    }

    @Test
    fun `rejects empty path segments and null bytes`() {
        val root = newRoot()
        assertNull(FilePathGuard.resolveUnderRoot(root, "root//a.txt"))
        assertNull(FilePathGuard.resolveUnderRoot(root, "root/a\u0000b"))
    }

    @Test
    fun `accepts a not yet existing file inside the root`() {
        // COLUMN_SIZE 会对合法 id 取 length()：文件不存在不等于越界，仍应解析成根内路径
        val root = newRoot()
        val resolved = FilePathGuard.resolveUnderRoot(root, "root/new-file.bin")
        assertNotNull(resolved)
        assertEquals("new-file.bin", resolved?.name)
        assertEquals(root.canonicalPath, resolved?.parentFile?.canonicalPath)
    }
}
