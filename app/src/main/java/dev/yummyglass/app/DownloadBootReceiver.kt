package dev.yummyglass.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Requirements

@UnstableApi
class DownloadBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                val index = DefaultDownloadIndex(StandaloneDatabaseProvider(app))
                val hasPending = index.getDownloads(Download.STATE_QUEUED, Download.STATE_DOWNLOADING,
                    Download.STATE_REMOVING, Download.STATE_RESTARTING).use { it.moveToNext() }
                if (hasPending) {
                    val network = if (OfflineMedia.wifiOnly(app)) Requirements.NETWORK_UNMETERED else Requirements.NETWORK
                    val scheduled = PlatformScheduler(app, BOOT_RECOVERY_JOB_ID).schedule(
                        Requirements(network), app.packageName, RESTART_ACTION)
                    if (!scheduled) Log.w(TAG, "Could not schedule download recovery")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not inspect downloads after restart", e)
            } finally {
                pending.finish()
            }
        }.start()
    }

    private companion object {
        const val TAG = "DownloadBootReceiver"
        const val BOOT_RECOVERY_JOB_ID = 1003
        const val RESTART_ACTION = "androidx.media3.exoplayer.downloadService.action.RESTART"
    }
}
