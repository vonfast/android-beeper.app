package com.example.piippari

import android.app.AlarmManager
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.piippari.ui.theme.PiippariTheme
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {

    private val timerViewModel: TimerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ringtonePickerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                it.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                it.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (uri != null) {
                timerViewModel.setSelectedSoundUri(uri)
            }
        }

        setContent {
            PiippariTheme {
                val context = LocalContext.current
                LaunchedEffect(Unit) {
                    timerViewModel.closeAppEvent.collectLatest {
                        finish()
                    }
                }

                val alarmManager = context.getSystemService(ALARM_SERVICE) as AlarmManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    Intent().also { intent ->
                        intent.action = Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM
                        startActivity(intent)
                    }
                }
                WorkoutScreen(timerViewModel, ringtonePickerLauncher)
            }
        }
    }
}

@Composable
fun WorkoutScreen(
    viewModel: TimerViewModel,
    ringtonePickerLauncher: ActivityResultLauncher<Intent>
) {
    val uiState by viewModel.uiState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!uiState.isWorkoutDefined) {
            WorkoutDefinition(uiState, viewModel)
        } else if (uiState.isRunning) {
            WorkoutInProgress(uiState, viewModel)
        } else if (uiState.isFinished) {
            WorkoutSummary(viewModel)
        } else {
            WorkoutReady(uiState, viewModel, ringtonePickerLauncher)
        }
    }

    if (uiState.showSaveDialog) {
        SavePresetDialog(viewModel)
    }

    if (uiState.showLoadDialog) {
        LoadPresetDialog(viewModel)
    }

    if (uiState.showHistoryDialog) {
        HistoryDialog(viewModel)
    }

    if (uiState.showLogWorkoutDialog) {
        LogWorkoutDialog(viewModel)
    }
}

@Composable
fun WorkoutDefinition(uiState: TimerUiState, viewModel: TimerViewModel) {
    when (uiState.currentInputStep) {
        0 -> TimeInputStep(uiState, "Lämmittely", uiState.warmupMinutesInput, { viewModel.setWarmupMinutesInput(it) }, uiState.warmupSecondsInput, { viewModel.setWarmupSecondsInput(it) }, { viewModel.nextInputStep() })
        1 -> TimeInputStep(uiState, "Intervalli 1", uiState.interval1MinutesInput, { viewModel.setInterval1MinutesInput(it) }, uiState.interval1SecondsInput, { viewModel.setInterval1SecondsInput(it) }, { viewModel.nextInputStep() }, { viewModel.previousInputStep() })
        2 -> TimeInputStep(uiState, "Intervalli 2", uiState.interval2MinutesInput, { viewModel.setInterval2MinutesInput(it) }, uiState.interval2SecondsInput, { viewModel.setInterval2SecondsInput(it) }, { viewModel.nextInputStep() }, { viewModel.previousInputStep() })
        3 -> RoundsInputStep(uiState, "Kierrokset", uiState.roundsInput, { viewModel.setRoundsInput(it) }, { viewModel.nextInputStep() }, { viewModel.previousInputStep() })
        4 -> TimeInputStep(uiState, "Jäähdyttely", uiState.cooldownMinutesInput, { viewModel.setCooldownMinutesInput(it) }, uiState.cooldownSecondsInput, { viewModel.setCooldownSecondsInput(it) }, { viewModel.confirmWorkout() }, { viewModel.previousInputStep() })
    }

    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = { viewModel.showLoadDialog() }) {
        Text("Lataa harjoitus")
    }
    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = { viewModel.showHistoryDialog() }) {
        Text("Historia")
    }
}

@Composable
fun TimeInputStep(
    uiState: TimerUiState,
    label: String, 
    minutesValue: String, 
    onMinutesChange: (String) -> Unit, 
    secondsValue: String, 
    onSecondsChange: (String) -> Unit, 
    onNext: () -> Unit, 
    onBack: (() -> Unit)? = null
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = minutesValue,
                onValueChange = onMinutesChange,
                label = { Text("Min") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(100.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(":")
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = secondsValue,
                onValueChange = onSecondsChange,
                label = { Text("Sek") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(100.dp)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row {
            onBack?.let {
                Button(onClick = it) {
                    Text("Takaisin")
                }
                Spacer(modifier = Modifier.width(16.dp))
            }
            Button(onClick = onNext) {
                Text(if (uiState.currentInputStep < 4) "Seuraava" else "Vahvista")
            }
        }
    }
}

@Composable
fun RoundsInputStep(uiState: TimerUiState, label: String, value: String, onValueChange: (String) -> Unit, onNext: () -> Unit, onBack: (() -> Unit)? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row {
            onBack?.let {
                Button(onClick = it) {
                    Text("Takaisin")
                }
                Spacer(modifier = Modifier.width(16.dp))
            }
            Button(onClick = onNext) {
                Text(if (uiState.currentInputStep < 4) "Seuraava" else "Vahvista")
            }
        }
    }
}


@Composable
fun WorkoutReady(
    uiState: TimerUiState,
    viewModel: TimerViewModel,
    ringtonePickerLauncher: ActivityResultLauncher<Intent>
) {
    fun formatTime(timeInSeconds: Int) = "%d min %d sek".format(timeInSeconds / 60, timeInSeconds % 60)

    Text("Harjoitus valmiina", style = MaterialTheme.typography.headlineMedium)
    Spacer(modifier = Modifier.height(16.dp))
    Text("Lämmittely: ${formatTime(uiState.warmupInSeconds)}")
    Text("Intervalli 1: ${formatTime(uiState.interval1InSeconds)}")
    Text("Intervalli 2: ${formatTime(uiState.interval2InSeconds)}")
    Text("Kierrokset: ${uiState.rounds}")
    Text("Jäähdyttely: ${formatTime(uiState.cooldownInSeconds)}")
    Spacer(modifier = Modifier.height(16.dp))
    val totalMinutes = uiState.totalWorkoutTime / 1000 / 60
    val totalSeconds = (uiState.totalWorkoutTime / 1000) % 60
    Text("Kokonaisaika: $totalMinutes min $totalSeconds sek", style = MaterialTheme.typography.bodyLarge)
    Spacer(modifier = Modifier.height(32.dp))

    Button(onClick = { viewModel.startWorkout() }) {
        Text("Käynnistä harjoitus")
    }

    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = { 
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Valitse hälytysääni")
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, uiState.selectedSoundUri)
        ringtonePickerLauncher.launch(intent)
    }) {
        Text("Valitse hälytysääni")
    }
    
    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = { viewModel.showSaveDialog() }) {
        Text("Tallenna harjoitus")
    }

    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = { viewModel.resetWorkout() }) {
        Text("Muuta harjoitusta")
    }
}

@Composable
fun WorkoutInProgress(uiState: TimerUiState, viewModel: TimerViewModel) {
    Text(uiState.currentPhaseName, style = MaterialTheme.typography.headlineMedium)
    Spacer(modifier = Modifier.height(16.dp))
    val phaseMinutes = (uiState.remainingTimeInPhase / 1000) / 60
    val phaseSeconds = (uiState.remainingTimeInPhase / 1000) % 60
    Text("Vaihetta jäljellä: %02d:%02d".format(phaseMinutes, phaseSeconds), style = MaterialTheme.typography.headlineLarge)
    Spacer(modifier = Modifier.height(16.dp))
    val totalMinutes = (uiState.remainingTotalTime / 1000) / 60
    val totalSeconds = (uiState.remainingTotalTime / 1000) % 60
    Text("Kokonaisaikaa jäljellä: %02d:%02d".format(totalMinutes, totalSeconds))
    Spacer(modifier = Modifier.height(32.dp))
    Button(onClick = { viewModel.stopWorkout() }) {
        Text("Pysäytä")
    }
}

@Composable
fun WorkoutSummary(viewModel: TimerViewModel) {
    Text("Harjoitus valmis!", style = MaterialTheme.typography.headlineLarge)
    Spacer(modifier = Modifier.height(16.dp))
    Text("Hienoa työtä!")
    Spacer(modifier = Modifier.height(32.dp))
    Button(onClick = { viewModel.resetWorkout() }) {
        Text("Uusi harjoitus")
    }
    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = { viewModel.showSaveDialog() }) {
        Text("Tallenna harjoitus")
    }
    Spacer(modifier = Modifier.height(16.dp))
    Button(onClick = { viewModel.onCloseApp() }) {
        Text("Sulje")
    }
}

@Composable
fun SavePresetDialog(viewModel: TimerViewModel) {
    var presetName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { viewModel.hideSaveDialog() },
        title = { Text("Tallenna harjoitus") },
        text = {
            OutlinedTextField(
                value = presetName,
                onValueChange = { presetName = it },
                label = { Text("Harjoituksen nimi") })
        },
        confirmButton = {
            Button(onClick = {
                viewModel.savePreset(presetName)
            }) {
                Text("Tallenna")
            }
        },
        dismissButton = {
            Button(onClick = { viewModel.hideSaveDialog() }) {
                Text("Peruuta")
            }
        }
    )
}

@Composable
fun LoadPresetDialog(viewModel: TimerViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    fun formatTime(timeInSeconds: Int) = "%d min %d sek".format(timeInSeconds / 60, timeInSeconds % 60)

    AlertDialog(
        onDismissRequest = { viewModel.hideLoadDialog() },
        title = { Text("Lataa harjoitus") },
        text = {
            LazyColumn {
                items(uiState.presets) { preset ->
                    ListItem(
                        headlineContent = { Text(preset.name) },
                        supportingContent = {
                            Text("Lämmittely: ${formatTime(preset.warmupInSeconds)}, Intervalli 1: ${formatTime(preset.interval1InSeconds)}, Intervalli 2: ${formatTime(preset.interval2InSeconds)}, Kierrokset: ${preset.rounds}, Jäähdyttely: ${formatTime(preset.cooldownInSeconds)}")
                        },
                        modifier = Modifier.clickable {
                            viewModel.loadPreset(preset)
                        },
                        trailingContent = {
                            IconButton(onClick = {
                                viewModel.deletePreset(preset)
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Poista harjoitus")
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { viewModel.hideLoadDialog() }) {
                Text("Sulje")
            }
        }
    )
}

@Composable
fun HistoryDialog(viewModel: TimerViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    fun formatTimestamp(timestamp: Long): String {
        val sdf = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    AlertDialog(
        onDismissRequest = { viewModel.hideHistoryDialog() },
        title = { Text("Harjoitushistoria") },
        text = {
            LazyColumn {
                items(uiState.history) { log ->
                    ListItem(
                        headlineContent = { Text(formatTimestamp(log.timestamp)) },
                        supportingContent = {
                            val durationText = "Kesto: ${log.totalDuration / 60} min ${log.totalDuration % 60} sek"
                            val presetText = log.presetName?.let { " - $it" } ?: ""
                            Text("$durationText$presetText")
                        },
                        trailingContent = {
                            IconButton(onClick = { viewModel.deleteHistoryLog(log) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Poista")
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { viewModel.hideHistoryDialog() }) {
                Text("Sulje")
            }
        }
    )
}

@Composable
fun LogWorkoutDialog(viewModel: TimerViewModel) {
    AlertDialog(
        onDismissRequest = { viewModel.logWorkoutConfirmation(false) },
        title = { Text("Tallenna harjoitus") },
        text = { Text("Haluatko tallentaa suoritetun harjoituksen historiaan?") },
        confirmButton = {
            Button(onClick = { viewModel.logWorkoutConfirmation(true) }) {
                Text("Tallenna")
            }
        },
        dismissButton = {
            Button(onClick = { viewModel.logWorkoutConfirmation(false) }) {
                Text("Älä tallenna")
            }
        }
    )
}
