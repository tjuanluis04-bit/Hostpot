package com.hotspotvivo

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.HttpURLConnection
import java.net.URL

class KeepAliveService : Service() {
    companion object {
        var since by mutableStateOf(0L)
        var lastOk by mutableStateOf<Boolean?>(null)
    }

    private var cpuLock: PowerManager.WakeLock? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var lastPulse = 0L

    private val tick = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("cfg", MODE_PRIVATE)
            lastOk = ping()
            val minutes = prefs.getInt("pulse", 0)
            val now = SystemClock.elapsedRealtime()
            if (minutes > 0 && now - lastPulse >= minutes * 60_000L) {
                lastPulse = now
                pulseScreen()
            }
            handler?.postDelayed(this, prefs.getInt("every", 30) * 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, notice())

        if (cpuLock == null) {
            cpuLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hotspotvivo:cpu")
                .apply { acquire() }
            since = SystemClock.elapsedRealtime()
            lastPulse = since
            thread = HandlerThread("keepalive").also {
                it.start()
                handler = Handler(it.looper).apply { post(tick) }
            }
        }
        return START_STICKY
    }

    private fun ping(): Boolean = try {
        val c = URL("http://connectivitycheck.gstatic.com/generate_204").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.useCaches = false
        val ok = c.responseCode == 204
        c.inputStream.close()
        ok
    } catch (e: Exception) {
        false
    }

    @Suppress("DEPRECATION")
    private fun pulseScreen() {
        val power = getSystemService(PowerManager::class.java)
        if (power.isInteractive) return
        power.newWakeLock(
            PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "hotspotvivo:pulse"
        ).acquire(2000)
    }

    private fun notice(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("vivo", "Hotspot activo", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, KeepAliveService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "vivo")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Manteniendo tu hotspot despierto")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Detener", stop).build())
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler?.removeCallbacksAndMessages(null)
        handler = null
        thread?.quitSafely()
        cpuLock?.release()
        cpuLock = null
        since = 0L
        lastOk = null
        super.onDestroy()
    }
}
