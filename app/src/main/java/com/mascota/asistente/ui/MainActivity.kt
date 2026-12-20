package com.mascota.asistente.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.mascota.asistente.MascotaApp
import com.mascota.asistente.overlay.MascotService

class MainActivity : ComponentActivity() {
    /** Se incrementa en onResume para releer permisos al volver de Ajustes. */
    private var tick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as MascotaApp).graph
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
                SettingsScreen(
                    store = graph.settings,
                    refreshKey = tick,
                    permissions = PermissionState(
                        overlay = Settings.canDrawOverlays(this),
                        mic = has(Manifest.permission.RECORD_AUDIO),
                        notifications = Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS),
                    ),
                    serviceRunning = MascotService.running,
                    onRequestOverlay = {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    },
                    onRequestRuntime = {
                        val list = buildList {
                            add(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        permLauncher.launch(list.toTypedArray())
                    },
                    onStart = { MascotService.start(this); tick++ },
                    onStop = { MascotService.stop(this); tick++ },
                    onSpeakTest = { graph.controller?.submitText("cuánto está el dólar") },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tick++
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
}
