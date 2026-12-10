package dev.yummyglass.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class QueueStage { QUEUED, DOWNLOADING, STOPPED, COMPLETED, FAILED, REMOVING, RESTARTING, UNKNOWN }
internal enum class QueueAction { ADD, PAUSE, RESUME }
internal data class QueueItem(val asset: PlaybackAsset, val stage: QueueStage?)

internal fun queueTargets(items: List<QueueItem>, action: QueueAction): List<PlaybackAsset> =
    items.groupBy { it.asset.id }.values.mapNotNull { group ->
        val item = group.distinct().singleOrNull() ?: return@mapNotNull null
        val allowed = when (action) {
            QueueAction.ADD -> item.asset.canDownload && (item.stage == null || item.stage == QueueStage.FAILED)
            QueueAction.PAUSE -> item.stage in setOf(QueueStage.QUEUED, QueueStage.DOWNLOADING)
            QueueAction.RESUME -> item.asset.canDownload && item.stage == QueueStage.STOPPED
        }
        item.asset.takeIf { allowed }
    }

internal data class QueueDispatchResult(val sent: Int, val skipped: Int, val failed: Int)

internal suspend fun dispatchQueueActions(
    candidates: List<PlaybackAsset>,
    action: QueueAction,
    readStage: suspend (PlaybackAsset) -> QueueStage?,
    dispatch: (PlaybackAsset) -> Unit
): QueueDispatchResult {
    var sent = 0
    var skipped = 0
    var failed = 0
    for (group in candidates.groupBy { it.id }.values) {
        currentCoroutineContext().ensureActive()
        val asset = group.distinct().singleOrNull()
        if (asset == null) {
            skipped++
            continue
        }
        try {
            val stage = readStage(asset)
            currentCoroutineContext().ensureActive()
            if (queueTargets(listOf(QueueItem(asset, stage)), action).isEmpty()) skipped++
            else {
                dispatch(asset)
                sent++
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed++
        }
    }
    return QueueDispatchResult(sent, skipped, failed)
}

internal data class SeasonChoice(val provider: String, val dubbing: String, val quality: String)
internal data class SeasonPlan(val assets: List<PlaybackAsset>, val unavailable: List<String>)

internal fun planSeason(
    episodes: List<Episode>,
    choice: SeasonChoice,
    approvedAssets: Map<Long, PlaybackAsset>
): SeasonPlan {
    require(choice.provider.isNotBlank() && choice.dubbing.isNotBlank() && choice.quality.isNotBlank())
    val choices = episodes.groupBy { it.number }.map { (number, group) ->
        val asset = group.singleOrNull()?.sources.orEmpty()
            .filter { it.provider == choice.provider && it.dubbing == choice.dubbing }
            .mapNotNull { playableAsset(it, approvedAssets) }
            .filter { it.canDownload && it.quality == choice.quality }
            .distinct().singleOrNull()
        number to asset
    }
    val repeated = choices.mapNotNull { it.second?.id }.groupingBy { it }.eachCount()
    val eligible = choices.filter { (_, asset) -> asset != null && repeated[asset.id] == 1 }
    return SeasonPlan(eligible.map { checkNotNull(it.second) },
        choices.filterNot { it in eligible }.map { it.first })
}

internal const val DOWNLOAD_SPACE_RESERVE = 128L * 1024 * 1024
internal fun hasDownloadSpace(usableBytes: Long): Boolean = usableBytes >= DOWNLOAD_SPACE_RESERVE
