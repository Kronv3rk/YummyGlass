package dev.yummyglass.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StatusBaselineStoreInstrumentedTest {
    @Test fun baselinePersistsAcrossInstancesButNotAcrossAccountSwitches() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.noBackupFilesDir, "status-baseline-test-" + System.nanoTime())
        val file = File(directory, "baseline.json")
        try {
            val store = StatusBaselineStore(file)
            assertNull(store.load(42))
            val original = StatusBaseline(42, mapOf("1" to WatchStatus.WATCHING))
            store.save(original)
            assertEquals(original, StatusBaselineStore(file).load(42))
            assertNull(StatusBaselineStore(file).load(43))
            val replacement = StatusBaseline(43, mapOf("2" to WatchStatus.PLANNED))
            store.save(replacement)
            assertNull(StatusBaselineStore(file).load(42))
            assertEquals(replacement, StatusBaselineStore(file).load(43))
            store.clear()
            assertNull(StatusBaselineStore(file).load(43))
        } finally { directory.deleteRecursively() }
    }

    @Test fun malformedStoredBaselineFailsClosed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.noBackupFilesDir, "status-baseline-corrupt-" + System.nanoTime())
        val file = File(directory, "baseline.json")
        try {
            assertTrue(directory.mkdirs())
            file.writeText("{}")
            assertThrows(IllegalArgumentException::class.java) {
                StatusBaselineStore(file).load(42)
            }
        } finally { directory.deleteRecursively() }
    }
}
