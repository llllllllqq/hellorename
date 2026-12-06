package moe.hellorename

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

/**
 * Debug-only DocumentsProvider：固定返回
 *
 *   share-root/
 *     a.txt
 *     sub/b.txt
 *
 * 用于 instrumentation 验证文件夹分享的递归展开与目录结构保存。
 * release 构建不会包含它（manifest 在 src/debug）。
 *
 * documentId 来自外部 URI，本类刻意通过 [FilePathGuard] 做 canonical path 校验后再访问磁盘：
 * 这是 DocumentsProvider 的样板写法，`root/../../databases/x` 这类值不能逃出 [root]。
 */
class TestFolderProvider : DocumentsProvider() {

    private lateinit var root: File

    override fun onCreate(): Boolean {
        val context = context ?: return false
        root = File(context.cacheDir, "test-folder-provider")
        root.mkdirs()
        File(root, "a.txt").writeText("folder-a")
        File(root, "sub").mkdirs()
        File(root, "sub/b.txt").writeText("folder-b")
        return true
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val columns = projection ?: arrayOf(
            Root.COLUMN_ROOT_ID,
            Document.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE,
            Document.COLUMN_MIME_TYPE,
            Root.COLUMN_FLAGS,
        )
        val cursor = MatrixCursor(columns)
        val row = cursor.newRow()
        put(row, Root.COLUMN_ROOT_ID, "root")
        put(row, Document.COLUMN_DOCUMENT_ID, "root")
        put(row, Root.COLUMN_TITLE, "share-root")
        put(row, Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
        put(row, Document.COLUMN_FLAGS, 0)
        return cursor
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        addDocumentRow(cursor, documentId)
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        when (parentDocumentId) {
            "root" -> {
                addDocumentRow(cursor, "root/sub")
                addDocumentRow(cursor, "root/a.txt")
            }
            "root/sub" -> addDocumentRow(cursor, "root/sub/b.txt")
        }
        return cursor
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor {
        // documentId 完全受调用方控制：先过结构 + canonical path 校验，越界一律当文档不存在
        val file = fileFor(documentId)
            ?: throw FileNotFoundException("unknown document: $documentId")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getDocumentType(documentId: String): String = mimeFor(documentId)

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        documentId.startsWith(parentDocumentId + "/")

    private fun addDocumentRow(cursor: MatrixCursor, id: String) {
        val row = cursor.newRow()
        put(row, Document.COLUMN_DOCUMENT_ID, id)
        val displayName = when (id) {
            "root" -> "share-root"
            "root/sub" -> "sub"
            else -> id.substringAfterLast('/')
        }
        put(row, Document.COLUMN_DISPLAY_NAME, displayName)
        put(row, Document.COLUMN_MIME_TYPE, mimeFor(id))
        put(
            row,
            Document.COLUMN_SIZE,
            if (mimeFor(id) == Document.MIME_TYPE_DIR) 0 else fileFor(id)?.length() ?: 0L,
        )
        put(row, Document.COLUMN_LAST_MODIFIED, 0)
        put(row, Document.COLUMN_FLAGS, 0)
    }

    private fun mimeFor(id: String): String = when (id) {
        "root", "root/sub" -> Document.MIME_TYPE_DIR
        "root/a.txt", "root/sub/b.txt" -> "text/plain"
        else -> "application/octet-stream"
    }

    /** 只在 [root] 之内解析 documentId；越界/非法 id 返回 null（见 [FilePathGuard]） */
    private fun fileFor(id: String): File? = FilePathGuard.resolveUnderRoot(root, id)

    private fun put(row: MatrixCursor.RowBuilder, column: String, value: Any?) {
        try {
            row.add(column, value)
        } catch (_: IllegalArgumentException) {
            // projection 没有这一列
        }
    }

    private companion object {
        val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
        )
    }
}
