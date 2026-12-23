package com.bplogger.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import com.bplogger.app.update.UpdateFiles
import com.bplogger.app.update.UpdateNotifications
import com.bplogger.app.update.UpdateState
import com.bplogger.app.update.UpdateViewModel
import com.bplogger.app.ui.update.UpdateDialogs
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.core.graphics.toColorInt
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bplogger.app.data.repository.AppSettings
import com.bplogger.app.ui.home.HomeScreen
import com.bplogger.app.ui.import.ImportScreen
import com.bplogger.app.ui.settings.SettingsScreen
import com.bplogger.app.ui.sync.SyncScreen
import com.bplogger.app.ui.theme.BPLoggerTheme
import com.bplogger.app.ui.theme.BPRed
import com.bplogger.app.ui.theme.BPYellow
import com.bplogger.app.ui.medication.MedicationScreen
import com.bplogger.app.ui.trends.TrendsScreen


sealed class Screen(val route: String, @param:StringRes val label: Int, val icon: ImageVector) {
    object Log        : Screen("log",        R.string.nav_log,        Icons.Default.MonitorHeart)
    object Import     : Screen("import",     R.string.nav_import,     Icons.Default.FileDownload)
    object Sync       : Screen("sync",       R.string.nav_sync,       Icons.Default.Sync)
    object Trends     : Screen("trends",     R.string.nav_trends,     Icons.AutoMirrored.Filled.ShowChart)
    object Settings   : Screen("settings",   R.string.nav_settings,   Icons.Default.Settings)
    object Medication : Screen("medication", R.string.nav_medication, Icons.Default.Medication)
}

val bottomNavItems = listOf(
    Screen.Log, Screen.Import, Screen.Sync, Screen.Trends, Screen.Settings
)

class MainActivity : ComponentActivity() {

    private val updateViewModel: UpdateViewModel by viewModels { UpdateViewModel.Factory(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val openAddRecord = intent?.action == "com.bplogger.app.ACTION_ADD_RECORD"

        handleUpdateIntent(intent)
        if (savedInstanceState == null) {
            UpdateFiles.justUpdatedName(this)?.let {
                android.widget.Toast.makeText(this, getString(R.string.update_done_toast, it), android.widget.Toast.LENGTH_LONG).show()
                UpdateFiles.setJustUpdatedName(this, null)
            }
        }
        // A verified update already on disk is READY again (no network, no second download), then the
        // auto check runs. Only on a fresh start: a rotation must not re-run the check.
        lifecycleScope.launch {
            UpdateFiles.restoreReadyState(applicationContext)
            if (savedInstanceState == null) updateViewModel.autoCheck()
        }

        setContent {
            val app = applicationContext as BpLoggerApplication
            val settingsFlow = remember { app.settingsRepository.settings }
            val settings by settingsFlow.collectAsState(initial = AppSettings())
            val themeMode = settings.themeMode

            val isDark = when (themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }

            // Control system status bar colors to match TopAppBar
            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        // Dark mode: yellow TopAppBar → dark status bar icons on yellow
                        SystemBarStyle.light(
                            "#FFFBC02D".toColorInt(),
                            "#FFC49000".toColorInt()
                        )
                    } else {
                        // Light mode: red TopAppBar → white status bar icons on red
                        SystemBarStyle.dark(
                            "#FFD32F2F".toColorInt()
                        )
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(
                            "#FF121212".toColorInt()
                        )
                    } else {
                        SystemBarStyle.light(
                            "#FFF5F5F5".toColorInt(),
                            "#FF1A1A1A".toColorInt()
                        )
                    }
                )
            }

            BPLoggerTheme(themeMode = themeMode) {
                BPLoggerApp(openAddRecord = openAddRecord, updateViewModel = updateViewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        UpdateState.visibleScreens++
    }

    override fun onStop() {
        super.onStop()
        UpdateState.visibleScreens--
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateIntent(intent)
    }

    /** The progress / ready notifications bring their dialog back. */
    private fun handleUpdateIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(UpdateNotifications.EXTRA_SHOW_UPDATE_PROGRESS, false) == true) {
            UpdateState.setProgressHidden(false)
            intent.removeExtra(UpdateNotifications.EXTRA_SHOW_UPDATE_PROGRESS)
        }
        if (intent?.getBooleanExtra(UpdateNotifications.EXTRA_SHOW_UPDATE_READY, false) == true) {
            UpdateState.setReadyPromptShown(false)
            intent.removeExtra(UpdateNotifications.EXTRA_SHOW_UPDATE_READY)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BPLoggerApp(openAddRecord: Boolean = false, updateViewModel: UpdateViewModel) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val app = (navController.context.applicationContext as BpLoggerApplication)

    // Back on the top-level screen asks before leaving the app.
    var showExitDialog by remember { mutableStateOf(false) }
    val atRoot = remember(navBackStackEntry) { navController.previousBackStackEntry == null }
    BackHandler(enabled = atRoot) { showExitDialog = true }
    if (showExitDialog) {
        val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text(stringResource(R.string.exit_confirmation_title)) },
            text = { Text(stringResource(R.string.exit_confirmation_message)) },
            confirmButton = { TextButton(onClick = { showExitDialog = false; activity?.finish() }) { Text(stringResource(R.string.exit_yes)) } },
            dismissButton = { TextButton(onClick = { showExitDialog = false }) { Text(stringResource(R.string.exit_no)) } }
        )
    }
    // What a restore or a corruption recovery did, shown once until the owner taps OK.
    com.bplogger.app.ui.settings.BackupNoticeDialog(app.backupNotices)
    // The update dialogs show on every screen; hidden while the exit dialog is up so the two never stack.
    UpdateDialogs(updateViewModel, suppressed = showExitDialog)
    val viewModelFactory = ViewModelFactory(
        app,
        app.bpRepository,
        app.medicationRepository,
        app.settingsRepository
    )

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f



    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isDark) BPYellow else BPRed,
                    titleContentColor = if (isDark)
                        androidx.compose.ui.graphics.Color(0xFF1A1A1A)
                    else
                        androidx.compose.ui.graphics.Color.White,
                    navigationIconContentColor = if (isDark)
                        androidx.compose.ui.graphics.Color(0xFF1A1A1A)
                    else
                        androidx.compose.ui.graphics.Color.White
                )
            )
        },
        bottomBar = {
            NavigationBar {
                val accentColor = if (isDark) BPYellow else BPRed
                bottomNavItems.forEach { screen ->
                    val label = stringResource(screen.label)
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = label) },
                        label = { Text(label) },
                        selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true,
                        onClick = {
                            navController.navigate(screen.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = accentColor,
                            selectedTextColor = accentColor,
                            indicatorColor = accentColor.copy(alpha = 0.12f)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Log.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Log.route) {
                HomeScreen(
                    factory = viewModelFactory,
                    openAddDialog = openAddRecord
                )
            }
            composable(Screen.Import.route) { ImportScreen(factory = viewModelFactory) }
            composable(Screen.Sync.route)   { SyncScreen(factory = viewModelFactory) }
            composable(Screen.Trends.route) { TrendsScreen(factory = viewModelFactory) }
            composable(Screen.Settings.route) {
                SettingsScreen(
                    factory = viewModelFactory,
                    onNavigateToMedications = {
                        navController.navigate(Screen.Medication.route)
                    },
                    updateViewModel = updateViewModel
                )
            }
            composable(Screen.Medication.route) { MedicationScreen(factory = viewModelFactory) }
        }
    }
}