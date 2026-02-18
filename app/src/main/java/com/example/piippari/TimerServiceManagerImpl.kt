package com.example.piippari

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.example.piippari.data.TimerUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class TimerServiceManagerImpl(
    private val application: Application,
    private val externalScope: CoroutineScope
) : TimerServiceManager, ServiceConnection {

    private var timerService: TimerService.TimerBinder? = null
    private val _timerState = MutableStateFlow<TimerUiState?>(null)
    override val timerState: StateFlow<TimerUiState?> = _timerState.asStateFlow()
    private var timerStateJob: Job? = null
    private var isBound = false

    private fun cleanupConnection() {
        timerStateJob?.cancel()
        timerStateJob = null
        timerService = null
        _timerState.value = null
    }

    override fun onServiceConnected(className: ComponentName, service: IBinder) {
        val binder = service as TimerService.TimerBinder
        timerService = binder
        timerStateJob?.cancel()
        timerStateJob = binder.timerState
            .onEach { _timerState.value = it }
            .launchIn(externalScope)
    }

    override fun onServiceDisconnected(arg0: ComponentName) {
        isBound = false
        cleanupConnection()
    }

    override fun startWorkout(intervals: List<Int>, rounds: Int, presetName: String?, soundUri: String) {
        val intent = Intent(application, TimerService::class.java).apply {
            action = TimerService.ACTION_START
            putIntegerArrayListExtra(TimerService.EXTRA_INTERVALS, ArrayList(intervals))
            putExtra(TimerService.EXTRA_ROUNDS, rounds)
            putExtra(TimerService.EXTRA_PRESET_NAME, presetName)
            putExtra(TimerService.EXTRA_SOUND_URI, soundUri)
        }
        application.startService(intent)
    }

    override fun pauseWorkout() {
        val intent = Intent(application, TimerService::class.java).apply {
            action = TimerService.ACTION_PAUSE
        }
        application.startService(intent)
    }

    override fun resumeWorkout() {
        val intent = Intent(application, TimerService::class.java).apply {
            action = TimerService.ACTION_RESUME
        }
        application.startService(intent)
    }

    override fun stopWorkout() {
        val intent = Intent(application, TimerService::class.java).apply {
            action = TimerService.ACTION_STOP
        }
        application.startService(intent)
    }

    override fun connect() {
        if (isBound) return
        isBound = true
        Intent(application, TimerService::class.java).also { intent ->
            application.bindService(intent, this, Context.BIND_AUTO_CREATE)
        }
    }

    override fun disconnect() {
        if (isBound) {
            application.unbindService(this)
            isBound = false
            cleanupConnection()
        }
    }

    override fun stopService() {
        Intent(application, TimerService::class.java).also { intent ->
            application.stopService(intent)
        }
    }
}
