package com.nikeboss.messenger.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE channelId = :channelId ORDER BY timestamp ASC")
    fun getMessagesForChannel(channelId: Int): Flow<List<Message>>

    @Query("SELECT * FROM messages WHERE channelId = :channelId AND text LIKE '%' || :query || '%' ORDER BY timestamp ASC")
    fun searchMessages(channelId: Int, query: String): Flow<List<Message>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMessage(message: Message)

    @Query("DELETE FROM messages WHERE id = :messageId")
    fun deleteMessage(messageId: Int)

    @Query("UPDATE messages SET isOwn = (username = :currentUsername)")
    fun fixIsOwnFlags(currentUsername: String)
}
