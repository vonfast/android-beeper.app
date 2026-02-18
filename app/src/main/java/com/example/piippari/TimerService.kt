package com.example.piippari

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Binder
import android.os.CountDownTimer
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.example.piippari.data.TimerUiState
import com.example.piippari.data.WorkoutRunState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.TimeUnit

class TimerService : Service() {

    private val binder = TimerBinder()
    private var timer: CountDownTimer? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var soundJob: Job? = null

    private val _timerState = MutableStateFlow(TimerUiState())
    val timerState: StateFlow<TimerUiState> = _timerState.asStateFlow()

    private var intervals: List<Int> = emptyList()
    private var rounds: Int = 0
    private var totalWorkoutTime: Long = 0
    private var remainingTime: Long = 0
    private var loadedPresetName: String? = null
    private var soundUri: Uri? = null

    private lateinit var notificationManager: NotificationManager
    private lateinit var notificationBuilder: NotificationCompat.Builder

    inner class TimerBinder : Binder() {
        val timerState: StateFlow<TimerUiState> get() = this@TimerService.timerState
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        timer?.cancel()
        soundJob?.cancel()
        serviceScope.cancel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val intervalInts = intent.getIntegerArrayListExtra(EXTRA_INTERVALS)
                intervals = intervalInts?.toList() ?: emptyList()
                rounds = intent.getIntExtra(EXTRA_ROUNDS, 0)
                loadedPresetName = intent.getStringExtra(EXTRA_PRESET_NAME)
                intent.getStringExtra(EXTRA_SOUND_URI)?.let {
                    if (it.isNotEmpty()) soundUri = it.toUri()
                }
                totalWorkoutTime = (intervals.sum() * rounds).toLong() * 1000
                remainingTime = totalWorkoutTime
                startForegroundService()
                startTimer(remainingTime)
            }
            ACTION_PAUSE -> {
                pauseTimer()
            }
            ACTION_RESUME -> {
                resumeTimer()
            }
            ACTION_STOP -> {
                _timerState.value = _timerState.value.copy(isRunning = false, runState = _timerState.value.runState.copy(remainingTotalTime = 0L))
                stopTimer()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startTimer(time: Long) {
        timer?.cancel()
        _timerState.value = _timerState.value.copy(
            isRunning = true,
            isFinished = false,
            isPaused = false,
            runState = WorkoutRunState(
                intervalsInSeconds = intervals,
                rounds = rounds,
                totalWorkoutTime = totalWorkoutTime,
                numberOfIntervals = intervals.size
            ),
            loadedPresetName = loadedPresetName
        )

        playSound()

        timer = object : CountDownTimer(time, 1000) {
            var currentPhase: String? = null
            override fun onTick(millisUntilFinished: Long) {
                remainingTime = millisUntilFinished
                updateUiState(millisUntilFinished)
                updateNotification(millisUntilFinished)
                if (currentPhase != _timerState.value.runState.currentPhaseName) {
                    if(currentPhase != null) { // Don't play on the very first phase
                        playSound()
                    }
                    currentPhase = _timerState.value.runState.currentPhaseName
                }
            }

            override fun onFinish() {
                playFinishSound()
                _timerState.value = _timerState.value.copy(
                    isRunning = false,
                    isFinished = true,
                    isPaused = false,
                    runState = _timerState.value.runState.copy(
                        remainingTotalTime = 0L,
                        currentPhaseName = "Valmis!",
                        remainingTimeInPhase = 0L
                    )
                )
                stopTimer(cancelSound = false)
            }
        }.start()
    }

    private fun pauseTimer() {
        timer?.cancel()
        soundJob?.cancel()
        _timerState.value = _timerState.value.copy(isRunning = false, isPaused = true)
    }

    private fun resumeTimer() {
        startTimer(remainingTime)
    }

    private fun stopTimer(cancelSound: Boolean = true) {
        timer?.cancel()
        timer = null
        if (cancelSound) {
            soundJob?.cancel()
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun playSound() {
        soundJob?.cancel()
        soundJob = serviceScope.launch {
            var mediaPlayer: MediaPlayer? = null
            try {
                soundUri?.let { uri ->
                    mediaPlayer = MediaPlayer.create(this@TimerService, uri)
                    mediaPlayer?.start()
                    delay(mediaPlayer?.duration?.toLong() ?: 3000L)
                }
            } finally {
                mediaPlayer?.release()
            }
        }
    }

    private fun playFinishSound() {
        soundJob?.cancel()
        soundJob = serviceScope.launch {
            var mediaPlayer: MediaPlayer? = null
            try {
                soundUri?.let { uri ->
                    mediaPlayer = MediaPlayer.create(this@TimerService, uri)
                    mediaPlayer?.isLooping = true
                    mediaPlayer?.start()
                    delay(5000L)
                }
            } finally {
                mediaPlayer?.release()
            }
        }
    }

    private fun updateUiState(millisUntilFinished: Long) {
        val elapsedMillis = totalWorkoutTime - millisUntilFinished

        var phaseStartTime = 0L

        repeat(rounds) { roundIndex ->
            for ((index, intervalInSeconds) in intervals.withIndex()) {
                val intervalMillis = TimeUnit.SECONDS.toMillis(intervalInSeconds.toLong())
                val intervalEnd = phaseStartTime + intervalMillis
                if (elapsedMillis < intervalEnd) {
                    _timerState.value = _timerState.value.copy(
                        runState = _timerState.value.runState.copy(
                            currentPhaseName = "Intervalli ${index + 1} (Kierros ${roundIndex + 1})",
                            remainingTimeInPhase = intervalEnd - elapsedMillis,
                            remainingTotalTime = millisUntilFinished
                        )
                    )
                    return
                }
                phaseStartTime = intervalEnd
            }
        }
    }

    private fun startForegroundService() {
        val channelId = "timer_channel"
        val channelName = "Timer Service"
        val chan = NotificationChannel(
            channelId,
            channelName,
            NotificationManager.IMPORTANCE_LOW
        )
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(chan)

        notificationBuilder = NotificationCompat.Builder(this, channelId)
            .setOngoing(true)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Timer Running")

        startForeground(1, notificationBuilder.setContentText("...").build())
    }

    private fun updateNotification(millisUntilFinished: Long) {
        val remainingTime = formatTime(millisUntilFinished)
        val notification = notificationBuilder
            .setContentText("Remaining: $remainingTime")
            .build()
        notificationManager.notify(1, notification)
    }

    private fun formatTime(millis: Long): String {
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis)
        val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) - TimeUnit.MINUTES.toSeconds(minutes)
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }

    companion object {
        const val ACTION_START = "com.example.piippari.TimerService.ACTION_START"
        const val ACTION_PAUSE = "com.example.piippari.TimerService.ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.piippari.TimerService.ACTION_RESUME"
        const val ACTION_STOP = "com.example.piippari.TimerService.ACTION_STOP"
        const val EXTRA_INTERVALS = "com.example.piippari.TimerService.EXTRA_INTERVALS"
        const val EXTRA_ROUNDS = "com.example.piippari.TimerService.EXTRA_ROUNDS"
        const val EXTRA_PRESET_NAME = "com.example.piippari.TimerService.EXTRA_PRESET_NAME"
        const val EXTRA_SOUND_URI = "com.example.piippari.TimerService.EXTRA_SOUND_URI"
    }
}
