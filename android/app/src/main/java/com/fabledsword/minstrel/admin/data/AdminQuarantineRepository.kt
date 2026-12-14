package com.fabledsword.minstrel.admin.data

import com.fabledsword.minstrel.api.endpoints.AdminQuarantineApi
import com.fabledsword.minstrel.models.AdminQuarantineItemRef
import com.fabledsword.minstrel.models.AdminQuarantineReportRef
import com.fabledsword.minstrel.models.wire.AdminQuarantineItemWire
import com.fabledsword.minstrel.models.wire.AdminQuarantineReportWire
import retrofit2.Retrofit
import retrofit2.create
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read-through accessor for the admin Reports queue. No Room cache: it is an
 * admin's live work list, read fresh each time, and its actions go straight
 * to the server, so offline they fail with the reason rather than queueing.
 * Each action takes the row off the queue once the server accepts it.
 */
@Singleton
class AdminQuarantineRepository
    @Inject
    constructor(
        retrofit: Retrofit,
    ) {
        private val api: AdminQuarantineApi = retrofit.create()

        suspend fun list(): List<AdminQuarantineItemRef> = api.list().map { it.toDomain() }

        suspend fun resolve(trackId: String) = api.resolve(trackId)

        suspend fun removeFile(trackId: String) = api.removeFile(trackId)

        suspend fun deleteFile(trackId: String) = api.deleteFile(trackId)
    }

// ── Mappers ──

private fun AdminQuarantineReportWire.toDomain(): AdminQuarantineReportRef =
    AdminQuarantineReportRef(
        userId = userId,
        username = username,
        reason = reason,
        notes = notes,
        createdAt = createdAt,
    )

private fun AdminQuarantineItemWire.toDomain(): AdminQuarantineItemRef =
    AdminQuarantineItemRef(
        trackId = trackId,
        trackTitle = trackTitle,
        artistName = artistName,
        albumTitle = albumTitle,
        albumId = albumId,
        reportCount = reportCount,
        latestAt = latestAt,
        reasonCounts = reasonCounts,
        reports = reports.map { it.toDomain() },
    )
