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

    @Test fun removedRecentVideoRequiresExplicitChoiceOfAlternative() {
        val episodes = listOf(Episode("61", 61.0, listOf(
            VideoSource(610, "Студия A", "Aksor", "https://player.aksor.tv/fixture/61")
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
                                initialVideoId = 611L, initialEpisode = "61")
                        }
                    }
                }
            }
            awaitNode("Серия 61")
            val labels = descendants(instrumentation.uiAutomation.rootInActiveWindow)
                .mapNotNull { it.text?.toString() }
            assertFalse("Removed source must not be silently replaced", labels.contains("Смотреть в приложении"))
            awaitNode("Выбранный источник недоступен")
            click("Выбрать другой источник")
            click("Студия A · Aksor")
            assertNotNull(awaitNode("Смотреть в приложении"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun nextEpisodeFromPlayerKeepsDubbingAndDoesNotSkipAnUnavailableMatch() {
        fun source(id: Long, number: Int, studio: String, provider: String, host: String) =
            VideoSource(id, studio, provider, "https://$host/fixture/$number")
        val first = source(10, 1, "Студия A", "Aksor", "player.aksor.tv")
        val second = source(21, 2, "Студия A", "Aksor", "player.aksor.tv")
        val episodes = listOf(
            Episode("1", 1.0, listOf(first)),
            Episode("2", 2.0, listOf(source(20, 2, "Студия B", "Alloha", "alloha.yani.tv"), second)),
            Episode("3", 3.0, listOf(source(30, 3, "Студия B", "Alloha", "alloha.yani.tv"))),
            Episode("4", 4.0, listOf(source(40, 4, "Студия A", "Aksor", "player.aksor.tv")))
        )
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val monitor = instrumentation.addMonitor(EmbeddedPlayerActivity::class.java.name, null, false)
        val players = mutableListOf<EmbeddedPlayerActivity>()
        fun awaitNewPlayer(): EmbeddedPlayerActivity {
            val deadline = SystemClock.uptimeMillis() + 10_000
            while (SystemClock.uptimeMillis() < deadline) {
                val candidate = monitor.waitForActivityWithTimeout(500) as? EmbeddedPlayerActivity
                if (candidate != null && players.none { it === candidate }) {
                    players += candidate
                    return candidate
                }
            }
            throw AssertionError("New player did not open")
        }
        try {
            instrumentation.runOnMainSync {
                check(EmbeddedPlayerActivity.testPageLoader == null)
                EmbeddedPlayerActivity.testPageLoader = { page ->
                    page.loadDataWithBaseURL(null, "<p>Player fixture</p>", "text/html", "UTF-8", null)
                }
                activity.setContent {
                    MaterialTheme {
                        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                            EpisodeDirectoryScreen(episodes, false, null, false, {}, {},
                                initialVideoId = first.id, initialEpisode = "1")
                        }
                    }
                }
            }
            awaitNode("Серия 1")
            click("Смотреть в приложении")
            val player1 = awaitNewPlayer()
            assertEquals(first.embedUrl, player1.intent.getStringExtra("player_url"))
            click("Следующая серия")
            val player2 = awaitNewPlayer()
            assertEquals(second.embedUrl, player2.intent.getStringExtra("player_url"))
            awaitNode("Серия 2")
            awaitNode("Повторить")
            val next = descendants(instrumentation.uiAutomation.rootInActiveWindow)
                .firstOrNull { it.text?.toString() == "Следующая серия" && it.isVisibleToUser }
            assertTrue("Must not skip episode 3", next == null || !next.isEnabled)
        } finally {
            instrumentation.removeMonitor(monitor)
            instrumentation.runOnMainSync {
                players.asReversed().forEach { it.finish() }
                activity.finish()
                EmbeddedPlayerActivity.testPageLoader = null
            }
            instrumentation.waitForIdleSync()
        }
    }

    @Test fun episodeShowsExplicitSelectorViewsAndUnavailableSource() {
        val episodes = parseEpisodeDirectory("""{"response":[
            {"video_id":11,"number":"1","views":123,"iframe_url":"https://player.aksor.tv/fixture/1","data":{"dubbing":"Студия A","player":"Aksor"}},
            {"video_id":12,"number":"1","views":34,"iframe_url":"https://example.invalid/fixture","data":{"dubbing":"Студия B","player":"Other"}}
        ]}""")
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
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
            awaitNode("Озвучка и источник")
            awaitNode("Просмотры: 123")
            awaitNode("1 из 2 источников поддерживается")
            click("Студия A · Aksor")
            val deadline = SystemClock.uptimeMillis() + 10_000
            var labels = emptyList<String>()
            while (SystemClock.uptimeMillis() < deadline) {
                labels = descendants(instrumentation.uiAutomation.rootInActiveWindow)
                    .filter { it.isVisibleToUser }.mapNotNull { it.text?.toString() }
                if (labels.any { it.contains("Студия B · Other") } && labels.any { it.contains("Не поддерживается") }) break
                SystemClock.sleep(150)
            }
            assertTrue("Unavailable source not shown: $labels", labels.any { it.contains("Студия B · Other") })
            assertTrue("Reason missing: $labels", labels.any { it.contains("Не поддерживается") })
            val row = descendants(instrumentation.uiAutomation.rootInActiveWindow)
                .firstOrNull { it.text?.toString()?.contains("Студия B · Other") == true && it.isVisibleToUser }
            assertNotNull(row)
            var current = row
            while (current != null) {
                assertFalse("Unavailable source must not be selectable", current.isClickable && current.isEnabled)
                current = current.parent
            }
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
