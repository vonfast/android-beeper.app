package com.example.piippari

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.IBinder
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.piippari.data.AppDatabase
import com.example.piippari.data.CompletedWorkout
import com.example.piippari.data.Workout
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private const val MAX_INTERVALS = 6

class TimerViewModel(application: Application) : AndroidViewModel(application), ServiceConnection {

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

    private var isBound = false
    private var timerStateJobs: List<Job> = emptyList()

    override fun onServiceConnected(className: ComponentName, service: IBinder) {
        val binder = service as TimerService.TimerBinder
        isBound = true
        timerStateJobs.forEach { it.cancel() }
        timerStateJobs = listOf(
            binder.timerState
                .onEach { timerState ->
                    _uiState.value = _uiState.value.copy(
                        isRunning = timerState.isRunning,
                        isFinished = timerState.isFinished,
                        remainingTotalTime = timerState.remainingTotalTime,
                        currentPhaseName = timerState.currentPhaseName,
                        remainingTimeInPhase = timerState.remainingTimeInPhase
                    )
                }.launchIn(viewModelScope),

            // Varmistetaan, että treeni logataan vain kerran
            binder.timerState
                .map { it.isFinished }
                .distinctUntilChanged()
                .onEach { isFinished ->
                    if (isFinished) {
                        _uiState.value.loadedPresetName?.let { name ->
                            logWorkout(name)
                        }
                    }
                }.launchIn(viewModelScope)
        )
    }

    override fun onServiceDisconnected(arg0: ComponentName) {
        timerStateJobs.forEach { it.cancel() }
        timerStateJobs = emptyList()
        isBound = false
    }

    init {
        val db = AppDatabase.getDatabase(application)
        repository = WorkoutRepository(db.workoutDao())
        historyRepository = WorkoutHistoryRepository(db.completedWorkoutDao())
        allWorkouts = repository.getAllWorkouts()
        allCompletedWorkouts = historyRepository.getAllCompletedWorkouts()
        Intent(application, TimerService::class.java).also { intent ->
            application.bindService(intent, this, Context.BIND_AUTO_CREATE)
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (isBound) {
            getApplication<Application>().unbindService(this)
            isBound = false
            timerStateJobs.forEach { it.cancel() }
            timerStateJobs = emptyList()
        }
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

    private fun requireSoundSelected(): Boolean {
        return if (_uiState.value.selectedSoundUri == null) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            false
        } else true
    }

    fun startDefiningWorkout() {
        if (!requireSoundSelected()) return
        _showNameForNewWorkoutDialog.value = true
    }

    fun cancelDefiningWorkout() {
        _uiState.value = _uiState.value.copy(isDefiningWorkout = false)
    }

    fun setNumberOfIntervalsInput(input: String) {
        val number = input.filter { it.isDigit() }.toIntOrNull()
        if (input.isEmpty() || (number != null && number in 2..MAX_INTERVALS)) {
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
        val numberOfIntervals = _uiState.value.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..MAX_INTERVALS } ?: 2
        val intervals = List(numberOfIntervals) { i ->
            (_uiState.value.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (_uiState.value.intervalSecondsInput[i].toIntOrNull() ?: 0)
        }
        val rounds = _uiState.value.roundsInput.toIntOrNull() ?: 0

        if (rounds > 0 && intervals.all { it > 0 }) {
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
        if (!requireSoundSelected()) return
        if (!_uiState.value.isWorkoutDefined) return

        _uiState.value = _uiState.value.copy(isRunning = true, isFinished = false)
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_START
            putIntegerArrayListExtra(TimerService.EXTRA_INTERVALS, ArrayList(_uiState.value.intervalsInSeconds))
            putExtra(TimerService.EXTRA_ROUNDS, _uiState.value.rounds)
            putExtra(TimerService.EXTRA_PRESET_NAME, _uiState.value.loadedPresetName)
            putExtra(TimerService.EXTRA_SOUND_URI, _uiState.value.selectedSoundUri.toString())
        }
        getApplication<Application>().startService(intent)
    }

    fun stopWorkout() {
        _uiState.value = _uiState.value.copy(isRunning = false, remainingTotalTime = 0L)
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_STOP
        }
        getApplication<Application>().startService(intent)
    }

    fun resetWorkout() {
        stopWorkout()
        _uiState.value = TimerUiState().copy(
            selectedSoundUri = _uiState.value.selectedSoundUri // säilytä valittu ääni
        )
    }

    fun showLoadDialog() {
        if (!requireSoundSelected()) return
        _uiState.value = _uiState.value.copy(showLoadDialog = true)
    }

    fun hideLoadDialog() {
        _uiState.value = _uiState.value.copy(showLoadDialog = false)
    }

    fun showHistoryDialog() {
        if (!requireSoundSelected()) return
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

            // Nollaa tila ilman sivuvaikutuksia
            _uiState.value = TimerUiState().copy(
                selectedSoundUri = _uiState.value.selectedSoundUri // säilytä valittu ääni
            )
        }
    }

    fun loadPreset(workout: Workout) {
        val totalTime = workout.intervals.sum() * workout.rounds
        val intervalMinutes = workout.intervals.map { (it / 60).toString() }
        val intervalSeconds = workout.intervals.map { (it % 60).toString() }
        val intervalMinutesInput = List(MAX_INTERVALS) { "" }.toMutableList()
        val intervalSecondsInput = List(MAX_INTERVALS) { "" }.toMutableList()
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
    val intervalMinutesInput: List<String> = List(MAX_INTERVALS) { "" },
    val intervalSecondsInput: List<String> = List(MAX_INTERVALS) { "" },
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
