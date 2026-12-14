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
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class OverlayService : Service() {
    private val channelId = "overlay_service"
    private val notificationId = 1001
    private var rootView: View? = null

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

    private fun makeControl(text: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(0xAA, 0x10, 0x18, 0x28))
            val pad = (10 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, pad / 2)
            setOnClickListener { onClick() }
        }
    }

    private fun showBoardOverlay() {
        if (rootView != null) return
        val windowManager = getSystemService(WindowManager::class.java)
        val density = resources.displayMetrics.density
        val boardSizePx = (320 * density).toInt()
        val topBarPx = (44 * density).toInt()

        val board = BoardView(this)
        val undoButton = makeControl("↶") { board.undo() }
        val redoButton = makeControl("↷") { board.redo() }
        val closeButton = makeControl("✕") { stopSelf() }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(undoButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(redoButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            val spacer = View(this@OverlayService)
            addView(spacer, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addView(closeButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            // Bar atas mengonsumsi sentuhan supaya tidak jadi tap kotak / drag dari area tombol.
            setOnTouchListener { _, _ -> true }
        }
        val root = FrameLayout(this).apply {
            addView(board, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            addView(topBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, topBarPx, Gravity.TOP))
        }

        val params = WindowManager.LayoutParams(
            boardSizePx,
            boardSizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (80 * density).toInt()
            y = (160 * density).toInt()
        }

        val touchSlop = (12 * density).toInt()
        val handleSize = (48 * density).toInt()
        val minSize = (160 * density).toInt()
        val maxSize = (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 0.9f).toInt()
        var mode = 0 // 1 = drag, 2 = resize
        var initialX = 0
        var initialY = 0
        var initialSize = 0
        var downRawX = 0f
        var downRawY = 0f
        var downX = 0f
        var downY = 0f

        root.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downX = event.x
                    downY = event.y
                    if (event.x > params.width - handleSize && event.y > params.height - handleSize) {
                        mode = 2
                        initialSize = params.width
                    } else {
                        mode = 1
                        initialX = params.x
                        initialY = params.y
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (mode == 1) {
                        params.x = initialX + (event.rawX - downRawX).toInt()
                        params.y = initialY + (event.rawY - downRawY).toInt()
                        windowManager.updateViewLayout(root, params)
                    } else if (mode == 2) {
                        val newSize = (initialSize + (event.x - downX)).toInt().coerceIn(minSize, maxSize)
                        params.width = newSize
                        params.height = newSize
                        windowManager.updateViewLayout(root, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (mode == 1 && abs(event.rawX - downRawX) < touchSlop && abs(event.rawY - downRawY) < touchSlop) {
                        val cell = params.width / 8f
                        val col = (event.x / cell).toInt().coerceIn(0, 7)
                        val row = (event.y / cell).toInt().coerceIn(0, 7)
                        board.onSquareTapped(col, row)
                    }
                    mode = 0
                    true
                }
                else -> false
            }
        }

        windowManager.addView(root, params)
        rootView = root
    }

    private fun removeOverlay() {
        rootView?.let { view ->
            getSystemService(WindowManager::class.java).removeView(view)
        }
        rootView = null
    }
}
