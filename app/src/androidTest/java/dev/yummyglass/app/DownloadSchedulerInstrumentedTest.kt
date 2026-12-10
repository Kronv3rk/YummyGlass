package dev.yummyglass.app

import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class DownloadSchedulerInstrumentedTest {
    @Test fun downloadServiceHandlesTheRestartAction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent("androidx.media3.exoplayer.downloadService.action.RESTART")
            .setPackage(context.packageName)
            .addCategory(Intent.CATEGORY_DEFAULT)
        val resolved = context.packageManager.queryIntentServices(intent, PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue(resolved.any { it.serviceInfo.name == YummyDownloadService::class.java.name })
    }

    @Test fun restartJobIsPersistedAndUsesTheRegisteredService() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val jobId = 76311
        val scheduler = PlatformScheduler(context, jobId)
        val jobs = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        try {
            assertTrue(scheduler.schedule(Requirements(Requirements.NETWORK_UNMETERED or Requirements.DEVICE_IDLE), context.packageName,
                "androidx.media3.exoplayer.downloadService.action.RESTART"))
            val job = jobs.getPendingJob(jobId)
            assertNotNull(job)
            assertTrue(job!!.isPersisted)
            assertEquals(ComponentName(context, PlatformScheduler.PlatformSchedulerService::class.java), job.service)
            assertEquals(android.app.job.JobInfo.NETWORK_TYPE_UNMETERED, job.networkType)
        } finally {
            scheduler.cancel()
        }
    }
}
