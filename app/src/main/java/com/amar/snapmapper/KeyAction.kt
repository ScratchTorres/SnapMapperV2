package com.amar.snapmapper

import android.app.NotificationManager
import android.app.SearchManager
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast

enum class KeyAction(val label: String) {
    NONE("No hacer nada"),
    FLASHLIGHT("Encender / apagar linterna"),
    SCREENSHOT("Tomar captura de pantalla"),
    CAMERA("Abrir cámara"),
    VIDEO("Grabar video"),
    LAUNCH_APP("Abrir una aplicación…"),
    OPEN_URL("Abrir un enlace…"),
    ASSISTANT("Hablar con asistente de voz (Gemini)"),
    GEMINI_APP("Abrir app Gemini"),
    CIRCLE_TO_SEARCH("Circle to Search (Rodea para buscar)"),
    RING_VIBRATE("Alternar sonido / vibración"),
    RING_MODE("Rotar sonido / vibración / silencio"),
    DND("Activar / desactivar No molestar"),
    PLAY_PAUSE("Reproducir / pausar multimedia"),
    NEXT_TRACK("Siguiente canción"),
    PREV_TRACK("Canción anterior"),
    MUTE_MEDIA("Silenciar / activar audio multimedia"),
    VOL_UP("Subir volumen multimedia"),
    VOL_DOWN("Bajar volumen multimedia"),
    WIFI_PANEL("Panel rápido de Internet / Wi-Fi"),
    VOLUME_PANEL("Panel rápido de volumen"),
    BLUETOOTH_SETTINGS("Ajustes de Bluetooth"),
    LOCK_SCREEN("Bloquear pantalla"),
    HOME("Ir a la pantalla de inicio"),
    TIMER("Iniciar temporizador"),
    WEB_SEARCH("Búsqueda web"),
}

class ActionRunner(private val appContext: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val cameraManager = appContext.getSystemService(CameraManager::class.java)
    private val audio = appContext.getSystemService(AudioManager::class.java)
    private var torchOn = false
    private val torchCameraId: String? = runCatching {
        cameraManager.cameraIdList.firstOrNull {
            cameraManager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCameraId) torchOn = enabled
        }
    }

    init {
        runCatching { cameraManager.registerTorchCallback(torchCallback, main) }
    }

    fun run(action: KeyAction, gesture: Gesture, prefs: Prefs, scope: Scope, launch: Context): String {
        var result = action.label
        try {
            when (action) {
                KeyAction.NONE -> Unit
                KeyAction.FLASHLIGHT -> result = toggleTorch()
                KeyAction.SCREENSHOT -> { CaptureService.takeScreenshot(launch); result = "Captura" }
                KeyAction.CAMERA -> start(launch, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                KeyAction.VIDEO -> start(launch, Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA))
                KeyAction.LAUNCH_APP -> {
                    val pkg = prefs.appPackage(gesture, scope)
                    launchApp(launch, pkg)
                    result = "Abriendo ${ctxLabel(appContext, pkg) ?: "app"}"
                }
                KeyAction.OPEN_URL -> openUrl(launch, prefs.url(gesture, scope))
                KeyAction.ASSISTANT -> {
                    start(launch, Intent(Intent.ACTION_VOICE_COMMAND))
                    result = "Asistente de voz"
                }
                KeyAction.GEMINI_APP -> result = openGemini(launch)
                KeyAction.CIRCLE_TO_SEARCH -> start(launch, Intent(appContext, CircleToSearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
                KeyAction.RING_VIBRATE -> result = toggleRingVibrate()
                KeyAction.RING_MODE -> result = cycleRingMode()
                KeyAction.DND -> result = toggleDnd()
                KeyAction.PLAY_PAUSE -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                KeyAction.NEXT_TRACK -> media(KeyEvent.KEYCODE_MEDIA_NEXT)
                KeyAction.PREV_TRACK -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                KeyAction.MUTE_MEDIA -> result = toggleMuteMedia()
                KeyAction.VOL_UP -> {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    result = "Subir volumen"
                }
                KeyAction.VOL_DOWN -> {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    result = "Bajar volumen"
                }
                KeyAction.WIFI_PANEL -> openWifiPanel(launch)
                KeyAction.VOLUME_PANEL -> openVolumePanel(launch)
                KeyAction.BLUETOOTH_SETTINGS -> start(launch, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                KeyAction.LOCK_SCREEN -> result = lockScreen()
                KeyAction.HOME -> start(launch, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
                KeyAction.TIMER -> start(launch, Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_SKIP_UI, false))
                KeyAction.WEB_SEARCH -> start(launch, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, ""))
            }
        } catch (e: Exception) {
            toast("${action.label} falló: ${e.message}")
        }
        return result
    }

    private fun toggleTorch(): String {
        val id = torchCameraId ?: run { toast("No se encontró linterna"); return "Sin linterna" }
        val on = !torchOn
        cameraManager.setTorchMode(id, on)
        torchOn = on
        return if (on) "Linterna encendida" else "Linterna apagada"
    }

    private fun toggleDnd(): String {
        val nm = appContext.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            toast("Activa primero el permiso de \"No molestar\" en SnapMapper")
            return "Falta permiso"
        }
        val turningOn = nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(
            if (turningOn) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        return if (turningOn) "No molestar activado" else "No molestar desactivado"
    }

    private fun toggleMuteMedia(): String {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
        return if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) "Audio silenciado" else "Audio activado"
    }

    private fun openGemini(launch: Context): String {
        val geminiIntent = appContext.packageManager.getLaunchIntentForPackage("com.google.android.apps.bard")
        if (geminiIntent != null) {
            start(launch, geminiIntent)
            return "Abriendo Gemini"
        }
        start(launch, Intent(Intent.ACTION_ASSIST))
        return "Asistente"
    }

    private fun openWifiPanel(launch: Context) {
        val panel = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            launch.startActivity(panel)
        } catch (_: Exception) {
            start(launch, Intent(Settings.ACTION_WIFI_SETTINGS))
        }
    }

    private fun openVolumePanel(launch: Context) {
        val panel = Intent(Settings.Panel.ACTION_VOLUME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            launch.startActivity(panel)
        } catch (_: Exception) {
            start(launch, Intent(Settings.ACTION_SOUND_SETTINGS))
        }
    }

    private fun lockScreen(): String {
        val dpm = appContext.getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(appContext, LockAdminReceiver::class.java)
        return if (dpm.isAdminActive(admin)) {
            dpm.lockNow(); "Bloqueado"
        } else {
            toast("Activa primero \"Bloquear pantalla\" en SnapMapper")
            "Falta permiso"
        }
    }

    private fun start(launch: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            launch.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast("Ninguna app puede abrir esta acción")
        } catch (e: SecurityException) {
            toast("Android bloqueó abrir desde segundo plano — activa 'Mostrar sobre otras apps'")
        }
    }

    private fun launchApp(launch: Context, pkg: String?) {
        if (pkg == null) return toast("Elige primero una aplicación en SnapMapper")
        val intent = appContext.packageManager.getLaunchIntentForPackage(pkg)
            ?: return toast("Esa aplicación ya no está instalada")
        start(launch, intent)
    }

    private fun openUrl(launch: Context, url: String?) {
        if (url.isNullOrBlank()) return toast("Configura primero un enlace en SnapMapper")
        start(launch, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun media(code: Int) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun cycleRingMode() = setRinger(
        when (audio.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
    )

    private fun toggleRingVibrate() = setRinger(
        if (audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE) AudioManager.RINGER_MODE_NORMAL
        else AudioManager.RINGER_MODE_VIBRATE
    )

    private fun setRinger(mode: Int): String {
        try {
            audio.ringerMode = mode
        } catch (e: SecurityException) {
            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        }
        return when (audio.ringerMode) {
            AudioManager.RINGER_MODE_VIBRATE -> { buzz(longArrayOf(0, 380), intArrayOf(0, 255)); "Vibración" }
            AudioManager.RINGER_MODE_NORMAL -> { buzz(longArrayOf(0, 70, 110, 70), intArrayOf(0, 255, 0, 255)); "Sonido" }
            else -> { buzz(longArrayOf(0, 40), intArrayOf(0, 160)); "Silencio" }
        }
    }

    private fun buzz(timings: LongArray, amplitudes: IntArray) {
        val vibrator = appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        val t = longArrayOf(150) + timings.drop(1)
        val effect = VibrationEffect.createWaveform(t, amplitudes, -1)
        vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
    }

    private fun toast(msg: String) {
        main.post { Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        fun ctxLabel(context: Context, pkg: String?): String? = pkg?.let {
            try {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString()
            } catch (e: Exception) {
                null
            }
        }
    }
}
