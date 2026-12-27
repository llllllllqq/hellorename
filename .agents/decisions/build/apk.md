# APK 构建配置（build/apk）Decisions

> 当前共识快照，不是原始记录。演进用 `git log --grep="MODULE: build/apk"` 查。
>
> Last distilled: 2026-12-06（HEAD = fe09b70）
>
> 历史来源：2.4.0 之前的条目是按提交标题与当时分析归纳，不是 distill 自 `# Decisions` 块；2.4.1 起的新决策才由提交块蒸馏（见 `docs/rounds/v2.4.1-peer-review.md` 的 S-2）。

## Active

### D1: AGP 9 内置 Kotlin，KGP 只在根 buildscript classpath 固定版本

- **What**: 根 `build.gradle.kts` 的 buildscript 固定 KGP 2.4.21，`com.android.application` 9.4.1 `apply false`；`app/build.gradle.kts` **不** apply `org.jetbrains.kotlin.android`，直接写 `kotlin { }`。
- **Why**: AGP 9 自带 Kotlin 支持；重复 apply 会冲突或版本漂移。
- **Tradeoffs**: KGP 升级只能改根 buildscript；与 AGP 的兼容矩阵要一起看。
- **Watch out**: 看到旧教程让你 apply kotlin 插件时不要照抄；`kotlin {}` 扩展由 AGP 提供。
- **Source**: 6cfbc54

### D2: 刻意不混淆、不 shrink

- **What**: `optimization { enable = false }`（AGP 9 新 DSL）。
- **Why**: 工具类应用体积不是瓶颈；R8 会改变类名/资源，给关于页反射（`PackageManager`）与 QA 体检（manifest/Activity 名）增加无谓变量。
- **Tradeoffs**: 包体偏大、方法数不做压缩。
- **Watch out**: 打开前先想清楚为什么；qa_check 与地图里的断言都要同步。
- **Source**: 254ea49

### D3: viewBinding only，不用 Compose

- **What**: `buildFeatures.viewBinding = true`，无 Compose；两个 Activity + 两个 XML 布局。
- **Why**: 两个页面的规模用不到 Compose，也避免引入 Compose 依赖与编译开销；「不加依赖」硬约束。
- **Tradeoffs**: 状态变化靠手写 View 更新（`setButtonsEnabled` 等）。
- **Watch out**: 新增依赖前先检查权限/网络；`core-ktx` 当前 1.18.0，1.19+ 已可用（compileSdk 已升 37），但依赖升级与平台升级仍分开验证。
- **Source**: e294851

### D4: 签名来源双通道（keystore.properties / env），四件套齐全才建 release 签名

- **What**: 每个 key 先读根 `keystore.properties`，再回退 `SIGNING_STORE_FILE`/`SIGNING_STORE_PASSWORD`/`SIGNING_KEY_ALIAS`/`SIGNING_KEY_PASSWORD`；4 个都齐才启用 release signingConfig（v2/v3=true，v1/v4=false），否则 release 退回 debug 签名。
- **Why**: 本地开发用 properties、CI 用 env/Secrets；缺任何一项时退回 debug 能让 QA/fork 出包，而正式发布由 workflow 强制要求 Secrets。
- **Tradeoffs**: 无 Secrets 时能打出 debug 签名的「release」包，只能自测。
- **Watch out**: tag 发布缺 Secrets 会直接失败（build.yml 的 Require 步骤）；README 已按此描述。
- **Source**: da16d2e

### D5: 仓库不带 Gradle wrapper，CI 用 gradle/actions 装 9.6.0

- **What**: 没有 `gradlew`；workflow 用 `gradle/actions/setup-gradle` 固定 9.6.0，本地需自装同版本。
- **Why**: 减少仓库文件与 wrapper 更新负担；构建环境版本由 CI 统一钉死。
- **Tradeoffs**: 本地构建需要先装 Gradle；IDE 同步依赖本机 Gradle。
- **Watch out**: 文档/示例命令不要再写 `./gradlew`；改 Gradle 版本要同步 workflow 与 README。
- **Source**: 6cfbc54

### D6: 缺 release 签名时保留 debug 回退，但构建日志必须显眼告警

- **What**: `app/build.gradle.kts` 在四件套不全时 `logger.warn` 列出缺项；`signingConfig` 的回退行为不变。
- **Why**: 本地/异常路径上很容易把 debug 签名包误当正式包（空指纹还会让体检的证书一致性静默跳过），至少要在构建日志里看得见。
- **Tradeoffs**: 所有无签名构建都会多一条 warning。
- **Watch out**: 发布链路依赖四项 Secrets 缺失即失败，不要用这条 warning 替代发布门禁。
- **Source**: bcce41c
