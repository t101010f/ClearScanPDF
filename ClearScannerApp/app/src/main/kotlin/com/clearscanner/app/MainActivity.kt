package com.clearscanner.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.navigation.compose.rememberNavController
import com.clearscanner.app.data.settings.SettingsRepository
import com.clearscanner.app.ui.navigation.ClearScannerNavHost
import com.clearscanner.app.ui.theme.ClearScannerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Read once up front so the first frame already uses the saved theme (no flash).
        val initial = runBlocking { settingsRepository.current() }
        setContent {
            val settings by settingsRepository.settings.collectAsState(initial = initial)
            ClearScannerTheme(themeMode = settings.themeMode, accent = Color(settings.accentColor)) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()
                    ClearScannerNavHost(navController = navController)
                }
            }
        }
    }
}
