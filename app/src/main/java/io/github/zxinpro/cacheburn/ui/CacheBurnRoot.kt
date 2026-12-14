package io.github.zxinpro.cacheburn.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import io.github.zxinpro.cacheburn.BurnEngine
import io.github.zxinpro.cacheburn.BurnService
import io.github.zxinpro.cacheburn.ConfigStore
import io.github.zxinpro.cacheburn.EngineState

private enum class Screen { HOME, SETTINGS }

@Composable
fun CacheBurnRoot() {
    val context = LocalContext.current
    val view = LocalView.current
    var config by remember { mutableStateOf(ConfigStore.load(context)) }
    var screen by remember { mutableStateOf(Screen.HOME) }
    val state by BurnEngine.state.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    BackHandler(enabled = screen == Screen.SETTINGS) {
        screen = Screen.HOME
    }

    LaunchedEffect(state) {
        view.keepScreenOn = state == EngineState.RUNNING && config.keepScreenOn
        if (state == EngineState.RUNNING) {
            if (config.keepAlive) {
                val granted = Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                if (!granted) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                ContextCompat.startForegroundService(context, Intent(context, BurnService::class.java))
            }
        } else if (state == EngineState.IDLE) {
            context.stopService(Intent(context, BurnService::class.java))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Bg0, Bg1, Bg0))),
    ) {
        when (screen) {
            Screen.HOME -> HomeScreen(
                config = config,
                state = state,
                onOpenSettings = { screen = Screen.SETTINGS },
                onStart = {
                    if (config.apiKey.isBlank() || !config.baseUrl.startsWith("http")) {
                        Toast.makeText(context, "先在设置里填好 Base URL 和 API Key", Toast.LENGTH_SHORT).show()
                        screen = Screen.SETTINGS
                    } else {
                        BurnEngine.start(config)
                    }
                },
                onPause = { BurnEngine.pause() },
                onResume = { BurnEngine.resume() },
                onStop = { BurnEngine.stop() },
            )

            Screen.SETTINGS -> SettingsScreen(
                config = config,
                state = state,
                onBack = { screen = Screen.HOME },
                onSave = { newConfig ->
                    config = newConfig
                    ConfigStore.save(context, newConfig)
                    screen = Screen.HOME
                },
            )
        }
    }
}
