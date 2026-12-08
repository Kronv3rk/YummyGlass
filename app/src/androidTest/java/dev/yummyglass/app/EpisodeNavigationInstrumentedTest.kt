package dev.yummyglass.app

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EpisodeNavigationInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun descendants(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (node == null) emptyList() else listOf(node) +
            (0 until node.childCount).flatMap { descendants(node.getChild(it)) }

    private fun awaitNode(label: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val node = descendants(root).firstOrNull { it.text?.toString() == label && it.isVisibleToUser }
            if (node != null) return node
            SystemClock.sleep(150)
        }
        throw AssertionError("Missing visible node: $label; visible text: " + descendants(instrumentation.uiAutomation.rootInActiveWindow).mapNotNull { it.text?.toString() }.take(40))
    }

    private fun click(label: String) {
        var node: AccessibilityNodeInfo? = awaitNode(label)
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        throw AssertionError("Unable to select: $label")
    }

    @Test fun recentVideoOpensItsEpisodeWithMatchingDubSelected() {
        val episodes = (1..62).map { number ->
            Episode(number.toString(), number.toDouble(), listOf(
                VideoSource(number * 10L, "Студия A $number", "Aksor", "https://player.aksor.tv/fixture/$number"),
                VideoSource(number * 10L + 1, "Студия B $number", "Alloha", "https://alloha.yani.tv/fixture/$number")
            ))
        }
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            EpisodeDirectoryScreen(episodes, false, null, false, {}, {},
                                initialVideoId = 611L, initialEpisode = "61")
                        }
                    }
                }
            }
            assertNotNull(awaitNode("Серия 61"))
            assertNotNull(awaitNode("Студия B 61 · Alloha"))
            assertNotNull(awaitNode("Смотреть в приложении"))
            click("Студия B 61 · Alloha")
            click("Студия A 61 · Aksor")
            assertNotNull(awaitNode("Студия A 61 · Aksor"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun unavailableRequestedDubRequiresExplicitChoiceOfAlternative() {
        val episodes = listOf(Episode("1", 1.0, listOf(
            VideoSource(10, "Студия A", "Other", "https://example.invalid/fixture"),
            VideoSource(11, "Студия B", "Aksor", "https://player.aksor.tv/fixture/1")
        )))
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            EpisodeDirectoryScreen(episodes, false, null, false, {}, {},
                                initialVideoId = 10L, initialEpisode = "1")
                        }
                    }
                }
            }
            awaitNode("Серия 1")
            val labels = descendants(instrumentation.uiAutomation.rootInActiveWindow)
                .mapNotNull { it.text?.toString() }
            assertFalse("Alternative must not be selected silently", labels.contains("Смотреть в приложении"))
            awaitNode("Выбранный источник недоступен")
            click("Выбрать другой источник")
            click("Студия B · Aksor")
            assertNotNull(awaitNode("Смотреть в приложении"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun unsupportedEpisodeHasNoExternalPlaybackAction() {
        val episodes = listOf(Episode("1", 1.0, listOf(
            VideoSource(10, "Other", "Other", "https://example.invalid/fixture")
        )))
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            EpisodeDirectoryScreen(episodes, false, null, false, {}, {})
                        }
                    }
                }
            }
            assertNotNull(awaitNode("Нет источника для просмотра в приложении"))
            val labels = descendants(instrumentation.uiAutomation.rootInActiveWindow).mapNotNull { it.text?.toString() }
            assertFalse(labels.any { it.contains("браузер", ignoreCase = true) })
            assertFalse(labels.contains("Смотреть в приложении"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

}
