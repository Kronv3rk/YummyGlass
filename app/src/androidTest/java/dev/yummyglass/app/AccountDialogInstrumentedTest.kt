package dev.yummyglass.app

import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class AccountDialogInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun nodes(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (node == null) emptyList() else listOf(node) +
            (0 until node.childCount).flatMap { nodes(node.getChild(it)) }
    private fun visible() = nodes(instrumentation.uiAutomation.rootInActiveWindow).filter { it.isVisibleToUser }
    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 12000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(150)
        }
        fail(label)
    }
    private fun click(label: String) {
        await("Missing button: $label") { visible().any { it.text?.toString() == label && it.isEnabled } }
        var node = visible().firstOrNull { it.text?.toString() == label && it.isEnabled }
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        fail("Cannot click $label")
    }
    private class Reply(url: URL, private val code: Int, private val body: String) : HttpURLConnection(url) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
    }
    @Test fun failedRefreshDiscardsImportAndUnauthorizedClearsOnlyFixtureSession() {
        val context = instrumentation.targetContext
        val namespace = "account_dialog_fixture_" + System.nanoTime()
        val vault = SessionVault(context, namespace)
        val requests = AtomicInteger()
        val api = YummyApi("fixture-app", null) { uri ->
            when (uri.path) {
                "/profile" -> Reply(uri.toURL(), 200, """{"response":{"id":42,"nickname":"Test account"}}""")
                "/users/42/lists" -> {
                    val index = requests.incrementAndGet()
                    val body = """{"response":[{"anime_id":2,"title":"Fixture","user":{"list":{"list":{"href":"will"}}}}]}"""
                    Reply(uri.toURL(), when(index) { 1 -> 200; 2 -> 503; else -> 401 }, body)
                }
                else -> error("Unexpected request path")
            }
        }
        var activity: MainActivity? = null
        try {
            vault.save(AccountSession("fixture-session", AccountProfile(42, "Test account"), System.currentTimeMillis()))
            activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            val screen = activity
            instrumentation.runOnMainSync {
                screen.setContent {
                    MaterialTheme {
                        var library by remember { mutableStateOf(LibraryState()) }
                        AccountDialog(api, library, onImport = { library = it; true }, onClose = {}, sessionVault = vault)
                    }
                }
            }
            click("Получить списки с сервера")
            await("Import button missing") { visible().any { it.text?.toString() == "Добавить новые записи" } }
            click("Получить списки с сервера")
            await("HTTP failure not visible") { visible().any { it.text?.toString()?.contains("HTTP 503") == true } }
            assertFalse(visible().any { it.text?.toString() == "Добавить новые записи" })
            click("Получить списки с сервера")
            await("Login form not restored after 401") { visible().any { it.text?.toString() == "Войти" } }
            await("Fixture session not cleared") { vault.load() == null }
            assertEquals(3, requests.get())
        } finally {
            instrumentation.runOnMainSync { activity?.finish() }
            vault.clear()
            context.deleteSharedPreferences(namespace)
        }
    }

    @Test fun usernameLoginAutomaticallyImportsMissingEntries() {
        val context = instrumentation.targetContext
        val namespace = "account_auto_fixture_" + System.nanoTime()
        val vault = SessionVault(context, namespace)
        val posted = java.io.ByteArrayOutputStream()
        val api = YummyApi("fixture-app", null) { uri ->
            when (uri.path) {
                "/profile/login" -> object : HttpURLConnection(uri.toURL()) {
                    override fun connect() {}
                    override fun disconnect() {}
                    override fun usingProxy() = false
                    override fun getResponseCode() = 200
                    override fun getOutputStream() = posted
                    override fun getInputStream() = ByteArrayInputStream("""{"response":{"success":true,"token":"fixture-session"}}""".toByteArray())
                }
                "/profile" -> Reply(uri.toURL(), 200, """{"response":{"id":42,"nickname":"Test account"}}""")
                "/users/42/lists" -> Reply(uri.toURL(), 200, """{"response":[
                    {"anime_id":1,"title":"Local","user":{"list":{"list":{"href":"watched"}}}},
                    {"anime_id":2,"title":"Remote","user":{"list":{"list":{"href":"will"}}}}
                ]}""")
                else -> error("Unexpected request path")
            }
        }
        val local = LibraryState().save(Anime("1", "Local", episodes = 12), WatchStatus.WATCHING).progress("1", 4)
        val received = java.util.concurrent.atomic.AtomicReference<LibraryState?>(null)
        var activity: MainActivity? = null
        try {
            activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            val screen = activity
            instrumentation.runOnMainSync {
                screen.setContent {
                    MaterialTheme {
                        var library by remember { mutableStateOf(local) }
                        AccountDialog(api, library, onImport = { library = it; received.set(it); true }, onClose = {}, sessionVault = vault)
                    }
                }
            }
            await("Username or email label missing") { visible().any { it.text?.toString()?.contains("Логин или почта") == true } }
            await("Login fields missing") { visible().count { it.isEditable } == 2 }
            fun enter(index: Int, value: String) {
                val field = visible().filter { it.isEditable }[index]
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                }))
            }
            enter(0, "fixture_user")
            enter(1, "fixture-password")
            click("Войти")
            await("Library was not imported automatically") { received.get()?.entries?.any { it.anime.id == "2" } == true }
            val saved = checkNotNull(received.get())
            assertEquals(WatchStatus.WATCHING, saved.entries.first { it.anime.id == "1" }.status)
            assertEquals(4, saved.entries.first { it.anime.id == "1" }.watched)
            assertTrue(posted.toString("UTF-8").contains("fixture_user"))
            assertEquals(42L, vault.load()?.profile?.id)
        } finally {
            instrumentation.runOnMainSync { activity?.finish() }
            vault.clear()
            context.deleteSharedPreferences(namespace)
        }
    }

    @Test fun changedProfileClearsSessionWithoutImportingAnotherAccount() {
        val context = instrumentation.targetContext
        val namespace = "account_identity_fixture_" + System.nanoTime()
        val vault = SessionVault(context, namespace)
        val listRequests = AtomicInteger()
        val imports = AtomicInteger()
        val api = YummyApi("fixture-app", null) { uri ->
            when (uri.path) {
                "/profile" -> Reply(uri.toURL(), 200, """{"response":{"id":43,"nickname":"Another account"}}""")
                "/users/42/lists" -> {
                    listRequests.incrementAndGet()
                    Reply(uri.toURL(), 200, """{"response":[{"anime_id":2,"title":"Fixture","user":{"list":{"list":{"href":"will"}}}}]}""")
                }
                else -> error("Unexpected request path")
            }
        }
        var activity: MainActivity? = null
        try {
            vault.save(AccountSession("fixture-session", AccountProfile(42, "Test account"), System.currentTimeMillis()))
            activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            val screen = activity
            instrumentation.runOnMainSync {
                screen.setContent {
                    MaterialTheme {
                        AccountDialog(api, LibraryState(), onImport = { imports.incrementAndGet(); true },
                            onClose = {}, sessionVault = vault)
                    }
                }
            }
            click("Получить списки с сервера")
            await("Changed account message missing") { visible().any { it.text?.toString() == "Аккаунт изменился. Войдите заново." } }
            await("Login form not restored") { visible().any { it.text?.toString() == "Войти" } }
            await("Fixture session not cleared") { vault.load() == null }
            assertEquals(0, listRequests.get())
            assertEquals(0, imports.get())
        } finally {
            instrumentation.runOnMainSync { activity?.finish() }
            vault.clear()
            context.deleteSharedPreferences(namespace)
        }
    }
}
