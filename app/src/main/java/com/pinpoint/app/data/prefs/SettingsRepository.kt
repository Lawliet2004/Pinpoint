package com.pinpoint.app.data.prefs

import android.content.Context
import com.pinpoint.app.data.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("pinpoint_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings {
        val folders = prefs.getStringSet(KEY_FOLDERS, emptySet())
            .orEmpty()
            .sorted()
        val dim = prefs.getInt(KEY_DIM, 256)
        val lock = prefs.getBoolean(KEY_BIOMETRIC, false)
        return AppSettings(folders, dim, lock)
    }

    fun addFolderUri(uri: String) {
        val updated = (_settings.value.selectedFolderUris + uri).distinct().sorted()
        prefs.edit().putStringSet(KEY_FOLDERS, updated.toSet()).apply()
        _settings.value = _settings.value.copy(selectedFolderUris = updated)
    }

    fun removeFolderUri(uri: String) {
        val updated = _settings.value.selectedFolderUris.filterNot { it == uri }
        prefs.edit().putStringSet(KEY_FOLDERS, updated.toSet()).apply()
        _settings.value = _settings.value.copy(selectedFolderUris = updated)
    }

    fun setEmbeddingDim(dim: Int) {
        require(dim in SUPPORTED_DIMS) { "Unsupported Matryoshka dimension: $dim" }
        prefs.edit().putInt(KEY_DIM, dim).apply()
        _settings.value = _settings.value.copy(embeddingDim = dim)
    }

    fun setBiometricLock(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC, enabled).apply()
        _settings.value = _settings.value.copy(biometricLockEnabled = enabled)
    }

    companion object {
        val SUPPORTED_DIMS = listOf(128, 256, 512, 768)
        private const val KEY_FOLDERS = "selected_folders"
        private const val KEY_DIM = "embedding_dim"
        private const val KEY_BIOMETRIC = "biometric_lock"
    }
}
