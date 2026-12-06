# 入口与模式分派（app/entry）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/entry"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 一个 Activity 承接四类入口（MAIN / SEND / SEND_MULTIPLE / VIEW）

- **What**: 只有 `MainActivity` 一个导出 Activity，注册五条常规 intent-filter（启动器、单文件分享、多文件分享、VIEW 显式 `content` + `*/*`、VIEW 只写 `*/*`），外加一条只声明 `content` scheme 的 VIEW 兜底，共六条。
- **Why**: 分享面板、文件管理器、邮件附件、浏览器下载完成的「打开」最终都落到同一个「复制 → 改名 → 发送/保存」流程，没必要拆多个 Activity；`singleTop` 保证分享面板回到自己时复用同一个实例。
- **Tradeoffs**: Manifest 的 filter 语义复杂，改动容易误伤（抢浏览器链接、丢掉 file:/无 MIME 的 VIEW）。
- **Watch out**: 只声明 MIME 的 filter 只匹配 `content:`/`file:`；`*/*` 匹配不到 MIME 为 null 的 Intent（`findMimeType(null)` 直接 false），所以必须保留只声明 `content` scheme 的兜底 filter，且**不能与别的 `<data>` 合并**（同一 filter 内多个 `<data>` 是「与」）。
- **Source**: 3871d75、2161237（显式 content scheme 兼容 OEM resolver）

### D2: 配置变更靠 `onSaveInstanceState` 全量恢复，而不是禁止重建

- **What**: Manifest 声明只处理 `orientation|screenSize|screenLayout|keyboardHidden` 这类配置，深浅色/字体/语言变化仍会重建 Activity；重建后用 `onSaveInstanceState` 恢复已选文件、输入框、扩展名锁定、复制进度、校验值、多文件/文本状态。
- **Why**: 禁止重建只能覆盖部分配置，且会掩盖 lifecycle 问题；显式保存/恢复才能让「切深色不丢输入」在所有配置变化下都成立。
- **Tradeoffs**: 状态键很多（`KEY_*` 常量），新增模式要同时改保存与恢复两处，漏一个就丢状态。
- **Watch out**: 重建后按原 URI/缓存文件恢复，缓存被后台清理收走时要走重试复制，不能停在空界面。
- **Source**: f2f61bc（v1.3.1 审计 H1–H12/L1–L10）

### D3: 模式是一个显式状态机：NONE / FILE / MULTI / TEXT

- **What**: `ShareMode` 由入口 Intent 解析决定：有单个文件 URI → FILE；多个 URI → MULTI；可识别文本/链接 → TEXT；什么都没有 → 未知请求兜底（也走 TEXT，内容为 Intent 转储）。UI 只按模式启用按钮。
- **Why**: 三种模式的按钮语义完全不同（改名/发送/保存 vs 只保存 vs 原样转发），用一个枚举比散落布尔量可读、可测。
- **Tradeoffs**: 多文件里混文件夹、分享里有文本+文件等边界要显式决定（当前：文件夹按纯文本、文本优先于空）。
- **Watch out**: 模式切换（新分享进 `singleTop` 实例）必须先 `operations.begin()` 换代并取消旧任务，否则旧回调会写进新界面。
- **Source**: e294851、a9f5d4c、3d1d605

### D4: 关于页是内部 Activity，不导出

- **What**: 顶栏问号启动 `AboutActivity`；Manifest 里 `exported=false` 且没有 intent-filter。
- **Why**: 关于页只服务本应用，不需要外部入口；不注册 filter 也避免它出现在分享/打开方式面板里。
- **Tradeoffs**: 只能从顶栏进入，没有 deep link。
- **Watch out**: `qa_check.py` 会断言「不导出 + 无 intent-filter」，别顺手加上。
- **Source**: 155db9c

### D5: 多文件分享的 URI 条数硬上限 100

- **What**: `MultiSelection.MAX_MULTI_URIS = 100`；`loadMulti` 入口、`restoreMulti` 恢复、`scanMulti` 扫描三处截断；`multiDropped` 进 Bundle，状态栏提示「只处理前 100 / 共 N 个」。
- **Why**: `ACTION_SEND_MULTIPLE` 的列表由发送方控制，旧实现原样写进 `Bundle` 并对每个 URI 做多次 Binder 查询，几千个 URI 会撞 `TransactionTooLargeException` 或长时间占住活会话。
- **Tradeoffs**: 超过 100 个的分享只保存前 100 个（有明确提示，不静默丢弃）。
- **Watch out**: 三处截断必须用同一个常量；三个列表与 `multiSaved` 下标要一起截断，否则恢复后下标错位。
- **Source**: bcce41c
