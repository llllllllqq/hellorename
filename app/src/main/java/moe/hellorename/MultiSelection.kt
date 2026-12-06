package moe.hellorename

/**
 * 多文件分享的条数上限（纯逻辑，可用普通 JUnit 测，见 MultiSelectionTest）。
 *
 * 为什么必须有上限：`ACTION_SEND_MULTIPLE` 的 URI 列表完全由发送方决定，几个 URI 是正常分享，
 * 几千个就是恶意输入。旧实现把整份列表原样写进 `Bundle`（`onSaveInstanceState` 的
 * `multiUris/multiNames/multiMimes/multiSaved`），又把每个 URI 都拿去做 `readSourceMeta` +
 * `queryDocumentMime`（每个 URI 至少两次 Binder 调用），后果是：
 *  - 界面重建时 `TransactionTooLargeException` 直接把应用打崩；
 *  - 元数据扫描在 IO 线程上做成千上万次跨进程调用，长时间占着一个活会话不释放。
 *
 * 100 是“真人一次分享不可能超过、截断后 Bundle 与扫描成本都可控”的保守值：
 * 100 个 URI 的三份字符串列表 + 下标集合只有几十 KB，远低于 Binder 事务上限（1 MB，
 * 且系统建议整个 Activity 状态控制在 50 KB 以内），扫描最多几百次 Binder 调用。
 * 用户会在状态栏看到“只处理了前 N 个”的提示，不是静默丢弃。
 */
object MultiSelection {

    /** 一次多文件分享最多处理多少个 URI */
    const val MAX_MULTI_URIS = 100

    /**
     * 只保留前 [max] 个元素，其余丢弃；顺序不变。
     * 返回新列表而不是 `subList` 视图：调用方会把它存进 `Bundle` / 传给后台线程，
     * 视图会随原列表变化，容易在下标上出歧义。
     */
    fun <T> limit(items: List<T>, max: Int = MAX_MULTI_URIS): List<T> =
        if (items.size <= max) items else items.subList(0, max.coerceAtLeast(0)).toList()

    /** 被截断掉的条数（未截断时为 0），用于 UI 提示与 Bundle 记录 */
    fun droppedCount(total: Int, max: Int = MAX_MULTI_URIS): Int =
        (total - max).coerceAtLeast(0)
}
