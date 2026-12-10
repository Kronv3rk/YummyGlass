package dev.yummyglass.app

import android.app.AlertDialog
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi

@UnstableApi
internal object PlayerTrackMenu {
    private data class Choice(val label: String, val group: Tracks.Group?, val index: Int, val disabled: Boolean = false)

    fun show(context: Context, player: Player) {
        val types = listOf(C.TRACK_TYPE_VIDEO to "Качество видео",
            C.TRACK_TYPE_AUDIO to "Звук", C.TRACK_TYPE_TEXT to "Субтитры")
        AlertDialog.Builder(context).setTitle("Дорожки")
            .setItems(types.map { it.second }.toTypedArray()) { _, which ->
                showType(context, player, types[which].first, types[which].second)
            }.setNegativeButton("Закрыть", null).show()
    }

    private fun showType(context: Context, player: Player, type: Int, title: String) {
        val groups = player.currentTracks.groups.filter { it.type == type }
        val choices = mutableListOf(Choice("Автоматически", null, -1))
        if (type == C.TRACK_TYPE_TEXT) choices.add(Choice("Выключить", null, -1, true))
        groups.forEachIndexed { g, group ->
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                val textMime = if (format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) format.codecs
                    else format.sampleMimeType
                val details = when (type) {
                    C.TRACK_TYPE_VIDEO -> listOfNotNull(
                        format.height.takeIf { it > 0 }?.let { "${it}p" },
                        format.bitrate.takeIf { it > 0 }?.let { "${it / 1000} кбит/с" })
                    else -> listOfNotNull(format.label, format.language?.takeIf { it != "und" },
                        if (type == C.TRACK_TYPE_TEXT) when (textMime) {
                            MimeTypes.TEXT_VTT -> "WebVTT"
                            MimeTypes.APPLICATION_TTML -> "TTML"
                            MimeTypes.APPLICATION_CEA608 -> "CEA-608"
                            MimeTypes.APPLICATION_CEA708 -> "CEA-708"
                            else -> null
                        } else null,
                        format.channelCount.takeIf { type == C.TRACK_TYPE_AUDIO && it > 0 }?.let { "$it каналов" })
                }
                val name = details.distinct().joinToString(" · ").ifBlank { "Дорожка ${g + 1}.${i + 1}" }
                choices.add(Choice(name + if (group.isTrackSelected(i)) " · сейчас" else "", group, i))
            }
        }
        if (choices.none { it.group != null }) {
            AlertDialog.Builder(context).setTitle(title).setMessage("Доступных дорожек нет.")
                .setPositiveButton("Закрыть", null).show()
            return
        }
        val parameters = player.trackSelectionParameters
        val selected = if (type in parameters.disabledTrackTypes) choices.indexOfFirst { it.disabled } else
            choices.indexOfFirst { choice ->
                val group = choice.group ?: return@indexOfFirst false
                parameters.overrides[group.mediaTrackGroup]?.trackIndices?.contains(choice.index) == true
            }.takeIf { it >= 0 } ?: 0
        AlertDialog.Builder(context).setTitle(title)
            .setSingleChoiceItems(choices.map { it.label }.toTypedArray(), selected) { dialog, which ->
                val choice = choices[which]
                val builder = player.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(type).setTrackTypeDisabled(type, choice.disabled)
                choice.group?.let { builder.setOverrideForType(TrackSelectionOverride(it.mediaTrackGroup, choice.index)) }
                player.trackSelectionParameters = builder.build()
                dialog.dismiss()
            }.setNegativeButton("Закрыть", null).show()
    }
}
