package com.example.kitsch

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.kitsch.core.designsystem.KitschTheme
import com.example.kitsch.data.auth.AuthRepository
import com.example.kitsch.data.settings.AppThemeMode
import com.example.kitsch.feature.navigation.AppThemeViewModel
import com.example.kitsch.feature.navigation.KitschApp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        handleOAuthIntent(intent)
        setContent {
            val themeViewModel: AppThemeViewModel = hiltViewModel()
            val prefs by themeViewModel.preferences.collectAsStateWithLifecycle()
            val darkTheme = when (prefs.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            KitschTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs.useDynamicColor
            ) {
                KitschApp(themeViewModel = themeViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "kitsch" && data.host == "oauth" && data.path == "/callback") {
            lifecycleScope.launch {
                authRepository.handleOAuthCallback(data)
            }
        }
    }
}
