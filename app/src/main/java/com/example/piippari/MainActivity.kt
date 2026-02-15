package com.example.piippari

import android.content.Intent
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.*
import kotlin.math.abs

class MainActivity : ComponentActivity() {

    private var timer: CountDownTimer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var selectedSoundUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ringtonePickerLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                }
                if (uri != null) {
                    selectedSoundUri = uri
                }
            }

        setContent {
            MultiAlarmTimer {
                openSoundPicker(ringtonePickerLauncher)
            }
        }
    }

    private fun openSoundPicker(launcher: androidx.activity.result.ActivityResultLauncher<Intent>) {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Valitse hälytysääni")
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, selectedSoundUri)
        launcher.launch(intent)
    }

    @Composable
    fun MultiAlarmTimer(onPickSound: () -> Unit) {

        var timeInput by remember { mutableStateOf("") }
        var totalMinutes by remember { mutableIntStateOf(0) }
        var isTimeSet by remember { mutableStateOf(false) }
        var selectedMinutes by remember { mutableStateOf(setOf<Int>()) }
        var remainingTime by remember { mutableLongStateOf(0L) }
        var isRunning by remember { mutableStateOf(false) }
        val keyboardController = LocalSoftwareKeyboardController.current

        Column(modifier = Modifier.padding(16.dp)) {
            if (!isTimeSet) {
                Text("Aseta kokonaisaika (minuuttia)")

                OutlinedTextField(
                    value = timeInput,
                    onValueChange = { timeInput = it.filter { c -> c.isDigit() } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Kokonaisaika minuutteina") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )

                Spacer(modifier = Modifier.height(12.dp))

                Button(onClick = {
                    totalMinutes = timeInput.toIntOrNull() ?: 0
                    if (totalMinutes > 0) {
                        isTimeSet = true
                        keyboardController?.hide()
                    }
                }) {
                    Text("Aseta aika")
                }
            } else {
                Text("Kokonaisaika: $totalMinutes minuuttia")
                Spacer(modifier = Modifier.height(12.dp))

                Button(onClick = { onPickSound() }) {
                    Text("Valitse hälytysääni")
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (totalMinutes > 0) {
                    Text("Valitse hälytysminuutit:")

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 150.dp),
                        modifier = Modifier.height(200.dp)
                    ) {
                        items((1..totalMinutes).toList()) { minute ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = selectedMinutes.contains(minute),
                                    onCheckedChange = {
                                        selectedMinutes =
                                            if (it) selectedMinutes + minute
                                            else selectedMinutes - minute
                                    }
                                )
                                Text("Minuutti $minute")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Button(
                        onClick = {
                            if (totalMinutes > 0) {
                                isRunning = true
                                startTimer(
                                    totalMinutes = totalMinutes,
                                    alarms = selectedMinutes,
                                    onTick = { remainingTime = it },
                                    onFinish = {
                                        isRunning = false
                                        remainingTime = 0L
                                    }
                                )
                            }
                        },
                        enabled = !isRunning
                    ) {
                        Text("Käynnistä ajastin")
                    }

                    Button(
                        onClick = {
                            stopTimer()
                            isRunning = false
                            remainingTime = 0L
                        },
                        enabled = isRunning
                    ) {
                        Text("Pysäytä ajastin")
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text("Jäljellä: ${remainingTime / 1000} sekuntia")
                Spacer(modifier = Modifier.height(12.dp))

                Button(onClick = {
                    stopTimer()
                    isTimeSet = false
                    timeInput = ""
                    totalMinutes = 0
                    selectedMinutes = emptySet()
                    isRunning = false
                    remainingTime = 0L
                }) {
                    Text("Muuta aikaa")
                }
            }
        }
    }

    private fun startTimer(
        totalMinutes: Int,
        alarms: Set<Int>,
        onTick: (Long) -> Unit,
        onFinish: () -> Unit
    ) {
        val totalMillis = totalMinutes * 60 * 1000L
        val alarmMillis = alarms.map { it * 60 * 1000L }

        timer = object : CountDownTimer(totalMillis, 1000) {

            override fun onTick(millisUntilFinished: Long) {
                onTick(millisUntilFinished)

                val elapsed = totalMillis - millisUntilFinished

                if (alarmMillis.any { abs(elapsed - it) < 500 }) {
                    playAlarmForFiveSeconds()
                }
            }

            override fun onFinish() {
                onFinish()
            }
        }.start()
    }

    private fun stopTimer() {
        timer?.cancel()
        timer = null
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
    }

    private fun playAlarmForFiveSeconds() {
        mediaPlayer?.stop()
        mediaPlayer?.release()

        val soundToPlay = selectedSoundUri ?: "android.resource://$packageName/${R.raw.alarm}".toUri()

        mediaPlayer = MediaPlayer.create(this, soundToPlay)
        mediaPlayer?.start()

        CoroutineScope(Dispatchers.Main).launch {
            delay(5000)
            mediaPlayer?.stop()
            mediaPlayer?.release()
            mediaPlayer = null
        }
    }
}
