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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.piippari.ui.theme.PiippariTheme
import kotlinx.coroutines.flow.collectLatest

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
                MultiAlarmTimer(timerViewModel, ringtonePickerLauncher)
            }
        }
    }
}

@Composable
fun MultiAlarmTimer(
    viewModel: TimerViewModel,
    ringtonePickerLauncher: ActivityResultLauncher<Intent>
) {
    val uiState by viewModel.uiState.collectAsState()
    val keyboardController = LocalSoftwareKeyboardController.current

    Column(modifier = Modifier.padding(16.dp)) {
        if (!uiState.isTimeSet) {
            Text("Aseta kokonaisaika (minuuttia)")

            OutlinedTextField(
                value = uiState.timeInput,
                onValueChange = { viewModel.setTimeInput(it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Kokonaisaika minuutteina") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                Button(onClick = {
                    viewModel.setTotalMinutes()
                    keyboardController?.hide()
                }) {
                    Text("Aseta aika")
                }
                Button(onClick = { viewModel.showLoadDialog() }) {
                    Text("Lataa asetus")
                }
            }

        } else {
            Text("Kokonaisaika: ${uiState.totalMinutes} minuuttia")
            Spacer(modifier = Modifier.height(12.dp))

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

            if (uiState.totalMinutes > 0) {
                Text("Valitse hälytysminuutit:")

                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    modifier = Modifier.height(200.dp)
                ) {
                    items((1..uiState.totalMinutes).toList()) { minute ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = uiState.selectedMinutes.contains(minute),
                                onCheckedChange = { isChecked ->
                                    viewModel.setSelectedMinutes(minute, isChecked)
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
                    onClick = { viewModel.startTimer() },
                    enabled = !uiState.isRunning
                ) {
                    Text("Käynnistä ajastin")
                }

                Button(
                    onClick = { viewModel.stopTimer() },
                    enabled = uiState.isRunning
                ) {
                    Text("Pysäytä ajastin")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val minutes = (uiState.remainingTime / 1000) / 60
            val seconds = (uiState.remainingTime / 1000) % 60
            Text("Jäljellä: %02d:%02d".format(minutes, seconds))

            Spacer(modifier = Modifier.height(12.dp))

            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.Center) {
                    Button(onClick = { viewModel.resetTimer() }) {
                        Text("Muuta aikaa")
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Button(onClick = { viewModel.showSaveDialog() }) {
                        Text("Tallenna asetus")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = { viewModel.onCloseApp() }) {
                    Text("Sulje")
                }
            }
        }
    }

    if (uiState.showSaveDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { viewModel.hideSaveDialog() },
            title = { Text("Tallenna asetus") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Asetuksen nimi") })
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

    if (uiState.showLoadDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.hideLoadDialog() },
            title = { Text("Lataa asetus") },
            text = {
                LazyColumn {
                    items(uiState.presets) { preset ->
                        ListItem(
                            headlineContent = { Text(preset.name) },
                            supportingContent = { val soundText = if (preset.soundUri != null) " (ääni)" else ""
                                Text("${preset.totalMinutes} min, ${preset.selectedMinutes.size} hälytystä$soundText") },
                            modifier = Modifier.clickable {
                                viewModel.loadPreset(preset)
                            },
                            trailingContent = {
                                IconButton(onClick = {
                                    viewModel.deletePreset(preset)
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Poista asetus")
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
}