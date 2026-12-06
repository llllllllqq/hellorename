package moe.hellorename

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.URLSpan
import android.text.util.Linkify
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.color.MaterialColors
import moe.hellorename.databinding.ActivityAboutBinding
import java.util.Locale

/**
 * 关于 / 帮助页：版本号 + 与版本同源的 README + MIT 全文 + 第三方许可 + 隐私声明。
 *
 * 这些 Markdown 都是**构建时**由 tools/md2html.py 转成 assets/readme.html 的
 * （见 app/build.gradle.kts 的 generateReadmeHtml）：应用没有网络权限，运行时
 * 不可能去 GitHub 拉文档；tag 构建时，打包进去的自然就是那个 tag 提交里的 README。
 *
 * 渲染用系统自带的 WebView（不是 Gradle 依赖），JS / file 访问 / DOM storage 全关，
 * 页面里只有本地 HTML 和本地 CSS；页内链接交给系统浏览器，本应用自身不发任何网络请求。
 * 极少数没有 WebView 的 AOSP 设备退回等宽纯文本（assets/readme.md）。
 */
class AboutActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAboutBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge()

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.about_title)

        binding.aboutVersion.text = getString(R.string.about_version, versionName())
        showSourceLine()

        showReadme()
    }

    /** 顶栏返回箭头；系统返回键走默认的 finish() */
    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    // ---------------------------------------------------------------- 来源行

    /**
     * 来源行：把其中的仓库地址做成可点链接，点击交给系统浏览器打开仓库首页
     * （和 README 里的外链同一条路径：联网只发生在浏览器，本应用零网络）。
     *
     * 地址只在 strings 里出现一次：用 Linkify 从展示文案里识别出地址，再把框架的
     * URLSpan 换成自己的 span。链接目标就用可见的地址本身并补 `https://`，
     * 不依赖框架 URLSpan 内部的 scheme（Linkify 会给无 scheme 的地址补 `http://`）。
     */
    private fun showSourceLine() {
        val text = SpannableString(getString(R.string.about_source))
        Linkify.addLinks(text, Linkify.WEB_URLS)
        text.getSpans(0, text.length, URLSpan::class.java).forEach { span ->
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            val address = text.subSequence(start, end).toString()
            text.removeSpan(span)
            val uri = if (address.startsWith("http://") || address.startsWith("https://")) {
                Uri.parse(address)
            } else {
                Uri.parse("https://$address")
            }
            text.setSpan(RepoLink(uri), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        // SPANNABLE 才能让 TextView 保留 ClickableSpan，LinkMovementMethod 才会把点击落到链接上
        binding.aboutSource.setText(text, TextView.BufferType.SPANNABLE)
        // 代价：这一段不再是可选中文本（选择与链接点击会抢触摸），复制链接的需求由浏览器承担
        binding.aboutSource.movementMethod = LinkMovementMethod.getInstance()
    }

    /** 来源行的仓库地址：复用 openExternally，打不开时和 README 外链一样有 Toast 兜底 */
    private inner class RepoLink(private val uri: Uri) : ClickableSpan() {
        override fun onClick(widget: View) {
            openExternally(uri)
        }

        override fun updateDrawState(ds: TextPaint) {
            super.updateDrawState(ds)
            // 不依赖框架默认 linkColor：深浅色都取主题 primary，保证对比度
            ds.color = color(androidx.appcompat.R.attr.colorPrimary)
        }
    }

    // ---------------------------------------------------------------- README

    private fun showReadme() {
        val html = readAsset("readme.html")
        if (html == null) {
            showMissing()
            return
        }
        val web = try {
            WebView(this)
        } catch (_: Throwable) {
            showPlainText(readAsset("readme.md"))
            return
        }
        web.setBackgroundColor(color(com.google.android.material.R.attr.colorSurface))
        web.settings.apply {
            // 纯静态文档：不需要 JS，也不需要访问 file:/content:，把攻击面关到最小
            javaScriptEnabled = false
            domStorageEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                return when (request.url.scheme) {
                    // 页面里的 GitHub 链接交给系统浏览器：联网发生在浏览器里，不经过本应用
                    "http", "https", "mailto" -> openExternally(request.url)
                    // 页内 # 锚点（MIT 许可证）与 about:blank 交给 WebView 自己处理
                    else -> false
                }
            }
        }
        binding.readmeContainer.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        // baseUrl 为 null ⇒ 文档没有来源（origin），页内只有内联 CSS 和本地锚点
        web.loadDataWithBaseURL(null, themed(html), "text/html", "utf-8", null)
    }

    /**
     * 把 HTML 里的占位符换成当前主题色。主题（深浅色）变化会让 Activity 重建
     * （这里刻意不声明 configChanges），所以不需要额外监听。
     */
    private fun themed(html: String): String {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val surfaceVariant = com.google.android.material.R.attr.colorSurfaceVariant
        val outline = com.google.android.material.R.attr.colorOutline
        return html
            .replace("{{THEME}}", if (night) "dark" else "light")
            .replace("{{BG}}", hex(color(com.google.android.material.R.attr.colorSurface)))
            .replace("{{FG}}", hex(color(com.google.android.material.R.attr.colorOnSurface)))
            .replace("{{MUTED}}", hex(color(com.google.android.material.R.attr.colorOnSurfaceVariant)))
            .replace("{{LINK}}", hex(color(androidx.appcompat.R.attr.colorPrimary)))
            .replace("{{CODE_BG}}", hex(color(surfaceVariant)))
            .replace("{{BORDER}}", hex(color(outline)))
    }

    private fun color(attr: Int): Int = MaterialColors.getColor(binding.root, attr)

    /** CSS 只认 #RRGGBB；MaterialColors 返回的是 #AARRGGBB，必须丢掉 alpha */
    private fun hex(value: Int): String = String.format(Locale.US, "#%06X", value and 0xFFFFFF)

    private fun readAsset(name: String): String? = try {
        assets.open(name).bufferedReader().use { it.readText() }
    } catch (_: Throwable) {
        null
    }

    private fun showMissing() {
        val text = TextView(this).apply {
            setText(R.string.about_readme_missing)
            setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
            setPadding(48, 48, 48, 48)
        }
        binding.readmeContainer.addView(text)
    }

    /** WebView 不可用时的兜底：同一份 README 原文，等宽、可滚动、可复制 */
    private fun showPlainText(markdown: String?) {
        if (markdown == null) {
            showMissing()
            return
        }
        val text = TextView(this).apply {
            text = markdown
            typeface = Typeface.MONOSPACE
            setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
            setTextIsSelectable(true)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(32, 32, 32, 32)
        }
        binding.readmeContainer.addView(
            ScrollView(this).apply { addView(text) },
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private fun openExternally(uri: Uri): Boolean = try {
        startActivity(Intent(Intent.ACTION_VIEW, uri))
        true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.about_open_link_failed, Toast.LENGTH_SHORT).show()
        false
    }

    @Suppress("DEPRECATION")
    private fun versionName(): String = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            packageManager.getPackageInfo(packageName, 0)
        }
        info.versionName.orEmpty()
    } catch (_: PackageManager.NameNotFoundException) {
        ""
    }

    /**
     * 与 MainActivity 相同的 edge-to-edge 处理：Android 15+ 强制后，状态栏 / 导航栏 /
     * 刘海区域由根布局 padding 让出，56dp 顶栏本身不变。
     */
    private fun applyEdgeToEdge() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, binding.root).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }
}
