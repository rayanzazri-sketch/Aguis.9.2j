package com.futurix.jarvis.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity data class ConversationEntity(
    @PrimaryKey val id: String, val title: String, val modelId: String?,
    val pinned: Boolean = false, val archived: Boolean = false, val updatedAt: Long)

@Entity(
    foreignKeys = [ForeignKey(entity = ConversationEntity::class, parentColumns = ["id"],
        childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId")])
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: String, val role: String, val content: String, val createdAt: Long)

@Dao interface ChatDao {
    @Query("SELECT * FROM ConversationEntity WHERE archived=0 ORDER BY pinned DESC, updatedAt DESC")
    fun conversations(): Flow<List<ConversationEntity>>
    @Query("SELECT * FROM ConversationEntity WHERE archived=1 ORDER BY updatedAt DESC")
    fun archived(): Flow<List<ConversationEntity>>
    @Query("SELECT DISTINCT c.* FROM ConversationEntity c LEFT JOIN MessageEntity m ON m.conversationId = c.id " +
        "WHERE c.title LIKE '%'||:q||'%' OR m.content LIKE '%'||:q||'%' ORDER BY c.updatedAt DESC")
    fun search(q: String): Flow<List<ConversationEntity>>
    @Query("SELECT * FROM ConversationEntity WHERE id=:id")
    suspend fun conversation(id: String): ConversationEntity?
    @Query("UPDATE ConversationEntity SET title=:t WHERE id=:id") suspend fun rename(id: String, t: String)
    @Query("UPDATE ConversationEntity SET archived=:a WHERE id=:id") suspend fun archive(id: String, a: Boolean)
    @Query("DELETE FROM MessageEntity WHERE conversationId=:c AND id>=:fromId") suspend fun deleteFrom(c: String, fromId: Long)
    @Query("SELECT * FROM MessageEntity WHERE conversationId=:id ORDER BY id")
    fun messages(id: String): Flow<List<MessageEntity>>
    @Query("SELECT * FROM MessageEntity WHERE conversationId=:id ORDER BY id")
    suspend fun messagesOnce(id: String): List<MessageEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(c: ConversationEntity)
    @Insert suspend fun insert(m: MessageEntity): Long
    @Query("UPDATE ConversationEntity SET updatedAt=:t WHERE id=:id") suspend fun touch(id: String, t: Long)
    @Query("UPDATE ConversationEntity SET pinned=:p WHERE id=:id") suspend fun pin(id: String, p: Boolean)
    @Query("DELETE FROM ConversationEntity WHERE id=:id") suspend fun delete(id: String)
}

@Database(entities = [ConversationEntity::class, MessageEntity::class], version = 1, exportSchema = false)
abstract class JarvisDb : RoomDatabase() { abstract fun chat(): ChatDao }
