package moe.hellorename

import android.app.Activity
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 「关于 / 帮助」页的 API 36 模拟器门禁：
 *  - 顶栏问号按钮在清空缓存左侧，点击后进入 AboutActivity，返回回到主界面；
 *  - 构建期生成的 assets/readme.html 真的带了 README、MIT、第三方许可和隐私声明，
 *    且没有远程图片 / 脚本（应用零网络）；
 *  - 关于页顶栏仍是 56dp，版本行显示当前 versionName；
 *  - 来源行的仓库地址是可点链接（LinkMovementMethod + 一个 ClickableSpan），点击不崩。
 *
 * README 的内容由 Gradle 的 generateReadmeHtml 任务在构建时生成，所以这里不联网、
 * 也不需要 mock：断言的就是最终打进包里的那份快照。
 */
@RunWith(AndroidJUnit4::class)
class AboutPageTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun helpButton_opensAboutPage_andBackReturnsToMain() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val help = activity.findViewById<View>(R.id.helpButton)
                val clear = activity.findViewById<View>(R.id.clearCacheButton)
                assertTrue("问号按钮应在清空缓存左侧", help.right <= clear.left)
            }
            onView(withId(R.id.helpButton)).check(matches(isDisplayed())).perform(click())
            assertTrue("点击问号应打开关于页", waitForResumed(AboutActivity::class.java))
            pressBack()
            assertTrue("返回后应回到主界面", waitForResumed(MainActivity::class.java))
        }
    }

    @Test
    fun aboutPage_bundlesReadmeLicenseNoticesAndPrivacy() {
        val context = instrumentation.targetContext
        val html = context.assets.open("readme.html").bufferedReader().use { it.readText() }
        assertTrue("README 应有标题结构", html.contains("<h2"))
        assertTrue("应包含 MIT 许可证全文", html.contains("MIT License"))
        assertTrue("应包含 Apache-2.0 全文", html.contains("Apache License"))
        assertTrue("应包含第三方组件段落", html.contains("id=\"third-party\""))
        assertTrue("应包含隐私声明", html.contains("id=\"privacy\""))
        assertTrue("MIT 链接应指向页内锚点（离线可点）", html.contains("href=\"#license\""))
        assertFalse("没有网络，不应打包远程图片", html.contains("<img"))
        assertFalse("纯静态文档不应有脚本", html.contains("<script"))

        val markdown = context.assets.open("readme.md").bufferedReader().use { it.readText() }
        assertTrue("兜底用的 README 原文也应在包里", markdown.contains("# hellorename"))
    }

    @Test
    fun aboutPage_keeps56dpToolbar_andShowsVersion() {
        val context = instrumentation.targetContext
        @Suppress("DEPRECATION")
        val versionName = context.packageManager
            .getPackageInfo(context.packageName, 0)
            .versionName
            .orEmpty()
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                val toolbar = activity.findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
                assertEquals("关于页顶栏仍是 56dp", (56 * density).toInt(), toolbar.height)
                assertEquals(
                    activity.getString(R.string.about_title),
                    activity.supportActionBar?.title?.toString(),
                )
                val shown = activity.findViewById<TextView>(R.id.aboutVersion).text.toString()
                assertTrue("版本行应显示当前 versionName", shown.contains(versionName))
            }
        }
    }

    @Test
    fun aboutPage_sourceLine_repoAddressIsClickableLink() {
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val source = activity.findViewById<TextView>(R.id.aboutSource)
                assertEquals(
                    "链接化不该改掉来源行文案",
                    activity.getString(R.string.about_source),
                    source.text.toString(),
                )
                assertTrue(
                    "来源行装 LinkMovementMethod 才能把点击落到链接上",
                    source.movementMethod is LinkMovementMethod,
                )

                val text = source.text as Spanned
                val links = text.getSpans(0, text.length, ClickableSpan::class.java)
                assertTrue("来源行应恰好有一个可点链接", links.size == 1)
                val link = links.first()
                assertEquals(
                    "链接文字应正好是仓库地址",
                    "github.com/llllllllqq/hellorename",
                    text.subSequence(text.getSpanStart(link), text.getSpanEnd(link)).toString(),
                )

                // 点击不应崩溃：模拟器没有浏览器时走 openExternally 的 Toast 兜底
                link.onClick(source)
            }
        }
    }

    /** Activity 切换是异步的：轮询到目标 Activity 进入 RESUMED 为止（最多 5 秒）。 */
    private fun waitForResumed(type: Class<out Activity>): Boolean {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            val resumed = arrayOfNulls<Activity>(1)
            instrumentation.runOnMainSync {
                resumed[0] = ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(Stage.RESUMED)
                    .firstOrNull { type.isInstance(it) }
            }
            if (resumed[0] != null) return true
            Thread.sleep(50)
        }
        return false
    }
}
