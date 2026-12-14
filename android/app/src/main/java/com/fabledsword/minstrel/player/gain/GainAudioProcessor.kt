package com.fabledsword.minstrel.player.gain

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import com.fabledsword.minstrel.settings.data.NormalizationBoost
import com.fabledsword.minstrel.settings.data.NormalizationMode
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import java.nio.ByteBuffer

/**
 * Applies each track's loudness gain inside ExoPlayer's audio sink, so the
 * level changes on the exact sample a track starts, gapless
 * transitions included. `Player.setVolume` could do neither: it stops at 1,
 * and set from a transition callback it lands about two seconds late
 * because the next track is already buffered (androidx/media#418).
 *
 * Media3 1.11 flushes the sink's processors at every item boundary with the
 * playlist [Timeline] and the new item's period, which is how this knows
 * which track it is processing and who its neighbours are.
 *
 * Boosts above unity are held under -1 dBFS by a peak limiter when the user
 * chose one. In headroom mode the gain already stops short of the track's
 * true peak, and the final clamp only guards against a bad measurement.
 *
 * Runs on the playback thread. [prefs] and [store] are read per buffer, so a
 * changed preference or a gain that arrives mid-track applies at once,
 * through a short ramp rather than a step.
 */
class GainAudioProcessor(
    private val prefs: () -> NormalizationPrefs,
    private val store: ReplayGainStore,
) : BaseAudioProcessor() {
    /** Mirrors the player's shuffle mode, so neighbours are found in play order. */
    @Volatile var shuffleEnabled: Boolean = false

    private var currentId: String? = null
    private var asAlbum = false
    private val stage = GainStage()

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioProcessor.AudioFormat.NOT_SET
        }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        identify(streamMetadata)
        // A new stream starts at its own level: ramping in from the previous
        // track's gain would swell or dip its first moments.
        stage.reset(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, targetGain())
    }

    override fun onReset() {
        currentId = null
        asAlbum = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val p = prefs()
        val target = targetGain(p)
        val limiting = p.mode != NormalizationMode.OFF && p.boost == NormalizationBoost.LIMITER
        if (stage.isUnity(target, limiting)) {
            out.put(inputBuffer)
        } else {
            stage.process(
                input = inputBuffer,
                out = out,
                channels = inputAudioFormat.channelCount,
                isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT,
                target = target,
                limiting = limiting,
            )
        }
        out.flip()
    }

    private fun targetGain(p: NormalizationPrefs = prefs()): Float {
        val id = currentId ?: return 1f
        return GainMath.dbToLinear(GainMath.gainDb(p, store.get(id), asAlbum))
    }

    // Which track this stream is, and whether it is playing as part of its
    // album. Also asks the store for the gains of the tracks coming up, so
    // each is known before it starts.
    private fun identify(meta: AudioProcessor.StreamMetadata) {
        currentId = null
        asAlbum = false
        val uid = meta.periodUid
        if (uid == null || meta.timeline.isEmpty) return
        val timeline = meta.timeline
        val index = timeline.getPeriodByUid(uid, Timeline.Period()).windowIndex
        val window = Timeline.Window()

        fun itemAt(i: Int): MediaItem? = if (i == C.INDEX_UNSET) null else timeline.getWindow(i, window).mediaItem

        fun nextOf(i: Int) = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, shuffleEnabled)

        val cur = itemAt(index)
        val prev = itemAt(timeline.getPreviousWindowIndex(index, Player.REPEAT_MODE_OFF, shuffleEnabled))
        val next = itemAt(nextOf(index))
        if (cur != null) {
            currentId = cur.mediaId
            asAlbum = GainMath.playingAsAlbum(prev?.albumPosition(), cur.albumPosition(), next?.albumPosition())
        }

        val upcoming = mutableListOf<String>()
        var i = index
        while (i != C.INDEX_UNSET && upcoming.size < LOOKAHEAD) {
            itemAt(i)?.let { upcoming += it.mediaId }
            i = nextOf(i)
        }
        store.request(upcoming)
    }

    companion object {
        /** MediaMetadata extras key holding the track's album id. */
        const val EXTRA_ALBUM_ID = "minstrel.album_id"

        private const val LOOKAHEAD = 20

        /** Puts what [albumPosition] reads into a MediaItem's metadata extras. */
        fun albumExtras(
            albumId: String,
            into: Bundle = Bundle(),
        ): Bundle = into.apply { putString(EXTRA_ALBUM_ID, albumId) }
    }
}

private fun MediaItem.albumPosition(): AlbumPosition =
    AlbumPosition(
        albumId = mediaMetadata.extras?.getString(GainAudioProcessor.EXTRA_ALBUM_ID),
        discNumber = mediaMetadata.discNumber,
        trackNumber = mediaMetadata.trackNumber,
    )
