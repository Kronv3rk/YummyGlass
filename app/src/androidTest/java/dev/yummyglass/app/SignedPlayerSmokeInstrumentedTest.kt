package dev.yummyglass.app

import android.content.Intent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@RequiresExternalSetup
@ManualInstrumentedTest
class SignedPlayerSmokeInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui get() = instrumentation.uiAutomation
    private val target = "dev.yummyglass.app.alpha"

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).bufferedReader().use { it.readText() }

    private fun descendants(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (node == null) emptyList() else listOf(node) +
            (0 until node.childCount).flatMap { descendants(node.getChild(it)) }

    private fun nodes() = descendants(ui.rootInActiveWindow).filter {
        it.packageName?.toString() == target && it.isVisibleToUser
    }

    private fun await(label: String, timeout: Long = 30_000, find: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < deadline) {
            find()?.let { return it }
            SystemClock.sleep(200)
        }
        throw AssertionError("Missing signed APK UI: $label")
    }

    private fun text(label: String) = nodes().firstOrNull { it.text?.toString() == label && !it.isEditable }
    private fun click(node: AccessibilityNodeInfo) {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.isEnabled && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            current = current.parent
        }
        fail("Unable to click signed APK control")
    }

    private fun scrollTo(label: String, find: () -> AccessibilityNodeInfo?): AccessibilityNodeInfo {
        repeat(40) {
            find()?.let { return it }
            val scroll = nodes().firstOrNull { it.isScrollable }
            if (scroll != null && scroll.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                SystemClock.sleep(350)
            } else SystemClock.sleep(250)
        }
        throw AssertionError("Cannot find $label in signed APK")
    }

    // Compose can flatten episode cards in the accessibility tree. Restrict controls to the selected heading.
    private fun episodeControl(number: String, label: String): AccessibilityNodeInfo? {
        val visible = nodes()
        val heading = visible.indexOfFirst { it.text?.toString() == "Серия $number" }
        if (heading < 0) return null
        return visible.drop(heading + 1).takeWhile { it.text?.toString()?.startsWith("Серия ") != true }
            .firstOrNull { it.text?.toString() == label && it.isEnabled }
    }

    @Test fun signedApkOpensKnownAksorEpisodeAndReturns() {
        assertEquals("true", InstrumentationRegistry.getArguments().getString("testSignedPlayer"))
        assertEquals("1", shell("getprop ro.kernel.qemu").trim())
        assertTrue("Application identifier missing", BuildConfig.YUMMY_APPLICATION_TOKEN.isNotBlank())
        val api = YummyApi(BuildConfig.YUMMY_APPLICATION_TOKEN)
        val (anime, episode, source) = runBlocking {
            val anime = api.detail("1486").value
            val pair = checkNotNull(api.episodes(anime.id).firstNotNullOfOrNull { ep ->
                embeddedSources(ep.sources).firstOrNull { source ->
                    java.net.URI(source.embedUrl).host.equals("player.aksor.tv", ignoreCase = true)
                }?.let { ep to it }
            }) { "Known Aksor fixture no longer available" }
            Triple(anime, pair.first, pair.second)
        }
        fun label(source: VideoSource) = listOfNotNull(source.dubbing, source.provider).joinToString(" · ").ifBlank { "Источник" }
        val choices = embeddedSources(episode.sources)
        val chosenLabel = label(source)
        check(choices.count { label(it) == chosenLabel } == 1) { "Ambiguous source label" }
        val initialLabel = label(choices.first())
        shell("am force-stop $target")
        try {
            assertTrue(shell("am start -W -n $target/dev.yummyglass.app.MainActivity").contains("Status: ok"))
            val field = await("search field") { nodes().firstOrNull { it.isEditable } }
            assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, anime.title)
            }))
            click(await("exact catalog card") { text(anime.title) })
            await("detail back button") { text("Назад") }
            click(scrollTo("episode directory") { text("Серии") })
            await("episode directory") { text("Серии") }
            if (initialLabel != chosenLabel) {
                click(scrollTo("episode source selector") { episodeControl(episode.number, initialLabel) })
                click(await("known Aksor source") { nodes().firstOrNull { node -> !node.isEditable && node.isEnabled && node.text?.toString()?.let { it == chosenLabel || it.startsWith("$chosenLabel\n") } == true } })
            }
            val watch = scrollTo("selected episode watch button") {
                if (episodeControl(episode.number, chosenLabel) != null) episodeControl(episode.number, "Смотреть в приложении") else null
            }
            click(watch)
            await("signed Aksor WebView and controls", 60_000) {
                val visible = nodes()
                val failed = visible.any { node ->
                    val value = node.text?.toString().orEmpty()
                    listOf("Загрузка плеера", "Не удалось загрузить плеер", "Работа плеера прервана", "Плеер источника недоступен").any(value::startsWith)
                }
                if (!failed && text("Повторить") != null) visible.firstOrNull { it.className?.toString() == "android.webkit.WebView" } else null
            }
            println("Signed Aksor page opened (video advancement measured separately)")
            click(await("player back") { text("Назад") })
            await("return to episode directory") { text("Серии") }
            println("Signed player return navigation passed")
        } finally {
            shell("am force-stop $target")
        }
    }
}
