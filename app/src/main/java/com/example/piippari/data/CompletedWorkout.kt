package com.example.piippari.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "completed_workouts")
data class CompletedWorkout(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val name: String,
    val intervals: List<Int>,
    val rounds: Int,
    val timestamp: Long = System.currentTimeMillis()
)
