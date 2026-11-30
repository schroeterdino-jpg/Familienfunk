package de.familienfunk.app

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Läuft im Hintergrund weiter, auch wenn das Handy gesperrt ist.
 * Hält das WLAN wach, damit Nachrichten und Funk ankommen.
 */
class FunkService : Service() {
    private var wlanSperre: WifiManager.WifiLock? = null
    private var wachSperre: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Hinweise.kanaeleAnlegen(this)
        val typ = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, Hinweise.ID_BEREIT, Hinweise.bereit(this), typ)
        } catch (e: Exception) {
            stopSelf(); return START_NOT_STICKY
        }
        if (wlanSperre == null) {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wlanSperre = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "familienfunk:wlan")
                .apply { setReferenceCounted(false); acquire() }
            wachSperre = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "familienfunk:wach")
                .apply { setReferenceCounted(false); acquire() }
        }
        Zentrale.starte()
        return START_STICKY
    }

    override fun onDestroy() {
        wlanSperre?.release()
        wachSperre?.release()
        super.onDestroy()
    }

    companion object {
        fun starte(c: Context) {
            if (!Zentrale.eingerichtet) return
            try {
                ContextCompat.startForegroundService(c, Intent(c, FunkService::class.java))
            } catch (_: Exception) {}
        }
    }
}

/** Nach dem Neustart des Handys oder einem Update automatisch wieder bereit */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        FunkService.starte(c)
    }
}
