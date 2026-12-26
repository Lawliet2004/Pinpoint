package com.pinpoint.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pinpoint.app.data.prefs.SettingsRepository
import com.pinpoint.app.util.FileOpener

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: PinpointUiState,
    onBack: () -> Unit,
    onAddFolder: (Uri) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onReindexNow: () -> Unit,
    onSelectDim: (Int) -> Unit,
    onToggleBiometric: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            onAddFolder(uri)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Indexed Folders", style = MaterialTheme.typography.titleMedium)

            if (state.settings.selectedFolderUris.isEmpty()) {
                Text(
                    text = "No folders selected yet. Add Downloads, Documents, or DCIM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                state.settings.selectedFolderUris.forEach { uriStr ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = Uri.parse(uriStr).lastPathSegment ?: uriStr,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onRemoveFolder(uriStr) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove folder")
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { folderPicker.launch(null) }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(" Add Folder")
                }
                OutlinedButton(onClick = onReindexNow) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Text(" Re-index Now")
                }
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Local Index Storage", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${state.stats.indexedFiles} files • ${state.stats.indexedChunks} chunks • ${FileOpener.formatBytes(state.stats.dbSizeBytes)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Column {
                Text("Matryoshka Vector Dimension", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Lower dimensions use less RAM/storage; changing clears and rebuilds the index.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsRepository.SUPPORTED_DIMS.forEach { dim ->
                        FilterChip(
                            selected = state.settings.embeddingDim == dim,
                            onClick = { onSelectDim(dim) },
                            label = { Text("${dim}d") }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Biometric / PIN App Lock", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Require device unlock before viewing indexed personal documents.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.settings.biometricLockEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
                                BiometricManager.Authenticators.DEVICE_CREDENTIAL
                            val canAuth = BiometricManager.from(context).canAuthenticate(authenticators)
                            if (canAuth == BiometricManager.BIOMETRIC_SUCCESS) {
                                onToggleBiometric(true)
                            } else {
                                Toast.makeText(
                                    context,
                                    "Set a screen PIN or biometric in Android Settings first",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        } else {
                            onToggleBiometric(false)
                        }
                    }
                )
            }
        }
    }
}
