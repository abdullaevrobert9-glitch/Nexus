package com.nikeboss.messenger.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels")
    fun getAllChannels(): Flow<List<Channel>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertChannel(channel: Channel)

    @Query("DELETE FROM channels WHERE id = :channelId")
    fun deleteChannel(channelId: Int)
}
