package dev.yummyglass.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LibraryMigrationTest {
    @Test fun legacyStateMigratesAndSubsequentWritesPersist() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "library_test_" + System.nanoTime()
        val prefs = context.getSharedPreferences(name, 0)
        val file = File(context.noBackupFilesDir, "$name.json")
        val item = Anime("1", "Test", episodes = 12)
        val state = LibraryState().save(item, WatchStatus.WATCHING).progress("1", 3)
        try {
            assertTrue(prefs.edit().putString("library", encodeLibrary(state)).commit())
            val store = LibraryStore(context, true, name)
            assertEquals(state, store.load())
            assertTrue(file.exists())
            val next = state.progress("1", 4)
            assertTrue(store.save(next))
            assertEquals(next, LibraryStore(context, true, name).load())
            assertEquals(state, decodeLibrary(prefs.getString("library", null)!!))
        } finally {
            android.util.AtomicFile(file).delete()
            context.deleteSharedPreferences(name)
        }
    }

    @Test fun unchangedSnapshotDoesNotRewriteFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "library_test_" + System.nanoTime()
        val file = File(context.noBackupFilesDir, "$name.json")
        val store = LibraryStore(context, true, name)
        val state = LibraryState().save(Anime("7", "Test"), WatchStatus.WATCHING)
        try {
            assertTrue(store.save(state))
            assertTrue(file.setLastModified(1000000000L))
            val timestamp = file.lastModified()
            assertTrue(store.save(state.copy()))
            assertEquals(timestamp, file.lastModified())
            assertEquals(state, LibraryStore(context, true, name).load())
        } finally {
            android.util.AtomicFile(file).delete()
            context.deleteSharedPreferences(name)
        }
    }

    @Test fun malformedLegacyDataIsNotSilentlyOverwritten() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "library_test_" + System.nanoTime()
        val prefs = context.getSharedPreferences(name, 0)
        val file = File(context.noBackupFilesDir, "$name.json")
        try {
            prefs.edit().putString("library", "invalid").commit()
            val store = LibraryStore(context, true, name)
            assertThrows(Exception::class.java) { store.load() }
            assertFalse(store.save(LibraryState()))
            assertFalse(file.exists())
            assertEquals("invalid", prefs.getString("library", null))
        } finally {
            android.util.AtomicFile(file).delete()
            context.deleteSharedPreferences(name)
        }
    }
}
