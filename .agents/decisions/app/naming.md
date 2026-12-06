# 文件名处理（app/naming）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: app/naming"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: 扩展名默认锁定且不显示在输入框里，勾选后才拼进输入框

- **What**: 未勾选「允许修改扩展名」时，输入框只放基础名（连灰色后缀都不显示），保留的扩展名由输入框下方提示行写明；勾选后扩展名变成普通可编辑文本。
- **Why**: 改名焦点应放在名字上；用 `TextWatcher` 硬顶后缀会在输入法组词、粘贴、删除时不断打架。用户仍可在基础名里用点号（`my.file.v2` 不会被误切）。
- **Tradeoffs**: 输入框里看不到完整文件名，需要一行提示补足。
- **Watch out**: `split` 的语义是「最后一个点之后算扩展名」，但锁定态与编辑态的重组规则不同，改一处要同时验证 `buildFinalName` 与提示文案。
- **Source**: ad0d112、2820ac9

### D2: 名字按 code point + UTF-8 字节数截断（上限 240 字节），扩展名保持完整

- **What**: 基础名截断到 240 UTF-8 字节（中文约 78 字），扩展名不参与截断；必要时把扩展名整体保留、只截基础名。
- **Why**: `ext4/f2fs` 单文件名上限是 255 字节而不是 255 字符；按字符截断会让长中文名超限失败，按字节硬切会把 emoji 劈成半个。
- **Tradeoffs**: 长名字显示上被截断，需要 Toast/省略提示。
- **Watch out**: 截断按 code point 迭代，不能直接 `substring`；扩展名长度上限 12 字符。
- **Source**: 254ea49、4543b13

### D3: 只做安全清洗，不改用户输入的含义

- **What**: 基础名里 FAT 非法字符与 C0/C1 控制字符（含 NUL、`\r\n\t`）替换成 `_`，孤立代理项也替换；扩展名里非法/控制字符直接删除而不是替换。bidi 控制符一律移除（防止分享面板里伪装扩展名）；结尾的点去掉；空基础名回退到 `file` / 时间戳。重名交给系统（MediaStore/SAF）处理。
- **Why**: 防止路径穿越与文件名伪装（bidi 反转），同时尽量保留用户原意；自动编号会让「另存为」结果不可预期。
- **Tradeoffs**: 用户输入可能被「改字」，但这是安全与平台限制的代价；基础名替换、扩展名删除的不对称是为了扩展名保持合法简洁。
- **Watch out**: 不要在这里加大小写转换、空格替换、去重编号——这些会破坏用户输入；零宽字符（含 ZWJ）刻意保留，避免拆散 emoji。
- **Source**: 254ea49、4543b13

### D4: 纯文本/链接/未知请求默认名是本地时区的 `YYYYMMDD_hhmmss`

- **What**: 没有可识别文件名的 TEXT 模式，默认基础名取分享时刻的本地时间戳（精确到秒）；保存为 UTF-8 无 BOM 的 `.txt`，未知请求转储用 LF。
- **Why**: 文本分享没有来源文件名，时间戳既唯一又可读；不生成随机名是为了用户事后能按时间找回。
- **Tradeoffs**: 同一秒内两次分享会重名，交给系统处理。
- **Watch out**: 默认名只是初始值，用户可改；不要把它当成「不可编辑」。
- **Source**: a9f5d4c、3d1d605

### D5: `saveTarget` 在没有扩展名时补 MIME 的规范扩展名

- **What**: `FileNameUtils.saveTarget(displayName, mime, canonicalExt)` 只在 `extensionKey(ext)` 为空时补规范扩展名，其它情况原样返回。
- **Why**: 保存路径需要「Toast 名字 = Downloads 名字」，而 MediaStore 会按 MIME 自动补后缀；把补后缀提前到保存前，两条路径（MediaStore/SAF）才一致。
- **Tradeoffs**: 不猜未知 MIME 的扩展名；有扩展名时不介入扩展名/MIME 冲突（仍由 `chooseSaveMime` 处理）。
- **Watch out**: 调用方要同时使用返回的 `(name, mime)`；只改 `name` 不改 MIME 会重新触发系统补后缀。
- **Source**: bcce41c
