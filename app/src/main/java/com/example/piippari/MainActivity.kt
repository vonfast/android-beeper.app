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
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.example.piippari.data.CompletedWorkout
import com.example.piippari.data.TimerUiState
import com.example.piippari.data.Workout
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
    val allWorkouts by viewModel.allWorkouts.collectAsState(initial = emptyList())
    val allCompletedWorkouts by viewModel.allCompletedWorkouts.collectAsState(initial = emptyList())
    val showNameForNewWorkoutDialog by viewModel.showNameForNewWorkoutDialog.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            uiState.isDefiningWorkout -> {
                BackHandler {
                    viewModel.cancelDefiningWorkout()
                }
                WorkoutDefinition(uiState, viewModel)
            }
            !uiState.isWorkoutDefined -> StartScreen(uiState, viewModel, ringtonePickerLauncher)
            uiState.isRunning -> WorkoutInProgress(uiState, viewModel)
            uiState.isFinished -> WorkoutSummary(viewModel)
            else -> WorkoutReady(uiState, viewModel)
        }
    }

    // Dialogit
    if (showNameForNewWorkoutDialog) {
        NewWorkoutNameDialog(viewModel)
    }

    if (uiState.showLoadDialog) {
        LoadPresetDialog(viewModel, allWorkouts)
    }

    if (uiState.showHistoryDialog) {
        HistoryDialog(viewModel, allCompletedWorkouts)
    }

    if (uiState.showSoundNotSelectedError) {
        SoundNotSelectedDialog(viewModel)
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
                onValueChange = onMinutesChange,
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
                onValueChange = onSecondsChange,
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
    val configState = uiState.configState
    val numberOfIntervals = configState.numberOfIntervalsInput.toIntOrNull()?.takeIf { it in 2..6 } ?: 2

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Text(
                text = "Määritä harjoitus: ${uiState.loadedPresetName}",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        item {
            OutlinedTextField(
                value = configState.numberOfIntervalsInput,
                onValueChange = { viewModel.setNumberOfIntervalsInput(it) },
                label = { Text("Intervallien lukumäärä (2-6)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(200.dp),
                singleLine = true,
                isError = configState.numberOfIntervalsInput.toIntOrNull()?.let { it !in 2..6 } ?: configState.numberOfIntervalsInput.isNotEmpty()
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        items(count = numberOfIntervals) { index ->
            TimeInput(
                label = "Intervalli ${index + 1}",
                minutesValue = configState.intervalMinutesInput[index],
                onMinutesChange = { viewModel.setIntervalMinutesInput(index, it) },
                secondsValue = configState.intervalSecondsInput[index],
                onSecondsChange = { viewModel.setIntervalSecondsInput(index, it) }
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        item {
            OutlinedTextField(
                value = configState.roundsInput,
                onValueChange = { viewModel.setRoundsInput(it) },
                label = { Text("Kierrosten määrä") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                isError = configState.roundsInput.isNotEmpty() && (configState.roundsInput.toIntOrNull() == null || configState.roundsInput.toIntOrNull()!! < 1)
            )
            Spacer(modifier = Modifier.height(32.dp))
        }

        item {
            Row {
                Button(onClick = { uiState.loadedPresetName?.let { viewModel.confirmWorkout(it) } }) {
                    Text("Tallenna")
                }
                Spacer(modifier = Modifier.width(16.dp))
                Button(onClick = { viewModel.cancelDefiningWorkout() }) {
                    Text("Peruuta")
                }
            }
        }
    }
}

@Composable
fun NewWorkoutNameDialog(viewModel: TimerViewModel) {
    var workoutName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { viewModel.cancelNameNewWorkout() },
        title = { Text("Uusi harjoitus") },
        text = {
            OutlinedTextField(
                value = workoutName,
                onValueChange = { workoutName = it },
                label = { Text("Harjoituksen nimi") },
                singleLine = true
            )
        },
        confirmButton = {
            Button(
                onClick = { 
                    viewModel.nameNewWorkout(workoutName)
                },
                enabled = workoutName.isNotBlank()
            ) {
                Text("Luo")
            }
        },
        dismissButton = {
            Button(onClick = { viewModel.cancelNameNewWorkout() }) {
                Text("Peruuta")
            }
        }
    )
}

@Composable
fun WorkoutReady(uiState: TimerUiState, viewModel: TimerViewModel) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (uiState.loadedPresetName != null) {
            Text("Ladattu: ${uiState.loadedPresetName}", style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(16.dp))
        }
        Text("Harjoitus on valmis alkamaan!", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(16.dp))
        Text("Kesto: ${TimeFormatter.formatTime(uiState.runState.totalWorkoutTime)}")
        Spacer(modifier = Modifier.height(32.dp))
        Button(onClick = { viewModel.startWorkout() }) {
            Text("Aloita")
        }
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = { viewModel.resetWorkout() }) {
            Text("Nollaa")
        }
    }
}

@Composable
fun WorkoutInProgress(uiState: TimerUiState, viewModel: TimerViewModel) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Aikaa jäljellä: ${TimeFormatter.formatTime(uiState.runState.remainingTotalTime)}", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(16.dp))
        Text(uiState.runState.currentPhaseName, style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(8.dp))
        Text("Vaiheen kesto: ${TimeFormatter.formatTime(uiState.runState.remainingTimeInPhase)}")
        Spacer(modifier = Modifier.height(32.dp))
        Button(onClick = { viewModel.stopWorkout() }) {
            Text("Pysäytä")
        }
    }
}

@Composable
fun WorkoutSummary(viewModel: TimerViewModel) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Hienoa työtä!", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(16.dp))
        Text("Harjoitus on valmis.", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(32.dp))
        Button(onClick = { viewModel.resetWorkout() }) {
            Text("Palaa alkuun")
        }
    }
}

@Composable
fun LoadPresetDialog(viewModel: TimerViewModel, workouts: List<Workout>) {
    AlertDialog(
        onDismissRequest = { viewModel.hideLoadDialog() },
        title = { Text("Lataa harjoitus") },
        text = {
            LazyColumn {
                items(workouts) { workout ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.loadPreset(workout) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(workout.name, style = MaterialTheme.typography.bodyLarge)
                            Text("Kierroksia: ${workout.rounds}", style = MaterialTheme.typography.bodySmall)
                            Text("Intervallit: ${workout.intervals.joinToString { TimeFormatter.format(it) }}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { viewModel.deleteWorkout(workout) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Poista harjoitus")
                        }
                    }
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
fun HistoryDialog(viewModel: TimerViewModel, completedWorkouts: List<CompletedWorkout>) {
    AlertDialog(
        onDismissRequest = { viewModel.hideHistoryDialog() },
        title = { Text("Harjoitushistoria") },
        text = {
            LazyColumn {
                items(completedWorkouts) { workout ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(workout.name, style = MaterialTheme.typography.bodyLarge)
                            Text(TimeFormatter.formatTimestamp(workout.timestamp), style = MaterialTheme.typography.bodyMedium)
                            Text("Kierroksia: ${workout.rounds}", style = MaterialTheme.typography.bodySmall)
                            Text("Intervallit: ${workout.intervals.joinToString { TimeFormatter.format(it) }}", style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { viewModel.deleteCompletedWorkout(workout) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Poista harjoitus")
                        }
                    }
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
fun SoundNotSelectedDialog(viewModel: TimerViewModel) {
    AlertDialog(
        onDismissRequest = { viewModel.hideSoundNotSelectedError() },
        title = { Text("Virhe") },
        text = { Text("Valitse hälytysääni ennen harjoituksen luomista tai lataamista.") },
        confirmButton = {
            Button(onClick = { viewModel.hideSoundNotSelectedError() }) {
                Text("OK")
            }
        }
    )
}
