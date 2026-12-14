package com.thevoidvo.chessoverlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

class OverlayService : Service() {
    private val channelId = "overlay_service"
    private val notificationId = 1001
    private var overlayView: View? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(notificationId, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        showSimpleOverlay()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            channelId,
            "Chess overlay",
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = "Menandai bahwa overlay papan catur sedang aktif." }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, channelId)
            .setContentTitle("Chess Manual Overlay aktif")
            .setContentText("Overlay papan catur siap dipakai.")
            .setSmallIcon(R.drawable.ic_stat_chess)
            .setOngoing(true)
            .build()
    }

    private fun showSimpleOverlay() {
        if (overlayView != null) return
        val windowManager = getSystemService(WindowManager::class.java)
        // Pakai View biasa dulu supaya tidak terkena crash ViewTreeLifecycleOwner
        // saat ComposeView dipasang dari Service. Nanti papan Compose akan
        // dipasang lewat mekanisme overlay yang punya LifecycleOwner sendiri.
        val view = TextView(this).apply {
            text = "Chess Manual Overlay"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(0xCC, 0x10, 0x18, 0x28))
            setPadding(48, 32, 48, 32)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 120
            y = 240
        }
        windowManager.addView(view, params)
        overlayView = view
    }

    private fun removeOverlay() {
        overlayView?.let { view ->
            getSystemService(WindowManager::class.java).removeView(view)
        }
        overlayView = null
    }
}
