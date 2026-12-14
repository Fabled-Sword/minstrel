package com.fabledsword.minstrel.player.output.upnp

import okhttp3.HttpUrl

// One method per AVTransport SOAP verb; splitting would obscure the 1:1 protocol mapping.

/**
 * High-level wrapper for the UPnP AVTransport service.
 * Covers SetAVTransportURI / SetNextAVTransportURI / Play / Pause / Stop /
 * Seek / GetPositionInfo / GetTransportInfo, plus the Sonos queue
 * extensions (RemoveAllTracksFromQueue, AddURIToQueue, Next, Previous,
 * SeekToTrack).
 *
 * [sonos] says which kind of renderer is on the other end. It shapes the
 * DIDL-Lite every track is described with, so it is fixed at construction
 * rather than chosen per call.
 */
@Suppress("TooManyFunctions")
class AVTransportClient(
    private val soap: SoapClient,
    private val controlUrl: HttpUrl,
    private val sonos: Boolean,
) {
    suspend fun setAVTransportURI(
        uri: String,
        metadata: String = "",
    ) {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "SetAVTransportURI",
            args =
                mapOf(
                    "InstanceID" to "0",
                    "CurrentURI" to uri,
                    "CurrentURIMetaData" to metadata,
                ),
        )
    }

    /**
     * Convenience overload that builds DIDL-Lite metadata around [uri]
     * + [mime] + [title] and forwards to [setAVTransportURI]. Sonos
     * rejects empty DIDL with vendor error 1023; this constructs the
     * minimal-but-Sonos-acceptable shape:
     *   <DIDL-Lite>
     *     <item id="0" parentID="-1" restricted="1">
     *       <dc:title>...</dc:title>
     *       <upnp:class>object.item.audioItem.musicTrack</upnp:class>
     *       <res protocolInfo="http-get:*:<mime>:*">...</res>
     *     </item>
     *   </DIDL-Lite>
     * The Sonos-only parts are left out for other renderers; see
     * [buildDidlLite]. Title falls back to "Minstrel" when the caller
     * doesn't supply one.
     */
    suspend fun setAVTransportURIWithMetadata(
        uri: String,
        mime: String,
        title: String,
    ) {
        val safeTitle = title.ifBlank { "Minstrel" }
        setAVTransportURI(uri, buildDidlLite(uri, mime, safeTitle))
    }

    /**
     * Hand the renderer the track to play once the current one ends, so it
     * can move on without a gap and without waiting for us. Optional in the
     * UPnP spec: a renderer without it faults (401 Invalid Action, or 602
     * Not Implemented), and the caller then advances the renderer itself.
     */
    suspend fun setNextAVTransportURI(
        uri: String,
        mime: String,
        title: String,
    ) {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "SetNextAVTransportURI",
            args =
                mapOf(
                    "InstanceID" to "0",
                    "NextURI" to uri,
                    "NextURIMetaData" to buildDidlLite(uri, mime, title),
                ),
        )
    }

    /**
     * Remove all tracks from the renderer's queue. UPnP action name is
     * `RemoveAllTracksFromQueue`. Used at activation time to clear out any
     * leftover queue from prior sessions before loading our local queue.
     */
    suspend fun removeAllTracksFromQueue() {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "RemoveAllTracksFromQueue",
            args = mapOf("InstanceID" to "0"),
        )
    }

    /**
     * Remove a contiguous range of tracks from the renderer's native queue.
     * Sonos-specific extension to AVTransport; `UpdateID=0` skips the queue-
     * version check so this works without first calling GetQueue to learn
     * the current update id.
     *
     * [startingIndex] is 1-based per Sonos convention; [numberOfTracks] is
     * the count to remove. Used by OutputPickerController's incremental
     * queue resync path (radio-append: remove tail, then AddURIToQueue
     * the new items).
     */
    suspend fun removeTrackRangeFromQueue(
        startingIndex: Int,
        numberOfTracks: Int,
    ) {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "RemoveTrackRangeFromQueue",
            args =
                mapOf(
                    "InstanceID" to "0",
                    "UpdateID" to "0",
                    "StartingIndex" to startingIndex.toString(),
                    "NumberOfTracks" to numberOfTracks.toString(),
                ),
        )
    }

    /**
     * Append a track to the renderer's queue. Sonos returns the assigned
     * track number + new total queue length in the response, but we don't
     * read those (we know our intended position). DIDL-Lite metadata is
     * required; reuses the same shape as [setAVTransportURIWithMetadata].
     *
     * [enqueuedURIPosition] is 1-based; 0 means "append to end" per UPnP.
     * Our caller passes 1, 2, 3, ... to ensure stable order.
     */
    suspend fun addURIToQueue(
        uri: String,
        mime: String,
        title: String,
        enqueuedURIPosition: Int = 0,
    ) {
        val safeTitle = title.ifBlank { "Minstrel" }
        val didl = buildDidlLite(uri, mime, safeTitle)
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "AddURIToQueue",
            args =
                mapOf(
                    "InstanceID" to "0",
                    "EnqueuedURI" to uri,
                    "EnqueuedURIMetaData" to didl,
                    "DesiredFirstTrackNumberEnqueued" to enqueuedURIPosition.toString(),
                    "EnqueueAsNext" to "0",
                ),
        )
    }

    /** Skip to the next track in the renderer's queue. */
    suspend fun next() {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "Next",
            args = mapOf("InstanceID" to "0"),
        )
    }

    /** Skip to the previous track in the renderer's queue. */
    suspend fun previous() {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "Previous",
            args = mapOf("InstanceID" to "0"),
        )
    }

    /**
     * Seek to a specific track in the queue. UPnP Seek unit "TRACK_NR";
     * target is the 1-based track index. Separate from the existing
     * [seek] which uses unit REL_TIME for position-within-track.
     */
    suspend fun seekToTrack(trackNumber: Int) {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "Seek",
            args =
                mapOf(
                    "InstanceID" to "0",
                    "Unit" to "TRACK_NR",
                    "Target" to trackNumber.toString(),
                ),
        )
    }

    suspend fun play() {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "Play",
            args = mapOf("InstanceID" to "0", "Speed" to "1"),
        )
    }

    suspend fun pause() {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "Pause",
            args = mapOf("InstanceID" to "0"),
        )
    }

    suspend fun stop() {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "Stop",
            args = mapOf("InstanceID" to "0"),
        )
    }

    suspend fun seek(positionMs: Long) {
        soap.call(
            controlUrl = controlUrl,
            serviceType = SERVICE_TYPE,
            action = "Seek",
            args =
                mapOf(
                    "InstanceID" to "0",
                    "Unit" to "REL_TIME",
                    "Target" to formatHhMmSs(positionMs),
                ),
        )
    }

    suspend fun getPositionInfo(): PositionInfo {
        val result =
            soap.call(
                controlUrl = controlUrl,
                serviceType = SERVICE_TYPE,
                action = "GetPositionInfo",
                args = mapOf("InstanceID" to "0"),
            )
        return PositionInfo(
            track = result["Track"]?.toIntOrNull() ?: 0,
            trackUri = result["TrackURI"].orEmpty(),
            relTimeMs = parseHhMmSs(result["RelTime"].orEmpty()),
            trackDurationMs = parseHhMmSs(result["TrackDuration"].orEmpty()),
        )
    }

    /**
     * What the renderer believes it is holding: how many tracks are in its
     * queue, and the URI the transport is pointed at.
     *
     * The queue is loaded with AddURIToQueue, and Sonos rate-limits burst
     * adds, so `SonosQueueLoader`'s extend loop can give up and leave a short
     * queue behind. The renderer then plays what it actually has and stops,
     * correctly, at an end the app did not know existed. NrTracks is the
     * cheap authoritative answer, so queue truncation is something we
     * detect and repair rather than infer.
     */
    suspend fun getMediaInfo(): MediaInfo {
        val result =
            soap.call(
                controlUrl = controlUrl,
                serviceType = SERVICE_TYPE,
                action = "GetMediaInfo",
                args = mapOf("InstanceID" to "0"),
            )
        return MediaInfo(
            nrTracks = result["NrTracks"]?.toIntOrNull() ?: 0,
            currentUri = result["CurrentURI"].orEmpty(),
        )
    }

    suspend fun getTransportInfo(): TransportInfo {
        val result =
            soap.call(
                controlUrl = controlUrl,
                serviceType = SERVICE_TYPE,
                action = "GetTransportInfo",
                args = mapOf("InstanceID" to "0"),
            )
        val state =
            when (result["CurrentTransportState"]) {
                "PLAYING" -> TransportState.PLAYING
                "PAUSED_PLAYBACK" -> TransportState.PAUSED
                "STOPPED" -> TransportState.STOPPED
                "TRANSITIONING" -> TransportState.TRANSITIONING
                "NO_MEDIA_PRESENT" -> TransportState.NO_MEDIA
                else -> TransportState.UNKNOWN
            }
        // CurrentTransportStatus is the renderer's own verdict on whether it is
        // healthy, and it is the one unambiguous way to tell "the stream died"
        // from "somebody pressed stop" — both of which land in STOPPED. The
        // spec defines OK and ERROR_OCCURRED; anything unrecognised (or absent,
        // which some renderers do) is read as OK so a quiet device is never
        // treated as a broken one.
        val statusOk = result["CurrentTransportStatus"]?.let { it != "ERROR_OCCURRED" } ?: true
        return TransportInfo(state, statusOk)
    }

    private fun buildDidlLite(
        uri: String,
        mime: String,
        title: String,
    ): String {
        // Sonos requires (a) the rinconnetworks namespace declared on
        // <DIDL-Lite> even if we don't use Rincon elements directly, and
        // (b) a <desc id="cdudn"> element identifying the URI as an
        // external (non-Sonos-library) source. Without those, Sonos
        // discards our metadata content and regenerates its own with
        // class=object.item and the URL query string as the title
        // instead. Match SoCo's pattern.
        //
        // Other renderers get plain DIDL with DLNA.ORG_OP=01 in the
        // protocolInfo, which declares that the stream takes byte-range
        // requests. Several DLNA renderers (TVs, AV receivers) refuse to
        // seek without it; the server's streams all serve Range.
        val safeTitle = title.ifBlank { "Minstrel" }
        val fourthField = if (sonos) "*" else DLNA_SEEKABLE
        return buildString {
            append("<DIDL-Lite ")
            append("xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
            append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
            append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"")
            if (sonos) append(" xmlns:r=\"urn:schemas-rinconnetworks-com:metadata-1-0/\"")
            append(">")
            append("""<item id="-1" parentID="-1" restricted="true">""")
            append("<dc:title>").append(xmlEscape(safeTitle)).append("</dc:title>")
            append("<upnp:class>object.item.audioItem.musicTrack</upnp:class>")
            append("<res protocolInfo=\"http-get:*:").append(xmlEscape(mime))
            append(":")
                .append(fourthField)
                .append("\">")
                .append(xmlEscape(uri))
                .append("</res>")
            if (sonos) {
                append("<desc id=\"cdudn\" ")
                append("nameSpace=\"urn:schemas-rinconnetworks-com:metadata-1-0/\">")
                append("RINCON_AssociatedZPUDN")
                append("</desc>")
            }
            append("</item>")
            append("</DIDL-Lite>")
        }
    }

    private fun formatHhMmSs(positionMs: Long): String {
        val totalSec = (positionMs / MILLIS_PER_SECOND).coerceAtLeast(0)
        val h = totalSec / SECONDS_PER_HOUR
        val m = (totalSec % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val s = totalSec % SECONDS_PER_MINUTE
        return "%d:%02d:%02d".format(h, m, s)
    }

    private fun parseHhMmSs(raw: String): Long {
        val parts = raw.split(':').mapNotNull { it.trim().toLongOrNull() }
        return if (parts.size == EXPECTED_HMS_PARTS) {
            val (h, m, s) = parts
            ((h * SECONDS_PER_HOUR) + (m * SECONDS_PER_MINUTE) + s) * MILLIS_PER_SECOND
        } else {
            0L
        }
    }

    private companion object {
        const val SERVICE_TYPE = "urn:schemas-upnp-org:service:AVTransport:1"
        const val DLNA_SEEKABLE = "DLNA.ORG_OP=01"
        const val MILLIS_PER_SECOND = 1000L
        const val SECONDS_PER_MINUTE = 60L
        const val SECONDS_PER_HOUR = 3600L
        const val EXPECTED_HMS_PARTS = 3
    }
}

data class PositionInfo(
    val track: Int,
    val trackUri: String,
    val relTimeMs: Long,
    val trackDurationMs: Long,
)

/**
 * [nrTracks] is the renderer's own count of its queue — 0 when it reports
 * nothing, which callers must read as "unknown", never as "empty". A
 * renderer that does not implement GetMediaInfo usefully must not be
 * mistaken for one with an empty queue.
 */
data class MediaInfo(
    val nrTracks: Int,
    val currentUri: String,
)

/**
 * [NO_MEDIA] is NO_MEDIA_PRESENT: nothing loaded. Several DLNA renderers land
 * there instead of STOPPED when a track plays out, so a one-track renderer's
 * ending reads it as a stop; it is not treated as a stall.
 */
enum class TransportState { PLAYING, PAUSED, STOPPED, TRANSITIONING, NO_MEDIA, UNKNOWN }

/**
 * [statusOk] is CurrentTransportStatus, defaulted true so the many call sites
 * that only care about [state] read unchanged and an older/quieter renderer is
 * never mistaken for a failing one.
 */
data class TransportInfo(
    val state: TransportState,
    val statusOk: Boolean = true,
)
