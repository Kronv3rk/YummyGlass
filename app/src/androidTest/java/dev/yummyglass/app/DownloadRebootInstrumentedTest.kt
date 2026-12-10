package dev.yummyglass.app

import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest

@UnstableApi
@RunWith(AndroidJUnit4::class)
@RequiresExternalSetup
@ManualInstrumentedTest
class DownloadRebootInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scheduler get() = PlatformScheduler(context, JOB_ID)
    private val jobs get() = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler

    private fun phase(name: String) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("schedulerRebootPhase") == name)
    }

    @Test fun scheduleBeforeReboot() {
        phase("before")
        scheduler.cancel()
        assertTrue(scheduler.schedule(Requirements(Requirements.NETWORK_UNMETERED or Requirements.DEVICE_IDLE),
            context.packageName, "androidx.media3.exoplayer.downloadService.action.RESTART"))
        assertTrue(checkNotNull(jobs.getPendingJob(JOB_ID)).isPersisted)
    }

    @Test fun checkAfterReboot() {
        phase("after")
        try {
            val job = checkNotNull(jobs.getPendingJob(JOB_ID)) { "Scheduled job was lost after reboot" }
            assertTrue(job.isPersisted)
            assertEquals(ComponentName(context, PlatformScheduler.PlatformSchedulerService::class.java), job.service)
        } finally {
            scheduler.cancel()
        }
    }

    @Test fun startTransferBeforeReboot() {
        phase("transfer-before")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val asset = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        val index = DefaultDownloadIndex(StandaloneDatabaseProvider(context))
        check(index.getDownload(asset.id) == null) { "Test download already exists" }
        lateinit var manager: DownloadManager
        instrumentation.runOnMainSync {
            manager = OfflineMedia.manager(context)
            OfflineMedia.enqueue(context, asset)
        }
        val deadline = SystemClock.uptimeMillis() + 90_000
        var partial: Download? = null
        while (SystemClock.uptimeMillis() < deadline) {
            var current: Download? = null
            instrumentation.runOnMainSync { current = manager.currentDownloads.firstOrNull { it.request.id == asset.id } }
            val observed = current
            check(observed?.state != Download.STATE_COMPLETED) { "Download completed before interruption" }
            check(observed?.state != Download.STATE_FAILED) { "Download failed before interruption" }
            if (observed != null && observed.state == Download.STATE_DOWNLOADING && observed.bytesDownloaded > 131_072) {
                partial = observed
                break
            }
            SystemClock.sleep(10)
        }
        val bytes = checkNotNull(partial) { "Download did not reach a partial state" }.bytesDownloaded
        assertTrue(context.getSharedPreferences("reboot_transfer_test", Context.MODE_PRIVATE)
            .edit().putLong("before", bytes).commit())
        println("Partial download before reboot: $bytes bytes")
    }

    @Test fun checkTransferAfterReboot() {
        phase("transfer-after")
        val asset = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        val before = context.getSharedPreferences("reboot_transfer_test", Context.MODE_PRIVATE).getLong("before", -1)
        check(before > 0) { "Missing progress from before reboot" }
        val index = DefaultDownloadIndex(StandaloneDatabaseProvider(context))
        val deadline = SystemClock.uptimeMillis() + 90_000
        var latest: Download? = null
        while (SystemClock.uptimeMillis() < deadline) {
            latest = index.getDownload(asset.id)
            if (latest?.state == Download.STATE_COMPLETED) break
            check(latest?.state != Download.STATE_FAILED) { "Download failed after reboot" }
            SystemClock.sleep(1_000)
        }
        val result = checkNotNull(latest) { "Download disappeared after reboot" }
        println("Download after reboot: state=${result.state} bytes=${result.bytesDownloaded}; before=$before")
        assertEquals("Download did not resume and finish after reboot", Download.STATE_COMPLETED, result.state)
        assertTrue("Download lost previous progress", result.bytesDownloaded > before)
    }

    @Test fun pauseTransferBeforeReboot() {
        phase("paused-before")
        val asset = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        val index = DefaultDownloadIndex(StandaloneDatabaseProvider(context))
        check(index.getDownload(asset.id) == null) { "Test download already exists" }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            OfflineMedia.enqueue(context, asset)
            OfflineMedia.stop(context, asset.id, true)
        }
        val deadline = SystemClock.uptimeMillis() + 30_000
        var state: Download? = null
        while (SystemClock.uptimeMillis() < deadline) {
            state = index.getDownload(asset.id)
            if (state?.state == Download.STATE_STOPPED) break
            check(state?.state != Download.STATE_COMPLETED) { "Download completed before it could be paused" }
            SystemClock.sleep(100)
        }
        assertEquals("Download was not paused", Download.STATE_STOPPED, checkNotNull(state).state)
    }

    @Test fun checkPausedAfterReboot() {
        phase("paused-after")
        val asset = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        val index = DefaultDownloadIndex(StandaloneDatabaseProvider(context))
        SystemClock.sleep(10_000)
        val state = checkNotNull(index.getDownload(asset.id)) { "Paused download disappeared" }
        assertEquals("Paused download resumed after reboot", Download.STATE_STOPPED, state.state)
        assertNotEquals("Stop reason was lost", Download.STOP_REASON_NONE, state.stopReason)
    }

    @Test fun resumePausedAfterReboot() {
        phase("paused-resume")
        val asset = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        val index = DefaultDownloadIndex(StandaloneDatabaseProvider(context))
        assertEquals(Download.STATE_STOPPED, checkNotNull(index.getDownload(asset.id)).state)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            instrumentation.runOnMainSync { OfflineMedia.stop(context, asset.id, false) }
            val deadline = SystemClock.uptimeMillis() + 60_000
            var state: Download? = null
            while (SystemClock.uptimeMillis() < deadline) {
                state = index.getDownload(asset.id)
                if (state?.state == Download.STATE_COMPLETED) break
                check(state?.state != Download.STATE_FAILED) { "Resumed download failed" }
                SystemClock.sleep(500)
            }
            assertEquals("Manually resumed download did not finish", Download.STATE_COMPLETED, checkNotNull(state).state)
        } finally {
            activity.finish()
        }
    }

    @Test fun verifyOfflineBytes() {
        phase("offline-verify")
        val asset = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        InstrumentationRegistry.getInstrumentation().runOnMainSync { OfflineMedia.manager(context) }
        val source = OfflineMedia.cachedFactory(context, true).createDataSource()
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            source.open(DataSpec.Builder().setUri(asset.url).build())
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count < 0) break
                digest.update(buffer, 0, count)
                total += count
            }
        } finally {
            source.close()
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(4_139_823L, total)
        assertEquals("521a78e22a4065814066d8a60d53b99472a80d6a8fb0908370df0410298b4b12", hash)
    }

    @Test fun recoverAfterWifiInterruption() {
        phase("network-loss")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun runShell(command: String): String =
            ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
                .bufferedReader().use { it.readText() }
        fun wifiEnabled() = runShell("cmd wifi status").contains("Wifi is enabled")
        check(wifiEnabled() && OfflineMedia.wifiOnly(context)) { "Expected Wi-Fi-only test setup" }
        val asset = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        val index = DefaultDownloadIndex(StandaloneDatabaseProvider(context))
        check(index.getDownload(asset.id) == null) { "Test download already exists" }
        lateinit var manager: DownloadManager
        var partialBytes = 0L
        try {
            instrumentation.runOnMainSync {
                manager = OfflineMedia.manager(context)
                OfflineMedia.enqueue(context, asset)
            }
            var deadline = SystemClock.uptimeMillis() + 60_000
            while (SystemClock.uptimeMillis() < deadline && partialBytes < 131_072) {
                var current: Download? = null
                instrumentation.runOnMainSync { current = manager.currentDownloads.firstOrNull { it.request.id == asset.id } }
                check(current?.state != Download.STATE_COMPLETED) { "Download completed before network interruption" }
                check(current?.state != Download.STATE_FAILED) { "Download failed before network interruption" }
                partialBytes = current?.bytesDownloaded ?: 0
                SystemClock.sleep(10)
            }
            check(partialBytes >= 131_072) { "Download did not start" }
            runShell("svc wifi disable")
            deadline = SystemClock.uptimeMillis() + 30_000
            var waiting = false
            while (SystemClock.uptimeMillis() < deadline && !waiting) {
                instrumentation.runOnMainSync { waiting = manager.isWaitingForRequirements }
                check(index.getDownload(asset.id)?.state != Download.STATE_COMPLETED) {
                    "Download completed before Wi-Fi disconnected"
                }
                SystemClock.sleep(100)
            }
            assertTrue("Download did not wait for an unmetered network", waiting)
        } finally {
            runShell("svc wifi enable")
            val deadline = SystemClock.uptimeMillis() + 30_000
            while (!wifiEnabled() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100)
            check(wifiEnabled()) { "Failed to restore emulator Wi-Fi" }
        }
        val deadline = SystemClock.uptimeMillis() + 90_000
        var result: Download? = null
        while (SystemClock.uptimeMillis() < deadline) {
            result = index.getDownload(asset.id)
            if (result?.state == Download.STATE_COMPLETED) break
            check(result?.state != Download.STATE_FAILED) { "Download failed after Wi-Fi returned" }
            SystemClock.sleep(500)
        }
        assertEquals("Download did not finish after Wi-Fi returned", Download.STATE_COMPLETED, checkNotNull(result).state)
        assertTrue(result.bytesDownloaded > partialBytes)
    }

    private companion object {
        const val JOB_ID = 76312
    }
}
