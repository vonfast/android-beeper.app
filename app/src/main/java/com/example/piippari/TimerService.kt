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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    private var mediaPlayer: MediaPlayer? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val _timerState = MutableStateFlow(TimerUiState())
    val timerState: StateFlow<TimerUiState> = _timerState.asStateFlow()

    private var intervals: List<Int> = emptyList()
    private var rounds: Int = 0
    private var totalWorkoutTime: Long = 0
    private var loadedPresetName: String? = null
    private var soundUri: Uri? = null

    inner class TimerBinder : Binder() {
        val timerState: StateFlow<TimerUiState> get() = this@TimerService.timerState
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        super.onDestroy()
        timer?.cancel()
        mediaPlayer?.release()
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
                startForegroundService()
                startTimer()
            }
            ACTION_STOP -> {
                stopTimer()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startTimer() {
        timer?.cancel()
        _timerState.value = _timerState.value.copy(
            isRunning = true,
            isFinished = false,
            intervalsInSeconds = intervals,
            rounds = rounds,
            totalWorkoutTime = totalWorkoutTime,
            numberOfIntervals = intervals.size,
            loadedPresetName = loadedPresetName
        )

        timer = object : CountDownTimer(totalWorkoutTime, 1000) {
            var currentPhase: String? = null
            override fun onTick(millisUntilFinished: Long) {
                updateUiState(millisUntilFinished)
                updateNotification(millisUntilFinished)
                if (currentPhase != _timerState.value.currentPhaseName) {
                    if(currentPhase != null) { // Don't play on the very first phase
                        playSound()
                    }
                    currentPhase = _timerState.value.currentPhaseName
                }
            }

            override fun onFinish() {
                playSound()
                _timerState.value = _timerState.value.copy(
                    isRunning = false,
                    isFinished = true,
                    remainingTotalTime = 0L,
                    currentPhaseName = "Valmis!",
                    remainingTimeInPhase = 0L
                )
                stopTimer()
            }
        }.start()
    }

    private fun stopTimer() {
        timer?.cancel()
        timer = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun playSound() {
        soundUri?.let { uri ->
            mediaPlayer?.release()
            mediaPlayer = null

            serviceScope.launch {
                val mp = MediaPlayer.create(this@TimerService, uri) ?: return@launch
                mediaPlayer = mp
                mp.start()
                delay(3000)
                try {
                    mp.release()
                } catch (_: IllegalStateException) {
                    // Already released, ignore
                }
                if (mediaPlayer === mp) {
                    mediaPlayer = null
                }
            }
        }
    }

    private fun updateUiState(millisUntilFinished: Long) {
        val elapsedMillis = totalWorkoutTime - millisUntilFinished

        var phaseStartTime = 0L

        repeat(rounds) { roundIndex ->
            intervals.forEachIndexed { index, intervalInSeconds ->
                val intervalMillis = TimeUnit.SECONDS.toMillis(intervalInSeconds.toLong())
                val intervalEnd = phaseStartTime + intervalMillis
                if (elapsedMillis < intervalEnd) {
                    _timerState.value = _timerState.value.copy(
                        currentPhaseName = "Intervalli ${index + 1} (Kierros ${roundIndex + 1})",
                        remainingTimeInPhase = intervalEnd - elapsedMillis,
                        remainingTotalTime = millisUntilFinished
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
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(chan)

        val notificationBuilder = NotificationCompat.Builder(this, channelId)
        val notification = notificationBuilder.setOngoing(true)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Timer Running")
            .setContentText("...")
            .build()
        startForeground(1, notification)
    }

    private fun updateNotification(millisUntilFinished: Long) {
        val remainingTime = formatTime(millisUntilFinished)
        val notificationBuilder = NotificationCompat.Builder(this, "timer_channel")
        val notification = notificationBuilder.setOngoing(true)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Timer Running")
            .setContentText("Remaining: $remainingTime")
            .build()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(1, notification)
    }

    private fun formatTime(millis: Long): String {
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis)
        val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) - TimeUnit.MINUTES.toSeconds(minutes)
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }

    companion object {
        const val ACTION_START = "com.example.piippari.TimerService.ACTION_START"
        const val ACTION_STOP = "com.example.piippari.TimerService.ACTION_STOP"
        const val EXTRA_INTERVALS = "com.example.piippari.TimerService.EXTRA_INTERVALS"
        const val EXTRA_ROUNDS = "com.example.piippari.TimerService.EXTRA_ROUNDS"
        const val EXTRA_PRESET_NAME = "com.example.piippari.TimerService.EXTRA_PRESET_NAME"
        const val EXTRA_SOUND_URI = "com.example.piippari.TimerService.EXTRA_SOUND_URI"
    }
}
