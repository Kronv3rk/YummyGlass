package dev.yummyglass.app

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.StatFs
import androidx.core.net.toUri
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import java.io.File
import java.util.concurrent.Executor

@UnstableApi
internal object OfflineMedia {
    private var cache: SimpleCache? = null
    private var manager: DownloadManager? = null
    private const val PREFS = "media_preferences"

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun wifiOnly(context: Context) = preferences(context).getBoolean("unmetered", true)

    fun setWifiOnly(context: Context, enabled: Boolean) {
        preferences(context).edit { putBoolean("unmetered", enabled) }
        DownloadService.sendSetRequirements(context, YummyDownloadService::class.java,
            requirements(enabled), false)
    }

    private fun requirements(unmetered: Boolean) =
        Requirements(if (unmetered) Requirements.NETWORK_UNMETERED else Requirements.NETWORK)

    fun httpFactory() = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(12_000).setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(false)

    fun manager(context: Context): DownloadManager {
        manager?.let { return it }
        val app = context.applicationContext
        val database = StandaloneDatabaseProvider(app)
        val newCache = SimpleCache(File(app.noBackupFilesDir, "offline_media"),
            NoOpCacheEvictor(), database)
        cache = newCache
        return DownloadManager(app, database, newCache, httpFactory(), Executor { it.run() }).also {
            it.maxParallelDownloads = 2
            it.requirements = requirements(wifiOnly(app))
            manager = it
        }
    }

    fun cachedFactory(context: Context, offlineOnly: Boolean): CacheDataSource.Factory {
        manager(context)
        return CacheDataSource.Factory()
            .setCache(checkNotNull(cache))
            .setUpstreamDataSourceFactory(if (offlineOnly) null else httpFactory())
            .setCacheWriteDataSinkFactory(null)
    }

    fun item(asset: PlaybackAsset): MediaItem = MediaItem.Builder()
        .setMediaId(asset.id).setUri(asset.url)
        .setMimeType(when (asset.kind) {
            StreamKind.PROGRESSIVE -> MimeTypes.VIDEO_MP4
            StreamKind.HLS -> MimeTypes.APPLICATION_M3U8
            StreamKind.DASH -> MimeTypes.APPLICATION_MPD
        }).build()

    fun usableBytes(context: Context): Long = StatFs(context.noBackupFilesDir.absolutePath).availableBytes

    fun enqueue(context: Context, asset: PlaybackAsset) {
        require(asset.canDownload && PlaybackCatalog.find(asset.id) == asset)
        check(hasDownloadSpace(usableBytes(context))) { "Insufficient free space" }
        val request = DownloadRequest.Builder(asset.id, asset.url.toUri())
            .setMimeType(MimeTypes.VIDEO_MP4).build()
        DownloadService.sendAddDownload(context, YummyDownloadService::class.java, request, true)
    }

    fun stop(context: Context, id: String, paused: Boolean) {
        DownloadService.sendSetStopReason(context, YummyDownloadService::class.java,
            id, if (paused) 1 else Download.STOP_REASON_NONE, !paused)
    }

    fun remove(context: Context, id: String) {
        DownloadService.sendRemoveDownload(context, YummyDownloadService::class.java, id, false)
    }

    fun savePosition(context: Context, id: String, position: Long, duration: Long) {
        preferences(context).edit { putLong("position:" + id, resumePosition(position, duration)) }
    }

    fun position(context: Context, id: String) = preferences(context).getLong("position:" + id, 0)
}

@UnstableApi
class YummyDownloadService : DownloadService(
    1001, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    "media_downloads", R.string.download_channel_name, 0
) {
    override fun getDownloadManager(): DownloadManager = OfflineMedia.manager(this)
    override fun getScheduler(): Scheduler = PlatformScheduler(this, DOWNLOAD_RESTART_JOB_ID)
    override fun getForegroundNotification(downloads: List<Download>, notMetRequirements: Int): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return DownloadNotificationHelper(this, "media_downloads").buildProgressNotification(
            this, android.R.drawable.stat_sys_download, open, null, downloads, notMetRequirements)
    }

    private companion object {
        const val DOWNLOAD_RESTART_JOB_ID = 1002
    }
}
