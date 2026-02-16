package com.example.piippari

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.*
import kotlin.math.abs

data class TimerPreset(val name: String, val totalMinutes: Int, val selectedMinutes: Set<Int>, val soundUri: String?)

class MainActivity : ComponentActivity() {

    private var timer: CountDownTimer? = null
    private var mediaPlayer: MediaPlayer? = null
    private var selectedSoundUri: Uri? = null

    private val prefsName = "TimerPresets"
    private val presetsKey = "presets"
    private val gson = Gson()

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
            MultiAlarmTimer(
                onPickSound = { openSoundPicker(ringtonePickerLauncher) },
                loadPresets = { loadPresets() },
                savePresets = { savePresets(it) },
                getSoundUri = { selectedSoundUri },
                onSetSoundUri = { selectedSoundUri = it }
            )
        }
    }

    private fun openSoundPicker(launcher: ActivityResultLauncher<Intent>) {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Valitse hälytysääni")
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, selectedSoundUri)
        launcher.launch(intent)
    }

    private fun savePresets(presets: List<TimerPreset>) {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = gson.toJson(presets)
        prefs.edit {
            putString(presetsKey, json)
        }
    }

    private fun loadPresets(): List<TimerPreset> {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val json = prefs.getString(presetsKey, null) ?: return emptyList()
        val type = object : TypeToken<List<TimerPreset>>() {}.type
        return gson.fromJson(json, type)
    }

    @Composable
    fun MultiAlarmTimer(
        onPickSound: () -> Unit,
        loadPresets: () -> List<TimerPreset>,
        savePresets: (List<TimerPreset>) -> Unit,
        getSoundUri: () -> Uri?,
        onSetSoundUri: (Uri?) -> Unit
    ) {

        var timeInput by remember { mutableStateOf("") }
        var totalMinutes by remember { mutableIntStateOf(0) }
        var isTimeSet by remember { mutableStateOf(false) }
        var selectedMinutes by remember { mutableStateOf(setOf<Int>()) }
        var remainingTime by remember { mutableLongStateOf(0L) }
        var isRunning by remember { mutableStateOf(false) }
        val keyboardController = LocalSoftwareKeyboardController.current

        var presets by remember { mutableStateOf<List<TimerPreset>>(emptyList()) }
        var showSaveDialog by remember { mutableStateOf(false) }
        var showLoadDialog by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            presets = loadPresets()
        }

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

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    Button(onClick = {
                        totalMinutes = timeInput.toIntOrNull() ?: 0
                        if (totalMinutes > 0) {
                            isTimeSet = true
                            keyboardController?.hide()
                        }
                    }) {
                        Text("Aseta aika")
                    }
                    Button(onClick = { showLoadDialog = true }) {
                        Text("Lataa asetus")
                    }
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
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

                val minutes = (remainingTime / 1000) / 60
                val seconds = (remainingTime / 1000) % 60
                Text("Jäljellä: %02d:%02d".format(minutes, seconds))

                Spacer(modifier = Modifier.height(12.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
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
                    Button(onClick = { showSaveDialog = true }) {
                        Text("Tallenna asetus")
                    }
                }
            }
        }

        if (showSaveDialog) {
            var presetName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showSaveDialog = false },
                title = { Text("Tallenna asetus") },
                text = {
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("Asetuksen nimi") })
                },
                confirmButton = {
                    Button(onClick = {
                        val newPreset = TimerPreset(presetName, totalMinutes, selectedMinutes, getSoundUri()?.toString())
                        val updatedPresets = presets + newPreset
                        savePresets(updatedPresets)
                        presets = updatedPresets
                        showSaveDialog = false
                    }) {
                        Text("Tallenna")
                    }
                },
                dismissButton = {
                    Button(onClick = { showSaveDialog = false }) {
                        Text("Peruuta")
                    }
                }
            )
        }

        if (showLoadDialog) {
            AlertDialog(
                onDismissRequest = { showLoadDialog = false },
                title = { Text("Lataa asetus") },
                text = {
                    LazyColumn {
                        items(presets) { preset ->
                            ListItem(
                                headlineContent = { Text(preset.name) },
                                supportingContent = { val soundText = if (preset.soundUri != null) " (ääni)" else ""
                                    Text("${preset.totalMinutes} min, ${preset.selectedMinutes.size} hälytystä$soundText") },
                                modifier = Modifier.clickable {
                                    totalMinutes = preset.totalMinutes
                                    selectedMinutes = preset.selectedMinutes
                                    timeInput = preset.totalMinutes.toString()
                                    isTimeSet = true
                                    showLoadDialog = false
                                    onSetSoundUri(preset.soundUri?.toUri())
                                },
                                trailingContent = {
                                    IconButton(onClick = {
                                        val updatedPresets = presets.filterNot { it.name == preset.name }
                                        savePresets(updatedPresets)
                                        presets = updatedPresets
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Poista asetus")
                                    }
                                }
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { showLoadDialog = false }) {
                        Text("Sulje")
                    }
                }
            )
        }
    }

    private fun startTimer(
        totalMinutes: Int,
        alarms: Set<Int>,
        onTick: (Long) -> Unit,
        onFinish: () -> Unit
    ) {
        val totalMillis = totalMinutes * 60 * 1000L
        timer = object : CountDownTimer(totalMillis, 1000) {

            override fun onTick(millisUntilFinished: Long) {
                onTick(millisUntilFinished)

                val elapsed = totalMillis - millisUntilFinished

                if (alarms.any { abs(elapsed - (it * 60 * 1000L)) < 500 }) {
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

        val soundToPlay = selectedSoundUri ?: "android.resource://$packageName/${R.raw.beep}".toUri()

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
