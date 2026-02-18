package com.example.piippari.data

import android.net.Uri

const val MAX_INTERVALS = 6

data class WorkoutConfigState(
    val numberOfIntervalsInput: String = "2",
    val intervalMinutesInput: List<String> = List(MAX_INTERVALS) { "" },
    val intervalSecondsInput: List<String> = List(MAX_INTERVALS) { "" },
    val roundsInput: String = ""
) {
    companion object {
        fun fromWorkout(workout: Workout): WorkoutConfigState {
            val intervalMinutes = workout.intervals.map { (it / 60).toString() }
            val intervalSeconds = workout.intervals.map { (it % 60).toString() }
            val intervalMinutesInput = List(MAX_INTERVALS) { "" }.toMutableList()
            val intervalSecondsInput = List(MAX_INTERVALS) { "" }.toMutableList()
            workout.intervals.indices.forEach {
                intervalMinutesInput[it] = intervalMinutes[it]
                intervalSecondsInput[it] = intervalSeconds[it]
            }

            return WorkoutConfigState(
                intervalMinutesInput = intervalMinutesInput,
                intervalSecondsInput = intervalSecondsInput,
                numberOfIntervalsInput = workout.intervals.size.toString(),
                roundsInput = workout.rounds.toString()
            )
        }
    }
}

data class WorkoutRunState(
    val intervalsInSeconds: List<Int> = emptyList(),
    val rounds: Int = 0,
    val numberOfIntervals: Int = 2,
    val totalWorkoutTime: Long = 0L,
    val remainingTimeInPhase: Long = 0L,
    val currentPhaseName: String = "",
    val remainingTotalTime: Long = 0L
)

data class TimerUiState(
    val isDefiningWorkout: Boolean = false,
    val isWorkoutDefined: Boolean = false,
    val isRunning: Boolean = false,
    val isFinished: Boolean = false,
    val showWorkoutFinished: Boolean = false,

    val configState: WorkoutConfigState = WorkoutConfigState(),
    val runState: WorkoutRunState = WorkoutRunState(),

    val showLoadDialog: Boolean = false,
    val showHistoryDialog: Boolean = false,
    val loadedPresetName: String? = null,
    val selectedSoundUri: Uri? = null,
    val showSoundNotSelectedError: Boolean = false
)
