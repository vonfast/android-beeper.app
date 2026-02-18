package com.example.piippari.data

import android.net.Uri

data class WorkoutConfigState(
    val name: String = "",
    val intervalMinutesInput: List<String> = listOf(""),
    val intervalSecondsInput: List<String> = listOf(""),
    val roundsInput: String = "",
    val isError: Boolean = false
) {
    companion object {
        fun fromWorkout(workout: Workout): WorkoutConfigState {
            val intervalMinutes = workout.intervals.map { (it / 60).toString() }
            val intervalSeconds = workout.intervals.map { (it % 60).toString() }

            return WorkoutConfigState(
                name = workout.name,
                intervalMinutesInput = intervalMinutes,
                intervalSecondsInput = intervalSeconds,
                roundsInput = workout.rounds.toString()
            )
        }
    }
}

data class WorkoutRunState(
    val intervalsInSeconds: List<Int> = emptyList(),
    val rounds: Int = 0,
    val numberOfIntervals: Int = 0,
    val totalWorkoutTime: Long = 0L,
    val remainingTimeInPhase: Long = 0L,
    val currentPhaseName: String = "",
    val remainingTotalTime: Long = 0L
)

data class TimerUiState(
    val isDefiningWorkout: Boolean = false,
    val isWorkoutDefined: Boolean = false,
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isFinished: Boolean = false,
    val showWorkoutFinished: Boolean = false,

    val configState: WorkoutConfigState = WorkoutConfigState(),
    val runState: WorkoutRunState = WorkoutRunState(),

    val showLoadDialog: Boolean = false,
    val showHistoryDialog: Boolean = false,
    val showNameForNewWorkoutDialog: Boolean = false,
    val workoutName: String? = null,
    val loadedPresetName: String? = null,
    val selectedSoundUri: Uri? = null,
    val showSoundNotSelectedError: Boolean = false,
    val permissionRequested: Boolean = false,
    val isError: Boolean = false,

    val workoutToDelete: Workout? = null,
    val completedWorkoutToDelete: CompletedWorkout? = null
) {
    val isSoundSelected: Boolean
        get() = selectedSoundUri != null

    fun reset(): TimerUiState {
        return TimerUiState(selectedSoundUri = this.selectedSoundUri)
    }
}