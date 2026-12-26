package com.pinpoint.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pinpoint.app.PinpointApp
import com.pinpoint.app.ai.ModelMissingException
import com.pinpoint.app.ai.QueryRouter
import com.pinpoint.app.data.model.AppSettings
import com.pinpoint.app.data.model.ExtractedAnswer
import com.pinpoint.app.data.model.FileType
import com.pinpoint.app.data.model.QueryPlan
import com.pinpoint.app.data.model.SearchResult
import com.pinpoint.app.data.model.StorageStats
import com.pinpoint.app.indexer.IndexingWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class IndexingBannerState(
    val isRunning: Boolean = false,
    val statusText: String = "Idle",
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0
)

data class PinpointUiState(
    val query: String = "",
    val selectedChip: FileType? = null,
    val activePlan: QueryPlan? = null,
    val isSearching: Boolean = false,
    val results: List<SearchResult> = emptyList(),
    val extractedAnswer: ExtractedAnswer? = null,
    val errorMessage: String? = null,
    val modelInstalled: Boolean = false,
    val expectedModelPath: String = "",
    val indexing: IndexingBannerState = IndexingBannerState(),
    val settings: AppSettings = AppSettings(),
    val stats: StorageStats = StorageStats(0, 0, 0L)
)

class PinpointViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as PinpointApp).container
    private val workManager = WorkManager.getInstance(application)

    private val _uiState = MutableStateFlow(
        PinpointUiState(
            modelInstalled = container.embedder.isModelInstalled(),
            expectedModelPath = container.embedder.expectedModelFile().absolutePath,
            settings = container.settingsRepository.settings.value
        )
    )
    val uiState: StateFlow<PinpointUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(IndexingWorker.UNIQUE_WORK_NAME).collect { infos ->
                val info = infos.firstOrNull()
                if (info != null) {
                    val running = info.state == WorkInfo.State.RUNNING || info.state == WorkInfo.State.ENQUEUED
                    val text = info.progress.getString(IndexingWorker.KEY_STATUS)
                        ?: info.outputData.getString(IndexingWorker.KEY_STATUS)
                        ?: info.state.name
                    val cur = info.progress.getInt(IndexingWorker.KEY_CURRENT, 0)
                    val total = info.progress.getInt(IndexingWorker.KEY_TOTAL, 0)
                    _uiState.update {
                        it.copy(indexing = IndexingBannerState(running, text, cur, total))
                    }
                    if (!running) refreshStats()
                }
            }
        }
        refreshStats()
    }

    fun refreshEnvironment() {
        _uiState.update {
            it.copy(
                modelInstalled = container.embedder.isModelInstalled(),
                expectedModelPath = container.embedder.expectedModelFile().absolutePath
            )
        }
        refreshStats()
    }

    fun refreshStats() {
        viewModelScope.launch {
            val stats = container.vectorRepository.getStats()
            _uiState.update { it.copy(stats = stats) }
        }
    }

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value, errorMessage = null) }
    }

    fun onChipSelected(type: FileType?) {
        _uiState.update { it.copy(selectedChip = type) }
        if (_uiState.value.query.isNotBlank()) {
            runTextSearch()
        }
    }

    fun runTextSearch() {
        val raw = _uiState.value.query.trim()
        if (raw.isEmpty()) return

        val chipSet = _uiState.value.selectedChip?.let { setOf(it) } ?: emptySet()
        val plan = QueryRouter.parse(raw, chipSet)
        val dim = _uiState.value.settings.embeddingDim

        viewModelScope.launch {
            _uiState.update {
                it.copy(isSearching = true, activePlan = plan, errorMessage = null, extractedAnswer = null)
            }
            try {
                val queryVec = container.embedder.embedTextQuery(plan.semanticQuery, dim)
                val matches = container.vectorRepository.search(
                    queryVector = queryVec,
                    fileTypes = plan.fileTypeFilters
                )
                val extracted = QueryRouter.tryQuickPatternExtract(plan, matches)
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        results = matches,
                        extractedAnswer = extracted
                    )
                }
            } catch (e: ModelMissingException) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        modelInstalled = false,
                        errorMessage = "Place embeddinggemma-2-740m.litertlm at ${e.expectedFile.absolutePath}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isSearching = false, errorMessage = e.message ?: "Search failed")
                }
            }
        }
    }

    fun runImageSearch(imageUri: Uri) {
        val chipSet = _uiState.value.selectedChip?.let { setOf(it) } ?: emptySet()
        val dim = _uiState.value.settings.embeddingDim

        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, errorMessage = null, extractedAnswer = null) }
            val temp = container.contentPreparer.prepareImageForEmbedding(imageUri)
            if (temp == null) {
                _uiState.update { it.copy(isSearching = false, errorMessage = "Could not read reference image") }
                return@launch
            }
            try {
                val queryVec = container.embedder.embedImageFile(temp, dim)
                val matches = container.vectorRepository.search(queryVec, chipSet)
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        query = "[Image Search]",
                        results = matches
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSearching = false, errorMessage = e.message ?: "Image search failed") }
            } finally {
                temp.delete()
            }
        }
    }

    fun addFolder(uri: Uri) {
        container.settingsRepository.addFolderUri(uri.toString())
        triggerIndexing(forceReindex = false)
    }

    fun removeFolder(uriString: String) {
        container.settingsRepository.removeFolderUri(uriString)
        triggerIndexing(forceReindex = false)
    }

    fun setEmbeddingDim(dim: Int) {
        if (dim == _uiState.value.settings.embeddingDim) return
        viewModelScope.launch {
            container.settingsRepository.setEmbeddingDim(dim)
            container.vectorRepository.clearAll()
            container.dbHelper.recreateVecTableIfAvailable(dim)
            refreshStats()
            triggerIndexing(forceReindex = true)
        }
    }

    fun setBiometricLock(enabled: Boolean) {
        container.settingsRepository.setBiometricLock(enabled)
    }

    fun triggerIndexing(forceReindex: Boolean) {
        IndexingWorker.enqueue(getApplication(), forceReindex)
    }
}
