package com.bplogger.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bplogger.app.R
import com.bplogger.app.ViewModelFactory
import com.bplogger.app.update.ManualResult
import com.bplogger.app.update.UpdateLogic
import com.bplogger.app.update.UpdatePhase
import com.bplogger.app.update.UpdateViewModel
import com.bplogger.app.ui.theme.BPRed
import com.bplogger.app.ui.theme.BPYellow
import com.bplogger.app.ui.theme.accentColor
import com.bplogger.app.ui.theme.greenAccent
import com.bplogger.app.worker.BpReminderWorker
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    factory: ViewModelFactory,
    onNavigateToMedications: () -> Unit = {},
    updateViewModel: UpdateViewModel? = null
) {
    val viewModel: SettingsViewModel = viewModel(factory = factory)
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current

    val accent = MaterialTheme.accentColor
    val green = MaterialTheme.greenAccent

    // ── Notification permission handling ─────────────────────
    var showPermissionDeniedDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // Permission granted — enable the reminder
            viewModel.updateReminderEnabled(context, true)
        } else {
            // Permission denied — show explanation dialog
            showPermissionDeniedDialog = true
        }
    }

    var systolicInput by remember(settings?.systolicAlertThreshold) {
        mutableStateOf(settings?.systolicAlertThreshold?.toString() ?: "140")
    }
    var diastolicInput by remember(settings?.diastolicAlertThreshold) {
        mutableStateOf(settings?.diastolicAlertThreshold?.toString() ?: "90")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            stringResource(R.string.nav_settings),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = accent
        )

        // ── Alert Settings ──────────────────────────────────────
        SettingsSection(
            icon = Icons.Default.NotificationsActive,
            title = stringResource(R.string.settings_alerts_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_alerts_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = systolicInput,
                    onValueChange = { systolicInput = it },
                    label = { Text(stringResource(R.string.settings_systolic_field)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    trailingIcon = {
                        IconButton(onClick = {
                            systolicInput.toIntOrNull()?.let { viewModel.updateSystolicThreshold(it) }
                        }) { Icon(Icons.Default.Check, null, tint = accent) }
                    }
                )
                OutlinedTextField(
                    value = diastolicInput,
                    onValueChange = { diastolicInput = it },
                    label = { Text(stringResource(R.string.settings_diastolic_field)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    trailingIcon = {
                        IconButton(onClick = {
                            diastolicInput.toIntOrNull()?.let { viewModel.updateDiastolicThreshold(it) }
                        }) { Icon(Icons.Default.Check, null, tint = accent) }
                    }
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.settings_alert_frequency),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    1 to R.string.settings_interval_1h,
                    6 to R.string.settings_interval_6h,
                    12 to R.string.settings_interval_12h,
                    24 to R.string.settings_interval_24h
                ).forEach { (h, labelRes) ->
                    FilterChip(
                        selected = settings?.alertCheckIntervalHours == h,
                        onClick = { viewModel.updateAlertInterval(h) },
                        label = { Text(stringResource(labelRes)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.15f),
                            selectedLabelColor = accent
                        )
                    )
                }
            }
        }

        // ── Entry Preferences ───────────────────────────────────
        SettingsSection(
            icon = Icons.Default.Edit,
            title = stringResource(R.string.settings_entry_title),
            tint = accent
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_autofill_time),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        stringResource(R.string.settings_autofill_time_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }
                Switch(
                    checked = settings?.autoFillCurrentTime ?: true,
                    onCheckedChange = viewModel::updateAutoFillTime,
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(checkedTrackColor = accent)
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.settings_date_format),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("DD/MM/YYYY", "MM/DD/YYYY", "YYYY-MM-DD").forEach { fmt ->
                    FilterChip(
                        selected = settings?.dateFormat == fmt,
                        onClick = { viewModel.updateDateFormat(fmt) },
                        label = { Text(fmt, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.15f),
                            selectedLabelColor = accent
                        )
                    )
                }
            }
        }

        // ── Medications ───────────────────────────────────────────
        SettingsSection(
            icon = Icons.Default.Medication,
            title = stringResource(R.string.medication_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.medication_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onNavigateToMedications,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = accent)
            ) {
                Icon(Icons.Default.Medication, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_manage_medications))
            }
        }

        // ── Daily Reminders ─────────────────────────────────────
        val reminderEnabled = settings?.reminderEnabled ?: false
        val reminderHour = settings?.reminderHour ?: 8
        val reminderMinute = settings?.reminderMinute ?: 0
        var showTimePicker by remember { mutableStateOf(false) }

        SettingsSection(
            icon = Icons.Default.Alarm,
            title = stringResource(R.string.settings_reminders_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_reminders_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    stringResource(R.string.settings_enable_reminder),
                    style = MaterialTheme.typography.bodyMedium
                )
                Switch(
                    checked = reminderEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            // Check notification permission first (Android 13+)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !BpReminderWorker.hasNotificationPermission(context)
                            ) {
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            } else {
                                viewModel.updateReminderEnabled(context, true)
                            }
                        } else {
                            viewModel.updateReminderEnabled(context, false)
                        }
                    },
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(checkedTrackColor = accent)
                )
            }

            if (reminderEnabled) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTimePicker = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            stringResource(R.string.settings_reminder_time),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            formatTime(reminderHour, reminderMinute),
                            style = MaterialTheme.typography.bodySmall,
                            color = accent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Icon(Icons.Default.AccessTime, null, tint = accent)
                }
            }
        }

        // Time Picker Dialog
        if (showTimePicker) {
            val timePickerState = rememberTimePickerState(
                initialHour = reminderHour,
                initialMinute = reminderMinute,
                is24Hour = false
            )

            AlertDialog(
                onDismissRequest = { showTimePicker = false },
                title = { Text(stringResource(R.string.settings_set_reminder_time), color = accent) },
                text = {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        TimePicker(
                            state = timePickerState,
                            colors = TimePickerDefaults.colors(
                                clockDialColor = accent.copy(alpha = 0.08f),
                                selectorColor = accent,
                                containerColor = MaterialTheme.colorScheme.surface,
                                periodSelectorSelectedContainerColor = accent.copy(alpha = 0.15f),
                                periodSelectorSelectedContentColor = accent,
                                timeSelectorSelectedContainerColor = accent.copy(alpha = 0.15f),
                                timeSelectorSelectedContentColor = accent
                            )
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showTimePicker = false
                            viewModel.updateReminderTime(
                                context,
                                timePickerState.hour,
                                timePickerState.minute
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                    ) {
                        Text(stringResource(R.string.action_set))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showTimePicker = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }

        // Permission Denied Dialog
        if (showPermissionDeniedDialog) {
            AlertDialog(
                onDismissRequest = { showPermissionDeniedDialog = false },
                title = {
                    Text(stringResource(R.string.settings_permission_title), color = accent)
                },
                text = { Text(stringResource(R.string.settings_permission_body)) },
                confirmButton = {
                    Button(
                        onClick = {
                            showPermissionDeniedDialog = false
                            // Open app notification settings
                            val intent = Intent().apply {
                                action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                            context.startActivity(intent)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                    ) {
                        Text(stringResource(R.string.settings_open_settings))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showPermissionDeniedDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }

        // ── Summary Notifications ─────────────────────────────
        val summaryEnabled = settings?.summaryNotificationEnabled ?: false
        val summaryFrequency = settings?.summaryFrequency ?: "weekly"

        SettingsSection(
            icon = Icons.Default.Summarize,
            title = stringResource(R.string.settings_summary_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_summary_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    stringResource(R.string.settings_enable_summary),
                    style = MaterialTheme.typography.bodyMedium
                )
                Switch(
                    checked = summaryEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.updateSummaryEnabled(context, enabled)
                    },
                    modifier = Modifier.scale(0.8f),
                    colors = SwitchDefaults.colors(checkedTrackColor = accent)
                )
            }

            if (summaryEnabled) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.medication_field_frequency),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "weekly" to R.string.settings_frequency_weekly,
                        "monthly" to R.string.settings_frequency_monthly
                    ).forEach { (freq, labelRes) ->
                        FilterChip(
                            selected = summaryFrequency == freq,
                            onClick = { viewModel.updateSummaryFrequency(context, freq) },
                            label = { Text(stringResource(labelRes)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent.copy(alpha = 0.15f),
                                selectedLabelColor = accent
                            )
                        )
                    }
                }
            }
        }

        // ── Theme ───────────────────────────────────────────────
        val currentTheme = settings?.themeMode ?: "system"

        SettingsSection(
            icon = Icons.Default.Palette,
            title = stringResource(R.string.settings_theme_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_theme_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "light" to R.string.settings_theme_light,
                    "dark" to R.string.settings_theme_dark,
                    "system" to R.string.settings_theme_system
                ).forEach { (mode, labelRes) ->
                    FilterChip(
                        selected = currentTheme == mode,
                        onClick = { viewModel.updateThemeMode(mode) },
                        label = { Text(stringResource(labelRes)) },
                        leadingIcon = {
                            when (mode) {
                                "light" -> Icon(Icons.Default.LightMode, null, modifier = Modifier.size(16.dp))
                                "dark" -> Icon(Icons.Default.DarkMode, null, modifier = Modifier.size(16.dp))
                                else -> Icon(Icons.Default.SettingsBrightness, null, modifier = Modifier.size(16.dp))
                            }
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.15f),
                            selectedLabelColor = accent,
                            selectedLeadingIconColor = accent
                        )
                    )
                }
            }
        }

        // ── Backup & Restore (Local) ─────────────────────────────
        val backupStatus by viewModel.backupStatus.collectAsState()
        val backupBusy by viewModel.backupBusy.collectAsState()
        val restorePrompt by viewModel.restorePrompt.collectAsState()
        val backupIdle = !backupBusy && restorePrompt == null

        restorePrompt?.let { prompt ->
            val dateFormat = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }
            val newest = prompt.backup.newestMillis?.let { dateFormat.format(Date(it)) }
                ?: stringResource(R.string.restore_newest_none)
            AlertDialog(
                onDismissRequest = { viewModel.cancelRestore() },
                title = { Text(stringResource(R.string.restore_dialog_title)) },
                text = {
                    Text(
                        stringResource(
                            R.string.restore_dialog_body,
                            viewModel.summary(prompt.backup.readings, prompt.backup.medications),
                            newest,
                            viewModel.summary(prompt.current.readings, prompt.current.medications)
                        )
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.confirmRestore() }) {
                        Text(stringResource(R.string.restore_dialog_replace))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.cancelRestore() }) {
                        Text(stringResource(R.string.restore_dialog_cancel))
                    }
                }
            )
        }

        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            uri?.let { viewModel.importBackup(it) }
        }

        SettingsSection(
            icon = Icons.Default.SaveAlt,
            title = stringResource(R.string.settings_backup_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_backup_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { viewModel.backupToDownloads() },
                    enabled = backupIdle,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
                    Icon(Icons.Default.Upload, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.settings_backup_button))
                }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("application/octet-stream", "*/*")) },
                    enabled = backupIdle,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.settings_restore_button))
                }
            }

            when (val status = backupStatus) {
                is BackupStatus.InProgress -> {
                    Spacer(Modifier.height(8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = BPYellow.copy(alpha = 0.1f))) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = BPYellow, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(status.message, style = MaterialTheme.typography.bodySmall, color = BPYellow)
                        }
                    }
                }
                is BackupStatus.Success -> {
                    Spacer(Modifier.height(8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = green.copy(alpha = 0.1f))) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CheckCircle, null, tint = green, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(status.message, style = MaterialTheme.typography.bodySmall, color = green)
                        }
                    }
                }
                is BackupStatus.Error -> {
                    Spacer(Modifier.height(8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = BPRed.copy(alpha = 0.1f))) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Error, null, tint = BPRed, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(status.message, style = MaterialTheme.typography.bodySmall, color = BPRed)
                        }
                    }
                }
                else -> {}
            }
        }

        // ── Export Data ───────────────────────────────────────────
        val csvExportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("text/csv")
        ) { uri -> uri?.let { viewModel.exportCsv(context, it) } }

        val pdfExportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/pdf")
        ) { uri -> uri?.let { viewModel.exportPdf(context, it) } }

        SettingsSection(
            icon = Icons.Default.Description,
            title = stringResource(R.string.settings_export_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_export_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { csvExportLauncher.launch("bp_records.csv") },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
                    Text(stringResource(R.string.settings_export_csv))
                }
                OutlinedButton(
                    onClick = { pdfExportLauncher.launch("bp_records.pdf") },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.settings_export_pdf))
                }
            }
        }

        // ── Doctor Report ────────────────────────────────────────
        var showDoctorReportDialog by remember { mutableStateOf(false) }

        SettingsSection(
            icon = Icons.Default.LocalHospital,
            title = stringResource(R.string.settings_doctor_report_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_doctor_report_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { showDoctorReportDialog = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = accent)
            ) {
                Icon(Icons.Default.LocalHospital, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_doctor_report_button))
            }
        }

        // Doctor Report Dialog
        if (showDoctorReportDialog) {
            val dateFormat = SimpleDateFormat("dd/MM/yyyy", LocalLocale.current.platformLocale)
            var patientName by remember { mutableStateOf("") }
            var patientDob by remember { mutableStateOf("") }
            var startDateStr by remember {
                mutableStateOf(dateFormat.format(Date(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)))
            }
            var endDateStr by remember {
                mutableStateOf(dateFormat.format(Date()))
            }

            val doctorReportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/pdf")
            ) { uri ->
                uri?.let {
                    val startMs = try { dateFormat.parse(startDateStr)?.time ?: 0L } catch (_: Exception) { 0L }
                    val endMs = try { dateFormat.parse(endDateStr)?.time ?: System.currentTimeMillis() } catch (_: Exception) { System.currentTimeMillis() }
                    viewModel.exportDoctorReport(context, it, startMs, endMs, patientName, patientDob)
                    showDoctorReportDialog = false
                }
            }

            AlertDialog(
                onDismissRequest = { showDoctorReportDialog = false },
                title = {
                    Text(stringResource(R.string.settings_doctor_report_title), color = accent)
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = patientName,
                            onValueChange = { patientName = it },
                            label = { Text(stringResource(R.string.settings_patient_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = patientDob,
                            onValueChange = { patientDob = it },
                            label = { Text(stringResource(R.string.settings_patient_dob)) },
                            placeholder = { Text("dd/MM/yyyy") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = startDateStr,
                                onValueChange = { startDateStr = it },
                                label = { Text(stringResource(R.string.settings_range_from)) },
                                placeholder = { Text("dd/MM/yyyy") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = endDateStr,
                                onValueChange = { endDateStr = it },
                                label = { Text(stringResource(R.string.settings_range_to)) },
                                placeholder = { Text("dd/MM/yyyy") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { doctorReportLauncher.launch("bp_doctor_report.pdf") },
                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                    ) {
                        Text(stringResource(R.string.action_generate))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDoctorReportDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }

        // ── Restore from Google Sheet ───────────────────────────
        val restoreStatus by viewModel.restoreStatus.collectAsState()
        var showRestoreConfirmDialog by remember { mutableStateOf(false) }

        SettingsSection(
            icon = Icons.Default.CloudDownload,
            title = stringResource(R.string.settings_sheet_restore_title),
            tint = accent
        ) {
            Text(
                stringResource(R.string.settings_sheet_restore_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
            Spacer(Modifier.height(12.dp))

            Button(
                onClick = { showRestoreConfirmDialog = true },
                enabled = restoreStatus !is RestoreStatus.Restoring && !settings?.googleAccountEmail.isNullOrEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = accent)
            ) {
                if (restoreStatus is RestoreStatus.Restoring) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(Icons.Default.CloudDownload, null)
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_restore_now))
            }

            if (settings?.googleAccountEmail.isNullOrEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.settings_sign_in_first),
                    style = MaterialTheme.typography.bodySmall,
                    color = BPRed.copy(alpha = 0.7f)
                )
            }

            // Inline status messages
            when (val status = restoreStatus) {
                is RestoreStatus.Restoring -> {
                    Spacer(Modifier.height(8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = BPYellow.copy(alpha = 0.1f))) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = BPYellow,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(status.message, style = MaterialTheme.typography.bodySmall, color = BPYellow)
                        }
                    }
                }
                is RestoreStatus.Success -> {
                    Spacer(Modifier.height(8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = green.copy(alpha = 0.1f))) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CheckCircle, null, tint = green, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(status.message, style = MaterialTheme.typography.bodySmall, color = green)
                        }
                    }
                }
                is RestoreStatus.Error -> {
                    Spacer(Modifier.height(8.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = BPRed.copy(alpha = 0.1f))) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Error, null, tint = BPRed, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(status.message, style = MaterialTheme.typography.bodySmall, color = BPRed)
                        }
                    }
                }
                else -> {}
            }
        }

        // Confirmation Dialog
        if (showRestoreConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showRestoreConfirmDialog = false },
                title = {
                    Text(stringResource(R.string.settings_restore_confirm_title), color = accent)
                },
                text = { Text(stringResource(R.string.settings_restore_confirm_body)) },
                confirmButton = {
                    Button(
                        onClick = {
                            showRestoreConfirmDialog = false
                            viewModel.clearRestoreStatus()
                            viewModel.startRestore(context)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                    ) {
                        Text(stringResource(R.string.settings_restore_button))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRestoreConfirmDialog = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }

        // ── Updates ─────────────────────────────────────────────
        if (updateViewModel != null) UpdatesSection(updateViewModel, accent)

        Spacer(Modifier.height(32.dp))
        Text(
            text = stringResource(R.string.settings_app_version, appVersionName(context)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

/** Version row, Check for updates, the live download / ready state and the auto-check switch. */
@Composable
private fun UpdatesSection(updateViewModel: UpdateViewModel, accent: Color) {
    val state by updateViewModel.state.collectAsState()
    val dl by updateViewModel.download.collectAsState()
    val autoCheck by updateViewModel.autoCheck.collectAsState()
    val version = "${updateViewModel.installedVersionName} (${updateViewModel.installedVersionCode})"
    val downloading = dl.phase == UpdatePhase.DOWNLOADING
    val name = dl.info?.versionName.orEmpty()

    SettingsSection(
        icon = Icons.Default.SystemUpdate,
        title = stringResource(R.string.update_card_title),
        tint = accent
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.update_card_version, stringResource(R.string.app_name), version),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = updateViewModel::manualCheck, enabled = !state.checking && !downloading) {
                if (state.checking) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.update_checking))
                } else {
                    Text(stringResource(R.string.update_check_button))
                }
            }
        }
        if (state.manualResult == ManualResult.UpToDate) {
            Text(
                stringResource(R.string.update_up_to_date, updateViewModel.installedVersionName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
            )
        }
        when (dl.phase) {
            UpdatePhase.DOWNLOADING -> {
                val percent = UpdateLogic.percent(dl.done, dl.total)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.update_state_downloading, name), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
                if (percent >= 0) {
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth().height(4.dp))
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp))
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        if (percent >= 0) stringResource(
                            R.string.update_download_progress, UpdateLogic.megabytes(dl.done), UpdateLogic.megabytes(dl.total)
                        ) else stringResource(R.string.update_download_progress_unknown, UpdateLogic.megabytes(dl.done)),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    if (percent >= 0) Text("$percent%", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = updateViewModel::cancelDownload, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.update_cancel))
                }
            }
            UpdatePhase.READY -> {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.update_state_ready, name), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = updateViewModel::install, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.update_install))
                }
            }
            UpdatePhase.FAILED -> {
                Spacer(Modifier.height(8.dp))
                Text(dl.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (dl.info != null) {
                    TextButton(onClick = updateViewModel::retry, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.update_retry))
                    }
                }
            }
            UpdatePhase.IDLE -> Unit
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(
                stringResource(R.string.update_auto_check),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = autoCheck, onCheckedChange = updateViewModel::setAutoCheck)
        }
    }
}

/** Installed version name, for the footer. */
private fun appVersionName(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
} catch (_: PackageManager.NameNotFoundException) {
    "?"
}

/** Format hour/minute to a readable 12-hour time. */
@Composable
private fun formatTime(hour: Int, minute: Int): String {
    val amPm = stringResource(if (hour < 12) R.string.time_am else R.string.time_pm)
    val displayHour = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return stringResource(R.string.settings_reminder_time_value, displayHour, minute, amPm)
}

@Composable
fun SettingsSection(
    icon: ImageVector,
    title: String,
    tint: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            content()
        }
    }
}