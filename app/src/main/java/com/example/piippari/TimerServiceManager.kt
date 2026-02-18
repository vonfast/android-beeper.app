package com.example.piippari

import com.example.piippari.data.TimerUiState
import kotlinx.coroutines.flow.StateFlow

interface TimerServiceManager {
    val timerState: StateFlow<TimerUiState?>

    fun startWorkout(intervals: List<Int>, rounds: Int, presetName: String?, soundUri: String)
    fun pauseWorkout()
    fun resumeWorkout()
    fun stopWorkout()
    fun connect()
    fun disconnect()
    fun stopService()
}
