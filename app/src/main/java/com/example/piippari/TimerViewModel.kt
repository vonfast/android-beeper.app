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
import com.example.piippari.data.MAX_INTERVALS
import com.example.piippari.data.TimerUiState
import com.example.piippari.data.Workout
import com.example.piippari.data.WorkoutConfigState
import com.example.piippari.data.WorkoutRunState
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
                        runState = timerState.runState
                    )
                }.launchIn(viewModelScope),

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

    private fun saveWorkout(name: String, intervals: List<Int>, rounds: Int) {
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
            _uiState.value = _uiState.value.copy(configState = _uiState.value.configState.copy(numberOfIntervalsInput = input))
        }
    }

    fun setIntervalMinutesInput(index: Int, input: String) {
        if (input.isEmpty() || input.all { it.isDigit() }) {
            val newList = _uiState.value.configState.intervalMinutesInput.toMutableList()
            newList[index] = input
            _uiState.value = _uiState.value.copy(configState = _uiState.value.configState.copy(intervalMinutesInput = newList))
        }
    }

    fun setIntervalSecondsInput(index: Int, input: String) {
        if (input.isEmpty() || (input.all { it.isDigit() } && input.toIntOrNull()?.let { it <= 59 } == true)) {
            val newList = _uiState.value.configState.intervalSecondsInput.toMutableList()
            newList[index] = input
            _uiState.value = _uiState.value.copy(configState = _uiState.value.configState.copy(intervalSecondsInput = newList))
        }
    }

    fun setRoundsInput(input: String) {
        val filteredInput = input.filter { it.isDigit() }
        _uiState.value = _uiState.value.copy(configState = _uiState.value.configState.copy(roundsInput = filteredInput))
    }

    fun confirmWorkout(name: String) {
        val config = _uiState.value.configState
        val numberOfIntervals = config.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..MAX_INTERVALS } ?: 2
        val intervals = List(numberOfIntervals) { i ->
            (config.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (config.intervalSecondsInput[i].toIntOrNull() ?: 0)
        }
        val rounds = config.roundsInput.toIntOrNull() ?: 0

        if (rounds > 0 && intervals.all { it > 0 }) {
            saveWorkout(name, intervals, rounds)
            val totalTime = intervals.sum() * rounds.toLong()
            _uiState.value = _uiState.value.copy(
                isDefiningWorkout = false,
                isWorkoutDefined = true,
                isFinished = false,
                runState = WorkoutRunState(
                    intervalsInSeconds = intervals,
                    rounds = rounds,
                    totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime),
                    numberOfIntervals = numberOfIntervals
                ),
                loadedPresetName = name
            )
        }
    }

    fun startWorkout() {
        if (!requireSoundSelected()) return
        if (!_uiState.value.isWorkoutDefined) return

        _uiState.value = _uiState.value.copy(isRunning = true, isFinished = false)
        val runState = _uiState.value.runState
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_START
            putIntegerArrayListExtra(TimerService.EXTRA_INTERVALS, ArrayList(runState.intervalsInSeconds))
            putExtra(TimerService.EXTRA_ROUNDS, runState.rounds)
            putExtra(TimerService.EXTRA_PRESET_NAME, _uiState.value.loadedPresetName)
            putExtra(TimerService.EXTRA_SOUND_URI, _uiState.value.selectedSoundUri.toString())
        }
        getApplication<Application>().startService(intent)
    }

    fun stopWorkout() {
        _uiState.value = _uiState.value.copy(isRunning = false, runState = _uiState.value.runState.copy(remainingTotalTime = 0L))
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_STOP
        }
        getApplication<Application>().startService(intent)
    }

    fun resetWorkout() {
        stopWorkout()
        _uiState.value = TimerUiState().copy(
            selectedSoundUri = _uiState.value.selectedSoundUri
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
            val runState = _uiState.value.runState
            val completedWorkout = CompletedWorkout(name = name, intervals = runState.intervalsInSeconds, rounds = runState.rounds)
            historyRepository.saveCompletedWorkout(completedWorkout)

            _uiState.value = TimerUiState().copy(
                selectedSoundUri = _uiState.value.selectedSoundUri
            )
        }
    }

    fun loadPreset(workout: Workout) {
        val totalTime = workout.intervals.sum() * workout.rounds
        val intervalMinutes = workout.intervals.map { (it / 60).toString() }
        val intervalSeconds = workout.intervals.map { (it % 60).toString() }
        val intervalMinutesInput = List(MAX_INTERVALS) { "" }.toMutableList()
        val intervalSecondsInput = List(MAX_INTERVALS) { "" }.toMutableList()
        workout.intervals.indices.forEach {
            intervalMinutesInput[it] = intervalMinutes[it]
            intervalSecondsInput[it] = intervalSeconds[it]
        }

        _uiState.value = _uiState.value.copy(
            configState = WorkoutConfigState(
                intervalMinutesInput = intervalMinutesInput,
                intervalSecondsInput = intervalSecondsInput,
                numberOfIntervalsInput = workout.intervals.size.toString(),
                roundsInput = workout.rounds.toString()
            ),
            isDefiningWorkout = false,
            isWorkoutDefined = true,
            showLoadDialog = false,
            runState = WorkoutRunState(
                intervalsInSeconds = workout.intervals,
                rounds = workout.rounds,
                totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime.toLong()),
                numberOfIntervals = workout.intervals.size
            ),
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
