# hellorename

**分享 → 改名 → 再分享。** 一个极简的 Android 小工具：接收其他 App 分享过来的文件，改好名字后，再把文件分享给别的 App。

> 中文系统下，应用名显示为 **改名助手**（英文/其他语系显示 `HelloRename`）。

[![QA](https://github.com/llllllllqq/hellorename/actions/workflows/qa.yml/badge.svg)](https://github.com/llllllllqq/hellorename/actions/workflows/qa.yml)
[![Release APK](https://github.com/llllllllqq/hellorename/actions/workflows/build.yml/badge.svg)](https://github.com/llllllllqq/hellorename/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![minSdk](https://img.shields.io/badge/minSdk-24-brightgreen.svg)](#)

---

## 它解决什么问题

Android 系统分享面板本身没有“改名后再分享”的能力：接收方拿到的 `content://` URI 是**临时且不可转发**的授权，而且没有任何 API 能改别人的文件名（改名本质上是**换个名字重新提供同一份数据**）。

HelloRename 就是干这件事的：

1. 出现在系统分享面板里，接收任意类型的文件（`ACTION_SEND` / `ACTION_SEND_MULTIPLE`），也出现在文件管理器/邮件附件的“打开方式”里（`ACTION_VIEW`）。
2. 上半部分显示**旧文件名.扩展名**（可长按复制）。
3. 下半部分是一个**自动换行的大输入框**，直接改新文件名。
4. **扩展名默认锁定，且不显示在输入框里**（连灰色后缀也不放，由输入框下方的提示行写明保留的扩展名）；勾选最底部的“允许修改扩展名”后，扩展名才拼进输入框一起编辑。
5. 输入框下方并排两个按钮：**发送**（丢进系统分享面板再分享）和**保存到下载**（Android 10+ 走 MediaStore 直写、Android 7–9 走 SAF 选择器，同样零权限）。
6. 发送或保存成功后 **Toast 提示并自动关闭主界面**，避免用户在分享面板里又把文件选回本应用。
7. 底部固定一条红色警示语，提醒发送后在分享面板选择其它应用接收、勿再选本应用，防止无限循环。
8. **跟随系统的深色 / 浅色模式**：只保留白底黑字、黑底白字两套默认配色；顶部 56dp 应用栏与页面同色，不提供自定义颜色入口。
9. **切换深浅色/字体/语言不丢状态**：Activity 重建后恢复已选文件、输入框内容、扩展名锁定和复制进度；从桌面重进不会清空当前文件。
10. **分享面板不再列出本应用**：除了底部警示语，chooser 还通过 `EXTRA_EXCLUDE_COMPONENTS` 排除 HelloRename，进一步避免自循环。
11. **文件校验值**：复制完成后对缓存文件做一次只读回读，显示 MD5 / SHA-1 / SHA-256，支持逐行选择或一键复制全部，方便和源文件对比。
12. **多文件分享**：不再只处理第一个；改名框和“发送”自动禁用，只能一起保存到下载目录（Android 10+ 逐个写 MediaStore，Android 7–9 选目录后逐个创建文档）。**文件夹不展开**：跨应用分享只授予目录本身、拿不到子项，强行递归在真机上必然失败；现在把文件夹的 URI/路径当作纯文本处理。
13. **纯文本 / 不支持的链接分享**：默认文件名是本地时区的 `YYYYMMDD_hhmmss`（精确到秒），可改名；保存为 **UTF-8、无 BOM** 的 `.txt`，原有 CRLF/CR/LF 不改写。“发送”不生成文件，而是把来源 Intent 原样转发到系统分享面板。
14. **未知请求兜底**：既没有可读文件、也没有可识别文本的分享/未知调用，会把原始 Intent 转储成 `.txt`（`Intent.toUri(URI_INTENT_SCHEME)`，并附 action/type/data/extras 摘要）；“发送”同样原样转发来源请求。
15. **手动清空缓存**：标题栏右侧的垃圾桶按钮会二次确认后强制清空 `cacheDir/shared/` 与 `cacheDir/shared-state/`，只保留当前正在使用的会话；清理在 IO 线程执行，完成后 Toast 报告释放的字节数。
16. **“打开方式”入口**：除了分享面板，文件管理器、邮件附件、浏览器下载完成后的“打开”也能直接调起本应用（`ACTION_VIEW`；`*/*` 覆盖任意格式，另有一条只声明 `content` scheme 的兜底 filter 接住没有 MIME 的请求）。进入后和单文件分享走同一条“复制 → 改名 → 发送/保存”流程，源文件不动；只声明 MIME 的 filter 不会匹配 `http(s)`，不会抢浏览器链接。
17. **关于 / 帮助页**：标题栏右侧的问号按钮打开新页面，显示**与当前版本同源**的 README、MIT 许可证全文、第三方组件许可和隐私声明。文档由构建任务在打包时从仓库 Markdown 生成，不联网、不请求任何网络资源；README 里的徽章图片（shields.io）和远程图片不会加载；MIT、第三方许可、隐私这些仓库内链接会转成页内锚点（离线可点），指向 GitHub 的链接交给系统浏览器。页面顶部的仓库地址本身也是链接，点一下用系统浏览器打开仓库首页。

## 设计取舍（为什么这么实现）

| 决策 | 原因 |
| --- | --- |
| 标准前台 Activity，**不用悬浮窗、不占通知、不申请任何系统权限** | 悬浮窗在国产 ROM 上要额外授权、易被拦截；`SYSTEM_ALERT_WINDOW` 权限一旦被回收功能就废了。前台 Activity 走系统分享入口，行为最可预期。 |
| 收到文件后**立刻**复制到 `cacheDir/shared/<会话>/_incoming.<ext>` | 源 URI 的读授权是**一次性的、不可传递**的，且源 App 随时可能被系统杀掉。越早复制越可靠，之后改名、分享都不再依赖源 App。 |
| 改名时只是**同目录 rename**，不再复制第二份 | 一份数据从头到尾只存在一份：`_incoming.png` → `我的新名字.png` 是同一文件系统内的瞬时操作，零字节拷贝。 |
| 用自己的 **FileProvider** 对外提供文件 | `cacheDir/shared/<会话>/<新文件名>` 的**真实磁盘文件名就是对外报出的 `DISPLAY_NAME`**，不需要写自定义 ContentProvider 去伪造名字。 |
| 锁定时**完全隐藏**扩展名，勾选后才把扩展名拼进输入框（全程不用 TextWatcher 硬顶） | 未勾选时输入框里只有“基础名”，改名焦点完全放在名字上；保留的扩展名由下方提示行写明（`锁定为 .png`）。用户仍可以在名字里随便用点号（`my.file.v2` 不会被误切），勾选后扩展名变成普通可编辑文本。 |
| 保存到下载：10+ 走 MediaStore、7–9 走 SAF，全程零权限 | 写自己新建进 `Downloads` 的文件在 scoped storage 下不需要任何权限，保住“零权限”卖点；老系统退回系统选择器，只多一次确认，也不用申请 `WRITE_EXTERNAL_STORAGE`（那会让 QA 体检的权限门禁失败）。 |
| 只有能读到文件大小时才走 `FileChannel.transferTo`，并按字节数校验；拿不到大小（pipe 型 Provider）或校验不符就退回 64 KiB 流复制 | `transferTo` 允许“少传”甚至返回 0，只有在 `statSize` 可校验时才敢用零拷贝；pipe 型 Provider 走流复制，两条路都不会把不完整的文件当成成功。 |
| 启动分享面板**之前**先写交付标记，写失败就不分享 | 旧实现先弹面板再写标记：进程在中间被杀（或磁盘已满）时，目标 App 拿到的 URI 没有跨进程保护，下一次清理就会把它变成死链。写不进去时宁可不发，也不把死链交给对方。代价是用户在分享面板里取消时，这份缓存仍会按已交付保温 24 小时。 |
| 复制有硬上限：已知大小按发送方声明的字节数封顶，未知大小用 2GB 且不超过“可写空间 - 动态预留” | 导出的 Activity 可以被任意 Provider 触发：没有上限的 pipe 流、或谎报 `OpenableColumns.SIZE` 的 Provider 都能把设备存储填满。已知大小按声明值封顶（实际流更长就按复制失败处理），未知大小才用 2GB 兜底。 |

### 会不会中途多留一份副本？

会，**只留这一份**：源文件在对方 App 里（或对方进程的内存/管道里），你不可能原地改名，也不可能把临时授权转给下一个 App，所以复制到自己的缓存是唯一稳妥的做法。

理论上还有“不复制”的方案——写一个自定义 `ContentProvider`，`query()` 报新名字、`openFile()` 现场把源 URI 的数据流转发出去。但它依赖**源 App 的进程一直活着、授权一直有效**，在国产 ROM 的后台清理下非常容易失败；而且分享面板弹出后你的 Activity 可能已经退栈，失败就发生在用户看不到的地方。所以本项目不做这个方案。

缓存文件放在 `cacheDir/shared/<会话>/`，系统可以回收；App 自己也会清理，规则按“有没有交出去”分成两种：

| 会话状态 | 什么时候删 | 为什么 |
| --- | --- | --- |
| **未交付**（取消、直接杀进程、复制失败） | 用户离开界面 **30 分钟后**才开始按 10 分钟 TTL 计算 | 没有任何第三方握有它的 URI，留着只会白占空间；30 分钟宽限让用户切出去再回来还能继续用，超时后 10 分钟 TTL 负责收尾 |
| **已交付**（发送过 / 保存过） | 从**交付时刻**起 24 小时 | 对方的 `content://` URI 在它自己的任务存活期间一直有效，可能还在异步上传，用户也可能稍后再次转发 |

清理全程在 IO 线程（老版本在主线程同步删，攒几个大文件就会卡冷启动），并且**绝不会碰当前界面正在用的会话**：进程内的活会话登记 + `cacheDir/shared-state/` 里的交付标记（跨进程持久化）一起把这件事钉死。交付标记用“临时文件 + fsync + rename”原子写入；清理只删除本次真正列到过、且确实已经删掉的会话标记，所以清理期间新完成的分享不会被误删。触发点是冷启动（强制）+ 复用界面时收到新分享 + 新建复制会话，后两者按 10 分钟节流。

从后台回来时，如果发现缓存文件已经被 30 分钟宽限后的清理收走，会自动用原 URI 重试复制；源 URI 授权已经过期时会明确提示“请重新分享”，不会静默变成空界面。

## 下载

最新的 APK 在 [Releases](https://github.com/llllllllqq/hellorename/releases/latest) 页面（release 变体，已用项目自己的密钥签名，可直接安装）。

版本号约定：`versionName` 来自 tag（去掉 `v`），`versionCode` 由 `tools/version_code.py` 取 `max(run number, floor, 上一 Release 正文 versionCode + 1)`（单调递增，可直接覆盖安装升级）。

## 使用

```
任意 App → 分享 → HelloRename → 改名字 → 发送 → 系统分享面板 → 目标 App
```

- 从启动器直接打开时，可以点“选择一个文件”（走 SAF），方便自测。
- 多文件分享：只保存，不改名、不发送；文件名沿用原名（仅做非法字符/长度清洗），重名由系统或目录内编号处理。
- 分享的是文件夹：不再递归读取，直接把它的 URI/路径放进文本模式（可改名、可存成 `.txt`、可原样转发）；多选里混着文件夹时跳过文件夹并提示数量。
- 纯文本或 `http(s)` 等非文件链接：保存为 UTF-8 `.txt`，不会去下载链接内容；默认名是分享时刻的 `YYYYMMDD_hhmmss`；点“发送”会原样转发来源分享。
- 无法识别的分享：保存原始 Intent 转储；点“发送”转发来源请求。
- 标题栏右侧的垃圾桶：二次确认后强制清空 `shared/` 与 `shared-state/`，只保留当前正在使用的会话；完成后提示释放的字节数。
- 标题栏右侧的问号：打开关于页。README 是构建时打包的快照（tag 构建就对应那个 tag 提交），MIT / 第三方许可 / 隐私都是页内锚点、离线可读；指向 GitHub 的链接需要联网，交给系统浏览器打开；页面顶部的仓库地址也可以直接点开。

## 构建

### 云端（推荐，本仓库就是这么发的包）

- 推到 `main` / 开 PR → `QA` workflow：单元测试（含条数门禁）→ Lint 门禁 → 知识层结构自检 + 关键常量校验 → 构建 release APK → APK 出厂体检；同时并行跑云端模拟器 UI 验证（含 instrumentation 条数门禁）。QA 产物带 `.debug` 包名后缀（`moe.hellorename.debug`），可以和正式包同时装在手机上。
- 打 `v*` tag → `Release APK` workflow：**先跑云端模拟器 UI 验证** → 校验 tag 指向 `main` → 跑单测 + Lint + 关键常量门禁 → 要求签名 Secrets 与 build-tools → 构建 → 体检 → 创建 Release（附 APK 与 `SHA256SUMS.txt`，说明自动取自 `CHANGELOG.md`，并带 `versionCode` 供下一次单调推导）。

### 云端模拟器验证（发布前硬门槛）

`.github/workflows/emulator-ui.yml` 在 GitHub Actions 的 API 37 模拟器上执行 `connectedDebugAndroidTest`：

- **主题门禁**：系统 ActionBar 必须关闭，全屏只有一个应用名标题（防止出现 v1.3.0 那样上下两个标题）；顶栏高度恰好 **56dp**，Android 15+ 强制 edge-to-edge 时由根布局让出状态栏/导航栏/IME inset；浅色模式白底黑字、深色模式黑底白字。
- **主流程门禁**（v1.3.2 起，v1.5.0 增加校验值，v2.2.0 增加清空缓存，v2.4.0 增加关于页）：分享文件 → 等待复制和校验值计算 → 输入新名字 → `ActivityScenario.recreate()` 后输入/旧文件名/复制状态/MD5/SHA-1/SHA-256 仍在；`ACTION_MAIN` 重进不清空；异常 `EXTRA_STREAM` 不崩溃；`Parcelable[]` 形式仍能识别。

Release workflow 的 `release` job 通过 `needs: emulator-verify` 依赖这项验证；模拟器不通过就不会构建发布包，更不会创建 Release。测试结束后会上传测试报告、浅色 / 深色截图与 UI 层级作为 Actions artifact，方便人工复核。

### 出厂前自动体检（`tools/qa_check.py`）

每次 CI 都会对产出的 APK 做一遍硬性检查，任何一项失败就不发版：

- 包名 `moe.hellorename`、版本号与 tag 一致、`minSdk 24`、`targetSdk 37`
- 除了 androidx 自用的 `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（`signature` 级、不向外部应用授权）外**没有任何权限**，一旦多出 `INTERNET`/存储之类就失败
- `application-debuggable` 不存在
- `MainActivity` `exported=true`，注册了 `MAIN/LAUNCHER`、`SEND`、`SEND_MULTIPLE`，`launchMode=singleTop`
- `AboutActivity` `exported=false`、没有 `intent-filter`（只能从应用内部打开）
- APK 里打包了 `assets/readme.html`（≥8 KB，含 MIT / Apache-2.0 全文与隐私段落）与 `assets/readme.md` 兜底原文，且不含 `<img>` / `<script>`
- `FileProvider` `exported=false` + `grantUriPermissions=true` + authority 与 `file_paths.xml` 到位
- APK Signature v2 / v3 校验通过，且证书 SHA-256 等于发布密钥（不是 Android Debug 证书）
- APK 内不得残留 `*.jks / keystore.properties / local.properties`

本地也能跑：

```bash
python3 tools/qa_check.py app/build/outputs/apk/release/app-release.apk \
  --expect-cert-sha256 3682cce6d8fbf859b9b0a90ef8818acc747c82bb5f9d97418a4e6749cb6ccaca
```

（没装 build-tools 时会跳过依赖 `aapt2`/`apksigner` 的检查并给出 WARN。）

### 签名

签名密钥**不在仓库里**，通过 GitHub Actions Secrets 注入：

| Secret | 内容 |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | 密钥库文件的 base64（单行） |
| `SIGNING_STORE_PASSWORD` | 密钥库口令 |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_KEY_PASSWORD` | key 口令 |

生成密钥库：

```bash
keytool -genkeypair -v -keystore hellorename-release.jks -alias hellorename \
  -keyalg RSA -keysize 4096 -validity 10950 -storetype PKCS12 \
  -storepass '<PASS>' -keypass '<PASS>' \
  -dname "CN=hellorename, OU=Android, O=hellorename, C=CN"
base64 -w0 hellorename-release.jks   # 粘到 SIGNING_KEYSTORE_BASE64
```

**发布（tag）构建要求这四个 Secrets 齐全**，缺了会直接失败，避免发出 debug 签名的包；日常 QA 构建在 fork PR 上没有 Secrets 时会退回 debug 签名（正常现象，仅供自测）。

### 本地

```bash
cp keystore.properties.example keystore.properties   # 填自己的路径与口令，已被 gitignore
gradle assembleRelease                               # 仓库没有 Gradle wrapper，需本机装 Gradle 9.6.0
# 产物：app/build/outputs/apk/release/app-release.apk
```

环境：JDK 17、Gradle 9.6.0、AGP 9.4.1、Kotlin 2.4.21、compileSdk 37、targetSdk 37、minSdk 24。单元测试：

```bash
gradle test                    # 112 条 JVM 单测（文件名/缓存/流复制/操作代际/校验值/时间戳/多文件截断/路径校验）
gradle connectedDebugAndroidTest   # 需要模拟器或真机；API 37 门禁，24 条 instrumentation
```

## 隐私

- 没有网络代码，也没有申请任何系统权限（`INTERNET`、存储、悬浮窗等一概没有）。APK 里只剩 androidx 自带的 `moe.hellorename.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`，它是 `signature` 级的应用内自用权限，不会授予外部应用，也不出现在安装权限列表里。
- 文件只在本地缓存目录里复制、改名；除了你自己选的目标 App，不会发给任何第三方。

## 已知限制

- 改扩展名会同时改变对外声明的 MIME type，部分 App 会因此拒收（界面有提示）。
- 多文件只允许保存，不能改名或发送；文件名保持原样（仅做非法字符/长度清洗）。单次分享最多处理前 **100** 个文件（超过会明确提示，避免恶意长列表把 Bundle/元数据扫描拖死）。
- 文件夹分享不读取内容：`ACTION_SEND` 默认只授予那一个 URI，子项是另外的 URI，跨应用拿不到（需要 `FLAG_GRANT_PREFIX_URI_PERMISSION` 或 SAF 树授权）。应用不申请存储权限、也不绕过 Provider，所以统一把文件夹的 URI/路径当纯文本保存/转发；要传内容请多选文件或先打包。
- “打开方式”收到的 `file://` 裸路径能进来但读不了：本应用没有存储权限，`/sdcard` 下的路径会被系统拒绝，界面会报“源文件不可用”。这类来源请改用文件管理器里的分享（`content://`）。
- 只声明 MIME 的 `ACTION_VIEW` filter 只放行 `content:` / `file:`，`http(s)` 链接不会被本应用接管（浏览器里点链接不会弹到改名助手）。
- **有些应用会把“打开文件”做成自带初始 Intent 的 chooser，而 HyperOS 的分享面板只渲染少数槽位**：例如 WorkBuddy 的 `openFileExternally` 会给每个候选应用各造一条显式 `ACTION_VIEW`，把第一个设为 chooser 的 base intent、其余塞进 `EXTRA_INITIAL_INTENTS`；HyperOS 的 `com.android.intentresolver`（MIUI 的 `ChooserActivityStubImpl`）只铺开前几个槽位，安装较晚的第三方应用就永远不出现。这不是本应用少声明了什么——`cmd package query-activities` 能证明我们在候选列表里，而且卸载一个已展示的应用后，后面排着的应用会补位。manifest 侧改不了：第三方应用的 intent-filter `priority` 被 AOSP 封顶为 0（`ComponentResolver.adjustPriority`）。
- **绕过办法**：把本应用设为该文件类型的**默认打开方式**（系统“打开方式”面板里选本应用后点「始终」，或在文件管理里打开一次同类文件）。这类应用在 `resolveActivity()` 命中默认应用时会直接启动它、不再弹面板；系统自带的“打开方式 / 分享”面板本来就会列出本应用。
- HyperOS / MIUI 自己的“打开方式”界面（`com.android.internal.app.MiuiResolverActivity`）会把候选分成“推荐选项 / 其他选项”并按使用频率排序；在那里看不到本应用时，往下翻到“其他选项”，或者把本应用设为默认打开方式。这是 OEM 的 UI 行为，不是 manifest 少声明了什么——可以用 `adb shell cmd package query-activities ...` 确认本应用确实在系统候选里。
- 多文件保存到 `Download/` 根；不再保留来源的目录层级（文件夹本身已经不展开）。
- 纯文本/链接保存的是文本本身（`.txt`），不会抓取或下载链接指向的网页/文件；文本换行按原样写入，未知请求转储使用 LF。
- 未知请求的原始转储可能包含原 Intent 的 extras，保存前请确认内容。
- 文件名中的 `/ : * ? " < > |` 等非法字符、C0/C1 控制字符会被替换成 `_`，双向控制符（bidi）会被移除，结尾的点会被去掉（避免 `../` 之类的路径穿越和文件名伪装）。
- 新文件名按 **code point + UTF-8 字节数**截断（上限 240 字节，中文约 78 字，扩展名始终完整保留），因为 `ext4/f2fs` 的单个文件名上限是 255 字节而不是 255 个字符；emoji 不会被劈成半个。
- 文案默认英文，中文放在 `values-zh`（所有中文语系都会命中）。
- 复制字节数有硬上限：已知大小按发送方 Provider 声明的 `SIZE` 封顶（声明得比实际小会按复制失败处理），未知大小按 2GB 与「剩余空间 - 预留」取小。
- 对方 Provider 卡死时，元数据读取/打开源文件最多等 10 秒，超时按「请重新分享」处理；卡住的系统调用本身无法中断（应用只能恢复自己的界面与缓存状态）。
- 原文件没有扩展名时，保存到下载会按 MIME 的规范扩展名补一个后缀（例如 `README` → `README.txt`），Toast 提示的就是最终文件名。
- 校验值是在复制完成后对缓存文件做一次完整回读计算的，因此大文件会额外花一次读盘时间；计算期间发送/保存按钮保持禁用并显示进度。
- 分享面板弹出后你没法知道对方何时读完文件，所以临时文件已交付的按交付时刻保温 24 小时；未交付的在离开界面 30 分钟后按 10 分钟 TTL 回收。
- 手动“清空缓存”会覆盖上面两条保温规则：除当前会话外全部删除，可能让其他应用正在读取的旧分享失效（确认框里有提示）。
- 关于页的文档是**构建时快照**：只随新版本更新，不联网拉取；README 只有中文原文，徽章图片不显示，指向 GitHub 的链接需要联网。
- SAF 保存路径只在 Android 7–9 使用；多文件在该区间改用目录选择器（`ACTION_OPEN_DOCUMENT_TREE`），在选中的目录里逐个创建文档。API 37 模拟器门禁覆盖 MediaStore 的单文件、多文件、文本、未知兜底和“文件夹转纯文本”；`wt` 回退、截断、取消清理和 API 28 的 SAF 写入仍靠代码审查 + 人工验证。

## 仓库结构

项目全程由 AI 开发，仓库里除了产品代码还有一层与代码解耦的「知识层」，改代码前先读它，不必把整个仓库塞进上下文：

| 想看什么 | 去哪里 |
| --- | --- |
| 模块注册表（改哪块先看这里） | [`.agents/MODULES.md`](.agents/MODULES.md) |
| 某模块「现在怎么运作」 | [`.agents/maps/`](.agents/maps/) |
| 某模块「为什么这么设计」 | [`.agents/decisions/`](.agents/decisions/) |
| 架构总览与数据流 | [`docs/design.md`](docs/design.md) |
| 测试计数、CI 门禁、已知盲区 | [`docs/milestones.md`](docs/milestones.md) |
| 环境与常用命令 | [`docs/tooling.md`](docs/tooling.md) |
| 发版步骤与产物校验 | [`docs/release.md`](docs/release.md) |
| 待办 / 外部评审吸收清单 | [`docs/backlog.md`](docs/backlog.md) |
| 历史轮次（冻结） | [`docs/rounds/`](docs/rounds/) |

给 agent 的硬约束与知识闭环规则在 [`AGENTS.md`](AGENTS.md)；`.agents/`、`docs/` 的结构与索引一致性由 `tools/agents_check.py` 在 CI 里机械检查。改代码/文档后请按 `AGENTS.md` 第 0 节更新对应地图或决策。

## License

[MIT](LICENSE)

第三方组件与许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，隐私声明见 [PRIVACY.md](PRIVACY.md)，安全策略见 [SECURITY.md](SECURITY.md)，贡献指南见 [CONTRIBUTING.md](CONTRIBUTING.md)。
