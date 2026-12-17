package com.audioh.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.audioh.app.latency.LatencyMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureWindow()
        requestRuntimePermissions()

        val prefs = getSharedPreferences("AudioH_Prefs", Context.MODE_PRIVATE)
        // 1.6.0 removed custom background images and glass effects: clear leftovers.
        prefs.edit()
            .remove("ui_background_path")
            .remove("ui_background_brightness")
            .remove("ui_glass_opacity")
            .remove("ui_glass_blur")
            .apply()
        java.io.File(filesDir, "backgrounds").deleteRecursively()
        val savedModeName = prefs.getString("latency_mode", LatencyMode.BALANCE.name)
        val initialMode = try {
            LatencyMode.valueOf(savedModeName!!)
        } catch (_: Exception) {
            LatencyMode.BALANCE
        }
        AudioService.setModeOffline(initialMode)
        AudioService.updatePlcEnabled(prefs.getBoolean("plc_enabled", true))

        setContent {
            var settings by remember { mutableStateOf(AppearanceSettings.load(prefs)) }
            AudioHTheme(settings) {
                val palette = LocalAudioHPalette.current
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.isAppearanceLightStatusBars = !palette.isDark
                    controller.isAppearanceLightNavigationBars = !palette.isDark
                }
                AudioHApp(
                    settings = settings,
                    onSettingsChange = { updated ->
                        settings = updated
                        updated.save(prefs)
                    },
                    prefs = prefs
                )
            }
        }
    }

    private fun configureWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
    }

    private fun requestRuntimePermissions() {
        val wanted = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        // API 31+ needs the runtime grant to receive Bluetooth ACL broadcasts
        // (ACTION_AUDIO_BECOMING_NOISY works without it).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            wanted.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 42)
    }

    override fun onResume() {
        super.onResume()
        if (AudioService.serviceState.value) {
            startService(Intent(this, AudioService::class.java).apply {
                action = AudioService.ACTION_UI_VISIBLE
            })
        }
    }

    override fun onPause() {
        super.onPause()
        if (AudioService.serviceState.value) {
            startService(Intent(this, AudioService::class.java).apply {
                action = AudioService.ACTION_UI_HIDDEN
            })
        }
    }
}
