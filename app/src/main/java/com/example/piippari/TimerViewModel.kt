package com.example.piippari

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.CountDownTimer
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

data class WorkoutPreset(val name: String, val warmupInSeconds: Int, val interval1InSeconds: Int, val interval2InSeconds: Int, val rounds: Int, val cooldownInSeconds: Int, val soundUri: String?)
data class WorkoutLog(val timestamp: Long, val totalDuration: Int, val presetName: String?)

class TimerViewModel(application: Application) : AndroidViewModel(application) {

    private var uiUpdateTimer: CountDownTimer? = null
    private val alarmManager = application.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private val prefsName = "TimerPresets"
    private val presetsKey = "presets"
    private val historyKey = "history"
    private val gson = Gson()

    private val _uiState = MutableStateFlow(TimerUiState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    private val _closeAppEvent = MutableSharedFlow<Unit>()
    val closeAppEvent = _closeAppEvent.asSharedFlow()

    init {
        loadPresets()
        loadHistory()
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

    fun setInterval1MinutesInput(input: String) {
        _uiState.value = _uiState.value.copy(interval1MinutesInput = input.filter { it.isDigit() })
    }
    fun setInterval1SecondsInput(input: String) {
        _uiState.value = _uiState.value.copy(interval1SecondsInput = input.filter { it.isDigit() })
    }

    fun setInterval2MinutesInput(input: String) {
        _uiState.value = _uiState.value.copy(interval2MinutesInput = input.filter { it.isDigit() })
    }
    fun setInterval2SecondsInput(input: String) {
        _uiState.value = _uiState.value.copy(interval2SecondsInput = input.filter { it.isDigit() })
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
        val interval1 = (_uiState.value.interval1MinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.interval1SecondsInput.toIntOrNull() ?: 0)
        val interval2 = (_uiState.value.interval2MinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.interval2SecondsInput.toIntOrNull() ?: 0)
        val rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0
        val cooldown = (_uiState.value.cooldownMinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.cooldownSecondsInput.toIntOrNull() ?: 0)

        if (rounds > 0 && (interval1 > 0 || interval2 > 0)) {
            val totalTime = warmup + (interval1 + interval2) * rounds + cooldown
            _uiState.value = _uiState.value.copy(
                isWorkoutDefined = true,
                isFinished = false,
                warmupInSeconds = warmup,
                interval1InSeconds = interval1,
                interval2InSeconds = interval2,
                rounds = rounds,
                cooldownInSeconds = cooldown,
                totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong())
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
            if (_uiState.value.interval1InSeconds > 0) {
                accumulatedTime += TimeUnit.SECONDS.toMillis(_uiState.value.interval1InSeconds.toLong())
                scheduleAlarm(accumulatedTime, alarmRequestCode++)
            }
            if (_uiState.value.interval2InSeconds > 0) {
                accumulatedTime += TimeUnit.SECONDS.toMillis(_uiState.value.interval2InSeconds.toLong())
                scheduleAlarm(accumulatedTime, alarmRequestCode++)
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
        val interval1Millis = TimeUnit.SECONDS.toMillis(_uiState.value.interval1InSeconds.toLong())
        val interval2Millis = TimeUnit.SECONDS.toMillis(_uiState.value.interval2InSeconds.toLong())

        for (i in 1.._uiState.value.rounds) {
            val interval1End = phaseStartTime + interval1Millis
            if (elapsedMillis < interval1End) {
                _uiState.value = _uiState.value.copy(currentPhaseName = "Intervalli 1 (Kierros $i)", remainingTimeInPhase = interval1End - elapsedMillis, remainingTotalTime = millisUntilFinished)
                return
            }
            phaseStartTime = interval1End

            val interval2End = phaseStartTime + interval2Millis
            if (elapsedMillis < interval2End) {
                _uiState.value = _uiState.value.copy(currentPhaseName = "Intervalli 2 (Kierros $i)", remainingTimeInPhase = interval2End - elapsedMillis, remainingTotalTime = millisUntilFinished)
                return
            }
            phaseStartTime = interval2End
        }

        val cooldownEnd = phaseStartTime + TimeUnit.SECONDS.toMillis(_uiState.value.cooldownInSeconds.toLong())
        if (elapsedMillis < cooldownEnd) {
            _uiState.value = _uiState.value.copy(currentPhaseName = "Jäähdyttely", remainingTimeInPhase = cooldownEnd - elapsedMillis, remainingTotalTime = millisUntilFinished)
        }
    }


    private fun scheduleAlarm(triggerAtMillis: Long, requestCode: Int) {
        val intent = Intent(getApplication(), AlarmReceiver::class.java).apply {
            putExtra("SOUND_URI", _uiState.value.selectedSoundUri?.toString())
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
        for (i in 0..(_uiState.value.rounds * 2 + 2)) {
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
        _uiState.value = TimerUiState()
        loadPresets()
        loadHistory()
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
        _uiState.value = _uiState.value.copy(history = updatedHistory)
        saveHistory()
    }

    fun deleteHistoryLog(log: WorkoutLog) {
        val updatedHistory = _uiState.value.history.filterNot { it.timestamp == log.timestamp }
        _uiState.value = _uiState.value.copy(history = updatedHistory)
        saveHistory()
    }

    fun savePreset(presetName: String) {
        val newPreset = WorkoutPreset(
            name = presetName,
            warmupInSeconds = (_uiState.value.warmupMinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.warmupSecondsInput.toIntOrNull() ?: 0),
            interval1InSeconds = (_uiState.value.interval1MinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.interval1SecondsInput.toIntOrNull() ?: 0),
            interval2InSeconds = (_uiState.value.interval2MinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.interval2SecondsInput.toIntOrNull() ?: 0),
            rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0,
            cooldownInSeconds = (_uiState.value.cooldownMinutesInput.toIntOrNull() ?: 0) * 60 + (_uiState.value.cooldownSecondsInput.toIntOrNull() ?: 0),
            soundUri = _uiState.value.selectedSoundUri?.toString()
        )
        val updatedPresets = _uiState.value.presets + newPreset
        savePresetsToPrefs(updatedPresets)
        _uiState.value = _uiState.value.copy(
            presets = updatedPresets,
            showSaveDialog = false
        )
    }

    fun loadPreset(preset: WorkoutPreset) {
        val totalTime = preset.warmupInSeconds + (preset.interval1InSeconds + preset.interval2InSeconds) * preset.rounds + preset.cooldownInSeconds
        _uiState.value = _uiState.value.copy(
            warmupMinutesInput = (preset.warmupInSeconds / 60).toString(),
            warmupSecondsInput = (preset.warmupInSeconds % 60).toString(),
            interval1MinutesInput = (preset.interval1InSeconds / 60).toString(),
            interval1SecondsInput = (preset.interval1InSeconds % 60).toString(),
            interval2MinutesInput = (preset.interval2InSeconds / 60).toString(),
            interval2SecondsInput = (preset.interval2InSeconds % 60).toString(),
            roundsInput = preset.rounds.toString(),
            cooldownMinutesInput = (preset.cooldownInSeconds / 60).toString(),
            cooldownSecondsInput = (preset.cooldownInSeconds % 60).toString(),
            isWorkoutDefined = true, 
            showLoadDialog = false,
            selectedSoundUri = preset.soundUri?.toUri(),
            currentInputStep = 5,
            
            warmupInSeconds = preset.warmupInSeconds,
            interval1InSeconds = preset.interval1InSeconds,
            interval2InSeconds = preset.interval2InSeconds,
            rounds = preset.rounds,
            cooldownInSeconds = preset.cooldownInSeconds,
            isFinished = false,
            totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong()),
            loadedPresetName = preset.name
        )
    }

    fun deletePreset(preset: WorkoutPreset) {
        val updatedPresets = _uiState.value.presets.filterNot { it.name == preset.name }
        savePresetsToPrefs(updatedPresets)
        _uiState.value = _uiState.value.copy(presets = updatedPresets)
    }

    fun setSelectedSoundUri(uri: Uri?) {
        _uiState.value = _uiState.value.copy(selectedSoundUri = uri)
    }

    private fun savePresetsToPrefs(presets: List<WorkoutPreset>) {
        val prefs = getApplication<Application>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = gson.toJson(presets)
        prefs.edit {
            putString(presetsKey, json)
        }
    }

    private fun loadPresets() {
        val prefs = getApplication<Application>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = prefs.getString(presetsKey, null) ?: return
        val type = object : TypeToken<List<WorkoutPreset>>() {}.type
        val presets: List<WorkoutPreset> = gson.fromJson(json, type) ?: emptyList()
        _uiState.value = _uiState.value.copy(presets = presets)
    }
    
    private fun saveHistory() {
        val prefs = getApplication<Application>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = gson.toJson(_uiState.value.history)
        prefs.edit {
            putString(historyKey, json)
        }
    }

    private fun loadHistory() {
        val prefs = getApplication<Application>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = prefs.getString(historyKey, null) ?: return
        val type = object : TypeToken<List<WorkoutLog>>() {}.type
        val history: List<WorkoutLog> = gson.fromJson(json, type) ?: emptyList()
        _uiState.value = _uiState.value.copy(history = history)
    }
}

data class TimerUiState(
    val warmupMinutesInput: String = "",
    val warmupSecondsInput: String = "",
    val interval1MinutesInput: String = "",
    val interval1SecondsInput: String = "",
    val interval2MinutesInput: String = "",
    val interval2SecondsInput: String = "",
    val roundsInput: String = "",
    val cooldownMinutesInput: String = "",
    val cooldownSecondsInput: String = "",
    val currentInputStep: Int = 0, 
    val isWorkoutDefined: Boolean = false,
    val isFinished: Boolean = false,

    val warmupInSeconds: Int = 0,
    val interval1InSeconds: Int = 0,
    val interval2InSeconds: Int = 0,
    val rounds: Int = 0,
    val cooldownInSeconds: Int = 0,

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
