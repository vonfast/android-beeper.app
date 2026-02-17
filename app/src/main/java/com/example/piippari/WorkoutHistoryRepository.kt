package com.example.piippari

import com.example.piippari.data.CompletedWorkout
import com.example.piippari.data.CompletedWorkoutDao
import kotlinx.coroutines.flow.Flow

class WorkoutHistoryRepository(private val completedWorkoutDao: CompletedWorkoutDao) {

    fun getAllCompletedWorkouts(): Flow<List<CompletedWorkout>> {
        return completedWorkoutDao.getAllCompletedWorkouts()
    }

    suspend fun saveCompletedWorkout(completedWorkout: CompletedWorkout) {
        completedWorkoutDao.insertCompletedWorkout(completedWorkout)
    }

    suspend fun deleteCompletedWorkout(completedWorkout: CompletedWorkout) {
        completedWorkoutDao.deleteCompletedWorkout(completedWorkout)
    }
}
