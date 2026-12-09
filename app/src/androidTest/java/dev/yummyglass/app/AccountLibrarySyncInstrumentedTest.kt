package dev.yummyglass.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class AccountLibrarySyncInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private class Reply(url: URL, private val code: Int, private val body: String) : HttpURLConnection(url) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
    }

    private fun fixture(block: suspend (SessionVault) -> Unit) = runBlocking {
        val namespace = "startup_sync_fixture_" + System.nanoTime()
        val vault = SessionVault(context, namespace)
        try {
            block(vault)
        } finally {
            vault.clear()
            context.deleteSharedPreferences(namespace)
        }
    }

    private fun session(refreshedAt: Long = System.currentTimeMillis()) =
        AccountSession("fixture-session", AccountProfile(42, "Test account"), refreshedAt)

    @Test fun startupWithNoSessionMakesNoRequests() = fixture { vault ->
        val api = YummyApi("fixture-app", null) { error("Signed-out startup requested an account endpoint") }
        assertNull(readStoredLibrary(api, vault))
    }

    @Test fun startupRefreshesExpiredSessionAndReadsVerifiedLibrary() = fixture { vault ->
        vault.save(session(0))
        val paths = mutableListOf<String>()
        val api = YummyApi("fixture-app", null) { uri ->
            paths += uri.path
            when (uri.path) {
                "/profile/token" -> Reply(uri.toURL(), 200, """{"response":{"token":"fixture-renewed"}}""")
                "/profile" -> Reply(uri.toURL(), 200, """{"response":{"id":42,"nickname":"Test account"}}""")
                "/users/42/lists" -> Reply(uri.toURL(), 200, """{"response":[{"anime_id":2,"title":"Remote","user":{"list":{"list":{"href":"will"}}}}]}""")
                else -> error("Unexpected request")
            }
        }
        val rows = checkNotNull(readStoredLibrary(api, vault))
        assertEquals(listOf("/profile/token", "/profile", "/profile", "/users/42/lists"), paths)
        assertEquals(WatchStatus.PLANNED, rows.single().status)
        assertEquals("fixture-renewed", vault.load()?.token)
    }

    @Test fun startupWithChangedIdentityClearsSessionWithoutReadingLists() = fixture { vault ->
        vault.save(session())
        val api = YummyApi("fixture-app", null) { uri ->
            assertEquals("/profile", uri.path)
            Reply(uri.toURL(), 200, """{"response":{"id":43,"nickname":"Other account"}}""")
        }
        try {
            readStoredLibrary(api, vault)
            fail("Changed identity accepted")
        } catch (_: AccountIdentityException) {}
        assertNull(vault.load())
    }

    @Test fun startupTemporaryFailureRetainsSession() = fixture { vault ->
        val original = session()
        vault.save(original)
        val api = YummyApi("fixture-app", null) { uri -> Reply(uri.toURL(), 503, "") }
        try {
            readStoredLibrary(api, vault)
            fail("Temporary failure accepted")
        } catch (e: ApiFailure) { assertEquals(503, e.status) }
        assertEquals(original, vault.load())
    }

    @Test fun startupUnauthorizedClearsSession() = fixture { vault ->
        vault.save(session())
        val api = YummyApi("fixture-app", null) { uri ->
            assertEquals("/profile", uri.path)
            Reply(uri.toURL(), 401, "")
        }
        try {
            readStoredLibrary(api, vault)
            fail("Revoked session accepted")
        } catch (e: ApiFailure) { assertEquals(401, e.status) }
        assertNull(vault.load())
    }
}
