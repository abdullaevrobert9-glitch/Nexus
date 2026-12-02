package com.nikeboss.messenger.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "channels")
data class Channel(
    @PrimaryKey val id: Int = 0,
    val name: String,
    val description: String,
    val icon: String = "◆",
    val isPrivate: Int = 0,
    val inviteCode: String? = null
)
