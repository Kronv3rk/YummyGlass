package dev.yummyglass.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ApiTransportTest {
    private class Reply(url: URL, private val code: Int, private val payload: String) : HttpURLConnection(url) {
        val sent = ByteArrayOutputStream()
        var closed = false
        override fun connect() {}
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getInputStream() = ByteArrayInputStream(payload.toByteArray(Charsets.UTF_8))
        override fun getOutputStream() = sent
    }

    private val requests = mutableListOf<Reply>()
    private val replies = ArrayDeque<Pair<Int, String>>()
    private fun api(cache: ResponseCache? = null) = YummyApi("fixture-app", cache) { uri ->
        val (status, body) = replies.removeFirst()
        Reply(uri.toURL(), status, body).also { requests.add(it) }
    }
    private fun reply(body: String, status: Int = 200) { replies.add(status to body) }
    private fun anime(id: Int) = """{"response":{"anime_id":$id,"title":"Test"}}"""

    @Test fun catalogUsesOfficialOriginAndPublicHeaders() = runBlocking {
        reply("""{"response":[{"anime_id":42,"title":"Test"}]}""")
        val result = api().catalog("a&b", 30)
        assertEquals("42", result.value.items.single().id)
        val request = requests.single()
        assertEquals("https://api.yani.tv/search?q=a%26b&limit=30&offset=30", request.url.toString())
        assertEquals("GET", request.requestMethod)
        assertEquals("fixture-app", request.getRequestProperty("X-Application"))
        assertEquals("ru", request.getRequestProperty("Lang"))
        assertEquals("application/json", request.getRequestProperty("Accept"))
        assertNull(request.getRequestProperty("Authorization"))
        assertFalse(request.instanceFollowRedirects)
        assertTrue(request.closed)
    }

    @Test fun redirectIsRejectedWithoutSecondRequest() = runBlocking {
        reply("", 302)
        try { api().detail("42"); fail("Redirect accepted") }
        catch (e: ApiFailure) { assertEquals(302, e.status) }
        assertEquals(1, requests.size)
        assertTrue(requests.single().closed)
    }

    @Test fun invalidIdDoesNotReachTransport() = runBlocking {
        try { api().detail("../profile"); fail("Invalid ID accepted") }
        catch (_: IllegalArgumentException) {}
        assertTrue(requests.isEmpty())
    }

    @Test fun mismatchedDetailIdIsRejectedAndNotCached() = runBlocking {
        val cache = MemoryResponseCache()
        reply(anime(43))
        try { api(cache).detail("42"); fail("Wrong detail ID accepted") }
        catch (_: IllegalArgumentException) {}
        assertNull(cache.get("https://api.yani.tv/anime/42"))
    }

    @Test fun rateLimitDoesNotCreateEmptyEpisodeList() = runBlocking {
        reply("", 420)
        try { api().episodes("42"); fail("Rate limit accepted") }
        catch (e: ApiFailure) { assertEquals(420, e.status) }
        assertTrue(requests.single().closed)
    }

    @Test fun oversizedResponseIsRejectedAndConnectionClosed() = runBlocking {
        reply("x".repeat(4 * 1024 * 1024 + 1))
        try { api().detail("42"); fail("Oversized response accepted") }
        catch (_: IllegalArgumentException) {}
        assertTrue(requests.single().closed)
    }

    @Test fun loginUsesPostAndKeepsUserTokenOutOfPublicRequests() = runBlocking {
        reply("""{"response":{"success":true,"token":"fixture-session"}}""")
        reply("""{"response":{"id":42,"nickname":"Test"}}""")
        reply(anime(42))
        val client = api()
        val session = client.login("test@example.invalid", "synthetic-password")
        assertEquals(42L, session.profile.id)
        client.detail("42")
        assertEquals("POST", requests[0].requestMethod)
        assertEquals("application/json; charset=utf-8", requests[0].getRequestProperty("Content-Type"))
        assertTrue(requests[0].sent.toString("UTF-8").contains("synthetic-password"))
        assertNull(requests[0].getRequestProperty("Authorization"))
        assertEquals("Bearer fixture-session", requests[1].getRequestProperty("Authorization"))
        assertNull(requests[2].getRequestProperty("Authorization"))
        assertTrue(requests.all { it.closed })
    }

    @Test fun unauthorizedDoesNotFallBackToCachedDetail() = runBlocking {
        val cache = MemoryResponseCache()
        reply(anime(42))
        val client = api(cache)
        client.detail("42")
        reply("", 401)
        try { client.detail("42", force = true); fail("Unauthorized accepted") }
        catch (e: ApiFailure) { assertEquals(401, e.status) }
        assertEquals(2, requests.size)
    }

    @Test fun temporaryFailureReturnsExplicitStaleDetail() = runBlocking {
        val cache = MemoryResponseCache()
        reply(anime(42))
        val client = api(cache)
        client.detail("42")
        reply("", 503)
        val result = client.detail("42", force = true)
        assertEquals("42", result.value.id)
        assertTrue(result.stale)
        assertTrue(result.fromCache)
    }

    @Test fun episodeResponseUsesDocumentedEndpoint() = runBlocking {
        reply("""{"response":[{"video_id":9,"number":"1","index":1,"iframe_url":"https://player.example/9","data":{"dubbing":"Studio","player":"Provider"}}]}""")
        val episode = api().episodes("42").single()
        assertEquals("1", episode.number)
        assertEquals("Studio", episode.sources.single().dubbing)
        assertEquals("https://api.yani.tv/anime/42/videos", requests.single().url.toString())
        assertNull(playableAsset(episode.sources.single()))
    }

    @Test fun feedUsesOfficialEndpointWithoutUserAuthorizationOrDiskCache() = runBlocking {
        val cache = MemoryResponseCache()
        reply("""{"response":{"new_videos":[{"video_id":17,"anime_id":42,"title":"Test","ep_title":"2"}]}}""")
        val item = api(cache).recentVideos().single()
        assertEquals(17L, item.id)
        assertEquals("2", item.episode)
        val request = requests.single()
        assertEquals("https://api.yani.tv/feed", request.url.toString())
        assertEquals("GET", request.requestMethod)
        assertNull(request.getRequestProperty("Authorization"))
        assertNull(cache.get("https://api.yani.tv/feed"))
        assertTrue(request.closed)
    }


    private val session = AccountSession("fixture-session", AccountProfile(42, "Test"), 1000)
    private fun profile(id: Int = 42) = """{"response":{"id":$id,"nickname":"Test"}}"""
    private fun serverList(href: String) = """{"response":[{"anime_id":1,"title":"Test","user":{"list":{"list":{"href":"$href"}}}}]}"""
    private fun candidate() = StatusCandidate(LibraryEntry(Anime("1", "Test"), WatchStatus.COMPLETED), WatchStatus.WATCHING)

    @Test fun libraryImportReadsVerifiedProfileBeforeLists() = runBlocking {
        reply(profile())
        reply(serverList("watch_now"))
        val result = api().serverLibrary(session)
        assertEquals(WatchStatus.WATCHING, result.single().status)
        assertEquals(listOf("/profile", "/users/42/lists"), requests.map { it.url.path })
        assertTrue(requests.all { it.getRequestProperty("Authorization") == "Bearer fixture-session" && it.closed })
    }

    @Test fun changedAccountPreventsLibraryImport() = runBlocking {
        reply(profile(43))
        reply(serverList("watch_now"))
        try { api().serverLibrary(session); fail("Wrong account accepted for import") }
        catch (_: IllegalArgumentException) {}
        assertEquals(listOf("/profile"), requests.map { it.url.path })
    }

    @Test fun revokedSessionCannotReadPublicLibraryForImport() = runBlocking {
        reply("", 401)
        reply(serverList("watch_now"))
        try { api().serverLibrary(session); fail("Revoked session accepted") }
        catch (e: ApiFailure) { assertEquals(401, e.status) }
        assertEquals(listOf("/profile"), requests.map { it.url.path })
    }

    @Test fun confirmedStatusUsesProfileAndFreshListBeforePut() = runBlocking {
        reply(profile())
        reply(serverList("watch_now"))
        reply("""{"response":{"success":true,"list":{"id":2}}}""")
        api().updateStatus(session, candidate())
        assertEquals(listOf("GET","GET","PUT"), requests.map { it.requestMethod })
        assertEquals(listOf("/profile","/users/42/lists","/anime/1/list"), requests.map { it.url.path })
        assertEquals("""{"list":2}""", requests.last().sent.toString("UTF-8"))
        assertTrue(requests.all { it.getRequestProperty("Authorization") == "Bearer fixture-session" && it.closed })
    }

    @Test fun conflictingServerStatusPreventsPut() = runBlocking {
        reply(profile())
        reply(serverList("postpone"))
        try { api().updateStatus(session, candidate()); fail("Stale status accepted") }
        catch (_: StaleStatusException) {}
        assertEquals(listOf("GET","GET"), requests.map { it.requestMethod })
    }

    @Test fun wrongAccountPreventsListAndPut() = runBlocking {
        reply(profile(43))
        try { api().updateStatus(session, candidate()); fail("Wrong profile accepted") }
        catch (_: IllegalArgumentException) {}
        assertEquals(listOf("/profile"), requests.map { it.url.path })
    }

    @Test fun refreshRejectsChangedAccount() = runBlocking {
        reply("""{"response":{"token":"fixture-renewed"}}""")
        reply(profile(43))
        try { api().refresh(session); fail("Wrong profile accepted") }
        catch (_: IllegalArgumentException) {}
        assertEquals("Bearer fixture-session", requests[0].getRequestProperty("Authorization"))
        assertEquals("Bearer fixture-renewed", requests[1].getRequestProperty("Authorization"))
    }

    @Test fun captchaStopsLoginWithoutRetryOrProfileRequest() = runBlocking {
        reply("", 420)
        try { api().login("test@example.invalid", "synthetic-password"); fail("Captcha accepted") }
        catch (e: ApiFailure) { assertEquals(420, e.status) }
        assertEquals(1, requests.size)
        assertTrue(requests.single().closed)
    }

}
