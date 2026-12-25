package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "voice_clips")
data class VoiceClipEntity(
    @PrimaryKey val id: String,
    val senderName: String,
    val isOutgoing: Boolean,
    val timestampMs: Long,
    val durationMs: Long,
    val sampleRate: Int,
    val filePath: String,
    val routeSummary: String,
    val hops: Int,
    val transportKind: String,
    val waveformCsv: String,
    val peerId: String = "" // "" = team broadcast, non-empty = private 1-to-1 voice clip
) {
    val isPrivate: Boolean get() = peerId.isNotBlank()

    fun waveformBars(): List<Float> {
        if (waveformCsv.isBlank()) return List(24) { 0.25f }
        return waveformCsv.split(",").mapNotNull { it.trim().toFloatOrNull() }.ifEmpty {
            List(24) { 0.25f }
        }
    }
}

@Entity(tableName = "team_members")
data class TeamMemberEntity(
    @PrimaryKey val nodeId: String,
    val displayName: String,
    val role: String = "",
    val statusNote: String = "Available",
    val phoneNumber: String = "",
    val avatarBase64: String = "",
    val lastSeenMs: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationAccuracy: Float? = null,
    val locationUpdatedMs: Long? = null,
    val bridgeGatewayName: String = ""
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val threadId: String, // "TEAM" for group chat, or peerNodeId for private 1-to-1 chat
    val senderId: String,
    val senderName: String,
    val isOutgoing: Boolean,
    val timestampMs: Long,
    val text: String,
    val photoPath: String = "",
    val routeSummary: String = "",
    val transportKind: String = "LOCAL" // MESH, RELAY, INTERNET, BOTH, LOCAL
)

@Dao
interface VoiceClipDao {
    @Query("SELECT * FROM voice_clips ORDER BY timestampMs DESC LIMIT 60")
    fun observeRecentClips(): Flow<List<VoiceClipEntity>>

    @Query("SELECT * FROM voice_clips WHERE peerId = :peerId ORDER BY timestampMs DESC LIMIT 30")
    fun observePrivateClips(peerId: String): Flow<List<VoiceClipEntity>>

    @Query("SELECT id FROM voice_clips")
    suspend fun getAllIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(clip: VoiceClipEntity)

    @Query("DELETE FROM voice_clips WHERE id = :clipId")
    suspend fun deleteById(clipId: String)

    @Query("DELETE FROM voice_clips")
    suspend fun clearAll()

    @Query("DELETE FROM voice_clips WHERE id NOT IN (SELECT id FROM voice_clips ORDER BY timestampMs DESC LIMIT :keepCount)")
    suspend fun pruneToLatest(keepCount: Int)
}

@Dao
interface TeamMemberDao {
    @Query("SELECT * FROM team_members ORDER BY displayName ASC")
    suspend fun getAll(): List<TeamMemberEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(member: TeamMemberEntity)

    @Query("DELETE FROM team_members WHERE nodeId = :nodeId")
    suspend fun deleteById(nodeId: String)

    @Query("DELETE FROM team_members")
    suspend fun clearAll()
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages ORDER BY timestampMs ASC")
    fun observeAll(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE threadId = :threadId ORDER BY timestampMs ASC")
    fun observeThread(threadId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT id FROM chat_messages")
    suspend fun getAllIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE threadId = :threadId")
    suspend fun clearThread(threadId: String)

    @Query("DELETE FROM chat_messages WHERE id NOT IN (SELECT id FROM chat_messages ORDER BY timestampMs DESC LIMIT :keepCount)")
    suspend fun pruneToLatest(keepCount: Int)
}

@Database(
    entities = [VoiceClipEntity::class, TeamMemberEntity::class, ChatMessageEntity::class],
    version = 3,
    exportSchema = false
)
abstract class RelayTalkDatabase : RoomDatabase() {
    abstract fun voiceClipDao(): VoiceClipDao
    abstract fun teamMemberDao(): TeamMemberDao
    abstract fun chatMessageDao(): ChatMessageDao

    companion object {
        @Volatile
        private var instance: RelayTalkDatabase? = null

        fun get(context: Context): RelayTalkDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    RelayTalkDatabase::class.java,
                    "relaytalk.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
            }
        }
    }
}
