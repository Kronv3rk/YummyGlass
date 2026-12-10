package dev.yummyglass.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class StatusSyncAccountInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val anime = Anime("1", "One", episodes = 12)

    private class Reply(url: URL, private val code: Int, private val body: String, private val onWrite: (String) -> Unit = {}) : HttpURLConnection(url) {
        private val output = ByteArrayOutputStream()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getOutputStream() = output
        override fun getResponseCode(): Int {
            if (requestMethod == "PUT") onWrite(output.toString("UTF-8"))
            return code
        }
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
    }

    private fun fixture(block: suspend (SessionVault, StatusBaselineStore) -> Unit) = runBlocking {
        val namespace = "status_sync_account_" + System.nanoTime()
        val vault = SessionVault(context, namespace)
        val file = File(context.noBackupFilesDir, "$namespace.json")
        val store = StatusBaselineStore(file)
        try {
            vault.save(AccountSession("fixture-session", AccountProfile(42, "Test"), System.currentTimeMillis()))
            store.save(StatusBaseline(42, mapOf("1" to WatchStatus.WATCHING)))
            block(vault, store)
        } finally {
            vault.clear()
            store.clear()
            context.deleteSharedPreferences(namespace)
        }
    }

    @Test fun verifiedAccountWritesAndConfirmsStatusUsingRealApiClient() = fixture { vault, store ->
        var local = LibraryState().save(anime, WatchStatus.COMPLETED).progress("1", 12)
        var href = "watch_now"
        var writes = 0
        var reads = 0
        val api = YummyApi("fixture-app", null) { uri ->
            when (uri.path) {
                "/profile" -> Reply(uri.toURL(), 200, """{"response":{"id":42,"nickname":"Test"}}""")
                "/users/42/lists" -> {
                    reads++
                    Reply(uri.toURL(), 200, """{"response":[{"anime_id":1,"title":"One","user":{"list":{"list":{"href":"$href"}}}}]}""")
                }
                "/anime/1/list" -> Reply(uri.toURL(), 200, """{"response":{"success":true,"list":{"id":2}}}""") { body ->
                    assertEquals("""{"list":2}""", body)
                    assertEquals(WatchStatus.COMPLETED, store.load(42)?.pendingWrites?.get("1"))
                    writes++
                    href = "watched"
                }
                else -> error("Unexpected endpoint")
            }
        }
        val result = checkNotNull(syncStoredStatuses(api, vault, store, { local }, { local = it; true }))
        assertEquals(1, result.uploaded)
        assertEquals(3, reads)
        assertEquals(1, writes)
        assertEquals(12, local.entries.single().watched)
        assertEquals(StatusBaseline(42, mapOf("1" to WatchStatus.COMPLETED)), store.load(42))
    }

    @Test fun changedAccountClearsSessionAndBaselineWithoutWrites() = fixture { vault, store ->
        val local = LibraryState().save(anime, WatchStatus.COMPLETED)
        val api = YummyApi("fixture-app", null) { uri ->
            assertEquals("/profile", uri.path)
            Reply(uri.toURL(), 200, """{"response":{"id":43,"nickname":"Other"}}""")
        }
        try {
            syncStoredStatuses(api, vault, store, { local }, { error("Unexpected local save") })
            fail("Changed identity accepted")
        } catch (_: AccountIdentityException) {}
        assertNull(vault.load())
        assertNull(store.load(42))
    }

    @Test fun temporaryFailurePreservesSessionAndBaseline() = fixture { vault, store ->
        val original = store.load(42)
        val local = LibraryState().save(anime, WatchStatus.COMPLETED)
        val api = YummyApi("fixture-app", null) { uri -> Reply(uri.toURL(), 503, "") }
        try {
            syncStoredStatuses(api, vault, store, { local }, { error("Unexpected local save") })
            fail("Expected HTTP failure")
        } catch (e: ApiFailure) { assertEquals(503, e.status) }
        assertEquals(original, store.load(42))
        assertEquals(42L, vault.load()?.profile?.id)
    }

    @Test fun signOutRemovesBaselineAndPreventsFurtherRequests() = fixture { vault, store ->
        withAccountOperation { clearAccountSession(vault, store) }
        assertNull(vault.load())
        assertNull(store.load(42))
        val api = YummyApi("fixture-app", null) { error("Signed-out request") }
        assertNull(syncStoredStatuses(api, vault, store, { LibraryState() }, { error("Unexpected local save") }))
    }
}
