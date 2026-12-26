package com.example.planer

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Разрешение на уведомления (Android 13+)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        // Разрешение на точные будильники (Android 12+)
        if (Build.VERSION.SDK_INT >= 31) {
            val am = getSystemService(AlarmManager::class.java)
            if (am?.canScheduleExactAlarms() == false) {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
            }
        }

        setContent {
            MaterialTheme {
                PlanerApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanerApp() {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).reminderDao() }
    val reminders by dao.getAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()

    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Планер") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        }
    ) { padding ->
        if (reminders.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("Пока пусто. Нажмите +, чтобы добавить напоминание")
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                items(reminders, key = { it.id }) { item ->
                    ReminderRow(
                        reminder = item,
                        onToggle = { done ->
                            scope.launch {
                                dao.update(item.copy(done = done))
                                if (done) {
                                    AlarmScheduler.cancel(context, item.id)
                                } else if (item.time > System.currentTimeMillis()) {
                                    AlarmScheduler.schedule(context, item.id, item.title, item.time)
                                }
                            }
                        },
                        onDelete = {
                            scope.launch {
                                AlarmScheduler.cancel(context, item.id)
                                dao.delete(item)
                            }
                        }
                    )
                }
            }
        }
    }

    if (showAdd) {
        AddReminderDialog(
            onDismiss = { showAdd = false },
            onAdd = { title, millis ->
                scope.launch {
                    val id = dao.insert(Reminder(title = title, time = millis))
                    AlarmScheduler.schedule(context, id, title, millis)
                }
                showAdd = false
            }
        )
    }
}

@Composable
fun ReminderRow(reminder: Reminder, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    val fmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm") }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = reminder.done, onCheckedChange = onToggle)
            Column(Modifier.weight(1f)) {
                Text(
                    reminder.title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (reminder.done) TextDecoration.LineThrough else null
                )
                Text(
                    Instant.ofEpochMilli(reminder.time)
                        .atZone(ZoneId.systemDefault())
                        .format(fmt),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = onDelete) { Text("\u2715") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddReminderDialog(onDismiss: () -> Unit, onAdd: (String, Long) -> Unit) {
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var time by remember {
        mutableStateOf(LocalTime.now().plusHours(1).truncatedTo(ChronoUnit.MINUTES))
    }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }

    val dateFmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy") }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новое напоминание") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Что напомнить?") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showDate = true }) {
                        Text(date.format(dateFmt))
                    }
                    OutlinedButton(onClick = { showTime = true }) {
                        Text(time.format(timeFmt))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = {
                    val millis = date.atTime(time)
                        .atZone(ZoneId.systemDefault())
                        .toInstant().toEpochMilli()
                    onAdd(title.trim(), millis)
                }
            ) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )

    if (showDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneId.systemDefault())
                .toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        date = Instant.ofEpochMilli(it)
                            .atZone(ZoneId.systemDefault()).toLocalDate()
                    }
                    showDate = false
                }) { Text("ОК") }
            },
            dismissButton = {
                TextButton(onClick = { showDate = false }) { Text("Отмена") }
            }
        ) { DatePicker(state = state) }
    }

    if (showTime) {
        val state = rememberTimePickerState(
            initialHour = time.hour, initialMinute = time.minute, is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text("Время") },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    time = LocalTime.of(state.hour, state.minute)
                    showTime = false
                }) { Text("ОК") }
            },
            dismissButton = {
                TextButton(onClick = { showTime = false }) { Text("Отмена") }
            }
        )
    }
}
