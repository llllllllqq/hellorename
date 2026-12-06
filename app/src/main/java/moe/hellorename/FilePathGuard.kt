package moe.hellorename

import java.io.File

/**
 * 把 DocumentsProvider 的 documentId 解析成根目录下的文件（纯 `java.io`，可用普通 JUnit 测）。
 *
 * 目前只有 debug 变体的测试 DocumentsProvider 用它，但它是“先校验、再访问”的样板：
 * documentId 来自外部 URI，完全受调用方控制。旧实现 `File(root, id.removePrefix("root/"))`
 * 会接受 `root/../../databases/x` 这样的值——`File` 不会拦截 `..`，拼出来的路径会逃出
 * `cacheDir`，读出本来不该被文档提供者暴露的文件。debug 变体受 `MANAGE_DOCUMENTS` 保护、
 * 实际不可跨应用利用，但这种写法不该作为样板留在仓库里。
 *
 * 两道校验：
 *  1) 结构校验：只接受 `root` / `root/...`，拒绝空段、绝对路径与任何 `..` 段（不依赖解析器的宽容行为）；
 *  2) canonical path 校验：解析符号链接/`..` 之后仍必须落在根目录之内（第二道防线）。
 */
object FilePathGuard {

    private const val ROOT_ID = "root"

    /** 返回根目录内的文件；documentId 越界或格式非法时返回 null（调用方按“文档不存在”处理） */
    fun resolveUnderRoot(root: File, documentId: String): File? {
        if (documentId != ROOT_ID && !documentId.startsWith("$ROOT_ID/")) return null
        val relative = documentId.removePrefix(ROOT_ID).removePrefix("/")
        if (relative.isEmpty()) return root
        if (relative.contains('\u0000') || relative.startsWith('/') || relative.startsWith('\\')) {
            return null
        }
        val segments = relative.split('/')
        if (segments.any { it.isEmpty() || it == ".." }) return null
        return try {
            val rootPath = root.canonicalPath
            val candidate = File(root, relative)
            val candidatePath = candidate.canonicalPath
            if (candidatePath == rootPath || candidatePath.startsWith(rootPath + File.separator)) {
                candidate
            } else {
                null
            }
        } catch (_: Throwable) {
            // canonicalPath 失败（路径里有坏字符/IO 错误）：宁可当作文档不存在
            null
        }
    }
}
