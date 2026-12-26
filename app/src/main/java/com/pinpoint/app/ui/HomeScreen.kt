package com.pinpoint.app.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pinpoint.app.data.model.FileType
import com.pinpoint.app.ui.components.ExtractedInfoCard
import com.pinpoint.app.ui.components.ResultCard
import com.pinpoint.app.ui.components.SearchBarSection
import com.pinpoint.app.util.FileOpener

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: PinpointUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onChipSelected: (FileType?) -> Unit,
    onImageSearch: (android.net.Uri) -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImageSearch(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pinpoint") },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            SearchBarSection(
                query = state.query,
                onQueryChange = onQueryChange,
                onSearch = onSearch,
                onVoiceClick = {
                    Toast.makeText(
                        context,
                        "Voice/audio query embedding unlocks in Phase 2",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onImagePickClick = {
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            val filterChips: List<Pair<String, FileType?>> = listOf(
                "All" to null,
                "PDFs" to FileType.PDF,
                "Images" to FileType.IMAGE,
                "Videos" to FileType.VIDEO,
                "Audio" to FileType.AUDIO,
                "Docs" to FileType.TEXT,
                "Code" to FileType.CODE
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filterChips.forEach { (label, type) ->
                    FilterChip(
                        selected = state.selectedChip == type,
                        onClick = { onChipSelected(type) },
                        label = { Text(label) }
                    )
                }
            }

            if (state.indexing.isRunning || state.isSearching) {
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = if (state.isSearching) "Searching local index…" else state.indexing.statusText,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else {
                Text(
                    text = "${state.stats.indexedFiles} files indexed (${state.stats.indexedChunks} chunks) • ${state.indexing.statusText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            if (!state.modelInstalled) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Text(
                        text = "Model not found. Push embeddinggemma-2-740m.litertlm to:\n${state.expectedModelPath}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            state.errorMessage?.let { msg ->
                Text(
                    text = msg,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                state.extractedAnswer?.let { answer ->
                    item(key = "extracted_card") {
                        ExtractedInfoCard(
                            answer = answer,
                            onOpenSource = {
                                FileOpener.openFile(context, answer.sourceFileUri, answer.sourceMimeType)
                            }
                        )
                    }
                }

                items(state.results, key = { it.chunkId }) { res ->
                    ResultCard(
                        result = res,
                        onOpen = { startMs ->
                            FileOpener.openFile(context, res.fileUri, res.mimeType, startMs)
                        }
                    )
                }
            }
        }
    }
}
