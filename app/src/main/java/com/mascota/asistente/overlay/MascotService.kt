package com.mascota.asistente.overlay

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mascota.asistente.MascotaApp
import com.mascota.asistente.assistant.AssistantController
import com.mascota.asistente.ui.QuickInputActivity
import com.mascota.asistente.voice.AudioFocusHelper
import com.mascota.asistente.voice.SttEngine
import com.mascota.asistente.voice.TtsEngine
import com.mascota.asistente.voice.wake.VoskWakeWordDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano que mantiene vivos overlay + escucha.
 * Debe iniciarse con la app visible (Android 12+ restringe arrancar servicios con micrófono desde segundo plano).
 */
class MascotService : Service(), OverlayController.Callbacks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: OverlayController? = null
    private var controller: AssistantController? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        createChannel()

        // 1) startForeground PRIMERO (tenemos pocos segundos tras startForegroundService).
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(paused = false), foregroundType())
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo pasar a primer plano", e)
            stopSelf()
            return
        }
        // 2) Sin permiso de overlay no hay nada que mostrar.
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val graph = (application as MascotaApp).graph
        val ctl = AssistantController(
            appContext = applicationContext,
            scope = scope,
            settings = graph.settings,
            gateway = graph.gateway,
            brain = graph.brain,
            stt = SttEngine(this),
            tts = TtsEngine(this),
            wake = VoskWakeWordDetector(this),
            focus = AudioFocusHelper(this),
            onNeedTextInput = ::openQuickInput,
        )
        controller = ctl
        graph.controller = ctl

        val ov = OverlayController(this, scope, graph.engine.state, graph.settings, this)
        overlay = ov
        scope.launch {
            ov.show()
            ctl.start()
        }

        // La notificación refleja pausa/reanudación de la escucha.
        scope.launch {
            graph.settings.flow.map { it.listeningPaused }.distinctUntilChanged().collect { paused ->
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(paused))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE_PAUSE -> controller?.toggleListeningPaused()
            ACTION_STOP -> stopSelf()
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.onScreenChanged()
    }

    override fun onDestroy() {
        running = false
        (application as? MascotaApp)?.graph?.controller = null
        controller?.stop()
        overlay?.hide()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ OverlayController.Callbacks

    override fun onPttPress() { controller?.onPttPress() }
    override fun onPttRelease(cancelled: Boolean) { controller?.onPttRelease(cancelled) }
    override fun onTogglePause() { controller?.toggleListeningPaused() }
    override fun onDismissCard() { controller?.dismissCard() }

    override fun onOpenLink(url: String) {
        // Defensa en profundidad: el validador ya exige https; se revalida al abrir.
        if (!url.startsWith("https://")) return
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openQuickInput() {
        startActivity(Intent(this, QuickInputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ------------------------------------------------------------------ notificación

    private fun foregroundType(): Int {
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 34 ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
            Build.VERSION.SDK_INT >= 30 && mic -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            else -> 0
        }
    }

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, "Asistente activo", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun buildNotification(paused: Boolean): Notification {
        fun action(label: String, action: String, code: Int) = NotificationCompat.Action(
            0, label,
            PendingIntent.getService(
                this, code, Intent(this, MascotService::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Mascota asistente activa")
            .setContentText(if (paused) "Escucha continua en pausa" else "Escuchando tu palabra clave")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(action(if (paused) "Reanudar escucha" else "Pausar escucha", ACTION_TOGGLE_PAUSE, 1))
            .addAction(action("Detener", ACTION_STOP, 2))
            .build()
    }

    companion object {
        private const val TAG = "MascotService"
        private const val CHANNEL = "mascota_listening"
        private const val NOTIF_ID = 42
        const val ACTION_TOGGLE_PAUSE = "com.mascota.asistente.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.mascota.asistente.STOP"

        @Volatile var running = false
            private set

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, MascotService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, MascotService::class.java))
        }
    }
}
