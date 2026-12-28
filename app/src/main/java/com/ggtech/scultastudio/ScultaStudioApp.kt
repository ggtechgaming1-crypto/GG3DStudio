package com.ggtech.scultastudio

import android.app.Application
import com.ggtech.scultastudio.data.OpenAiApiClient
import com.ggtech.scultastudio.data.SettingsRepository
import com.ggtech.scultastudio.data.StudioRepository
import com.ggtech.scultastudio.data.TermuxBridge

class AppContainer(app: Application) {
    val settingsRepository = SettingsRepository(app)
    val apiClient = OpenAiApiClient()
    val termuxBridge = TermuxBridge(app)
    val studioRepository = StudioRepository(
        settingsRepository = settingsRepository,
        apiClient = apiClient,
        termuxBridge = termuxBridge
    )
}

class ScultaStudioApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
