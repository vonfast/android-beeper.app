package com.example.piippari.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "workouts")
data class Workout(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val name: String,
    val intervals: List<Int>,
    val rounds: Int,
    val timestamp: Long = System.currentTimeMillis()
)
