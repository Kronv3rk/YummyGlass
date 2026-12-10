package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.KeyGenerator

class AccountTest {
    @Test fun loginBodyEscapesInputAndRequestsJson() {
        val raw = loginBody(" a@example.org ", "p\"word")
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject
        assertEquals(kotlinx.serialization.json.JsonPrimitive("a@example.org"), obj["login"])
        assertEquals(kotlinx.serialization.json.JsonPrimitive("p\"word"), obj["password"])
        assertEquals(kotlinx.serialization.json.JsonPrimitive(true), obj["need_json"])
    }
    @Test fun loginBodyAcceptsUsernameWithoutEmailAddress() {
        val raw = loginBody("  test_user  ", "fixture-password")
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject
        assertEquals(kotlinx.serialization.json.JsonPrimitive("test_user"), obj["login"])
    }

    @Test fun successfulLoginTokenIsParsed() {
        assertEquals("sample-token", parseLogin("""{"response":{"success":true,"token":"sample-token"}}"""))
    }
    @Test fun unsuccessfulLoginIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { parseLogin("""{"response":{"success":false,"token":"sample-token"}}""") }
    }
    @Test fun headerInjectionIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { userAuthorization("abc\r\nInjected: yes") }
        assertEquals("Bearer sample-token", userAuthorization("sample-token"))
    }
    @Test fun profileRequiresPositiveIdAndNickname() {
        assertEquals(AccountProfile(42, "Demo"), parseProfile("""{"response":{"id":42,"nickname":"Demo"}}"""))
        assertThrows(IllegalArgumentException::class.java) { parseProfile("""{"response":{"id":0,"nickname":"Demo"}}""") }
    }
    @Test fun serverListsMapDocumentedAliasesAndRetainFavoritesSeparately() {
        val rows = parseServerLibrary("""{"response":[
            {"anime_id":1,"title":"First","user":{"list":{"is_fav":true,"list":{"href":"watch_now","id":0}}}},
            {"anime_id":2,"title":"Second","user":{"list":{"list":{"href":"will","id":1}}}},
            {"anime_id":3,"title":"Favorite","user":{"list":{"is_fav":true}}}
        ]}""")
        assertEquals(WatchStatus.WATCHING, rows[0].status)
        assertTrue(rows[0].favorite)
        assertEquals(WatchStatus.PLANNED, rows[1].status)
        assertNull(rows[2].status)
        assertTrue(rows[2].favorite)
    }
    @Test fun importRetainsLocalProgressStatusAndRecent() {
        val a = Anime("1", "Local", episodes=12)
        val state = LibraryState().save(a, WatchStatus.WATCHING).progress("1", 5).opened(a)
        val remote = listOf(ServerLibraryEntry(a, WatchStatus.COMPLETED, false),
            ServerLibraryEntry(Anime("2","Remote"), WatchStatus.PLANNED, false),
            ServerLibraryEntry(Anime("3","Favorite"), null, true))
        val preview = previewImport(state, remote)
        assertEquals(1, preview.conflicts)
        assertEquals(1, preview.added)
        assertEquals(WatchStatus.WATCHING, preview.result.entries.first { it.anime.id == "1" }.status)
        assertEquals(5, preview.result.entries.first { it.anime.id == "1" }.watched)
        assertEquals(state.recent, preview.result.recent)
        assertEquals(2, preview.result.entries.size)
    }
    @Test fun refreshTokenResponseAndDueDate() {
        assertEquals("new-token", parseRefresh("""{"response":{"token":"new-token"}}"""))
        assertFalse(refreshDue(1000, 1001))
        assertTrue(refreshDue(1000, 1000 + 172800000))
    }
    @Test fun encryptedSessionRoundTripAndTamperDetection() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val session = AccountSession("sample-token", AccountProfile(42, "Demo"), 1000)
        val bytes = sealSession(session, key)
        assertEquals(session, unsealSession(bytes, key))
        assertFalse(bytes.contentEquals(sealSession(session, key)))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertThrows(Exception::class.java) { unsealSession(bytes, key) }
    }
    @Test fun sessionToStringDoesNotRevealToken() {
        assertFalse(AccountSession("sample-token", AccountProfile(42,"Demo"), 1000).toString().contains("sample-token"))
    }

    @Test fun conflictingDuplicateServerStatusIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            parseServerLibrary("""{"response":[
                {"anime_id":1,"title":"Test","user":{"list":{"list":{"href":"watch_now","id":0}}}},
                {"anime_id":1,"title":"Test","user":{"list":{"list":{"href":"watched","id":2}}}}
            ]}""")
        }
    }

    @Test fun identicalDuplicateServerRowsAreDeduplicated() {
        val row = """{"anime_id":1,"title":"Test","user":{"list":{"list":{"href":"watch_now","id":0}}}}"""
        assertEquals(1, parseServerLibrary("""{"response":[$row,$row]}""").size)
    }

}
