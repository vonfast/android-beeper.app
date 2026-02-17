package com.example.piippari.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CompletedWorkoutDao {
    @Insert
    suspend fun insertCompletedWorkout(completedWorkout: CompletedWorkout)

    @Query("SELECT * FROM completed_workouts ORDER BY timestamp DESC")
    fun getAllCompletedWorkouts(): Flow<List<CompletedWorkout>>

    @Delete
    suspend fun deleteCompletedWorkout(completedWorkout: CompletedWorkout)
}
