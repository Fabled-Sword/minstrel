package com.fabledsword.minstrel.api.endpoints

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The notifications inbox and its per-user settings. The server
 * renders each notice's title, body and link, so the app shows them as given.
 */
interface NotificationsApi {
    @GET("api/me/notifications")
    suspend fun list(
        @Query("limit") limit: Int,
    ): NotificationsPageWire

    /** 204; 404 when the notice is gone, which a replay treats as done. */
    @POST("api/me/notifications/{id}/read")
    suspend fun markRead(
        @Path("id") id: String,
    )

    @POST("api/me/notifications/read-all")
    suspend fun readAll(
        @Body body: ReadAllBody,
    )

    @GET("api/me/notification-settings")
    suspend fun getSettings(): NotificationSettingsWire

    @PUT("api/me/notification-settings")
    suspend fun putSettings(
        @Body body: PutNotificationSettingsBody,
    ): NotificationSettingsWire
}

@Serializable
data class NotificationWire(
    val id: String,
    val kind: String,
    val title: String,
    val body: String,
    val link: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("read_at") val readAt: String? = null,
)

@Serializable
data class NotificationsPageWire(
    val items: List<NotificationWire>,
    @SerialName("unread_count") val unreadCount: Long,
    @SerialName("next_before") val nextBefore: String? = null,
)

/**
 * `upTo` limits "mark all read" to what existed when the user asked, so a
 * replay landing later leaves newer notices unread. No default on purpose:
 * the app's Json drops default-valued fields.
 */
@Serializable
data class ReadAllBody(
    @SerialName("up_to") val upTo: String?,
)

@Serializable
data class NotificationKindSettingWire(
    val kind: String,
    @SerialName("admin_only") val adminOnly: Boolean,
    val inbox: Boolean,
    val phone: Boolean,
    val email: Boolean,
)

@Serializable
data class NotificationSettingsWire(
    val kinds: List<NotificationKindSettingWire>,
    @SerialName("email_available") val emailAvailable: Boolean,
    @SerialName("email_unavailable_reason") val emailUnavailableReason: String? = null,
)

/**
 * One kind's change. Untouched channels stay null and, being equal to their
 * default, are left out of the JSON, so the server changes only the channel
 * the user touched.
 */
@Serializable
data class NotificationSettingChangeWire(
    val kind: String,
    val inbox: Boolean? = null,
    val phone: Boolean? = null,
    val email: Boolean? = null,
)

@Serializable
data class PutNotificationSettingsBody(
    val kinds: List<NotificationSettingChangeWire>,
)
