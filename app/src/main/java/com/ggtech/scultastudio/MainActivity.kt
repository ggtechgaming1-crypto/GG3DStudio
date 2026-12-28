package com.ggtech.scultastudio

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ggtech.scultastudio.data.TermuxBridge
import com.ggtech.scultastudio.ui.screens.SettingsScreen
import com.ggtech.scultastudio.ui.screens.StudioScreen
import com.ggtech.scultastudio.ui.theme.GG3DStudioTheme
import com.ggtech.scultastudio.viewmodel.SettingsViewModel
import com.ggtech.scultastudio.viewmodel.StudioViewModel

private enum class AppDestination {
    STUDIO,
    SETTINGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as ScultaStudioApp).container

        setContent {
            GG3DStudioTheme {
                val studioViewModel: StudioViewModel = viewModel(
                    factory = StudioViewModel.Factory(container.studioRepository)
                )
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModel.Factory(container.studioRepository)
                )

                val settings by container.settingsRepository.settings.collectAsState()
                var destination by remember { mutableStateOf(AppDestination.STUDIO) }

                val termuxPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    settingsViewModel.refreshPermissions()
                    val msg = if (granted) {
                        "Termux परमिशन मिल गई।"
                    } else {
                        "Termux परमिशन नहीं मिली। Android Settings > Apps > GG 3D Studio > Permissions में चालू करें।"
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }

                when (destination) {
                    AppDestination.STUDIO -> StudioScreen(
                        viewModel = studioViewModel,
                        workspacePath = settings.workspacePath,
                        onOpenSettings = { destination = AppDestination.SETTINGS }
                    )

                    AppDestination.SETTINGS -> SettingsScreen(
                        viewModel = settingsViewModel,
                        onBack = { destination = AppDestination.STUDIO },
                        onRequestTermuxPermission = {
                            termuxPermissionLauncher.launch(TermuxBridge.PERMISSION_RUN_COMMAND)
                        }
                    )
                }
            }
        }
    }
}
