package dev.yummyglass.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionVaultInstrumentedTest {
    @Test fun encryptedStoragePersistsAcrossInstancesAndClears() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "instrumentation_session_" + System.nanoTime()
        val vault = SessionVault(context, namespace)
        try {
            assertNull(vault.load())
            val session = AccountSession("synthetic-session-for-test", AccountProfile(123, "Test"), 1000)
            vault.save(session)
            assertEquals(session, SessionVault(context, namespace).load())
            val stored = context.getSharedPreferences(namespace, 0).getString("sealed", null)
            assertNotNull(stored)
            assertFalse(stored!!.contains(session.token))
            vault.clear()
            assertNull(SessionVault(context, namespace).load())
        } finally {
            vault.clear()
            context.deleteSharedPreferences(namespace)
        }
    }

    @Test fun concurrentReadAndClearAcrossInstancesNeverExposeInvalidatedKey() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "instrumentation_session_race_" + System.nanoTime()
        val writer = SessionVault(context, namespace)
        val reader = SessionVault(context, namespace)
        val session = AccountSession("synthetic-race-session", AccountProfile(124, "Test"), 1000)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            repeat(32) {
                writer.save(session)
                val start = java.util.concurrent.CountDownLatch(1)
                val read = executor.submit<AccountSession?> {
                    start.await()
                    reader.load()
                }
                val clear = executor.submit {
                    start.await()
                    writer.clear()
                }
                start.countDown()
                val observed = try { read.get(10, java.util.concurrent.TimeUnit.SECONDS) } finally { clear.get(10, java.util.concurrent.TimeUnit.SECONDS) }
                assertTrue(observed == null || observed == session)
                assertNull(reader.load())
            }
            writer.save(session)
            assertEquals(session, reader.load())
        } finally {
            executor.shutdownNow()
            writer.clear()
            context.deleteSharedPreferences(namespace)
        }
    }
}
