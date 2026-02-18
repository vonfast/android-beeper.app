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
import java.util.concurrent.atomic.AtomicBoolean

class TimerViewModel(application: Application) : AndroidViewModel(application), ServiceConnection {

    private val repository: WorkoutRepository
    private val historyRepository: WorkoutHistoryRepository

    private val _uiState = MutableStateFlow(TimerUiState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    private val _closeAppEvent = MutableSharedFlow<Unit>()
    val closeAppEvent = _closeAppEvent.asSharedFlow()

    val allWorkouts: Flow<List<Workout>>
    val allCompletedWorkouts: Flow<List<CompletedWorkout>>

    private val isBound = AtomicBoolean(false)
    private val isWorkoutLogged = AtomicBoolean(false)
    private var timerStateJob: Job? = null
    private var finishedStateJob: Job? = null

    override fun onServiceConnected(className: ComponentName, service: IBinder) {
        val binder = service as TimerService.TimerBinder
        isBound.set(true)

        timerStateJob?.cancel()
        timerStateJob = binder.timerState
            .onEach { timerState ->
                _uiState.value = _uiState.value.copy(
                    isRunning = timerState.isRunning,
                    isPaused = timerState.isPaused,
                    isFinished = timerState.isFinished,
                    runState = timerState.runState
                )
            }.launchIn(viewModelScope)

        finishedStateJob?.cancel()
        finishedStateJob = binder.timerState
            .map { it.isFinished }
            .distinctUntilChanged()
            .onEach { isFinished ->
                if (isFinished && isWorkoutLogged.compareAndSet(false, true)) {
                    // Estä uudelleenkirjaus, jos palveluyhteys katkeaa ja palautuu.
                    // Kirjaa harjoitus vain, jos se on tallennettu esiasetus, jolla on nimi.
                    // Nimeämättömiä harjoituksia ei kirjata.
                    _uiState.value.workoutName?.let {
                        logWorkout(it)
                    }
                }
            }.launchIn(viewModelScope)
    }

    override fun onServiceDisconnected(arg0: ComponentName) {
        timerStateJob?.cancel()
        finishedStateJob?.cancel()
        timerStateJob = null
        finishedStateJob = null
        isBound.set(false)
    }

    init {
        val db = AppDatabase.getDatabase(application)
        repository = WorkoutRepository(db.workoutDao())
        historyRepository = WorkoutHistoryRepository(db.completedWorkoutDao())
        allWorkouts = repository.getAllWorkouts()
        allCompletedWorkouts = historyRepository.getAllCompletedWorkouts()
        Intent(application, TimerService::class.java).also { intent ->
            application.startService(intent)
            application.bindService(intent, this, Context.BIND_AUTO_CREATE)
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (isBound.compareAndSet(true, false)) {
            getApplication<Application>().unbindService(this)
            timerStateJob?.cancel()
            finishedStateJob?.cancel()
            timerStateJob = null
            finishedStateJob = null
        }
        if (!_uiState.value.isRunning) {
            Intent(getApplication(), TimerService::class.java).also { intent ->
                getApplication<Application>().stopService(intent)
            }
        }
    }

    private fun prepareForNewWorkout() {
        isWorkoutLogged.set(false)
    }

    private fun calculateTotalTime(intervals: List<Int>, rounds: Int): Long {
        return intervals.sumOf { it.toLong() } * rounds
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
            _uiState.value = _uiState.value.copy(workoutToDelete = null)
        }
    }

    fun deleteCompletedWorkout(completedWorkout: CompletedWorkout) {
        viewModelScope.launch {
            historyRepository.deleteCompletedWorkout(completedWorkout)
            _uiState.value = _uiState.value.copy(completedWorkoutToDelete = null)
        }
    }

    private fun isSoundSelected(): Boolean {
        return _uiState.value.selectedSoundUri != null
    }

    fun startDefiningWorkout() {
        if (!isSoundSelected()) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            return
        }
        _uiState.value = _uiState.value.copy(showNameForNewWorkoutDialog = true)
    }

    fun cancelDefiningWorkout() {
        _uiState.value = _uiState.value.copy(isDefiningWorkout = false)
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

    fun confirmWorkout() {
        val config = _uiState.value.configState
        val intervals = config.intervalMinutesInput.mapIndexed { i, min ->
            (min.toIntOrNull() ?: 0) * 60 + (config.intervalSecondsInput[i].toIntOrNull() ?: 0)
        }
        val rounds = config.roundsInput.toIntOrNull() ?: 0

        if (rounds > 0 && intervals.all { it > 0 }) {
            prepareForNewWorkout()
            saveWorkout(config.name, intervals, rounds)
            val totalTime = calculateTotalTime(intervals, rounds)
            _uiState.value = _uiState.value.copy(
                isDefiningWorkout = false,
                isWorkoutDefined = true,
                isFinished = false,
                runState = WorkoutRunState(
                    intervalsInSeconds = intervals,
                    rounds = rounds,
                    totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime),
                    numberOfIntervals = intervals.size
                ),
                workoutName = config.name
            )
        }
    }

    fun startWorkout() {
        if (_uiState.value.isRunning) return
        if (!isSoundSelected()) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            return
        }
        if (!_uiState.value.isWorkoutDefined) return

        prepareForNewWorkout()

        val runState = _uiState.value.runState
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_START
            putIntegerArrayListExtra(TimerService.EXTRA_INTERVALS, ArrayList(runState.intervalsInSeconds))
            putExtra(TimerService.EXTRA_ROUNDS, runState.rounds)
            putExtra(TimerService.EXTRA_PRESET_NAME, _uiState.value.workoutName)
            putExtra(TimerService.EXTRA_SOUND_URI, _uiState.value.selectedSoundUri.toString())
        }
        getApplication<Application>().startService(intent)
    }

    fun pauseWorkout() {
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_PAUSE
        }
        getApplication<Application>().startService(intent)
    }

    fun resumeWorkout() {
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_RESUME
        }
        getApplication<Application>().startService(intent)
    }

    fun stopWorkout() {
        val intent = Intent(getApplication(), TimerService::class.java).apply {
            action = TimerService.ACTION_STOP
        }
        getApplication<Application>().startService(intent)
    }

    fun resetWorkout() {
        prepareForNewWorkout()
        // Luo uusi oletustila, mutta säilytä valittu ääni-URI.
        // Tämä nollaa epäsuorasti myös muut tilat, kuten isWorkoutDefined ja showWorkoutFinished.
        _uiState.value = TimerUiState().copy(
            selectedSoundUri = _uiState.value.selectedSoundUri
        )
    }

    fun showLoadDialog() {
        if (!isSoundSelected()) {
            _uiState.value = _uiState.value.copy(showSoundNotSelectedError = true)
            return
        }
        _uiState.value = _uiState.value.copy(showLoadDialog = true)
    }

    fun hideLoadDialog() {
        _uiState.value = _uiState.value.copy(showLoadDialog = false)
    }

    fun showHistoryDialog() {
        if (!isSoundSelected()) {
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
        val runState = _uiState.value.runState
        viewModelScope.launch {
            val completedWorkout = CompletedWorkout(name = name, intervals = runState.intervalsInSeconds, rounds = runState.rounds)
            historyRepository.saveCompletedWorkout(completedWorkout)

            _uiState.value = _uiState.value.copy(showWorkoutFinished = true)
        }
    }

    fun loadPreset(workout: Workout) {
        prepareForNewWorkout()
        val totalTime = calculateTotalTime(workout.intervals, workout.rounds)
        _uiState.value = _uiState.value.copy(
            configState = WorkoutConfigState.fromWorkout(workout),
            isDefiningWorkout = false,
            isWorkoutDefined = true,
            showLoadDialog = false,
            runState = WorkoutRunState(
                intervalsInSeconds = workout.intervals,
                rounds = workout.rounds,
                totalWorkoutTime = TimeUnit.SECONDS.toMillis(totalTime),
                numberOfIntervals = workout.intervals.size
            ),
            workoutName = workout.name
        )
    }

    fun setSelectedSoundUri(uri: Uri?) {
        _uiState.value = _uiState.value.copy(selectedSoundUri = uri, showSoundNotSelectedError = false)
    }

    fun nameNewWorkout(name: String) {
        _uiState.value = _uiState.value.copy(
            showNameForNewWorkoutDialog = false,
            isDefiningWorkout = true,
            configState = WorkoutConfigState(name = name)
        )
    }

    fun cancelNameNewWorkout() {
        _uiState.value = _uiState.value.copy(showNameForNewWorkoutDialog = false)
    }

    fun addInterval() {
        val config = _uiState.value.configState
        val newMinutes = config.intervalMinutesInput + ""
        val newSeconds = config.intervalSecondsInput + ""
        _uiState.value = _uiState.value.copy(
            configState = config.copy(
                intervalMinutesInput = newMinutes,
                intervalSecondsInput = newSeconds
            )
        )
    }

    fun removeInterval(index: Int) {
        val config = _uiState.value.configState
        if (config.intervalMinutesInput.size > 1) {
            val newMinutes = config.intervalMinutesInput.toMutableList().apply { removeAt(index) }
            val newSeconds = config.intervalSecondsInput.toMutableList().apply { removeAt(index) }
            _uiState.value = _uiState.value.copy(
                configState = config.copy(
                    intervalMinutesInput = newMinutes,
                    intervalSecondsInput = newSeconds
                )
            )
        }
    }

    fun onPermissionRequested() {
        _uiState.value = _uiState.value.copy(permissionRequested = true)
    }

    fun showDeleteWorkoutConfirmation(workout: Workout) {
        _uiState.value = _uiState.value.copy(workoutToDelete = workout)
    }

    fun hideDeleteWorkoutConfirmation() {
        _uiState.value = _uiState.value.copy(workoutToDelete = null)
    }

    fun showDeleteCompletedWorkoutConfirmation(completedWorkout: CompletedWorkout) {
        _uiState.value = _uiState.value.copy(completedWorkoutToDelete = completedWorkout)
    }

    fun hideDeleteCompletedWorkoutConfirmation() {
        _uiState.value = _uiState.value.copy(completedWorkoutToDelete = null)
    }
}
