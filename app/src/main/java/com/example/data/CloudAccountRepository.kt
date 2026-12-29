package com.example.data

import android.content.Context
import com.example.R
import com.example.core.AccountRole
import com.example.core.BdPhoneValidator
import com.example.core.OperatingSchedule
import com.example.core.SafeUrlValidator
import com.example.core.ScheduleOverride
import com.example.core.VoiceCrypto
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class CloudAccountRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth
    private val random = SecureRandom()

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google to continue.")
    }

    fun observeUserAccount(uid: String): Flow<UserAccountDoc?> = flow {
        if (uid.isBlank() || auth.currentUser?.uid != uid) {
            emit(null)
            return@flow
        }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(UserAccountDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeChannel(channelId: String, uid: String): Flow<ChannelDoc?> = flow {
        if (channelId.isBlank() || uid.isBlank() || auth.currentUser?.uid != uid) {
            emit(null)
            return@flow
        }
        val path = "channels/$channelId"
        emitAll(
            db.collection("channels").document(channelId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(ChannelDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeMyMembership(channelId: String, uid: String): Flow<ChannelMemberDoc?> = flow {
        if (channelId.isBlank() || uid.isBlank() || auth.currentUser?.uid != uid) {
            emit(null)
            return@flow
        }
        val path = "channels/$channelId/members/$uid"
        emitAll(
            db.collection("channels").document(channelId)
                .collection("members").document(uid)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(ChannelMemberDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeChannelMembers(channelId: String, uid: String): Flow<List<ChannelMemberDoc>> = flow {
        if (channelId.isBlank() || uid.isBlank() || auth.currentUser?.uid != uid) {
            emit(emptyList())
            return@flow
        }
        val path = "channels/$channelId/members"
        emitAll(
            db.collection("channels").document(channelId)
                .collection("members")
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChannelMemberDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    data class ChannelRegistrationResult(
        val channelId: String,
        val channelCode: String,
        val channelName: String,
        val passphrase: String,
        val inviteCode: String,
        val role: AccountRole,
        val phoneE164: String,
        val displayName: String
    )

    suspend fun createChannelAsAdmin(
        displayName: String,
        rawBdPhone: String,
        channelName: String,
        channelCodeRaw: String
    ): Result<ChannelRegistrationResult> {
        val path = "channels"
        return try {
            val uid = requireUserId()
            val email = auth.currentUser?.email?.trim().orEmpty()
            require(email.length >= 5) { "Google account email is required." }

            val cleanName = displayName.trim().take(40)
            require(cleanName.isNotEmpty()) { "Please enter your full name." }

            val phoneE164 = BdPhoneValidator.normalizeToE164(rawBdPhone)
                ?: throw IllegalArgumentException("Enter a valid Bangladeshi phone number (01XXXXXXXXX or +8801XXXXXXXXX).")

            val cleanChannelName = channelName.trim().take(40)
            require(cleanChannelName.isNotEmpty()) { "Please enter a channel name." }

            val normalizedCode = VoiceCrypto.normalizeChannel(channelCodeRaw).take(18).ifBlank {
                "TEAM-${randomAlnum(4)}"
            }
            require(normalizedCode.length >= 3) { "Channel code must be at least 3 characters." }

            val channelId = "ch_${randomAlnum(10).lowercase()}"
            val inviteCode = "RT-${randomAlnum(8)}"
            val passphrase = "rt${randomAlnum(14).lowercase()}"

            val batch = db.batch()
            val channelRef = db.collection("channels").document(channelId)
            val memberRef = channelRef.collection("members").document(uid)
            val inviteRef = db.collection("invites").document(inviteCode)
            val userRef = db.collection("users").document(uid)

            val existingUserSnap = runCatching { userRef.get().await() }.getOrNull()

            batch.set(
                channelRef,
                mapOf(
                    "channelCode" to normalizedCode,
                    "channelName" to cleanChannelName,
                    "createdByUid" to uid,
                    "channelPassphrase" to passphrase,
                    "inviteCode" to inviteCode,
                    "pinnedLinkTitle" to "",
                    "pinnedLinkUrl" to "",
                    "scheduleEnabled" to false,
                    "scheduleStartMin" to 480L,
                    "scheduleEndMin" to 1320L,
                    "scheduleDaysMask" to 127L,
                    "scheduleOverride" to ScheduleOverride.AUTO.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                memberRef,
                mapOf(
                    "uid" to uid,
                    "displayName" to cleanName,
                    "phoneE164" to phoneE164,
                    "role" to AccountRole.ADMIN.name,
                    "muted" to false,
                    "status" to "Available",
                    "joinedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                inviteRef,
                mapOf(
                    "channelId" to channelId,
                    "channelCode" to normalizedCode,
                    "channelName" to cleanChannelName,
                    "channelPassphrase" to passphrase,
                    "createdByUid" to uid,
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            if (existingUserSnap?.exists() == true) {
                batch.update(
                    userRef,
                    mapOf(
                        "email" to email,
                        "displayName" to cleanName,
                        "phoneE164" to phoneE164,
                        "activeChannelId" to channelId,
                        "role" to AccountRole.ADMIN.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    userRef,
                    mapOf(
                        "uid" to uid,
                        "email" to email,
                        "displayName" to cleanName,
                        "phoneE164" to phoneE164,
                        "activeChannelId" to channelId,
                        "role" to AccountRole.ADMIN.name,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            batch.commit().await()
            Result.success(
                ChannelRegistrationResult(
                    channelId = channelId,
                    channelCode = normalizedCode,
                    channelName = cleanChannelName,
                    passphrase = passphrase,
                    inviteCode = inviteCode,
                    role = AccountRole.ADMIN,
                    phoneE164 = phoneE164,
                    displayName = cleanName
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinChannelWithInvite(
        displayName: String,
        rawBdPhone: String,
        rawInviteCode: String
    ): Result<ChannelRegistrationResult> {
        val code = rawInviteCode.trim().uppercase()
        val path = "invites/$code"
        return try {
            val uid = requireUserId()
            val email = auth.currentUser?.email?.trim().orEmpty()
            require(email.length >= 5) { "Google account email is required." }

            val cleanName = displayName.trim().take(40)
            require(cleanName.isNotEmpty()) { "Please enter your full name." }

            val phoneE164 = BdPhoneValidator.normalizeToE164(rawBdPhone)
                ?: throw IllegalArgumentException("Enter a valid Bangladeshi phone number (01XXXXXXXXX or +8801XXXXXXXXX).")

            require(code.length >= 3 && code.matches(Regex("^[A-Za-z0-9_\\-]+$"))) {
                "Enter a valid invitation code (e.g. RT-XXXXXXXX)."
            }

            val inviteSnap = db.collection("invites").document(code).get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("Invitation code not found. Check with your Admin."))
            }
            val invite = inviteSnap.toObject(ChannelInviteDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalArgumentException("Invitation record could not be read."))
            if (!invite.active) {
                return Result.failure(IllegalArgumentException("This invitation code is no longer active."))
            }

            val batch = db.batch()
            val memberRef = db.collection("channels").document(invite.channelId)
                .collection("members").document(uid)
            val userRef = db.collection("users").document(uid)
            val existingUserSnap = runCatching { userRef.get().await() }.getOrNull()

            batch.set(
                memberRef,
                mapOf(
                    "uid" to uid,
                    "displayName" to cleanName,
                    "phoneE164" to phoneE164,
                    "role" to AccountRole.CREW.name,
                    "muted" to false,
                    "status" to "Available",
                    "inviteCode" to code,
                    "joinedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (existingUserSnap?.exists() == true) {
                batch.update(
                    userRef,
                    mapOf(
                        "email" to email,
                        "displayName" to cleanName,
                        "phoneE164" to phoneE164,
                        "activeChannelId" to invite.channelId,
                        "role" to AccountRole.CREW.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    userRef,
                    mapOf(
                        "uid" to uid,
                        "email" to email,
                        "displayName" to cleanName,
                        "phoneE164" to phoneE164,
                        "activeChannelId" to invite.channelId,
                        "role" to AccountRole.CREW.name,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            batch.commit().await()
            Result.success(
                ChannelRegistrationResult(
                    channelId = invite.channelId,
                    channelCode = invite.channelCode,
                    channelName = invite.channelName,
                    passphrase = invite.channelPassphrase,
                    inviteCode = code,
                    role = AccountRole.CREW,
                    phoneE164 = phoneE164,
                    displayName = cleanName
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePinnedLink(channelId: String, title: String, rawUrl: String): Result<Unit> {
        val path = "channels/$channelId"
        return try {
            requireUserId()
            require(channelId.isNotBlank()) { "Channel ID missing." }
            val validatedUrl = SafeUrlValidator.normalizeAndValidate(rawUrl)
                ?: throw IllegalArgumentException("Enter a valid http:// or https:// website link.")
            val cleanTitle = if (validatedUrl.isEmpty()) "" else title.trim().take(80).ifBlank { "Shared Link" }
            db.collection("channels").document(channelId)
                .update(
                    mapOf(
                        "pinnedLinkTitle" to cleanTitle,
                        "pinnedLinkUrl" to validatedUrl,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSchedule(channelId: String, schedule: OperatingSchedule): Result<Unit> {
        val path = "channels/$channelId"
        return try {
            requireUserId()
            require(channelId.isNotBlank()) { "Channel ID missing." }
            db.collection("channels").document(channelId)
                .update(
                    mapOf(
                        "scheduleEnabled" to schedule.enabled,
                        "scheduleStartMin" to schedule.startMin.coerceIn(0, 1439).toLong(),
                        "scheduleEndMin" to schedule.endMin.coerceIn(0, 1439).toLong(),
                        "scheduleDaysMask" to schedule.daysMask.coerceIn(0, 127).toLong(),
                        "scheduleOverride" to schedule.overrideMode.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMemberMuted(channelId: String, targetUid: String, muted: Boolean): Result<Unit> {
        val path = "channels/$channelId/members/$targetUid"
        return try {
            requireUserId()
            db.collection("channels").document(channelId)
                .collection("members").document(targetUid)
                .update(
                    mapOf(
                        "muted" to muted,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateMyProfile(
        channelId: String,
        displayName: String,
        rawBdPhone: String
    ): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in."))
        val path = "users/$uid"
        return try {
            val cleanName = displayName.trim().take(40)
            require(cleanName.isNotEmpty()) { "Name cannot be empty." }
            val phoneE164 = BdPhoneValidator.normalizeToE164(rawBdPhone)
                ?: throw IllegalArgumentException("Enter a valid Bangladeshi phone number (01XXXXXXXXX or +8801XXXXXXXXX).")

            val batch = db.batch()
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "displayName" to cleanName,
                    "phoneE164" to phoneE164,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (channelId.isNotBlank()) {
                batch.update(
                    db.collection("channels").document(channelId).collection("members").document(uid),
                    mapOf(
                        "displayName" to cleanName,
                        "phoneE164" to phoneE164,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(phoneE164)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun randomAlnum(length: Int): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString(length) {
            repeat(length) { append(chars[random.nextInt(chars.length)]) }
        }
    }
}
