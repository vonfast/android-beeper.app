package com.example.piippari

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.CountDownTimer
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

data class WorkoutPreset(val name: String, val intervalsInSeconds: List<Int>, val rounds: Int, val soundUri: String?)
data class WorkoutRecord(val timestamp: Long, val totalTimeSeconds: Int, val presetName: String? = null)

class TimerViewModel(application: Application) : AndroidViewModel(application) {

    private var uiUpdateTimer: CountDownTimer? = null
    private val alarmManager = application.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val repository = WorkoutRepository(application)

    private val _uiState = MutableStateFlow(TimerUiState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    private val _closeAppEvent = MutableSharedFlow<Unit>()
    val closeAppEvent = _closeAppEvent.asSharedFlow()

    init {
        _uiState.value = _uiState.value.copy(
            presets = repository.loadPresets(),
            workoutHistory = repository.loadHistory()
        )
    }

    fun onCloseApp() {
        viewModelScope.launch {
            _closeAppEvent.emit(Unit)
        }
    }

    fun startDefiningWorkout() {
        _uiState.value = _uiState.value.copy(isDefiningWorkout = true)
    }

    fun cancelDefiningWorkout() {
        _uiState.value = _uiState.value.copy(isDefiningWorkout = false)
    }

    fun setNumberOfIntervalsInput(input: String) {
        val number = input.filter { it.isDigit() }.toIntOrNull()
        if (input.isEmpty() || (number != null && number in 2..6)) {
            _uiState.value = _uiState.value.copy(numberOfIntervalsInput = input)
        }
    }

    fun setIntervalMinutesInput(index: Int, input: String) {
        val newList = _uiState.value.intervalMinutesInput.toMutableList()
        newList[index] = input.filter { it.isDigit() }
        _uiState.value = _uiState.value.copy(intervalMinutesInput = newList)
    }
    fun setIntervalSecondsInput(index: Int, input: String) {
        val newList = _uiState.value.intervalSecondsInput.toMutableList()
        newList[index] = input.filter { it.isDigit() }
        _uiState.value = _uiState.value.copy(intervalSecondsInput = newList)
    }

    fun setRoundsInput(input: String) {
        _uiState.value = _uiState.value.copy(roundsInput = input.filter { it.isDigit() })
    }

    fun confirmWorkout() {
        val numberOfIntervals = _uiState.value.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2
        val intervals = List(numberOfIntervals) { i ->
            (_uiState.value.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (_uiState.value.intervalSecondsInput[i].toIntOrNull() ?: 0)
        }
        val rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0

        if (rounds > 0 && intervals.any { it > 0 }) {
            val totalTime = intervals.sum() * rounds
            _uiState.value = _uiState.value.copy(
                isDefiningWorkout = false,
                isWorkoutDefined = true,
                isFinished = false,
                intervalsInSeconds = intervals,
                rounds = rounds,
                totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong()),
                numberOfIntervals = numberOfIntervals
            )
        }
    }

    fun startWorkout() {
        if (!_uiState.value.isWorkoutDefined) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            return
        }

        _uiState.value = _uiState.value.copy(isRunning = true, isFinished = false)

        var accumulatedTime = 0L
        var alarmRequestCode = 0

        repeat(_uiState.value.rounds) {
            _uiState.value.intervalsInSeconds.forEach { interval ->
                if (interval > 0) {
                    accumulatedTime += TimeUnit.SECONDS.toMillis(interval.toLong())
                    scheduleAlarm(accumulatedTime, alarmRequestCode++)
                }
            }
        }

        _uiState.value = _uiState.value.copy(totalWorkoutTime = accumulatedTime)

        uiUpdateTimer = object : CountDownTimer(_uiState.value.totalWorkoutTime, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                updateUiState(millisUntilFinished)
            }

            override fun onFinish() {
                _uiState.value = _uiState.value.copy(isRunning = false, isFinished = true, remainingTotalTime = 0L, currentPhaseName = "Valmis!", remainingTimeInPhase = 0L, showLogWorkoutDialog = true)
            }
        }.start()
    }

    private fun updateUiState(millisUntilFinished: Long) {
        val elapsedMillis = _uiState.value.totalWorkoutTime - millisUntilFinished

        var phaseStartTime = 0L

        for (i in 1.._uiState.value.rounds) {
            _uiState.value.intervalsInSeconds.forEachIndexed { index, intervalInSeconds ->
                val intervalMillis = TimeUnit.SECONDS.toMillis(intervalInSeconds.toLong())
                val intervalEnd = phaseStartTime + intervalMillis
                if (elapsedMillis < intervalEnd) {
                    _uiState.value = _uiState.value.copy(currentPhaseName = "Intervalli ${index + 1} (Kierros $i)", remainingTimeInPhase = intervalEnd - elapsedMillis, remainingTotalTime = millisUntilFinished)
                    return
                }
                phaseStartTime = intervalEnd
            }
        }
    }


    private fun scheduleAlarm(triggerAtMillis: Long, requestCode: Int) {
        val intent = Intent(getApplication(), AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiverExtras.SOUND_URI, _uiState.value.selectedSoundUri?.toString())
        }
        val pendingIntent = PendingIntent.getBroadcast(
            getApplication(),
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + triggerAtMillis, pendingIntent)
    }

    fun stopWorkout() {
        uiUpdateTimer?.cancel()
        uiUpdateTimer = null

        val intent = Intent(getApplication(), AlarmReceiver::class.java)
        // Cancel alarms for intervals
        for (i in 0..(_uiState.value.rounds * _uiState.value.numberOfIntervals)) {
            val pendingIntent = PendingIntent.getBroadcast(
                getApplication(),
                i,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
        }

        _uiState.value = _uiState.value.copy(isRunning = false, remainingTotalTime = 0L)
    }

    fun resetWorkout() {
        stopWorkout()
        _uiState.value = TimerUiState().copy(
            presets = repository.loadPresets(),
            workoutHistory = repository.loadHistory(),
            selectedSoundUri = _uiState.value.selectedSoundUri // säilytä valittu ääni
        )
    }

    fun showSaveDialog() {
        _uiState.value = _uiState.value.copy(showSaveDialog = true)
    }

    fun hideSaveDialog() {
        _uiState.value = _uiState.value.copy(showSaveDialog = false)
    }

    fun showLoadDialog() {
        _uiState.value = _uiState.value.copy(showLoadDialog = true)
    }

    fun hideLoadDialog() {
        _uiState.value = _uiState.value.copy(showLoadDialog = false)
    }

    fun showHistoryDialog() {
        _uiState.value = _uiState.value.copy(showHistoryDialog = true, workoutHistory = repository.loadHistory())
    }

    fun hideHistoryDialog() {
        _uiState.value = _uiState.value.copy(showHistoryDialog = false)
    }

    fun showLogWorkoutDialog() {
        _uiState.value = _uiState.value.copy(showLogWorkoutDialog = true)
    }

    fun hideLogWorkoutDialog() {
        _uiState.value = _uiState.value.copy(showLogWorkoutDialog = false)
    }

    fun logWorkout() {
        val totalTimeSeconds = (_uiState.value.totalWorkoutTime / 1000).toInt()
        val newRecord = WorkoutRecord(
            timestamp = System.currentTimeMillis(),
            totalTimeSeconds = totalTimeSeconds,
            presetName = _uiState.value.loadedPresetName
        )
        val updatedHistory = _uiState.value.workoutHistory + newRecord
        repository.saveHistory(updatedHistory)
        _uiState.value = _uiState.value.copy(workoutHistory = updatedHistory, showLogWorkoutDialog = false)
    }

    fun deleteHistoryRecord(timestamp: Long) {
        val updatedHistory = _uiState.value.workoutHistory.filterNot { it.timestamp == timestamp }
        repository.saveHistory(updatedHistory)
        _uiState.value = _uiState.value.copy(workoutHistory = updatedHistory)
    }

    fun deletePreset(presetName: String) {
        val updatedPresets = _uiState.value.presets.filterNot { it.name == presetName }
        repository.savePresets(updatedPresets)
        _uiState.value = _uiState.value.copy(presets = updatedPresets)
    }

    fun savePreset(presetName: String) {
        val numberOfIntervals = _uiState.value.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2
        val newPreset = WorkoutPreset(
            name = presetName,
            intervalsInSeconds = List(numberOfIntervals) { i ->
                (_uiState.value.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (_uiState.value.intervalSecondsInput[i].toIntOrNull() ?: 0)
            },
            rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0,
            soundUri = _uiState.value.selectedSoundUri?.toString()
        )
        val updatedPresets = _uiState.value.presets.filterNot { it.name == presetName } + newPreset
        repository.savePresets(updatedPresets)
        _uiState.value = _uiState.value.copy(
            presets = updatedPresets,
            showSaveDialog = false
        )
    }

    fun loadPreset(preset: WorkoutPreset) {
        val totalTime = preset.intervalsInSeconds.sum() * preset.rounds
        val intervalMinutes = preset.intervalsInSeconds.map { (it / 60).toString() }
        val intervalSeconds = preset.intervalsInSeconds.map { (it % 60).toString() }
        val intervalMinutesInput = List(6) { "" }.toMutableList()
        val intervalSecondsInput = List(6) { "" }.toMutableList()
        for(i in preset.intervalsInSeconds.indices) {
            intervalMinutesInput[i] = intervalMinutes[i]
            intervalSecondsInput[i] = intervalSeconds[i]
        }

        _uiState.value = _uiState.value.copy(
            intervalMinutesInput = intervalMinutesInput,
            intervalSecondsInput = intervalSecondsInput,
            numberOfIntervalsInput = preset.intervalsInSeconds.size.toString(),
            numberOfIntervals = preset.intervalsInSeconds.size,
            roundsInput = preset.rounds.toString(),
            isDefiningWorkout = false,
            isWorkoutDefined = true,
            showLoadDialog = false,
            selectedSoundUri = preset.soundUri?.toUri(),

            intervalsInSeconds = preset.intervalsInSeconds,
            rounds = preset.rounds,
            isFinished = false,
            totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong()),
            loadedPresetName = preset.name
        )
    }

    fun setSelectedSoundUri(uri: Uri?) {
        _uiState.value = _uiState.value.copy(selectedSoundUri = uri)
    }
}

data class TimerUiState(
    val isDefiningWorkout: Boolean = false,
    val numberOfIntervalsInput: String = "2",
    val intervalMinutesInput: List<String> = List(6) { "" },
    val intervalSecondsInput: List<String> = List(6) { "" },
    val roundsInput: String = "",
    val isWorkoutDefined: Boolean = false,
    val isFinished: Boolean = false,

    val intervalsInSeconds: List<Int> = emptyList(),
    val rounds: Int = 0,
    val numberOfIntervals: Int = 2,

    val totalWorkoutTime: Long = 0L,
    val remainingTimeInPhase: Long = 0L,
    val currentPhaseName: String = "",
    val remainingTotalTime: Long = 0L,

    val isRunning: Boolean = false,
    val presets: List<WorkoutPreset> = emptyList(),
    val workoutHistory: List<WorkoutRecord> = emptyList(),
    val showSaveDialog: Boolean = false,
    val showLoadDialog: Boolean = false,
    val showHistoryDialog: Boolean = false,
    val showLogWorkoutDialog: Boolean = false,
    val loadedPresetName: String? = null,
    val selectedSoundUri: Uri? = null
)
