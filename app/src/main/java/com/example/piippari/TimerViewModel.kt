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

data class WorkoutPreset(val name: String, val warmupInSeconds: Int, val intervalsInSeconds: List<Int>, val rounds: Int, val cooldownInSeconds: Int, val soundUri: String?)
data class WorkoutLog(val timestamp: Long, val totalDuration: Int, val presetName: String?)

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
            history = repository.loadHistory()
        )
    }

    fun onCloseApp() {
        viewModelScope.launch {
            _closeAppEvent.emit(Unit)
        }
    }

    fun setWarmupMinutesInput(input: String) {
        _uiState.value = _uiState.value.copy(warmupMinutesInput = input.filter { it.isDigit() })
    }
    fun setWarmupSecondsInput(input: String) {
        _uiState.value = _uiState.value.copy(warmupSecondsInput = input.filter { it.isDigit() })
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

    fun setCooldownMinutesInput(input: String) {
        _uiState.value = _uiState.value.copy(cooldownMinutesInput = input.filter { it.isDigit() })
    }
    fun setCooldownSecondsInput(input: String) {
        _uiState.value = _uiState.value.copy(cooldownSecondsInput = input.filter { it.isDigit() })
    }

    fun nextInputStep() {
        _uiState.value = _uiState.value.copy(currentInputStep = _uiState.value.currentInputStep + 1)
    }

    fun previousInputStep() {
        _uiState.value = _uiState.value.copy(currentInputStep = _uiState.value.currentInputStep - 1)
    }

    fun confirmWorkout() {
        val warmup = (_uiState.value.warmupMinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.warmupSecondsInput.toIntOrNull() ?: 0)
        val numberOfIntervals = _uiState.value.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2
        val intervals = List(numberOfIntervals) { i ->
            (_uiState.value.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (_uiState.value.intervalSecondsInput[i].toIntOrNull() ?: 0)
        }
        val rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0
        val cooldown = (_uiState.value.cooldownMinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.cooldownSecondsInput.toIntOrNull() ?: 0)

        if (rounds > 0 && intervals.any { it > 0 }) {
            val totalTime = warmup + intervals.sum() * rounds + cooldown
            _uiState.value = _uiState.value.copy(
                isWorkoutDefined = true,
                isFinished = false,
                warmupInSeconds = warmup,
                intervalsInSeconds = intervals,
                rounds = rounds,
                cooldownInSeconds = cooldown,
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

        if (_uiState.value.warmupInSeconds > 0) {
            accumulatedTime += TimeUnit.SECONDS.toMillis(_uiState.value.warmupInSeconds.toLong())
            scheduleAlarm(accumulatedTime, alarmRequestCode++)
        }

        repeat(_uiState.value.rounds) {
            _uiState.value.intervalsInSeconds.forEach { interval ->
                if (interval > 0) {
                    accumulatedTime += TimeUnit.SECONDS.toMillis(interval.toLong())
                    scheduleAlarm(accumulatedTime, alarmRequestCode++)
                }
            }
        }

        if (_uiState.value.cooldownInSeconds > 0) {
            accumulatedTime += TimeUnit.SECONDS.toMillis(_uiState.value.cooldownInSeconds.toLong())
            scheduleAlarm(accumulatedTime, alarmRequestCode)
        }
        
        _uiState.value = _uiState.value.copy(totalWorkoutTime = accumulatedTime)

        uiUpdateTimer = object : CountDownTimer(_uiState.value.totalWorkoutTime, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                updateUiState(millisUntilFinished)
            }

            override fun onFinish() {
                _uiState.value = _uiState.value.copy(isRunning = false, isFinished = true, showLogWorkoutDialog = true, remainingTotalTime = 0L, currentPhaseName = "Valmis!", remainingTimeInPhase = 0L)
            }
        }.start()
    }

    private fun updateUiState(millisUntilFinished: Long) {
        val elapsedMillis = _uiState.value.totalWorkoutTime - millisUntilFinished

        val warmupEnd = TimeUnit.SECONDS.toMillis(_uiState.value.warmupInSeconds.toLong())
        if (elapsedMillis < warmupEnd) {
            _uiState.value = _uiState.value.copy(currentPhaseName = "Lämmittely", remainingTimeInPhase = warmupEnd - elapsedMillis, remainingTotalTime = millisUntilFinished)
            return
        }

        var phaseStartTime = warmupEnd
        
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

        val cooldownEnd = phaseStartTime + TimeUnit.SECONDS.toMillis(_uiState.value.cooldownInSeconds.toLong())
        if (elapsedMillis < cooldownEnd) {
            _uiState.value = _uiState.value.copy(currentPhaseName = "Jäähdyttely", remainingTimeInPhase = cooldownEnd - elapsedMillis, remainingTotalTime = millisUntilFinished)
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
        // Cancel alarms for warmup, intervals, and cooldown
        for (i in 0..(_uiState.value.rounds * _uiState.value.numberOfIntervals + 2)) {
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
            history = repository.loadHistory()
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
        _uiState.value = _uiState.value.copy(showHistoryDialog = true)
    }

    fun hideHistoryDialog() {
        _uiState.value = _uiState.value.copy(showHistoryDialog = false)
    }

    fun logWorkoutConfirmation(save: Boolean) {
        if (save) {
            logWorkout()
        }
        _uiState.value = _uiState.value.copy(showLogWorkoutDialog = false)
    }

    private fun logWorkout() {
        val newLog = WorkoutLog(
            timestamp = System.currentTimeMillis(), 
            totalDuration = (_uiState.value.totalWorkoutTime / 1000).toInt(),
            presetName = _uiState.value.loadedPresetName
        )
        val updatedHistory = _uiState.value.history + newLog
        repository.saveHistory(updatedHistory)
        _uiState.value = _uiState.value.copy(history = updatedHistory)
    }

    fun deleteHistoryLog(log: WorkoutLog) {
        val updatedHistory = _uiState.value.history.filterNot { it.timestamp == log.timestamp }
        repository.saveHistory(updatedHistory)
        _uiState.value = _uiState.value.copy(history = updatedHistory)
    }

    fun savePreset(presetName: String) {
        val numberOfIntervals = _uiState.value.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2
        val newPreset = WorkoutPreset(
            name = presetName,
            warmupInSeconds = (_uiState.value.warmupMinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.warmupSecondsInput.toIntOrNull() ?: 0),
            intervalsInSeconds = List(numberOfIntervals) { i ->
                (_uiState.value.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (_uiState.value.intervalSecondsInput[i].toIntOrNull() ?: 0)
            },
            rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0,
            cooldownInSeconds = (_uiState.value.cooldownMinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.cooldownSecondsInput.toIntOrNull() ?: 0),
            soundUri = _uiState.value.selectedSoundUri?.toString()
        )
        val updatedPresets = _uiState.value.presets + newPreset
        repository.savePresets(updatedPresets)
        _uiState.value = _uiState.value.copy(
            presets = updatedPresets,
            showSaveDialog = false
        )
    }

    fun loadPreset(preset: WorkoutPreset) {
        val totalTime = preset.warmupInSeconds + preset.intervalsInSeconds.sum() * preset.rounds + preset.cooldownInSeconds
        val intervalMinutes = preset.intervalsInSeconds.map { (it / 60).toString() }
        val intervalSeconds = preset.intervalsInSeconds.map { (it % 60).toString() }
        val intervalMinutesInput = List(6) { "" }.toMutableList()
        val intervalSecondsInput = List(6) { "" }.toMutableList()
        for(i in preset.intervalsInSeconds.indices) {
            intervalMinutesInput[i] = intervalMinutes[i]
            intervalSecondsInput[i] = intervalSeconds[i]
        }

        _uiState.value = _uiState.value.copy(
            warmupMinutesInput = (preset.warmupInSeconds / 60).toString(),
            warmupSecondsInput = (preset.warmupInSeconds % 60).toString(),
            intervalMinutesInput = intervalMinutesInput,
            intervalSecondsInput = intervalSecondsInput,
            numberOfIntervalsInput = preset.intervalsInSeconds.size.toString(),
            numberOfIntervals = preset.intervalsInSeconds.size,
            roundsInput = preset.rounds.toString(),
            cooldownMinutesInput = (preset.cooldownInSeconds / 60).toString(),
            cooldownSecondsInput = (preset.cooldownInSeconds % 60).toString(),
            isWorkoutDefined = true, 
            showLoadDialog = false,
            selectedSoundUri = preset.soundUri?.toUri(),
            currentInputStep = 2 + preset.intervalsInSeconds.size,
            
            warmupInSeconds = preset.warmupInSeconds,
            intervalsInSeconds = preset.intervalsInSeconds,
            rounds = preset.rounds,
            cooldownInSeconds = preset.cooldownInSeconds,
            isFinished = false,
            totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong()),
            loadedPresetName = preset.name
        )
    }

    fun deletePreset(preset: WorkoutPreset) {
        val updatedPresets = _uiState.value.presets.filterNot { it.name == preset.name }
        repository.savePresets(updatedPresets)
        _uiState.value = _uiState.value.copy(presets = updatedPresets)
    }

    fun setSelectedSoundUri(uri: Uri?) {
        _uiState.value = _uiState.value.copy(selectedSoundUri = uri)
    }
}

data class TimerUiState(
    val warmupMinutesInput: String = "",
    val warmupSecondsInput: String = "",
    val numberOfIntervalsInput: String = "2",
    val intervalMinutesInput: List<String> = List(6) { "" },
    val intervalSecondsInput: List<String> = List(6) { "" },
    val roundsInput: String = "",
    val cooldownMinutesInput: String = "",
    val cooldownSecondsInput: String = "",
    val currentInputStep: Int = 0, 
    val isWorkoutDefined: Boolean = false,
    val isFinished: Boolean = false,

    val warmupInSeconds: Int = 0,
    val intervalsInSeconds: List<Int> = emptyList(),
    val rounds: Int = 0,
    val cooldownInSeconds: Int = 0,
    val numberOfIntervals: Int = 2,

    val totalWorkoutTime: Long = 0L,
    val remainingTimeInPhase: Long = 0L,
    val currentPhaseName: String = "",
    val remainingTotalTime: Long = 0L,

    val isRunning: Boolean = false,
    val presets: List<WorkoutPreset> = emptyList(),
    val history: List<WorkoutLog> = emptyList(),
    val showSaveDialog: Boolean = false,
    val showLoadDialog: Boolean = false,
    val showHistoryDialog: Boolean = false,
    val showLogWorkoutDialog: Boolean = false,
    val loadedPresetName: String? = null,
    val selectedSoundUri: Uri? = null
)
