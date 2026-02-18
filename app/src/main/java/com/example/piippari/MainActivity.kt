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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.example.piippari.data.TimerUiState
import com.example.piippari.ui.theme.PiippariTheme
import kotlinx.coroutines.flow.collectLatest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Yhteinen apuobjekti ajanmuotoiluun
 */
object TimeFormatter {
    private val timestampFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        .withZone(ZoneId.systemDefault())

    /**
     * Muotoilee sekunnit muotoon "X min Y sek"
     */
    fun format(seconds: Int): String {
        require(seconds >= 0) { "Seconds cannot be negative" }
        return String.format(Locale.getDefault(), "%d min %d sek", seconds / 60, seconds % 60)
    }

    /**
     * Muotoilee aikaleiman muotoon "dd.MM.yyyy HH:mm"
     */
    fun formatTimestamp(timestamp: Long): String {
        return timestampFormatter.withLocale(Locale.getDefault()).format(Instant.ofEpochMilli(timestamp))
    }

    /**
     * Muotoilee ajan muotoon "MM:SS" (kaksinumeroisena)
     */
    fun formatTime(milliseconds: Long): String {
        val totalSeconds = milliseconds / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }
}

class MainActivity : ComponentActivity() {

    private val timerViewModel: TimerViewModel by viewModels()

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
                val uiState by timerViewModel.uiState.collectAsState()

                LaunchedEffect(Unit) {
                    timerViewModel.closeAppEvent.collectLatest {
                        finish()
                    }
                }

                // Tarkista ja pyydä tarkkojen hälytysten lupa
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    RequestExactAlarmPermission(
                        alreadyRequested = uiState.permissionRequested,
                        onRequested = { timerViewModel.onPermissionRequested() }
                    )
                }

                WorkoutScreen(uiState, timerViewModel, ringtonePickerLauncher)
            }
        }
    }
}

/**
 * Komponentti tarkan hälytyksen luvan pyytämiseen
 */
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
    uiState: TimerUiState,
    viewModel: TimerViewModel,
    ringtonePickerLauncher: ActivityResultLauncher<Intent>
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when {
            uiState.isDefiningWorkout -> {
                BackHandler { viewModel.cancelDefiningWorkout() }
                WorkoutDefinition(uiState, viewModel)
            }
            !uiState.isWorkoutDefined -> StartScreen(uiState, viewModel, ringtonePickerLauncher)
            uiState.isRunning || uiState.isPaused -> WorkoutInProgress(uiState, viewModel)
            uiState.showWorkoutFinished -> WorkoutSummary(uiState, viewModel)
            else -> WorkoutReady(uiState, viewModel)
        }
    }

    // Dialogit
    if (uiState.showNameForNewWorkoutDialog) {
        NewWorkoutNameDialog(viewModel)
    }

    if (uiState.showLoadDialog) {
        LoadPresetDialog(viewModel)
    }

    if (uiState.showHistoryDialog) {
        HistoryDialog(viewModel)
    }

    if (uiState.showSoundNotSelectedError) {
        SoundNotSelectedDialog(viewModel)
    }

    uiState.workoutToDelete?.let { workout ->
        DeleteConfirmationDialog(
            itemName = workout.name,
            onConfirm = { viewModel.deleteWorkout(workout) },
            onDismiss = { viewModel.hideDeleteWorkoutConfirmation() }
        )
    }

    uiState.completedWorkoutToDelete?.let { completedWorkout ->
        DeleteConfirmationDialog(
            itemName = completedWorkout.name,
            onConfirm = { viewModel.deleteCompletedWorkout(completedWorkout) },
            onDismiss = { viewModel.hideDeleteCompletedWorkoutConfirmation() }
        )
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
    onSecondsChange: (String) -> Unit,
    isIntervalError: Boolean
) {
    val minutesParseError = minutesValue.isNotEmpty() && minutesValue.toIntOrNull() == null
    val secondsParseError = secondsValue.isNotEmpty() && secondsValue.toIntOrNull() == null
    val secondsRangeError = secondsValue.toIntOrNull()?.let { it > 59 } == true

    val minutesSupportingText = when {
        minutesParseError -> "Virheellinen luku"
        isIntervalError -> "Aika ei voi olla nolla."
        else -> null
    }
    val secondsSupportingText = when {
        secondsParseError -> "Virheellinen luku"
        secondsRangeError -> "Max 59"
        else -> null
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Top) {
            OutlinedTextField(
                value = minutesValue,
                onValueChange = onMinutesChange,
                label = { Text("Min") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(100.dp),
                singleLine = true,
                isError = minutesParseError || isIntervalError,
                supportingText = {
                    minutesSupportingText?.let { Text(it) }
                }
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(":", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 8.dp))
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedTextField(
                value = secondsValue,
                onValueChange = onSecondsChange,
                label = { Text("Sek") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(100.dp),
                singleLine = true,
                isError = secondsParseError || secondsRangeError || isIntervalError,
                supportingText = {
                    secondsSupportingText?.let { Text(it) }
                }
            )
        }
    }
}

@Composable
fun WorkoutDefinition(uiState: TimerUiState, viewModel: TimerViewModel) {
    val configState = uiState.configState
    val focusManager = LocalFocusManager.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Text(
                text = if (configState.name.isBlank()) "Määritä uusi harjoitus" else "Määritä harjoitus: ${configState.name}",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        itemsIndexed(configState.intervalMinutesInput) { index, _ ->
            val intervalInSeconds = (configState.intervalMinutesInput[index].toIntOrNull() ?: 0) * 60 +
                    (configState.intervalSecondsInput[index].toIntOrNull() ?: 0)
            val isIntervalError = uiState.isError && intervalInSeconds <= 0

            Row(verticalAlignment = Alignment.CenterVertically) {
                TimeInput(
                    label = "Intervalli ${index + 1}",
                    minutesValue = configState.intervalMinutesInput[index],
                    onMinutesChange = { viewModel.setIntervalMinutesInput(index, it) },
                    secondsValue = configState.intervalSecondsInput[index],
                    onSecondsChange = { viewModel.setIntervalSecondsInput(index, it) },
                    isIntervalError = isIntervalError
                )
                if (configState.intervalMinutesInput.size > 1) {
                    IconButton(onClick = { viewModel.removeInterval(index) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Poista intervalli ${index + 1}")
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        item {
            Button(onClick = { 
                focusManager.clearFocus()
                viewModel.addInterval()
            }) {
                Text("+ Lisää intervalli")
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        item {
            val rounds = configState.roundsInput.toIntOrNull()
            val isRoundsError = uiState.isError && (rounds == null || rounds <= 0)
            val roundsSupportingText = if (isRoundsError) "Kierrosten määrä on oltava vähintään 1." else null

            OutlinedTextField(
                value = configState.roundsInput,
                onValueChange = { viewModel.setRoundsInput(it) },
                label = { Text("Kierrokset") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                    }
                ),
                modifier = Modifier.width(200.dp),
                isError = isRoundsError,
                supportingText = {
                    roundsSupportingText?.let { Text(it) }
                }
            )
            Spacer(modifier = Modifier.height(32.dp))
        }

        item {
            Row {
                Button(
                    onClick = { 
                        focusManager.clearFocus()
                        viewModel.confirmWorkout()
                    },
                    enabled = configState.name.isNotBlank()
                ) {
                    Text("Valmis")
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
fun WorkoutInProgress(uiState: TimerUiState, viewModel: TimerViewModel) {
    BackHandler {
        if (uiState.isRunning) {
            viewModel.pauseWorkout()
        }
        // Jos treeni on pausetettu, estä back-nappi kokonaan,
        // jotta käyttäjä ei poistu vahingossa ruudusta.
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = uiState.runState.currentPhaseName, style = MaterialTheme.typography.headlineMedium)
        Text(
            text = TimeFormatter.formatTime(uiState.runState.remainingTimeInPhase),
            style = MaterialTheme.typography.displayLarge
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Kokonaisaika: ${TimeFormatter.formatTime(uiState.runState.remainingTotalTime)}",
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(modifier = Modifier.height(32.dp))
        Row {
            if (uiState.isPaused) {
                Button(onClick = { viewModel.resumeWorkout() }) {
                    Text("Jatka")
                }
            } else {
                Button(onClick = { viewModel.pauseWorkout() }) {
                    Text("Tauko")
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Button(onClick = { viewModel.stopWorkout() }) {
                Text("Pysäytä")
            }
        }
    }
}

@Composable
fun WorkoutReady(uiState: TimerUiState, viewModel: TimerViewModel) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        uiState.workoutName?.let {
            Text(text = it, style = MaterialTheme.typography.headlineMedium)
        }
        Text(text = "Kokonaiskesto: ${TimeFormatter.formatTime(uiState.runState.totalWorkoutTime)}")
        Text(text = "Kierroksia: ${uiState.runState.rounds}")
        Text(text = "Intervalleja: ${uiState.runState.numberOfIntervals}")
        Spacer(modifier = Modifier.height(32.dp))
        Row {
            Button(onClick = { viewModel.startWorkout() }) {
                Text("Aloita")
            }
            Spacer(modifier = Modifier.width(16.dp))
            Button(onClick = { viewModel.resetWorkout() }) {
                Text("Nollaa")
            }
        }
    }
}

@Composable
fun WorkoutSummary(uiState: TimerUiState, viewModel: TimerViewModel) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = "Hienoa!", style = MaterialTheme.typography.headlineLarge)
        uiState.workoutName?.let {
            Text(text = "Harjoitus '$it' on suoritettu.", style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(modifier = Modifier.height(32.dp))
        Button(onClick = { viewModel.resetWorkout() }) {
            Text("OK")
        }
    }
}


@Composable
fun LoadPresetDialog(viewModel: TimerViewModel) {
    val workouts by viewModel.allWorkouts.collectAsState(initial = emptyList())
    AlertDialog(
        onDismissRequest = { viewModel.hideLoadDialog() },
        title = { Text("Lataa harjoitus") },
        text = {
            LazyColumn {
                items(workouts) { workout ->
                    val intervalsFormatted = workout.intervals.joinToString(separator = ", ") { intervalInSeconds ->
                        val minutes = intervalInSeconds / 60
                        val seconds = intervalInSeconds % 60
                        String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
                    }
                    val totalDurationInSeconds = workout.intervals.sum() * workout.rounds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.loadPreset(workout) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(workout.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Kierrokset: ${workout.rounds}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Intervallit: $intervalsFormatted",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Kesto: ${TimeFormatter.format(totalDurationInSeconds)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        IconButton(onClick = { viewModel.showDeleteWorkoutConfirmation(workout) }) {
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
fun HistoryDialog(viewModel: TimerViewModel) {
    val completedWorkouts by viewModel.allCompletedWorkouts.collectAsState(initial = emptyList())
    val reversedWorkouts = remember(completedWorkouts) { completedWorkouts.reversed() }

    AlertDialog(
        onDismissRequest = { viewModel.hideHistoryDialog() },
        title = { Text("Harjoitushistoria") },
        text = {
            LazyColumn {
                items(reversedWorkouts) { workout ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(workout.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = TimeFormatter.formatTimestamp(workout.timestamp),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Kesto: ${TimeFormatter.format(workout.intervals.sum() * workout.rounds)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        IconButton(onClick = { viewModel.showDeleteCompletedWorkoutConfirmation(workout) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Poista historia")
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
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
fun NewWorkoutNameDialog(viewModel: TimerViewModel) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { viewModel.cancelNameNewWorkout() },
        title = { Text("Anna harjoitukselle nimi") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nimi") },
                singleLine = true
            )
        },
        confirmButton = {
            Button(
                onClick = { viewModel.nameNewWorkout(name) },
                enabled = name.isNotBlank()
            ) {
                Text("OK")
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
fun SoundNotSelectedDialog(viewModel: TimerViewModel) {
    AlertDialog(
        onDismissRequest = { viewModel.hideSoundNotSelectedError() },
        title = { Text("Virhe") },
        text = { Text("Valitse hälytysääni ennen jatkamista.") },
        confirmButton = {
            Button(onClick = { viewModel.hideSoundNotSelectedError() }) {
                Text("OK")
            }
        }
    )
}

@Composable
fun DeleteConfirmationDialog(
    itemName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vahvista poisto") },
        text = { Text("Haluatko varmasti poistaa harjoituksen \"$itemName\"?") },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Poista")
            }
        },
        dismissButton = {
            Button(onClick = onDismiss) {
                Text("Peruuta")
            }
        }
    )
}
