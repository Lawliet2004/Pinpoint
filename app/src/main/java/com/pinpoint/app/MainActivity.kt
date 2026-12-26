package com.pinpoint.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.pinpoint.app.ui.HomeScreen
import com.pinpoint.app.ui.PinpointViewModel
import com.pinpoint.app.ui.SettingsScreen
import com.pinpoint.app.ui.theme.PinpointTheme

class MainActivity : FragmentActivity() {

    private val viewModel: PinpointViewModel by viewModels()
    private var unlocked by mutableStateOf(true)
    private var showSettings by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if ((application as PinpointApp).container.settingsRepository.settings.value.biometricLockEnabled) {
            unlocked = false
            promptUnlock()
        }

        setContent {
            PinpointTheme {
                val state by viewModel.uiState.collectAsState()
                Surface(modifier = Modifier.fillMaxSize()) {
                    if (!unlocked) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Pinpoint is locked")
                            Button(onClick = { promptUnlock() }) {
                                Text("Unlock")
                            }
                        }
                    } else if (showSettings) {
                        SettingsScreen(
                            state = state,
                            onBack = { showSettings = false },
                            onAddFolder = { viewModel.addFolder(it) },
                            onRemoveFolder = { viewModel.removeFolder(it) },
                            onReindexNow = { viewModel.triggerIndexing(forceReindex = true) },
                            onSelectDim = { viewModel.setEmbeddingDim(it) },
                            onToggleBiometric = { viewModel.setBiometricLock(it) }
                        )
                    } else {
                        HomeScreen(
                            state = state,
                            onQueryChange = viewModel::onQueryChange,
                            onSearch = viewModel::runTextSearch,
                            onChipSelected = viewModel::onChipSelected,
                            onImageSearch = viewModel::runImageSearch,
                            onOpenSettings = { showSettings = true }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshEnvironment()
    }

    private fun promptUnlock() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlocked = true
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Pinpoint")
            .setSubtitle("Authenticate to search your local files")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}
