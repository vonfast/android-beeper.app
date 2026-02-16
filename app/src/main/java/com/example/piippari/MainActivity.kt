package com.example.piippari

import android.app.Activity
import android.app.Activity.RESULT_OK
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
import java.util.Locale
import android.annotation.SuppressLint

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
    @SuppressLint("SimpleDateFormat")
    @Suppress("RemoveRedundantQualifierName")
    fun formatTimestamp(timestamp: Long): String {
        val sdf = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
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
                val context = LocalContext.current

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
        1 -> TimeInputStep(
            uiState = uiState,
            label = "Intervalli 1",
            minutesValue = uiState.interval1MinutesInput,
            onMinutesChange = { viewModel.setInterval1MinutesInput(it) },
            secondsValue = uiState.interval1SecondsInput,
            onSecondsChange = { viewModel.setInterval1SecondsInput(it) },
            onNext = { viewModel.nextInputStep() },
            onBack = { viewModel.previousInputStep() }
        )
        2 -> TimeInputStep(
            uiState = uiState,
            label = "Intervalli 2",
            minutesValue = uiState.interval2MinutesInput,
            onMinutesChange = { viewModel.setInterval2MinutesInput(it) },
            secondsValue = uiState.interval2SecondsInput,
            onSecondsChange = { viewModel.setInterval2SecondsInput(it) },
            onNext = { viewModel.nextInputStep() },
            onBack = { viewModel.previousInputStep() }
        )
        3 -> RoundsInputStep(
            uiState = uiState,
            label = "Kierrokset",
            value = uiState.roundsInput,
            onValueChange = { viewModel.setRoundsInput(it) },
            onNext = { viewModel.nextInputStep() },
            onBack = { viewModel.previousInputStep() }
        )
        4 -> TimeInputStep(
            uiState = uiState,
            label = "Jäähdyttely",
            minutesValue = uiState.cooldownMinutesInput,
            onMinutesChange = { viewModel.setCooldownMinutesInput(it) },
            secondsValue = uiState.cooldownSecondsInput,
            onSecondsChange = { viewModel.setCooldownSecondsInput(it) },
            onNext = { viewModel.confirmWorkout() },
            onBack = { viewModel.previousInputStep() }
        )
    }

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = { viewModel.showLoadDialog() },
        modifier = Modifier.semantics {
            contentDescription = "Lataa aiemmin tallennettu harjoitus"
        }
    ) {
        Text("Lataa harjoitus")
    }

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = { viewModel.showHistoryDialog() },
        modifier = Modifier.semantics {
            contentDescription = "Näytä harjoitushistoria"
        }
    ) {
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
                    // Salli vain numerot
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
                    // Salli vain numerot ja maksimissaan 59 sekuntia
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
                    modifier = Modifier.semantics {
                        contentDescription = "Palaa edelliseen vaiheeseen"
                    }
                ) {
                    Text("Takaisin")
                }
                Spacer(modifier = Modifier.width(16.dp))
            }

            val isLastStep = uiState.currentInputStep >= 4
            val isValid = minutesValue.toSecondsOrNull() != null &&
                    secondsValue.toSecondsOrNull() != null &&
                    (secondsValue.toIntOrNull()?.let { it <= 59 } ?: false)

            Button(
                onClick = onNext,
                enabled = isValid,
                modifier = Modifier.semantics {
                    contentDescription = if (isLastStep)
                        "Vahvista harjoitus"
                    else
                        "Siirry seuraavaan vaiheeseen"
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
                    modifier = Modifier.semantics {
                        contentDescription = "Palaa edelliseen vaiheeseen"
                    }
                ) {
                    Text("Takaisin")
                }
                Spacer(modifier = Modifier.width(16.dp))
            }

            val isValid = value.toIntOrNull()?.let { it > 0 } == true
            val isLastStep = uiState.currentInputStep >= 4

            Button(
                onClick = onNext,
                enabled = isValid,
                modifier = Modifier.semantics {
                    contentDescription = if (isLastStep)
                        "Vahvista harjoitus"
                    else
                        "Siirry seuraavaan vaiheeseen"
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
        Text("Intervalli 1: ${TimeFormatter.format(uiState.interval1InSeconds)}")
        Text("Intervalli 2: ${TimeFormatter.format(uiState.interval2InSeconds)}")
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
        modifier = Modifier.semantics {
            contentDescription = "Käynnistä harjoitus"
        }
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
            } catch (_: Exception) {
                // Käsittele virhe jos soittoäänen valitsin ei toimi
            }
        },
        modifier = Modifier.semantics {
            contentDescription = "Valitse hälytysääni"
        }
    ) {
        Text("Valitse hälytysääni")
    }

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = { viewModel.showSaveDialog() },
        modifier = Modifier.semantics {
            contentDescription = "Tallenna harjoitus pohjana myöhempää käyttöä varten"
        }
    ) {
        Text("Tallenna harjoitus")
    }

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = { viewModel.resetWorkout() },
        modifier = Modifier.semantics {
            contentDescription = "Muuta harjoituksen asetuksia"
        }
    ) {
        Text("Muuta harjoitusta")
    }
}

@Composable
fun WorkoutInProgress(uiState: TimerUiState, viewModel: TimerViewModel) {
    Text(
        text = uiState.currentPhaseName,
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics {
            contentDescription = "Nykyinen vaihe: ${uiState.currentPhaseName}"
        }
    )

    Spacer(modifier = Modifier.height(16.dp))

    val phaseTimeFormatted = remember(uiState.remainingTimeInPhase) {
        TimeFormatter.formatTime(uiState.remainingTimeInPhase)
    }

    Text(
        text = "Vaihetta jäljellä: $phaseTimeFormatted",
        style = MaterialTheme.typography.headlineLarge,
        modifier = Modifier.semantics {
            contentDescription = "Vaihetta jäljellä $phaseTimeFormatted"
        }
    )

    Spacer(modifier = Modifier.height(16.dp))

    val totalTimeFormatted = remember(uiState.remainingTotalTime) {
        TimeFormatter.formatTime(uiState.remainingTotalTime)
    }

    Text(
        text = "Kokonaisaikaa jäljellä: $totalTimeFormatted",
        modifier = Modifier.semantics {
            contentDescription = "Kokonaisaikaa jäljellä $totalTimeFormatted"
        }
    )

    Spacer(modifier = Modifier.height(32.dp))

    Button(
        onClick = { viewModel.stopWorkout() },
        modifier = Modifier.semantics {
            contentDescription = "Pysäytä harjoitus"
        }
    ) {
        Text("Pysäytä")
    }
}

@Composable
fun WorkoutSummary(viewModel: TimerViewModel) {
    Text(
        text = "Harjoitus valmis!",
        style = MaterialTheme.typography.headlineLarge
    )

    Spacer(modifier = Modifier.height(16.dp))

    Text("Hienoa työtä!")

    Spacer(modifier = Modifier.height(32.dp))

    Button(
        onClick = { viewModel.resetWorkout() },
        modifier = Modifier.semantics {
            contentDescription = "Aloita uusi harjoitus"
        }
    ) {
        Text("Uusi harjoitus")
    }

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = { viewModel.showSaveDialog() },
        modifier = Modifier.semantics {
            contentDescription = "Tallenna harjoitus pohjana"
        }
    ) {
        Text("Tallenna harjoitus")
    }

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = { viewModel.onCloseApp() },
        modifier = Modifier.semantics {
            contentDescription = "Sulje sovellus"
        }
    ) {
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
                label = { Text("Harjoituksen nimi") },
                singleLine = true,
                modifier = Modifier.semantics {
                    contentDescription = "Syötä harjoituksen nimi"
                }
            )
        },
        confirmButton = {
            Button(
                onClick = { viewModel.savePreset(presetName.trim()) },
                enabled = presetName.trim().isNotEmpty(),
                modifier = Modifier.semantics {
                    contentDescription = "Tallenna harjoitus"
                }
            ) {
                Text("Tallenna")
            }
        },
        dismissButton = {
            Button(
                onClick = { viewModel.hideSaveDialog() },
                modifier = Modifier.semantics {
                    contentDescription = "Peruuta tallentaminen"
                }
            ) {
                Text("Peruuta")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoadPresetDialog(viewModel: TimerViewModel) {
    val uiState by viewModel.uiState.collectAsState()

    AlertDialog(
        onDismissRequest = { viewModel.hideLoadDialog() },
        title = { Text("Lataa harjoitus") },
        text = {
            if (uiState.presets.isEmpty()) {
                Text(
                    text = "Ei tallennettuja harjoituksia",
                    modifier = Modifier.padding(16.dp)
                )
            } else {
                LazyColumn {
                    items(uiState.presets) { preset ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = preset.name,
                                    modifier = Modifier.semantics {
                                        contentDescription = "Harjoitus: ${preset.name}"
                                    }
                                )
                            },
                            supportingContent = {
                                val details = buildString {
                                    append("Lämmittely: ${TimeFormatter.format(preset.warmupInSeconds)}, ")
                                    append("Intervalli 1: ${TimeFormatter.format(preset.interval1InSeconds)}, ")
                                    append("Intervalli 2: ${TimeFormatter.format(preset.interval2InSeconds)}, ")
                                    append("Kierrokset: ${preset.rounds}, ")
                                    append("Jäähdyttely: ${TimeFormatter.format(preset.cooldownInSeconds)}")
                                }
                                Text(
                                    text = details,
                                    modifier = Modifier.semantics {
                                        contentDescription = details
                                    }
                                )
                            },
                            modifier = Modifier
                                .clickable { viewModel.loadPreset(preset) }
                                .semantics {
                                    contentDescription = "Lataa harjoitus ${preset.name}"
                                },
                            trailingContent = {
                                IconButton(
                                    onClick = { viewModel.deletePreset(preset) },
                                    modifier = Modifier.semantics {
                                        contentDescription = "Poista harjoitus ${preset.name}"
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Poista"
                                    )
                                }
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { viewModel.hideLoadDialog() },
                modifier = Modifier.semantics {
                    contentDescription = "Sulje dialogi"
                }
            ) {
                Text("Sulje")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryDialog(viewModel: TimerViewModel) {
    val uiState by viewModel.uiState.collectAsState()

    AlertDialog(
        onDismissRequest = { viewModel.hideHistoryDialog() },
        title = { Text("Harjoitushistoria") },
        text = {
            if (uiState.history.isEmpty()) {
                Text(
                    text = "Ei harjoitushistoriaa",
                    modifier = Modifier.padding(16.dp)
                )
            } else {
                LazyColumn {
                    items(uiState.history) { log ->
                        val timestamp = TimeFormatter.formatTimestamp(log.timestamp)
                        val durationText = "Kesto: ${log.totalDuration / 60} min ${log.totalDuration % 60} sek"
                        val presetText = log.presetName?.let { " - $it" } ?: ""

                        ListItem(
                            headlineContent = {
                                Text(
                                    text = timestamp,
                                    modifier = Modifier.semantics {
                                        contentDescription = "Harjoitus suoritettu: $timestamp"
                                    }
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "$durationText$presetText",
                                    modifier = Modifier.semantics {
                                        contentDescription = durationText + presetText
                                    }
                                )
                            },
                            trailingContent = {
                                IconButton(
                                    onClick = { viewModel.deleteHistoryLog(log) },
                                    modifier = Modifier.semantics {
                                        contentDescription = "Poista harjoitusmerkintä"
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Poista"
                                    )
                                }
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { viewModel.hideHistoryDialog() },
                modifier = Modifier.semantics {
                    contentDescription = "Sulje dialogi"
                }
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
        title = { Text("Tallenna harjoitus") },
        text = { Text("Haluatko tallentaa suoritetun harjoituksen historiaan?") },
        confirmButton = {
            Button(
                onClick = { viewModel.logWorkoutConfirmation(true) },
                modifier = Modifier.semantics {
                    contentDescription = "Tallenna harjoitus historiaan"
                }
            ) {
                Text("Tallenna")
            }
        },
        dismissButton = {
            Button(
                onClick = { viewModel.logWorkoutConfirmation(false) },
                modifier = Modifier.semantics {
                    contentDescription = "Älä tallenna harjoitusta"
                }
            ) {
                Text("Älä tallenna")
            }
        }
    )
}
