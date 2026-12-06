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
}
