import java.io.File
import java.io.IOException
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

plugins {
    // AGP 9 使用 built-in Kotlin，不再 apply org.jetbrains.kotlin.android
    id("com.android.application")
}

/**
 * 签名配置来源（按优先级）：
 *   1) 仓库根目录的 keystore.properties（本地开发用，已被 .gitignore 忽略）
 *   2) 环境变量（GitHub Actions 用，值来自仓库 Secrets）
 * 两处都没有时，release 会退回用 debug 签名，保证本地/CI 都能出包，
 * 仓库里永远不会出现任何密钥文件。
 */
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

fun secret(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

val sigStoreFile = secret("storeFile", "SIGNING_STORE_FILE")
val sigStorePassword = secret("storePassword", "SIGNING_STORE_PASSWORD")
val sigKeyAlias = secret("keyAlias", "SIGNING_KEY_ALIAS")
val sigKeyPassword = secret("keyPassword", "SIGNING_KEY_PASSWORD")
val hasReleaseSigning = sigStoreFile != null && sigStorePassword != null &&
    sigKeyAlias != null && sigKeyPassword != null

if (!hasReleaseSigning) {
    // 缺失时保留原有回退行为（release 用 debug 证书，保证本地/CI 都能出包），但必须让
    // “这个 release 包其实是 debug 签名”在构建日志里看得见：结合 QA 侧空指纹可能整条跳过
    // 证书校验的情况，异常路径上它很容易被误当成正式签名包发出去。发布始终走 CI（四项 Secrets 齐全）。
    val missing = listOfNotNull(
        "storeFile/SIGNING_STORE_FILE".takeIf { sigStoreFile == null },
        "storePassword/SIGNING_STORE_PASSWORD".takeIf { sigStorePassword == null },
        "keyAlias/SIGNING_KEY_ALIAS".takeIf { sigKeyAlias == null },
        "keyPassword/SIGNING_KEY_PASSWORD".takeIf { sigKeyPassword == null },
    )
    logger.warn(
        "WARNING: release 签名四件套不完整（缺 ${missing.joinToString()}），" +
            "release 构建将回退到 debug 签名；本地调试可接受，发布必须走 CI。",
    )
}

// 版本号 / applicationId 可由 CI 覆盖：
//   -PversionName=1.2.3 -PversionCode=42 [-PapplicationIdSuffix=.debug]
val appVersionName = (project.findProperty("versionName") as String?)?.takeIf { it.isNotBlank() } ?: "2.4.3"
val appVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 30
val appIdSuffix = (project.findProperty("applicationIdSuffix") as String?)?.takeIf { it.isNotBlank() } ?: ""

android {
    namespace = "moe.hellorename"
    compileSdk = 36

    defaultConfig {
        applicationId = "moe.hellorename$appIdSuffix"
        minSdk = 24
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        // 云端模拟器 UI 验证（.github/workflows/emulator-ui.yml）依赖 instrumentation 测试
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // PR 构建不注入发布签名 Secrets，release 会退回 debug 签名；qa_check 仍要求 v2/v3，
        // 而 AGP 的 debug 签名默认不启用 v3，这里显式打开，避免 PR 的 QA 因签名方案失败。
        getByName("debug") {
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = false
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(sigStoreFile!!)
                storePassword = sigStorePassword
                keyAlias = sigKeyAlias
                keyPassword = sigKeyPassword
                // minSdk 24 ⇒ v1(JAR) 不需要；v2 必需，v3 顺手开上（支持日后换签名密钥）
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = false
            }
        }
    }

    buildTypes {
        release {
            // AGP 9.3+ 的新优化 DSL：保持当前“不混淆、不 shrink”的行为，升级与优化分开做。
            optimization {
                enable = false
            }
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module")
    }
}

/**
 * 「关于」页的 README 是构建期快照：tag 构建时打包的就是那个 tag 提交里的 README。
 * 由 tools/md2html.py（纯标准库）转换，挂到每个变体的 assets 上，产物是 assets/readme.html；
 * 同时复制一份 README 原文，给没有 WebView 的设备做纯文本兜底。
 */
androidComponents {
    onVariants { variant ->
        val repo = rootProject.layout.projectDirectory
        val taskName = "generateReadmeHtml" + variant.name.replaceFirstChar { it.uppercaseChar() }
        val outputDir = layout.buildDirectory.dir("generated/readme/${variant.name}")
        val readmeTask = tasks.register<GenerateReadmeHtmlTask>(taskName) {
            readme.set(repo.file("README.md"))
            license.set(repo.file("LICENSE"))
            notices.set(repo.file("THIRD_PARTY_NOTICES.md"))
            privacy.set(repo.file("PRIVACY.md"))
            converter.set(repo.file("tools/md2html.py"))
            outputDirectory.set(outputDir)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(
            readmeTask,
            GenerateReadmeHtmlTask::outputDirectory,
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // core-ktx 1.19.x 的 AAR metadata 要求 compileSdk 37；本项目 compileSdk 固定 36，故用 1.18.0。
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.activity:activity-ktx:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    testImplementation("junit:junit:4.13.2")

    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
}

/**
 * 调用 python3 + tools/md2html.py 生成关于页文档。
 *
 * 不用第三方 Markdown 库、也不把生成结果提交进仓库：README / LICENSE /
 * THIRD_PARTY_NOTICES.md / PRIVACY.md 是唯一事实来源，构建时现转。
 * 脚本内部会自检（标题数、代码块数、表格行数必须与源文件一致），失败即构建失败。
 */
abstract class GenerateReadmeHtmlTask : DefaultTask() {

    @get:InputFile
    abstract val readme: RegularFileProperty

    @get:InputFile
    abstract val license: RegularFileProperty

    @get:InputFile
    abstract val notices: RegularFileProperty

    @get:InputFile
    abstract val privacy: RegularFileProperty

    @get:InputFile
    abstract val converter: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val output = outputDirectory.get().asFile
        output.mkdirs()
        val target = File(output, "readme.html")
        val command = listOf(
            "python3",
            converter.get().asFile.absolutePath,
            "--readme", readme.get().asFile.absolutePath,
            "--license", license.get().asFile.absolutePath,
            "--notices", notices.get().asFile.absolutePath,
            "--privacy", privacy.get().asFile.absolutePath,
            "--out", target.absolutePath,
        )
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (error: IOException) {
            throw GradleException(
                "生成关于页需要 python3 与 tools/md2html.py：${error.message}",
                error,
            )
        }
        val log = process.inputStream.bufferedReader().readText()
        val code = process.waitFor()
        if (code != 0) {
            throw GradleException("tools/md2html.py 失败（exit $code）：\n$log")
        }
        logger.lifecycle(log.trim())
        if (!target.isFile || target.length() == 0L) {
            throw GradleException("tools/md2html.py 没有生成 $target")
        }
        // 没有 WebView 的设备用这份纯文本兜底
        readme.get().asFile.copyTo(File(output, "readme.md"), overwrite = true)
    }
}
