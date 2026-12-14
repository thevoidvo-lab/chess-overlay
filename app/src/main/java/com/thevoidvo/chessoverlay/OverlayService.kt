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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton

class OverlayService : Service() {
    private val channelId = "overlay_service"
    private val notificationId = 1001
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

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
        showBoardOverlay()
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

    private fun showBoardOverlay() {
        if (rootView != null) return
        val windowManager = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        val boardSizePx = (320 * density).toInt()
        val closeSizePx = (36 * density).toInt()

        val board = BoardView(this)
        val closeButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setBackgroundColor(Color.argb(0xAA, 0x10, 0x18, 0x28))
            contentDescription = "Tutup overlay"
            setOnClickListener { stopSelf() }
        }
        val root = FrameLayout(this).apply {
            addView(
                board,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                closeButton,
                FrameLayout.LayoutParams(closeSizePx, closeSizePx, Gravity.TOP or Gravity.END)
            )
        }

        val params = WindowManager.LayoutParams(
            boardSizePx,
            boardSizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (80 * density).toInt()
            y = (160 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(root, params)
                    true
                }
                MotionEvent.ACTION_UP -> true
                else -> false
            }
        }

        windowManager.addView(root, params)
        rootView = root
        layoutParams = params
    }

    private fun removeOverlay() {
        rootView?.let { view ->
            getSystemService(WindowManager::class.java).removeView(view)
        }
        rootView = null
        layoutParams = null
    }
}
