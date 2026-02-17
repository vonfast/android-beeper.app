package com.example.piippari

import android.app.Activity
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
import androidx.compose.foundation.text.KeyboardOptions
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

/**
 * Laajennusfunktio merkkijonon muuntamiseen sekunneiksi
 * Palauttaa null, jos muunnos epäonnistuu tai arvo on negatiivinen
 */
fun String.toSecondsOrNull(): Int? {
    return this.toIntOrNull()?.takeIf { it >= 0 }
}

class MainActivity : ComponentActivity() {

    private val timerViewModel: TimerViewModel by viewModels()
    private var permissionRequested = false

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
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
            !uiState.isWorkoutDefined -> WorkoutDefinition(uiState, viewModel)
            uiState.isRunning -> WorkoutInProgress(uiState, viewModel)
            uiState.isFinished -> WorkoutSummary(viewModel)
            else -> WorkoutReady(uiState, viewModel, ringtonePickerLauncher)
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
fun WorkoutDefinition(uiState: TimerUiState, viewModel: TimerViewModel) {
    val numberOfIntervals = uiState.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2

    when (uiState.currentInputStep) {
        0 -> TimeInputStep(
            uiState = uiState,
            label = "Lämmittely",
            minutesValue = uiState.warmupMinutesInput,
            onMinutesChange = { viewModel.setWarmupMinutesInput(it) },
            secondsValue = uiState.warmupSecondsInput,
            onSecondsChange = { viewModel.setWarmupSecondsInput(it) },
            onNext = { viewModel.nextInputStep() }
        )
        1 -> NumberOfIntervalsStep(
            value = uiState.numberOfIntervalsInput,
            onValueChange = { viewModel.setNumberOfIntervalsInput(it) },
            onNext = { viewModel.nextInputStep() },
            onBack = { viewModel.previousInputStep() }
        )
        in 2 until 2 + numberOfIntervals -> {
            val intervalIndex = uiState.currentInputStep - 2
            TimeInputStep(
                uiState = uiState,
                label = "Intervalli ${intervalIndex + 1}",
                minutesValue = uiState.intervalMinutesInput[intervalIndex],
                onMinutesChange = { viewModel.setIntervalMinutesInput(intervalIndex, it) },
                secondsValue = uiState.intervalSecondsInput[intervalIndex],
                onSecondsChange = { viewModel.setIntervalSecondsInput(intervalIndex, it) },
                onNext = { viewModel.nextInputStep() },
                onBack = { viewModel.previousInputStep() }
            )
        }
        2 + numberOfIntervals -> RoundsInputStep(
            uiState = uiState,
            label = "Kierrokset",
            value = uiState.roundsInput,
            onValueChange = { viewModel.setRoundsInput(it) },
            onNext = { viewModel.nextInputStep() },
            onBack = { viewModel.previousInputStep() }
        )
        3 + numberOfIntervals -> TimeInputStep(
            uiState = uiState,
            label = "Jäähdyttely",
            minutesValue = uiState.cooldownMinutesInput,
            onMinutesChange = { viewModel.setCooldownMinutesInput(it) },
            secondsValue = uiState.cooldownSecondsInput,
            onSecondsChange = { viewModel.setCooldownSecondsInput(it) },
            onNext = { viewModel.confirmWorkout() },
            onBack = { viewModel.previousInputStep() },
            isLastStep = true
        )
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
}
@Composable
fun NumberOfIntervalsStep(
    value: String,
    onValueChange: (String) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "Intervallien lukumäärä",
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(modifier = Modifier.height(16.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text("2-6") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(100.dp),
            singleLine = true,
            isError = value.toIntOrNull()?.let { it < 2 || it > 6 } ?: false
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row {
            Button(onClick = onBack) {
                Text("Takaisin")
            }
            Spacer(modifier = Modifier.width(16.dp))
            Button(
                onClick = onNext,
                enabled = value.toIntOrNull()?.let { it in 2..6 } ?: false
            ) {
                Text("Seuraava")
            }
        }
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
    onBack: (() -> Unit)? = null,
    isLastStep: Boolean = false
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { contentDescription = label }
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = minutesValue,
                onValueChange = { value ->
                    if (value.isEmpty() || value.all { it.isDigit() }) {
                        onMinutesChange(value)
                    }
                },
                label = { Text("Min") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .width(100.dp)
                    .semantics { contentDescription = "Minuutit" },
                singleLine = true,
                isError = minutesValue.isNotEmpty() && minutesValue.toIntOrNull() == null
            )

            Spacer(modifier = Modifier.width(8.dp))
            Text(":", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.width(8.dp))

            OutlinedTextField(
                value = secondsValue,
                onValueChange = { value ->
                    if (value.isEmpty() || (value.all { it.isDigit() } &&
                                value.toIntOrNull()?.let { it <= 59 } == true)) {
                        onSecondsChange(value)
                    }
                },
                label = { Text("Sek") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .width(100.dp)
                    .semantics { contentDescription = "Sekunnit" },
                singleLine = true,
                isError = secondsValue.isNotEmpty() &&
                        (secondsValue.toIntOrNull() == null ||
                                secondsValue.toIntOrNull()?.let { it > 59 } == true)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row {
            onBack?.let {
                Button(
                    onClick = it,
                    modifier = Modifier.semantics { contentDescription = "Palaa edelliseen vaiheeseen" }
                ) {
                    Text("Takaisin")
                }
                Spacer(modifier = Modifier.width(16.dp))
            }

            val isValid = (minutesValue.toSecondsOrNull() != null || secondsValue.toSecondsOrNull() != null) &&
                    (secondsValue.isEmpty() || (secondsValue.toIntOrNull()?.let { it <= 59 } ?: false))

            Button(
                onClick = onNext,
                enabled = isValid,
                modifier = Modifier.semantics {
                    contentDescription = if (isLastStep) "Vahvista harjoitus" else "Siirry seuraavaan vaiheeseen"
                }
            ) {
                Text(if (isLastStep) "Vahvista" else "Seuraava")
            }
        }
    }
}

@Composable
fun RoundsInputStep(
    uiState: TimerUiState,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    onNext: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { contentDescription = label }
        )

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedTextField(
            value = value,
            onValueChange = { newValue ->
                // Salli vain numerot ja vähintään 1
                if (newValue.isEmpty() || (newValue.all { it.isDigit() } &&
                            newValue.toIntOrNull()?.let { it > 0 } == true)) {
                    onValueChange(newValue)
                }
            },
            label = { Text("Kierrosten määrä") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.semantics { contentDescription = "Kierrosten määrä" },
            singleLine = true,
            isError = value.isNotEmpty() &&
                    (value.toIntOrNull() == null || value.toIntOrNull()?.let { it < 1 } == true)
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row {
            onBack?.let {
                Button(
                    onClick = it,
                    modifier = Modifier.semantics { contentDescription = "Palaa edelliseen vaiheeseen" }
                ) {
                    Text("Takaisin")
                }
                Spacer(modifier = Modifier.width(16.dp))
            }

            val isValid = value.toIntOrNull()?.let { it > 0 } == true
            val numberOfIntervals = uiState.numberOfIntervalsInput.toIntOrNull() ?: 2
            val isLastStep = uiState.currentInputStep >= 2 + numberOfIntervals

            Button(
                onClick = onNext,
                enabled = isValid,
                modifier = Modifier.semantics {
                    contentDescription = if (isLastStep) "Vahvista harjoitus" else "Siirry seuraavaan vaiheeseen"
                }
            ) {
                Text(if (isLastStep) "Vahvista" else "Seuraava")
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
    Text(
        text = "Harjoitus valmiina",
        style = MaterialTheme.typography.headlineMedium
    )

    Spacer(modifier = Modifier.height(16.dp))

    Column(modifier = Modifier.semantics { contentDescription = "Harjoituksen yhteenveto" }) {
        Text("Lämmittely: ${TimeFormatter.format(uiState.warmupInSeconds)}")
        uiState.intervalsInSeconds.forEachIndexed { index, seconds ->
            Text("Intervalli ${index + 1}: ${TimeFormatter.format(seconds)}")
        }
        Text("Kierrokset: ${uiState.rounds}")
        Text("Jäähdyttely: ${TimeFormatter.format(uiState.cooldownInSeconds)}")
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
            LazyColumn {
                items(uiState.presets) { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.loadPreset(preset) }
                            .padding(8.dp)
                            .semantics { contentDescription = "Lataa harjoitus: ${preset.name}" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(preset.name)
                        IconButton(
                            onClick = { viewModel.deletePreset(preset) },
                            modifier = Modifier.semantics { contentDescription = "Poista harjoitus: ${preset.name}" }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Poista")
                        }
                    }
                }
            }
        },
        confirmButton = { },
        dismissButton = {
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
            LazyColumn {
                items(uiState.history.sortedByDescending { it.timestamp }) { log ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(TimeFormatter.formatTimestamp(log.timestamp))
                            Text("Kesto: ${TimeFormatter.format(log.totalDuration)}")
                            log.presetName?.let { Text("Harjoitus: $it") }
                        }
                        IconButton(
                            onClick = { viewModel.deleteHistoryLog(log) },
                            modifier = Modifier.semantics { contentDescription = "Poista historiamerkintä: ${TimeFormatter.formatTimestamp(log.timestamp)}" }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Poista")
                        }
                    }
                }
            }
        },
        confirmButton = { },
        dismissButton = {
            Button(
                onClick = { viewModel.hideHistoryDialog() },
                modifier = Modifier.semantics { contentDescription = "Sulje" }
            ) {
                Text("Sulje")
            }
        }
    )
}

@Composable
fun LogWorkoutDialog(viewModel: TimerViewModel) {
    AlertDialog(
        onDismissRequest = { viewModel.logWorkoutConfirmation(false) },
        title = { Text("Tallenna harjoitus historiaan?") },
        confirmButton = {
            Button(onClick = { viewModel.logWorkoutConfirmation(true) }) {
                Text("Kyllä")
            }
        },
        dismissButton = {
            Button(onClick = { viewModel.logWorkoutConfirmation(false) }) {
                Text("Ei")
            }
        }
    )
}