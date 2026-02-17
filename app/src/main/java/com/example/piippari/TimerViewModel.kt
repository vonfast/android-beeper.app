package com.example.piippari

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.CountDownTimer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.piippari.data.AppDatabase
import com.example.piippari.data.CompletedWorkout
import com.example.piippari.data.Workout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class TimerViewModel(application: Application) : AndroidViewModel(application) {

    private var uiUpdateTimer: CountDownTimer? = null
    private val alarmManager = application.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val repository: WorkoutRepository
    private val historyRepository: WorkoutHistoryRepository

    private val _uiState = MutableStateFlow(TimerUiState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    private val _closeAppEvent = MutableSharedFlow<Unit>()
    val closeAppEvent = _closeAppEvent.asSharedFlow()

    private val _showNameForNewWorkoutDialog = MutableStateFlow(false)
    val showNameForNewWorkoutDialog = _showNameForNewWorkoutDialog.asStateFlow()

    val allWorkouts: Flow<List<Workout>>
    val allCompletedWorkouts: Flow<List<CompletedWorkout>>

    init {
        val db = AppDatabase.getDatabase(application)
        repository = WorkoutRepository(db.workoutDao())
        historyRepository = WorkoutHistoryRepository(db.completedWorkoutDao())
        allWorkouts = repository.getAllWorkouts()
        allCompletedWorkouts = historyRepository.getAllCompletedWorkouts()
    }

    fun onCloseApp() {
        viewModelScope.launch {
            _closeAppEvent.emit(Unit)
        }
    }

    fun saveWorkout(name: String, intervals: List<Int>, rounds: Int) {
        viewModelScope.launch {
            val workout = Workout(name = name, intervals = intervals, rounds = rounds)
            repository.saveWorkout(workout)
        }
    }

    fun deleteWorkout(workout: Workout) {
        viewModelScope.launch {
            repository.deleteWorkout(workout)
        }
    }

    fun deleteCompletedWorkout(completedWorkout: CompletedWorkout) {
        viewModelScope.launch {
            historyRepository.deleteCompletedWorkout(completedWorkout)
        }
    }

    fun startDefiningWorkout() {
        if (_uiState.value.selectedSoundUri == null) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            return
        }
        _showNameForNewWorkoutDialog.value = true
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
        if (input.isEmpty() || input.all { it.isDigit() }) {
            val newList = _uiState.value.intervalMinutesInput.toMutableList()
            newList[index] = input
            _uiState.value = _uiState.value.copy(intervalMinutesInput = newList)
        }
    }
    fun setIntervalSecondsInput(index: Int, input: String) {
        if (input.isEmpty() || (input.all { it.isDigit() } && input.toIntOrNull()?.let { it <= 59 } == true)) {
            val newList = _uiState.value.intervalSecondsInput.toMutableList()
            newList[index] = input
            _uiState.value = _uiState.value.copy(intervalSecondsInput = newList)
        }
    }

    fun setRoundsInput(input: String) {
        _uiState.value = _uiState.value.copy(roundsInput = input.filter { it.isDigit() })
    }

    fun confirmWorkout(name: String) {
        val numberOfIntervals = _uiState.value.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2
        val intervals = List(numberOfIntervals) { i ->
            (_uiState.value.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (_uiState.value.intervalSecondsInput[i].toIntOrNull() ?: 0)
        }
        val rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0

        if (rounds > 0 && intervals.any { it > 0 }) {
            saveWorkout(name, intervals, rounds)
            val totalTime = intervals.sum() * rounds
            _uiState.value = _uiState.value.copy(
                isDefiningWorkout = false,
                isWorkoutDefined = true,
                isFinished = false,
                intervalsInSeconds = intervals,
                rounds = rounds,
                totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong()),
                numberOfIntervals = numberOfIntervals,
                loadedPresetName = name
            )
        }
    }

    fun startWorkout() {
        if (_uiState.value.selectedSoundUri == null) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            return
        }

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
                _uiState.value.loadedPresetName?.let { name ->
                    logWorkout(name)
                }
                _uiState.value = _uiState.value.copy(isRunning = false, isFinished = true, remainingTotalTime = 0L, currentPhaseName = "Valmis!", remainingTimeInPhase = 0L)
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
            selectedSoundUri = _uiState.value.selectedSoundUri // säilytä valittu ääni
        )
    }

    fun showLoadDialog() {
        if (_uiState.value.selectedSoundUri == null) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            return
        }
        _uiState.value = _uiState.value.copy(showLoadDialog = true)
    }

    fun hideLoadDialog() {
        _uiState.value = _uiState.value.copy(showLoadDialog = false)
    }

    fun showHistoryDialog() {
        if (_uiState.value.selectedSoundUri == null) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            return
        }
        _uiState.value = _uiState.value.copy(showHistoryDialog = true)
    }

    fun hideHistoryDialog() {
        _uiState.value = _uiState.value.copy(showHistoryDialog = false)
    }

    fun hideSoundNotSelectedError() {
        _uiState.value = _uiState.value.copy(showSoundNotSelectedError = false)
    }

    private fun logWorkout(name: String) {
        viewModelScope.launch {
            val intervals = _uiState.value.intervalsInSeconds
            val rounds = _uiState.value.rounds
            val completedWorkout = CompletedWorkout(name = name, intervals = intervals, rounds = rounds)
            historyRepository.saveCompletedWorkout(completedWorkout)
            resetWorkout()
        }
    }

    fun loadPreset(workout: Workout) {
        val totalTime = workout.intervals.sum() * workout.rounds
        val intervalMinutes = workout.intervals.map { (it / 60).toString() }
        val intervalSeconds = workout.intervals.map { (it % 60).toString() }
        val intervalMinutesInput = List(6) { "" }.toMutableList()
        val intervalSecondsInput = List(6) { "" }.toMutableList()
        for(i in workout.intervals.indices) {
            intervalMinutesInput[i] = intervalMinutes[i]
            intervalSecondsInput[i] = intervalSeconds[i]
        }

        _uiState.value = _uiState.value.copy(
            intervalMinutesInput = intervalMinutesInput,
            intervalSecondsInput = intervalSecondsInput,
            numberOfIntervalsInput = workout.intervals.size.toString(),
            numberOfIntervals = workout.intervals.size,
            roundsInput = workout.rounds.toString(),
            isDefiningWorkout = false,
            isWorkoutDefined = true,
            showLoadDialog = false,

            intervalsInSeconds = workout.intervals,
            rounds = workout.rounds,
            isFinished = false,
            totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong()),
            loadedPresetName = workout.name
        )
    }

    fun setSelectedSoundUri(uri: Uri?) {
        _uiState.value = _uiState.value.copy(selectedSoundUri = uri, showSoundNotSelectedError = false)
    }

    fun nameNewWorkout(name: String) {
        _showNameForNewWorkoutDialog.value = false
        _uiState.value = _uiState.value.copy(isDefiningWorkout = true, loadedPresetName = name)
    }

    fun cancelNameNewWorkout() {
        _showNameForNewWorkoutDialog.value = false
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
    val showLoadDialog: Boolean = false,
    val showHistoryDialog: Boolean = false,
    val loadedPresetName: String? = null,
    val selectedSoundUri: Uri? = null,
    val showSoundNotSelectedError: Boolean = false
)
