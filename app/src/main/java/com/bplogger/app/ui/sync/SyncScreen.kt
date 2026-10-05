package com.bplogger.app.ui.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bplogger.app.R
import com.bplogger.app.ViewModelFactory
import com.bplogger.app.ui.theme.BPGreen
import com.bplogger.app.ui.theme.BPRed
import com.bplogger.app.ui.theme.BPYellow
import com.bplogger.app.ui.theme.accentColor
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun SyncScreen(factory: ViewModelFactory) {
    val viewModel: SyncViewModel = viewModel(factory = factory)
    val settings by viewModel.settings.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()
    val googleAccount by viewModel.googleAccount.collectAsState()
    val needsReauth by viewModel.needsReauth.collectAsState()
    val consentRequest by viewModel.consentRequest.collectAsState()
    val context = LocalContext.current

    // Google can ask the user to approve the Sheets scope. That arrives as a PendingIntent we
    // have to launch ourselves, and the answer comes back through this contract.
    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onConsentResult(context, result.data)
    }

    LaunchedEffect(consentRequest) {
        consentRequest?.let { pendingIntent ->
            consentLauncher.launch(IntentSenderRequest.Builder(pendingIntent).build())
            viewModel.onConsentLaunched()
        }
    }

    val lastSyncTs = settings?.lastSyncedAt ?: 0L
    val lastSyncText = if (lastSyncTs == 0L) stringResource(R.string.sync_never) else
        SimpleDateFormat("dd MMM yyyy, HH:mm", LocalLocale.current.platformLocale).format(Date(lastSyncTs))

    val accent = MaterialTheme.accentColor

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            stringResource(R.string.sync_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = accent
        )

        // Account card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.sync_account_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                
                if (googleAccount == null) {
                    Text(stringResource(R.string.sync_not_signed_in))
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.signIn(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sync_sign_in))
                    }
                } else {
                    if (needsReauth) {
                        // Authorization lapsed while syncing in the background, and only the
                        // user can restore it. Say so instead of failing silently.
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = BPRed.copy(alpha = 0.1f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Error, null, tint = BPRed)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.sync_reauth_banner),
                                    color = BPRed,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AccountCircle, null, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                stringResource(R.string.sync_account_section),
                                fontWeight = FontWeight.Bold
                            )
                            Text(googleAccount ?: "", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (needsReauth) {
                        Button(
                            onClick = { viewModel.signIn(context) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = accent)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.sync_sign_in_again))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedButton(
                        onClick = { viewModel.signOut(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.sync_sign_out))
                    }
                }
            }
        }

        // Sync actions
        if (googleAccount != null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface.copy(0.6f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.sync_last_synced, lastSyncText),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = viewModel::manualSync,
                        enabled = syncStatus !is SyncStatus.Syncing,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                    ) {
                        if (syncStatus is SyncStatus.Syncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Default.Sync, null)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sync_now))
                    }
                    
                    OutlinedButton(
                        onClick = viewModel::restoreFromSheet,
                        enabled = syncStatus !is SyncStatus.Syncing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CloudDownload, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sync_restore))
                    }
                }
            }
        }


        // Status message
        when (val status = syncStatus) {
            is SyncStatus.Success -> {
                Card(colors = CardDefaults.cardColors(containerColor = BPGreen.copy(alpha = 0.1f))) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CheckCircle, null, tint = BPGreen)
                        Spacer(Modifier.width(8.dp))
                        Text(status.message, color = BPGreen)
                    }
                }
            }
            is SyncStatus.Error -> {
                Card(colors = CardDefaults.cardColors(containerColor = BPRed.copy(alpha = 0.1f))) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Error, null, tint = BPRed)
                        Spacer(Modifier.width(8.dp))
                        Text(status.message, color = BPRed)
                    }
                }
            }
            is SyncStatus.Syncing -> {
                Card(colors = CardDefaults.cardColors(containerColor = BPYellow.copy(alpha = 0.1f))) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.HourglassEmpty, null, tint = BPYellow)
                        Spacer(Modifier.width(8.dp))
                        Text(status.message, color = BPYellow)
                    }
                }
            }
            else -> {}
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = BPYellow.copy(alpha = 0.1f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    stringResource(R.string.sync_how_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = BPYellow
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.sync_how_body),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = BPYellow.copy(alpha = 0.2f))
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.sync_testers_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = BPYellow
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.sync_testers_body),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.sync_testers_prompt),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.sync_testers_contact),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}