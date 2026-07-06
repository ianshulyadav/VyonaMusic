package com.unshoo.vyona

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.unshoo.vyona.data.SetupPreferences
import com.unshoo.vyona.ui.screens.AccountScreen
import com.unshoo.vyona.ui.screens.HomeScreen
import com.unshoo.vyona.ui.screens.SetupScreen
import com.unshoo.vyona.ui.theme.VyonaTheme
import com.unshoo.vyona.viewmodel.PlayerViewModel
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Runtime notification permission launcher (Android 13 / API 33+)
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* handled silently */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Request POST_NOTIFICATIONS at runtime on Android 13+ (API 33+)
        requestNotificationPermissionIfNeeded()

        setContent {
            val viewModel: PlayerViewModel = hiltViewModel()
            val colorSchemePair by viewModel.colorSchemePair.collectAsStateWithLifecycle()

            // Read stored theme preference (set during onboarding or changed by user)
            val setupPrefs = remember { SetupPreferences(applicationContext) }
            val storedTheme = remember { setupPrefs.getThemeMode() }
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (storedTheme) {
                "dark" -> true
                "light" -> false
                else -> systemDark
            }

            VyonaTheme(
                darkTheme = useDarkTheme,
                colorSchemePairOverride = colorSchemePair
            ) {
                VyonaNavHost(
                    startAtSetup = !setupPrefs.isSetupComplete()
                )
            }
        }
    }

    /**
     * On Android 13+ (API 33), POST_NOTIFICATIONS is a runtime permission.
     * Without it, the media player notification will not appear.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
fun VyonaNavHost(startAtSetup: Boolean = false) {
    val navController = rememberNavController()
    val startDest = if (startAtSetup) "setup" else "home"

    NavHost(navController = navController, startDestination = startDest) {
        composable("setup") {
            SetupScreen(
                onSetupComplete = {
                    navController.navigate("home") {
                        popUpTo("setup") { inclusive = true }
                    }
                }
            )
        }
        composable("home") {
            HomeScreen(navController = navController)
        }
        composable("account") {
            AccountScreen(navController = navController)
        }
    }
}
