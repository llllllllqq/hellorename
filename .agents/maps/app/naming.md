# 文件名处理（app/naming）Map

> 静态现状快照，不是决策历史。设计理由见 `.agents/decisions/app/naming.md`。
>
> Verified: 2026-12-05（全量映射：通读 `FileNameUtils`、`MainActivity` 的命名调用点（多文件/文本/复制/改名/扩展名锁/MIME）与 `FileNameUtilsTest`；核验 12 条断言）
>
> Maintained: 2026-12-06（定点刷新：新增 `saveTarget` 补规范扩展名）

## 职责

把用户输入或来源 `DISPLAY_NAME` 变成可安全落盘的最终文件名：拆分、清洗（FAT 非法字符、C0/C1、bidi）、UTF-8 字节截断、扩展名锁定/解锁往返、纯文本默认时间戳名、Toast 省略。纯标准库、不碰 Android API。同文件的 `chooseSaveMime`/`mimeForSaving` 归 `app/save`。

## 入口与关键类型

- `Parts` + `split`：按最后一个点拆，扩展名含前导点；点开头文件（`.nomedia`）无扩展名，`a.tar.gz` 扩展名 `.gz`；`stripExt` 供「解锁后再锁定」往返。
- `saveTarget(displayName, mime, canonicalExt)`：只在完全没有扩展名时补 MIME 的规范扩展名，返回 `(name, mime)`；有扩展名时原样返回（扩展名/MIME 冲突仍归 `app/save` 的 `chooseSaveMime`）。
- 常量：`MAX_EXT_LENGTH` 12、`MAX_NAME_LENGTH` 150（字符软上限）、`MAX_NAME_BYTES` 240（防 `ENAMETOOLONG`，留系统后缀余量）、`MIN_BASE_*` 下限、`DEFAULT_BASE`、`TOAST_NAME_MAX_CHARS` 32。
- `sanitizeBase`：非法字符/C0/C1/孤立代理项→`_`，bidi 删除，去首尾空白与结尾点；`sanitizeExt`：非法字符删除、规范前导点、≤12 code point、不会只剩点。
- `buildFinalName(rawBase, rawExt, fallbackBase)`：基础名依次回退 `fallbackBase`、`"file"`，扩展名完整保留，先按 code point 再按 UTF-8 字节截断。
- `truncateUtf8`/`takeCodePoints`/`takeLastCodePoints`/`ellipsizeForToast`：都不劈开代理对/多字节字符；Toast 保首尾、中间 `…`。
- `timestampBase(now, zone)`：默认时区 `yyyyMMdd_HHmmss`（24 小时制、`Locale.US`）；`extensionKey` 供 MIME 推断（唯一外部调用在 `app/save` 的 `mimeFromExtension`）。

## 数据流 / 生命周期

1. 复制前 `startCopy` 只用 `sanitizeExt(originalExt)` 拼临时名 `_incoming<ext>`。
2. 改名：`prepareThenAct` 快照 → `namePartsFor` 决定 (base, ext) → `buildFinalName` → `prepareFinalFile` 同目录 rename；旧名已交付时改为复制。
3. 扩展名锁定：`applyExtLock` 用 `stripExt` 把后缀移出输入框；锁定时 `namePartsFor` 只采信输入框（作 base）与 `lockedExt`，多写后缀丢弃；未锁定用 `split` 取最后一段，输入为空回退 `originalBase`/`originalExt`。
4. 纯文本/未知/文件夹：`loadText` 用 `timestampBase()` 生成 `originalBase`、默认 `.txt`；恢复时丢失会再生成。
5. 多文件：`multiDisplayName` 拆名，base 空用 `file_<序号>`，再 `buildFinalName`。保存成功 Toast 用 `ellipsizeForToast` 压到 32 字符。

## 依赖（入向 / 出向）

### 入向

- `app/share-io`：`startCopy` 临时名、`multiDisplayName`、`loadText` 时间戳默认名。
- `app/save`：`prepareFinalFile`/`namePartsFor` 的最终名与扩展名锁定、`mimeForSaving`/`resolveMime` 用的 `extensionKey` 与 `split`。
- `app/entry`：`applyExtLock`/`setInput`、状态恢复的 `originalBase`/`originalExt`。
- `app/ui`：`hint_ext_locked`/`hint_ext_unlocked`/`hint_no_ext` 提示与输入框结构。
- `test/jvm`：`FileNameUtilsTest` 39 条覆盖全部公开函数。

### 出向

- `java.text.SimpleDateFormat`、`java.util.Date/TimeZone/Locale`；无 Android API/IO/网络。

## 不变量与坑

- 两道上限同时生效：150 字符只管可读性，240 字节才是文件系统硬约束；扩展名字节先扣掉再算基础名预算，只改一个会让长中文/emoji 名重新超限或变半字符。
- 截断顺序不能反：先 `takeCodePoints` 再 `truncateUtf8`；`String.take` 会切开代理对，UTF-8 后变 `?`。
- 扩展名永远完整保留：`sanitizeExt` 的 12 上限截的是扩展名本身，`buildFinalName` 把清洗后的 ext 原样拼回。
- bidi 控制符「移除」，非法字符「基础名换 `_`、扩展名删除」；统一换下划线会出现 `_png` 后缀。
- `split` 只认最后一个点且点不能在首位；`sanitizeBase` 去结尾点，`name.` 不留悬空点。
- 只按名单处理 bidi 控制符，零宽字符（U+200B/200C/200D 等）保留：ZWJ 是 emoji 序列的一部分，删了会拆散。
- 输出名可安全拼路径：不残留 `/`（单测钉住 `../../evil` → `.._.._evil`），调用方别拼分隔符。

## 已知问题 / 技术债

- `takeCodePoints`/`takeLastCodePoints` 为 public，只被本文件与单测使用。
- 扩展名无字符白名单：任意 Unicode（含 emoji）都能当扩展名，MIME 推断落到 `application/octet-stream`。
- `MAX_NAME_LENGTH` 150 在 README 没单独说明（只写 240 字节、「中文约 78 字」）。

## 待验证

- 240 字节名在不同文件系统（FUSE/MediaStore、exFAT SD 卡）加系统重名后缀后的接受度只在代码层留余量，未真机取证。
- 「旧名已交付后改名改为复制」的交付标记交互属 `app/save`，组合行为无专项测试。
