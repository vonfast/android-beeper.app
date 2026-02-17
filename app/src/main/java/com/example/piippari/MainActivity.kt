package com.example.piippari

import android.app.AlarmManager
import android.content.Context.ALARM_SERVICE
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.example.piippari.ui.theme.PiippariTheme
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale.getDefault

/**
 * Yhteinen apuobjekti ajanmuotoiluun
 */
object TimeFormatter {
    /**
     * Muotoilee sekunnit muotoon "X min Y sek"
     */
    fun format(seconds: Int): String {
        require(seconds >= 0) { "Seconds cannot be negative" }
        return "%d min %d sek".format(seconds / 60, seconds % 60)
    }

    /**
     * Muotoilee aikaleiman muotoon "dd.MM.yyyy HH:mm"
     */
    fun formatTimestamp(timestamp: Long): String {
        val sdf = SimpleDateFormat("dd.MM.yyyy HH:mm", getDefault())
        return sdf.format(Date(timestamp))
    }

    /**
     * Muotoilee ajan muotoon "MM:SS" (kaksinumeroisena)
     */
    fun formatTime(milliseconds: Long): String {
        val totalSeconds = milliseconds / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "%02d:%02d".format(minutes, seconds)
    }
}

class MainActivity : ComponentActivity() {

    private val timerViewModel: TimerViewModel by viewModels()
    private var permissionRequested = false

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            result.data?.let { data ->
                val uri = IntentCompat.getParcelableExtra(
                    data,
                    RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                    Uri::class.java
                )
                uri?.let { timerViewModel.setSelectedSoundUri(it) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            PiippariTheme {
                LaunchedEffect(Unit) {
                    timerViewModel.closeAppEvent.collectLatest {
                        finish()
                    }
                }

                // Tarkista ja pyydä tarkkojen hälytysten lupa
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    RequestExactAlarmPermission(
                        alreadyRequested = permissionRequested,
                        onRequested = { permissionRequested = true }
                    )
                }

                WorkoutScreen(timerViewModel, ringtonePickerLauncher)
            }
        }
    }
}

/**
 * Komponentti tarkan hälytyksen luvan pyytämiseen
 */
@Suppress("UNUSED_VARIABLE")
@Composable
fun RequestExactAlarmPermission(
    alreadyRequested: Boolean,
    onRequested: () -> Unit
) {
    val context = LocalContext.current

    LaunchedEffect(alreadyRequested) {
        val alarmManager = context.getSystemService(ALARM_SERVICE) as AlarmManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms() &&
            !alreadyRequested) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                context.startActivity(intent)
                onRequested()
            } catch (_: Exception) {
                // Jos käyttäjä kieltää tai tapahtuu virhe, sovellus jatkaa
                // mutta hälytykset eivät välttämättä toimi tarkasti
                onRequested()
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
        when {
            uiState.isDefiningWorkout -> WorkoutDefinition(uiState, viewModel)
            !uiState.isWorkoutDefined -> StartScreen(uiState, viewModel, ringtonePickerLauncher)
            uiState.isRunning -> WorkoutInProgress(uiState, viewModel)
            uiState.isFinished -> WorkoutSummary(viewModel)
            else -> WorkoutReady(uiState, viewModel)
        }
    }

    // Dialogit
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
fun StartScreen(
    uiState: TimerUiState,
    viewModel: TimerViewModel,
    ringtonePickerLauncher: ActivityResultLauncher<Intent>
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "HIIT-Piippari",
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(bottom = 32.dp)
        )

        Button(
            onClick = {
                try {
                    val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Valitse hälytysääni")
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, uiState.selectedSoundUri)
                    }
                    ringtonePickerLauncher.launch(intent)
                } catch (_: Exception) { }
            },
            modifier = Modifier.semantics { contentDescription = "Valitse hälytysääni" }
        ) {
            Text("Valitse ääni")
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { viewModel.startDefiningWorkout() },
            modifier = Modifier.semantics { contentDescription = "Luo uusi harjoitus" }
        ) {
            Text("Uusi harjoitus")
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { viewModel.showLoadDialog() },
            modifier = Modifier.semantics { contentDescription = "Lataa aiemmin tallennettu harjoitus" }
        ) {
            Text("Lataa harjoitus")
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { viewModel.showHistoryDialog() },
            modifier = Modifier.semantics { contentDescription = "Näytä harjoitushistoria" }
        ) {
            Text("Historia")
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { viewModel.onCloseApp() },
            modifier = Modifier.semantics { contentDescription = "Sulje sovellus" }
        ) {
            Text("Sulje sovellus")
        }
    }
}

@Composable
fun TimeInput(
    label: String,
    minutesValue: String,
    onMinutesChange: (String) -> Unit,
    secondsValue: String,
    onSecondsChange: (String) -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = minutesValue,
                onValueChange = { value -> if (value.isEmpty() || value.all { it.isDigit() }) onMinutesChange(value) },
                label = { Text("Min") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(100.dp),
                singleLine = true,
                isError = minutesValue.isNotEmpty() && minutesValue.toIntOrNull() == null
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(":", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = secondsValue,
                onValueChange = { value -> if (value.isEmpty() || (value.all { it.isDigit() } && value.toIntOrNull()?.let { it <= 59 } == true)) onSecondsChange(value) },
                label = { Text("Sek") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(100.dp),
                singleLine = true,
                isError = secondsValue.isNotEmpty() && (secondsValue.toIntOrNull() == null || secondsValue.toIntOrNull()?.let { it > 59 } == true)
            )
        }
    }
}

@Composable
fun WorkoutDefinition(uiState: TimerUiState, viewModel: TimerViewModel) {
    val numberOfIntervals = uiState.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Määritä harjoitus",
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = uiState.numberOfIntervalsInput,
            onValueChange = { viewModel.setNumberOfIntervalsInput(it) },
            label = { Text("Intervallien lukumäärä (2-6)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(200.dp),
            singleLine = true,
            isError = uiState.numberOfIntervalsInput.toIntOrNull()?.let { it !in 2..6 } ?: uiState.numberOfIntervalsInput.isNotEmpty()
        )
        Spacer(modifier = Modifier.height(16.dp))

        for (index in 0 until numberOfIntervals) {
            TimeInput(
                label = "Intervalli ${index + 1}",
                minutesValue = uiState.intervalMinutesInput[index],
                onMinutesChange = { viewModel.setIntervalMinutesInput(index, it) },
                secondsValue = uiState.intervalSecondsInput[index],
                onSecondsChange = { viewModel.setIntervalSecondsInput(index, it) }
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        OutlinedTextField(
            value = uiState.roundsInput,
            onValueChange = { viewModel.setRoundsInput(it) },
            label = { Text("Kierrosten määrä") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            isError = uiState.roundsInput.isNotEmpty() && (uiState.roundsInput.toIntOrNull() == null || uiState.roundsInput.toIntOrNull()!! < 1)
        )
        Spacer(modifier = Modifier.height(32.dp))

        val canConfirm = (uiState.roundsInput.toIntOrNull() ?: 0) > 0 &&
                (uiState.numberOfIntervalsInput.toIntOrNull() in 2..6) &&
                List(numberOfIntervals) { i ->
                    (uiState.intervalMinutesInput[i].toIntOrNull() ?: 0) * 60 + (uiState.intervalSecondsInput[i].toIntOrNull() ?: 0)
                }.any { it > 0 }

        Row {
            Button(
                onClick = { viewModel.cancelDefiningWorkout() },
            ) {
                Text("Takaisin")
            }
            Spacer(modifier = Modifier.width(16.dp))
            Button(
                onClick = { viewModel.confirmWorkout() },
                enabled = canConfirm
            ) {
                Text("Vahvista")
            }
        }
    }
}

@Composable
fun WorkoutReady(
    uiState: TimerUiState,
    viewModel: TimerViewModel
) {
    Text(
        text = "Harjoitus valmiina",
        style = MaterialTheme.typography.headlineMedium
    )

    Spacer(modifier = Modifier.height(16.dp))

    Column(modifier = Modifier.semantics { contentDescription = "Harjoituksen yhteenveto" }) {
        uiState.intervalsInSeconds.forEachIndexed { index, seconds ->
            Text("Intervalli ${index + 1}: ${TimeFormatter.format(seconds)}")
        }
        Text("Kierrokset: ${uiState.rounds}")
    }

    Spacer(modifier = Modifier.height(16.dp))

    val totalMinutes = uiState.totalWorkoutTime / 1000 / 60
    val totalSeconds = (uiState.totalWorkoutTime / 1000) % 60
    Text(
        text = "Kokonaisaika: $totalMinutes min $totalSeconds sek",
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.semantics {
            contentDescription = "Harjoituksen kokonaisaika: $totalMinutes minuuttia $totalSeconds sekuntia"
        }
    )

    Spacer(modifier = Modifier.height(32.dp))

    Button(
        onClick = { viewModel.startWorkout() },
        modifier = Modifier.semantics { contentDescription = "Käynnistä harjoitus" }
    ) {
        Text("Käynnistä harjoitus")
    }

    Spacer(modifier = Modifier.height(16.dp))

    Row {
        Button(
            onClick = { viewModel.resetWorkout() },
            modifier = Modifier.semantics { contentDescription = "Muokkaa harjoitusta" }
        ) {
            Text("Muokkaa")
        }
        Spacer(modifier = Modifier.width(16.dp))
        Button(
            onClick = { viewModel.showSaveDialog() },
            modifier = Modifier.semantics { contentDescription = "Tallenna harjoitus" }
        ) {
            Text("Tallenna")
        }
    }
}

@Composable
fun WorkoutInProgress(uiState: TimerUiState, viewModel: TimerViewModel) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = uiState.currentPhaseName,
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.semantics { contentDescription = "Nykyinen vaihe: ${uiState.currentPhaseName}" }
        )
        Text(
            text = TimeFormatter.formatTime(uiState.remainingTimeInPhase),
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.semantics {
                val minutes = uiState.remainingTimeInPhase / 1000 / 60
                val seconds = (uiState.remainingTimeInPhase / 1000) % 60
                contentDescription = "Vaihetta jäljellä: $minutes minuuttia $seconds sekuntia"
            }
        )
        Spacer(modifier = Modifier.height(32.dp))
        Text(
            text = "Kokonaisaikaa jäljellä: ${TimeFormatter.formatTime(uiState.remainingTotalTime)}",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics {
                val minutes = uiState.remainingTotalTime / 1000 / 60
                val seconds = (uiState.remainingTotalTime / 1000) % 60
                contentDescription = "Kokonaisaikaa jäljellä: $minutes minuuttia $seconds sekuntia"
            }
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = { viewModel.stopWorkout() },
            modifier = Modifier.semantics { contentDescription = "Pysäytä harjoitus" }
        ) {
            Text("Pysäytä")
        }
    }
}

@Composable
fun WorkoutSummary(viewModel: TimerViewModel) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "Harjoitus suoritettu!",
            style = MaterialTheme.typography.headlineMedium
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = { viewModel.resetWorkout() },
            modifier = Modifier.semantics { contentDescription = "Palaa aloitusnäyttöön" }
        ) {
            Text("Uusi harjoitus")
        }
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
                label = { Text("Harjoituksen nimi") },
                modifier = Modifier.semantics { contentDescription = "Harjoituksen nimi" }
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (presetName.isNotBlank()) {
                        viewModel.savePreset(presetName)
                    }
                },
                enabled = presetName.isNotBlank(),
                modifier = Modifier.semantics { contentDescription = "Tallenna" }
            ) {
                Text("Tallenna")
            }
        },
        dismissButton = {
            Button(
                onClick = { viewModel.hideSaveDialog() },
                modifier = Modifier.semantics { contentDescription = "Peruuta" }
            ) {
                Text("Peruuta")
            }
        }
    )
}

@Composable
fun LoadPresetDialog(viewModel: TimerViewModel) {
    val uiState by viewModel.uiState.collectAsState()

    AlertDialog(
        onDismissRequest = { viewModel.hideLoadDialog() },
        title = { Text("Lataa harjoitus") },
        text = {
            if (uiState.presets.isEmpty()) {
                Text("Ei tallennettuja harjoituksia.")
            } else {
                LazyColumn {
                    items(uiState.presets) { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.loadPreset(preset) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(preset.name)
                            IconButton(onClick = { viewModel.deletePreset(preset.name) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Poista ${preset.name}")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { viewModel.hideLoadDialog() },
                modifier = Modifier.semantics { contentDescription = "Sulje" }
            ) {
                Text("Sulje")
            }
        }
    )
}

@Composable
fun HistoryDialog(viewModel: TimerViewModel) {
    val uiState by viewModel.uiState.collectAsState()

    AlertDialog(
        onDismissRequest = { viewModel.hideHistoryDialog() },
        title = { Text("Harjoitushistoria") },
        text = {
            if (uiState.workoutHistory.isEmpty()) {
                Text("Ei harjoitushistoriaa.")
            } else {
                LazyColumn {
                    items(uiState.workoutHistory) { record ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    "Päivämäärä: ${TimeFormatter.formatTimestamp(record.timestamp)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    "Kokonaisaika: ${TimeFormatter.format(record.totalTimeSeconds)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                record.presetName?.let {
                                    Text(
                                        "Treeni: $it",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                            IconButton(onClick = { viewModel.deleteHistoryRecord(record.timestamp) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Poista harjoitus")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { viewModel.hideHistoryDialog() }) {
                Text("Sulje")
            }
        },
        dismissButton = {
            TextButton(onClick = { viewModel.showLogWorkoutDialog() }) {
                Text("Kirjaa harjoitus")
            }
        }
    )
}

@Composable
fun LogWorkoutDialog(viewModel: TimerViewModel) {
    var minutes by remember { mutableStateOf("") }
    var seconds by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { viewModel.hideLogWorkoutDialog() },
        title = { Text("Kirjaa aiempi harjoitus") },
        text = {
            Column {
                Text("Anna harjoituksen kesto:")
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = minutes,
                        onValueChange = { value -> if (value.isEmpty() || value.all { it.isDigit() }) minutes = value },
                        label = { Text("Minuutit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedTextField(
                        value = seconds,
                        onValueChange = { value -> if (value.isEmpty() || (value.all { it.isDigit() } && value.toIntOrNull()?.let { it <= 59 } == true)) seconds = value },
                        label = { Text("Sekunnit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val totalSeconds = (minutes.toIntOrNull() ?: 0) * 60 + (seconds.toIntOrNull() ?: 0)
                    if (totalSeconds > 0) {
                        viewModel.logWorkout(totalSeconds)
                    }
                },
                enabled = (minutes.toIntOrNull() ?: 0) > 0 || (seconds.toIntOrNull() ?: 0) > 0
            ) {
                Text("Tallenna")
            }
        },
        dismissButton = {
            Button(onClick = { viewModel.hideLogWorkoutDialog() }) {
                Text("Peruuta")
            }
        }
    )
}