package com.example.data

import android.util.Log
import androidx.annotation.Keep
import com.example.core.AccountRole
import com.example.core.OperatingSchedule
import com.example.core.PinnedLink
import com.example.core.ScheduleOverride
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

@Keep
@IgnoreExtraProperties
data class UserAccountDoc(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val phoneE164: String = "",
    val activeChannelId: String = "",
    val role: String = AccountRole.CREW.name,
    val avatarBase64: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val accountRole: AccountRole get() = AccountRole.fromRaw(role)
}

@Keep
@IgnoreExtraProperties
data class ChannelDoc(
    @DocumentId val id: String = "",
    val channelCode: String = "",
    val channelName: String = "",
    val createdByUid: String = "",
    val channelPassphrase: String = "",
    val inviteCode: String = "",
    val pinnedLinkTitle: String = "",
    val pinnedLinkUrl: String = "",
    val scheduleEnabled: Boolean = false,
    val scheduleStartMin: Long = 480L,
    val scheduleEndMin: Long = 1320L,
    val scheduleDaysMask: Long = 127L,
    val scheduleOverride: String = ScheduleOverride.AUTO.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toPinnedLink(): PinnedLink = PinnedLink(
        title = pinnedLinkTitle,
        url = pinnedLinkUrl,
        updatedAtMs = updatedAt?.toDate()?.time ?: 0L
    )

    fun toOperatingSchedule(): OperatingSchedule = OperatingSchedule(
        enabled = scheduleEnabled,
        startMin = scheduleStartMin.toInt().coerceIn(0, 1439),
        endMin = scheduleEndMin.toInt().coerceIn(0, 1439),
        daysMask = scheduleDaysMask.toInt().coerceIn(0, 127),
        overrideMode = ScheduleOverride.fromRaw(scheduleOverride)
    )
}

@Keep
@IgnoreExtraProperties
data class ChannelMemberDoc(
    @DocumentId val id: String = "",
    val uid: String = "",
    val displayName: String = "",
    val phoneE164: String = "",
    val role: String = AccountRole.CREW.name,
    val muted: Boolean = false,
    val status: String = "Available",
    val inviteCode: String? = null,
    @ServerTimestamp val joinedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val accountRole: AccountRole get() = AccountRole.fromRaw(role)
}

@Keep
@IgnoreExtraProperties
data class ChannelInviteDoc(
    @DocumentId val id: String = "",
    val channelId: String = "",
    val channelCode: String = "",
    val channelName: String = "",
    val channelPassphrase: String = "",
    val createdByUid: String = "",
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
