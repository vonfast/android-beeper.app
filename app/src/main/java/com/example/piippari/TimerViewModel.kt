package com.example.piippari

import android.app.Application
import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.os.CountDownTimer
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

data class TimerPreset(val name: String, val totalMinutes: Int, val selectedMinutes: Set<Int>, val soundUri: String?)

class TimerViewModel(application: Application) : AndroidViewModel(application) {

    private var timer: CountDownTimer? = null
    private var mediaPlayer: MediaPlayer? = null

    private val prefsName = "TimerPresets"
    private val presetsKey = "presets"
    private val gson = Gson()

    private val _uiState = MutableStateFlow(TimerUiState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    init {
        loadPresets()
    }

    fun setTimeInput(timeInput: String) {
        _uiState.value = _uiState.value.copy(timeInput = timeInput.filter { it.isDigit() })
    }

    fun setTotalMinutes() {
        val totalMinutes = _uiState.value.timeInput.toIntOrNull() ?: 0
        if (totalMinutes > 0) {
            _uiState.value = _uiState.value.copy(
                totalMinutes = totalMinutes,
                isTimeSet = true
            )
        }
    }

    fun setSelectedMinutes(minute: Int, isChecked: Boolean) {
        val selectedMinutes = _uiState.value.selectedMinutes.toMutableSet()
        if (isChecked) {
            selectedMinutes.add(minute)
        } else {
            selectedMinutes.remove(minute)
        }
        _uiState.value = _uiState.value.copy(selectedMinutes = selectedMinutes)
    }

    fun startTimer() {
        if (_uiState.value.totalMinutes > 0) {
            _uiState.value = _uiState.value.copy(isRunning = true)
            val totalMillis = _uiState.value.totalMinutes * 60 * 1000L
            val alarmMillis = _uiState.value.selectedMinutes.map { it * 60 * 1000L }

            timer = object : CountDownTimer(totalMillis, 1000) {
                override fun onTick(millisUntilFinished: Long) {
                    _uiState.value = _uiState.value.copy(remainingTime = millisUntilFinished)

                    val elapsed = totalMillis - millisUntilFinished
                    if (alarmMillis.any { abs(elapsed - it) < 500 }) {
                        playAlarmForFiveSeconds()
                    }
                }

                override fun onFinish() {
                    _uiState.value = _uiState.value.copy(
                        isRunning = false,
                        remainingTime = 0L
                    )
                }
            }.start()
        }
    }

    fun stopTimer() {
        timer?.cancel()
        timer = null
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
        _uiState.value = _uiState.value.copy(
            isRunning = false,
            remainingTime = 0L
        )
    }

    fun resetTimer() {
        stopTimer()
        _uiState.value = TimerUiState()
        loadPresets()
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

    fun savePreset(presetName: String) {
        val newPreset = TimerPreset(
            name = presetName,
            totalMinutes = _uiState.value.totalMinutes,
            selectedMinutes = _uiState.value.selectedMinutes,
            soundUri = _uiState.value.selectedSoundUri?.toString()
        )
        val updatedPresets = _uiState.value.presets + newPreset
        savePresetsToPrefs(updatedPresets)
        _uiState.value = _uiState.value.copy(
            presets = updatedPresets,
            showSaveDialog = false
        )
    }

    fun loadPreset(preset: TimerPreset) {
        _uiState.value = _uiState.value.copy(
            totalMinutes = preset.totalMinutes,
            selectedMinutes = preset.selectedMinutes,
            timeInput = preset.totalMinutes.toString(),
            isTimeSet = true,
            showLoadDialog = false,
            selectedSoundUri = preset.soundUri?.toUri()
        )
    }

    fun deletePreset(preset: TimerPreset) {
        val updatedPresets = _uiState.value.presets.filterNot { it.name == preset.name }
        savePresetsToPrefs(updatedPresets)
        _uiState.value = _uiState.value.copy(presets = updatedPresets)
    }

    fun setSelectedSoundUri(uri: Uri?) {
        _uiState.value = _uiState.value.copy(selectedSoundUri = uri)
    }

    private fun playAlarmForFiveSeconds() {
        mediaPlayer?.stop()
        mediaPlayer?.release()

        val soundToPlay = _uiState.value.selectedSoundUri ?: "android.resource://${getApplication<Application>().packageName}/${R.raw.beep}".toUri()

        mediaPlayer = MediaPlayer.create(getApplication(), soundToPlay)
        mediaPlayer?.start()

        viewModelScope.launch {
            delay(5000)
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }

    private fun savePresetsToPrefs(presets: List<TimerPreset>) {
        val prefs = getApplication<Application>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = gson.toJson(presets)
        prefs.edit {
            putString(presetsKey, json)
        }
    }

    private fun loadPresets() {
        val prefs = getApplication<Application>().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = prefs.getString(presetsKey, null) ?: return
        val type = object : TypeToken<List<TimerPreset>>() {}.type
        val presets = gson.fromJson<List<TimerPreset>>(json, type)
        _uiState.value = _uiState.value.copy(presets = presets)
    }
}

data class TimerUiState(
    val timeInput: String = "",
    val totalMinutes: Int = 0,
    val isTimeSet: Boolean = false,
    val selectedMinutes: Set<Int> = emptySet(),
    val remainingTime: Long = 0L,
    val isRunning: Boolean = false,
    val presets: List<TimerPreset> = emptyList(),
    val showSaveDialog: Boolean = false,
    val showLoadDialog: Boolean = false,
    val selectedSoundUri: Uri? = null
)
