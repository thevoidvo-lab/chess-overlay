package com.thevoidvo.chessoverlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.thevoidvo.chessoverlay.net.StockfishClient
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

class OverlayService : Service() {
    companion object {
        private const val START_FEN =
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        const val EXTRA_RESTART = "restart"

        /** Ganti set bidak live: kirim nama tema, BoardView reload tanpa rebuild overlay. */
        const val EXTRA_PIECE_THEME = "pieceTheme"

        /** True selama service overlay hidup; dipakai MainActivity buat live-update tema. */
        @Volatile
        var isRunning = false
            private set
    }

    private val channelId = "overlay_service"
    private val notificationId = 1001
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private lateinit var prefs: SharedPreferences
    private var rootView: FrameLayout? = null
    private var normalContent: LinearLayout? = null
    private var topBarView: LinearLayout? = null
    private var topBarBackground: GradientDrawable? = null
    private val topBarButtons = mutableListOf<ImageButton>()
    private var lockedBadge: TextView? = null
    private var statusBadge: TextView? = null
    private var boardContainer: FrameLayout? = null
    private var boardView: BoardView? = null
    private var bottomHandle: ImageButton? = null
    private var replayBar: LinearLayout? = null
    private var replayInfo: TextView? = null
    private var playPauseButton: ImageButton? = null
    private var replayBarPx = 0
    private var replayBarVisible = false
    private var miniIcon: ImageView? = null
    private var teamButton: ImageButton? = null
    private var analyzeButton: ImageButton? = null
    private var analyzing = false
    private var lp: WindowManager.LayoutParams? = null
    private var fabBarView: LinearLayout? = null
    private var fabBarParams: WindowManager.LayoutParams? = null

    private var density = 1f
    private var topBarPx = 0
    private var bottomPx = 0
    private var miniPx = 0
    private var fabPx = 0
    private var fabBarWidth = 0
    private var minSize = 0
    private var maxSize = 0
    private var baseFlags = 0
    private var currentBoardSize = 0
    private var isMinimized = false
    private var isLocked = false
    private var myColor = "w"

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("chess_overlay_prefs", MODE_PRIVATE)
        isMinimized = prefs.getBoolean("isMinimized", false)
        isLocked = prefs.getBoolean("isLocked", false)
        myColor = prefs.getString("myColor", "w") ?: "w"
        createNotificationChannel()
        startForeground(notificationId, buildNotification())
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Extra "restart" dari MainActivity = paksa build ulang overlay supaya UI
        // terbaru (tombol reset, top bar scroll) selalu ke-render, bukan UI service lama.
        if (intent?.getBooleanExtra(EXTRA_RESTART, false) == true) {
            removeOverlay()
            removeFabBar()
        }
        showOverlay()
        // Ganti set bidak live: MainActivity simpan prefs "pieceTheme" dulu, lalu kirim
        // intent ini; BoardView reload SVG tema baru + invalidate tanpa rebuild app.
        intent?.getStringExtra(EXTRA_PIECE_THEME)?.let { name ->
            if (name.isNotBlank()) boardView?.setPieceTheme(name)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        removeOverlay()
        removeFabBar()
        scope.cancel()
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

    private fun makeControl(iconRes: Int, desc: String, onClick: () -> Unit): ImageButton {
        return ImageButton(this).apply {
            setImageResource(iconRes)
            contentDescription = desc
            scaleType = android.widget.ImageView.ScaleType.CENTER
            setBackgroundResource(R.drawable.bg_control_ripple)
            minimumWidth = (48 * density).toInt()
            minimumHeight = (48 * density).toInt()
            val pad = (8 * density).toInt()
            setPadding(pad, pad, pad, pad)
            setOnClickListener { onClick() }
            setOnLongClickListener {
                Toast.makeText(this@OverlayService, desc, Toast.LENGTH_SHORT).show()
                true
            }
        }
    }

    private fun normalHeight(): Int =
        topBarPx + currentBoardSize + bottomPx + if (replayBarVisible) replayBarPx else 0

    private fun savePrefs() {
        lp?.let {
            prefs.edit()
                .putInt("x", it.x)
                .putInt("y", it.y)
                .putInt("sizePx", currentBoardSize)
                .putBoolean("isMinimized", isMinimized)
                .putBoolean("isLocked", isLocked)
                .putString("myColor", myColor)
                .apply()
        }
    }

    private fun copyFen() {
        val fen = boardView?.currentFen() ?: return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("FEN", fen))
        Toast.makeText(this, "FEN copied: $fen", Toast.LENGTH_LONG).show()
    }

    private fun loadFenFromClipboard() {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        if (text.isNullOrBlank()) {
            Toast.makeText(this, "Clipboard kosong / bukan teks", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            boardView?.loadFen(text)
            Toast.makeText(this, "FEN loaded: $text", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "FEN invalid: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmResetBoard() {
        val dialog = AlertDialog.Builder(this)
            .setTitle("Reset papan")
            .setMessage("Reset papan ke posisi awal?")
            .setPositiveButton("Ya, Reset") { _, _ ->
                boardView?.loadFen(START_FEN)
                Toast.makeText(this, "Papan direset ke posisi awal", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .create()

        // Dialog dibuat dari Service, jadi tipe window harus overlay agar bisa
        // tampil di atas aplikasi lain tanpa Activity token.
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    private fun toggleTeam() {
        myColor = if (myColor == "w") "b" else "w"
        teamButton?.setImageResource(if (myColor == "w") R.drawable.ic_team_w else R.drawable.ic_team_b)
        boardView?.setFlip(myColor == "b")
        prefs.edit().putString("myColor", myColor).apply()
        Toast.makeText(this, if (myColor == "w") "Kamu: Putih" else "Kamu: Hitam", Toast.LENGTH_SHORT).show()
    }

    private fun analyze() = analyze(manual = true)

    private fun maybeAutoAnalyze(fen: String) {
        if (!prefs.getBoolean("autoAnalyze", false)) return
        if (analyzing) return
        val turn = fen.split(" ").getOrNull(1) ?: "w"
        if (turn != myColor) return
        analyze(manual = false)
    }

    private fun analyze(manual: Boolean) {
        if (analyzing) return
        val fen = boardView?.currentFen() ?: return
        val turn = fen.split(" ").getOrNull(1) ?: "w"
        if (turn != myColor) {
            if (manual) Toast.makeText(this, "Bukan giliran lo. Tunggu musuh jalan.", Toast.LENGTH_SHORT).show()
            return
        }
        val baseUrl = prefs.getString("vpsBaseUrl", "")?.trim().orEmpty()
        if (baseUrl.isBlank()) {
            if (manual) Toast.makeText(this, "Set VPS base URL dulu di MainActivity", Toast.LENGTH_LONG).show()
            return
        }
        analyzing = true
        analyzeButton?.isEnabled = false
        boardView?.clearBestMoveArrow()
        if (manual) Toast.makeText(this, "Analyzing...", Toast.LENGTH_SHORT).show()
        val depth = prefs.getInt("depth", 12)
        scope.launch {
            val result = StockfishClient(baseUrl).analyze(fen, depth)
            withContext(Dispatchers.Main) {
                analyzing = false
                analyzeButton?.isEnabled = true
                if (result == null) {
                    if (manual) Toast.makeText(this@OverlayService, "VPS gak bisa dihubungi / tidak ada bestMove", Toast.LENGTH_LONG).show()
                } else {
                    boardView?.setBestMoveArrow(result.from, result.to)
                    val score = if (result.mate != null) "mate ${result.mate}" else "cp ${result.scoreCp}"
                    val promo = result.promotion ?: ""
                    Toast.makeText(this@OverlayService, "best ${result.from}${result.to}$promo ($score)", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showOverlay() {
        if (rootView != null) return
        // Rebuild overlay = BoardView baru tanpa replay aktif; reset state bar.
        replayBarVisible = false
        val windowManager = getSystemService(WindowManager::class.java)
        density = resources.displayMetrics.density
        topBarPx = (48 * density).toInt()
        bottomPx = (28 * density).toInt()
        miniPx = (48 * density).toInt()
        fabPx = (36 * density).toInt()
        fabBarWidth = fabPx * 4
        minSize = (360 * density).toInt()
        maxSize = (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 0.9f).toInt()
        baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        currentBoardSize = prefs.getInt("sizePx", (320 * density).toInt()).coerceIn(minSize, maxSize)

        boardView = BoardView(this)
        boardView?.onMovePlayed = { fen -> maybeAutoAnalyze(fen) }
        boardView?.onStatusChanged = { s -> updateStatusBadge(s) }
        boardView?.onReplayChanged = { pos, total, playing -> updateReplayUi(pos, total, playing) }
        boardView?.setFlip(myColor == "b")
        val undoButton = makeControl(R.drawable.ic_undo, "Undo langkah terakhir") { boardView?.undo() }
        val redoButton = makeControl(R.drawable.ic_redo, "Redo langkah yang di-undo") { boardView?.redo() }
        val minimizeButton = makeControl(R.drawable.ic_minimize, "Minimize overlay") { setMinimized(!isMinimized, true) }
        val lockButton = makeControl(R.drawable.ic_lock, "Kunci overlay (anti-missclick)") { setLocked(true) }
        teamButton = makeControl(if (myColor == "w") R.drawable.ic_team_w else R.drawable.ic_team_b, "Ganti tim (Putih/Hitam)") { toggleTeam() }
        val flipButton = makeControl(R.drawable.ic_flip, "Balik papan (Putih/Hitam di bawah)") {
            val b = boardView
            if (b != null) b.setFlip(!b.isFlipped)
        }
        analyzeButton = makeControl(R.drawable.ic_analyze, "Tanya Stockfish langkah terbaik") { analyze() }
        val copyButton = makeControl(R.drawable.ic_copy, "Copy FEN ke clipboard") { copyFen() }
        val loadButton = makeControl(R.drawable.ic_load, "Load FEN dari clipboard") { loadFenFromClipboard() }
        val resetButton = makeControl(R.drawable.ic_refresh, "Reset papan ke posisi awal") { confirmResetBoard() }
        val closeButton = makeControl(R.drawable.ic_close, "Tutup overlay") { stopSelf() }
        val explorerButton = makeControl(R.drawable.ic_book, "Opening explorer (book lokal + Lichess)") { openExplorer() }
        val gambitButton = makeControl(R.drawable.ic_gambit, "Gambit library (Alien, King's, Evans, dll)") { openGambitLibrary() }
        val replayButton = makeControl(R.drawable.ic_replay, "Replay riwayat langkah") { startReplayOfHistory() }

        // Simpan semua tombol top bar supaya bisa di-disable secara visual saat locked.
        // listOfNotNull karena analyzeButton/teamButton bertipe nullable (ImageButton?).
        topBarButtons.clear()
        topBarButtons.addAll(
            listOfNotNull(
                undoButton, redoButton, analyzeButton, teamButton, flipButton,
                copyButton, loadButton, lockButton, minimizeButton, resetButton, closeButton,
                explorerButton, gambitButton, replayButton
            )
        )

        topBarView = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            topBarBackground = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.argb(0xE6, 0x1E, 0x1E, 0x1E))
            }
            background = topBarBackground
            elevation = 6f
            // Tanpa padding ekstra: tombol 48dp harus muat pas di topBarPx 48dp,
            // kalau tidak tombol ter-crop dan kelihatan "ilang".
            addView(undoButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(redoButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(analyzeButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(teamButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(flipButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(copyButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(loadButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(lockButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(minimizeButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(resetButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(closeButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(explorerButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(gambitButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
            addView(replayButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }

        // Saat lebar overlay diperkecil, konten top bar tetap selebar seluruh tombol.
        // User bisa scroll horizontal untuk mencapai tombol di ujung, termasuk Minimize/Close.
        val topBarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(
                topBarView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }

        // Badge "LOCKED" ditumpuk di atas top bar (tidak ikut scroll) supaya status kunci
        // jelas terlihat. Window memang NOT_TOUCHABLE saat locked, jadi badge murni indikator.
        val lockedBadgeView = TextView(this).apply {
            text = "🔒 LOCKED"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(0xF2, 0x55, 0x55, 0x55))
            val bp = (10 * density).toInt()
            setPadding(bp * 2, bp, bp * 2, bp)
            visibility = View.GONE
        }
        lockedBadge = lockedBadgeView
        val topBarFrame = FrameLayout(this).apply {
            addView(
                topBarScroll,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                lockedBadgeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
        }

        boardContainer = FrameLayout(this).apply {
            addView(boardView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            // Badge status (CHECK / CHECKMATE / STALEMATE / DRAW) nempel di pojok
            // kanan atas papan. Teks polos (tanpa glyph unicode) biar selalu render.
            val badge = TextView(this@OverlayService).apply {
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
                val bp = (5 * density).toInt()
                setPadding(bp * 2, bp, bp * 2, bp)
                background = GradientDrawable().apply {
                    cornerRadius = 10 * density
                    setColor(Color.argb(0xF2, 0xC6, 0x28, 0x28))
                }
                visibility = View.GONE
            }
            statusBadge = badge
            addView(
                badge,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).also {
                    // setMargins(left, top, right, bottom): nempel pojok kanan-atas
                    // dengan margin 8dp.
                    val m = (8 * density).toInt()
                    it.setMargins(0, m, m, 0)
                }
            )
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, currentBoardSize)
        }

        bottomHandle = ImageButton(this).apply {
            setImageResource(R.drawable.ic_resize)
            contentDescription = "Resize"
            scaleType = android.widget.ImageView.ScaleType.CENTER
            setBackgroundColor(Color.argb(0x88, 0x40, 0x40, 0x40))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, bottomPx)
            var startSize = 0
            var downY = 0f
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startSize = currentBoardSize
                        downY = event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val newSize = (startSize + (event.rawY - downY).toInt()).coerceIn(minSize, maxSize)
                        applySize(newSize)
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        savePrefs()
                        true
                    }
                    else -> false
                }
            }
        }

        // Replay bar: kontrol play/pause + prev/next + posisi langkah.
        // Muncul hanya saat mode replay aktif (lihat updateReplayUi).
        replayBarPx = (44 * density).toInt()
        val prevBtn = makeControl(R.drawable.ic_skip_prev, "Replay langkah sebelumnya") {
            boardView?.stopAutoPlay()
            boardView?.replayPrev()
        }
        val nextBtn = makeControl(R.drawable.ic_skip_next, "Replay langkah berikutnya") {
            boardView?.stopAutoPlay()
            boardView?.replayNext()
        }
        playPauseButton = makeControl(R.drawable.ic_play, "Play/pause replay") {
            boardView?.toggleAutoPlay()
        }
        val stopReplayBtn = makeControl(R.drawable.ic_close, "Keluar mode replay") {
            boardView?.endReplay()
        }
        val infoView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            val p = (8 * density).toInt()
            setPadding(p, 0, p, 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            text = "Replay 0/0"
        }
        replayInfo = infoView
        replayBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.argb(0xCC, 0x10, 0x18, 0x28))
            addView(prevBtn, LinearLayout.LayoutParams(replayBarPx, replayBarPx))
            addView(playPauseButton, LinearLayout.LayoutParams(replayBarPx, replayBarPx))
            addView(nextBtn, LinearLayout.LayoutParams(replayBarPx, replayBarPx))
            addView(infoView)
            addView(stopReplayBtn, LinearLayout.LayoutParams(replayBarPx, replayBarPx))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, replayBarPx)
            visibility = View.GONE
        }

        normalContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.argb(0xCC, 0x00, 0x00, 0x00))
            }
            addView(topBarFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, topBarPx))
            addView(boardContainer)
            addView(replayBar)
            addView(bottomHandle)
        }

        // Icon mini pakai vector drawable (BUKAN glyph unicode "♞" yang dulu),
        // karena banyak font device tidak punya glyph U+265E sehingga icon
        // termakan/blank pas overlay diminimize. Background rounded + stroke
        // tipis biar icon jelas kelihatan di atas app lain.
        miniIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_stat_chess)
            contentDescription = "Buka overlay"
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            val pad = (10 * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = 24 * density
                setColor(Color.argb(0xE6, 0x10, 0x18, 0x28))
                setStroke((1 * density).toInt(), Color.argb(0x66, 0xFF, 0xFF, 0xFF))
            }
            visibility = View.GONE
            // Drag ikon kecil = pindah posisi window; tap singkat = buka kembali.
            // Dipasang di sini karena root listener sengaja return false saat minimized.
            val slop = (12 * density).toInt()
            var downRawX = 0f
            var downRawY = 0f
            var startX = 0
            var startY = 0
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = lp?.x ?: 0
                        startY = lp?.y ?: 0
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        lp?.let { p ->
                            p.x = startX + (event.rawX - downRawX).toInt()
                            p.y = startY + (event.rawY - downRawY).toInt()
                            getSystemService(WindowManager::class.java).updateViewLayout(rootView, p)
                            updateFabBarPosition()
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        val dragged = abs(event.rawX - downRawX) >= slop ||
                            abs(event.rawY - downRawY) >= slop
                        if (!dragged) setMinimized(false, true)
                        savePrefs()
                        true
                    }
                    else -> false
                }
            }
        }

        val root = FrameLayout(this).apply {
            addView(normalContent, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            addView(miniIcon, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }

        val params = WindowManager.LayoutParams(
            currentBoardSize,
            normalHeight(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            if (isLocked) baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else baseFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", (80 * density).toInt())
            y = prefs.getInt("y", (160 * density).toInt())
        }
        lp = params

        val touchSlop = (12 * density).toInt()
        var downRawX = 0f
        var downRawY = 0f
        var initialX = 0
        var initialY = 0
        root.setOnTouchListener { _, event ->
            if (isMinimized || isLocked) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - downRawX).toInt()
                    params.y = initialY + (event.rawY - downRawY).toInt()
                    windowManager.updateViewLayout(root, params)
                    updateFabBarPosition()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    // Tap hanya dihitung sebagai langkah papan kalau benar-benar di area
                    // papan (di bawah top bar), bukan di top bar/toolbar.
                    if (event.y >= topBarPx &&
                        event.y < topBarPx + currentBoardSize &&
                        abs(event.rawX - downRawX) < touchSlop &&
                        abs(event.rawY - downRawY) < touchSlop
                    ) {
                        val cell = currentBoardSize / 8f
                        val col = (event.x / cell).toInt().coerceIn(0, 7)
                        val row = ((event.y - topBarPx) / cell).toInt().coerceIn(0, 7)
                        boardView?.onSquareTapped(col, row)
                    }
                    savePrefs()
                    true
                }
                else -> false
            }
        }

        windowManager.addView(root, params)
        rootView = root
        if (isMinimized) {
            normalContent?.visibility = View.GONE
            miniIcon?.visibility = View.VISIBLE
            params.width = miniPx
            params.height = miniPx
            windowManager.updateViewLayout(root, params)
        } else {
            normalContent?.visibility = View.VISIBLE
            miniIcon?.visibility = View.GONE
        }
        if (isLocked) showFabBar() else hideFabBar()
        updateFabBarPosition()
        // Terapkan tampilan locked/unlocked sesuai state tersimpan saat rebuild.
        applyLockedUi(isLocked)
    }

    /**
     * Mengubah tampilan top bar saat overlay dikunci:
     * background jadi abu gelap, semua tombol di-disable (visual), dan badge
     * "LOCKED" muncul. Unlock tetap lewat FAB bar (window terpisah yang touchable).
     */
    private fun applyLockedUi(locked: Boolean) {
        topBarBackground?.setColor(
            if (locked) Color.argb(0xF2, 0x55, 0x55, 0x55) else Color.argb(0xE6, 0x1E, 0x1E, 0x1E)
        )
        topBarButtons.forEach { btn ->
            btn.isEnabled = !locked
            btn.alpha = if (locked) 0.35f else 1f
        }
        lockedBadge?.visibility = if (locked) View.VISIBLE else View.GONE
    }

    private fun applySize(newSize: Int) {
        currentBoardSize = newSize
        lp?.let { params ->
            params.width = newSize
            params.height = normalHeight()
            boardContainer?.layoutParams?.height = newSize
            boardContainer?.requestLayout()
            getSystemService(WindowManager::class.java).updateViewLayout(rootView, params)
            updateFabBarPosition()
        }
    }

    private fun setLocked(locked: Boolean) {
        if (locked == isLocked) return
        isLocked = locked
        lp?.let { params ->
            params.flags = if (locked) baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else baseFlags
            getSystemService(WindowManager::class.java).updateViewLayout(rootView, params)
        }
        // Ubah tampilan top bar: abu gelap + tombol disabled + badge LOCKED.
        applyLockedUi(locked)
        if (locked) showFabBar() else hideFabBar()
        savePrefs()
    }

    private fun showFabBar() {
        if (fabBarView != null) return
        val windowManager = getSystemService(WindowManager::class.java)
        val unlock = makeControl(R.drawable.ic_unlock, "Buka kunci overlay") { setLocked(false) }
        val analyze = makeControl(R.drawable.ic_analyze, "Tanya Stockfish langkah terbaik") { analyze() }
        val copy = makeControl(R.drawable.ic_copy, "Copy FEN ke clipboard") { copyFen() }
        val load = makeControl(R.drawable.ic_load, "Load FEN dari clipboard") { loadFenFromClipboard() }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.argb(0xCC, 0x8B, 0x00, 0x00))
            addView(unlock, LinearLayout.LayoutParams(fabPx, fabPx))
            addView(analyze, LinearLayout.LayoutParams(fabPx, fabPx))
            addView(copy, LinearLayout.LayoutParams(fabPx, fabPx))
            addView(load, LinearLayout.LayoutParams(fabPx, fabPx))
        }
        val barParams = WindowManager.LayoutParams(
            fabBarWidth,
            fabPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        fabBarView = bar
        fabBarParams = barParams
        windowManager.addView(bar, barParams)
        updateFabBarPosition()
    }

    private fun hideFabBar() {
        fabBarView?.let { view ->
            getSystemService(WindowManager::class.java).removeView(view)
        }
        fabBarView = null
        fabBarParams = null
    }

    private fun removeFabBar() = hideFabBar()

    private fun updateFabBarPosition() {
        val bar = fabBarView ?: return
        val barParams = fabBarParams ?: return
        lp?.let { params ->
            barParams.x = params.x + params.width - fabBarWidth
            barParams.y = params.y
            getSystemService(WindowManager::class.java).updateViewLayout(bar, barParams)
        }
    }

    private fun setMinimized(min: Boolean, animate: Boolean) {
        if (min == isMinimized) return
        val targetW = if (min) miniPx else currentBoardSize
        val targetH = if (min) miniPx else normalHeight()
        if (!animate) {
            applyMinimized(min, targetW, targetH)
            return
        }
        lp?.let { params ->
            val startW = params.width
            val startH = params.height
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 300
                addUpdateListener {
                    val f = it.animatedValue as Float
                    params.width = (startW + (targetW - startW) * f).toInt()
                    params.height = (startH + (targetH - startH) * f).toInt()
                    getSystemService(WindowManager::class.java).updateViewLayout(rootView, params)
                    updateFabBarPosition()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        applyMinimized(min, targetW, targetH)
                    }
                })
            }
            animator.start()
        }
    }

    private fun applyMinimized(min: Boolean, targetW: Int, targetH: Int) {
        isMinimized = min
        if (min) {
            normalContent?.visibility = View.GONE
            miniIcon?.visibility = View.VISIBLE
        } else {
            normalContent?.visibility = View.VISIBLE
            miniIcon?.visibility = View.GONE
        }
        lp?.let { params ->
            params.width = targetW
            params.height = targetH
            getSystemService(WindowManager::class.java).updateViewLayout(rootView, params)
            updateFabBarPosition()
        }
        savePrefs()
    }

    /** Update replay bar: tampil/sembunyi + info posisi + ikon play/pause. */
    private fun updateReplayUi(pos: Int, total: Int, playing: Boolean) {
        val bar = replayBar ?: return
        val show = total > 0
        if (show != replayBarVisible) {
            replayBarVisible = show
            bar.visibility = if (show) View.VISIBLE else View.GONE
            lp?.let { params ->
                params.height = if (isMinimized) params.height else normalHeight()
                getSystemService(WindowManager::class.java).updateViewLayout(rootView, params)
                updateFabBarPosition()
            }
        }
        replayInfo?.text = "Replay $pos/$total"
        playPauseButton?.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun startReplayOfHistory() {
        val b = boardView ?: return
        if (!b.startHistoryReplay()) {
            Toast.makeText(this, "Belum ada langkah buat di-replay", Toast.LENGTH_SHORT).show()
        }
    }

    private class GambitInfo(
        val name: String,
        val family: String,
        val uci: List<String>,
        val san: List<String>,
        val desc: String
    )

    /** Load semua gambit dari assets/gambits.json (26 line tervalidasi). */
    private fun loadGambits(): List<GambitInfo> = try {
        val text = assets.open("gambits.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(text)
        (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            val uci = obj.getJSONArray("uci")
            val san = obj.getJSONArray("san")
            GambitInfo(
                obj.optString("name", "?"),
                obj.optString("family", ""),
                (0 until uci.length()).map { uci.getString(it) },
                (0 until san.length()).map { san.getString(it) },
                obj.optString("desc", "")
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** Dialog library gambit: pilih satu -> line dimuat ke papan + replay bar
     *  langsung muncul (posisi 0, tinggal tekan play/next). */
    private fun openGambitLibrary() {
        val gambits = loadGambits()
        if (gambits.isEmpty()) {
            Toast.makeText(this, "Gagal baca gambits.json", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = gambits.map { g ->
            val sanStr = g.san.take(8).joinToString(" ")
            "${g.name}${if (g.family.isNotBlank()) " · ${g.family}" else ""}\n$sanStr"
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle("Gambit Library (${gambits.size})")
            .setItems(labels) { _, which ->
                val g = gambits[which]
                boardView?.loadLineFromStart(g.uci)
                Toast.makeText(this, "${g.name} dimuat — tekan play", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Tutup", null)
            .create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    /** Badge pojok kanan atas papan: CHECK / CHECKMATE / STALEMATE / DRAW. */
    private fun updateStatusBadge(status: String?) {
        val b = statusBadge ?: return
        if (status == null) {
            b.visibility = View.GONE
            return
        }
        b.text = when (status) {
            "CHECKMATE" -> "CHECKMATE"
            "CHECK" -> "CHECK!"
            "STALEMATE" -> "STALEMATE"
            else -> "DRAW"
        }
        val color = when (status) {
            "CHECKMATE" -> Color.argb(0xF2, 0xC6, 0x28, 0x28)
            "CHECK" -> Color.argb(0xF2, 0xE6, 0x51, 0x00)
            "STALEMATE" -> Color.argb(0xF2, 0x54, 0x6E, 0x7A)
            else -> Color.argb(0xF2, 0x61, 0x61, 0x61)
        }
        (b.background as? GradientDrawable)?.setColor(color)
        b.visibility = View.VISIBLE
    }

    private class OpeningInfo(val name: String, val eco: String?)
    private class LineStats(val white: Int, val draws: Int, val black: Int)

    /**
     * Opening explorer: gabung info book lokal (assets/openings.json, selalu
     * offline) + stats Lichess (best-effort; endpoint explorer.lichess.ovh kadang
     * memblokir klien non-browser, jadi gagal = cukup book lokal).
     */
    private fun openExplorer() {
        val uci = boardView?.uciMoves().orEmpty()
        if (uci.isBlank()) {
            Toast.makeText(this, "Belum ada langkah buat ditanyain", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            val stats = withContext(Dispatchers.IO) { fetchExplorerStats(uci) }
            val book = withContext(Dispatchers.IO) { findBookOpening(uci) }
            withContext(Dispatchers.Main) { showExplorerDialog(book, stats) }
        }
    }

    private fun fetchExplorerStats(uci: String): LineStats? = try {
        val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder()
            .url("https://explorer.lichess.ovh/lichess?moves=$uci&topGames=0&recentGames=0")
            .header("User-Agent", "chess-manual-overlay/0.1.0 (android)")
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val obj = JSONObject(resp.body?.string().orEmpty())
            LineStats(obj.optInt("white", 0), obj.optInt("draws", 0), obj.optInt("black", 0))
        }
    } catch (_: Exception) {
        null
    }

    /** Cari opening terpanjang di book lokal yang cocok sebagai prefix langkah user. */
    private fun findBookOpening(uci: String): OpeningInfo? = try {
        val text = assets.open("openings.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(text)
        val userStr = uci.replace(",", "")
        var best: OpeningInfo? = null
        var bestLen = -1
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val seq = obj.getJSONArray("uci")
            val sb = StringBuilder()
            for (j in 0 until seq.length()) sb.append(seq.getString(j))
            val entryStr = sb.toString()
            if (entryStr.length > bestLen && userStr.startsWith(entryStr)) {
                best = OpeningInfo(
                    obj.optString("name", "?"),
                    obj.optString("eco", "").ifBlank { null }
                )
                bestLen = entryStr.length
            }
        }
        best
    } catch (_: Exception) {
        null
    }

    private fun showExplorerDialog(book: OpeningInfo?, stats: LineStats?) {
        val sb = StringBuilder()
        if (book != null) {
            sb.append(book.name)
            if (book.eco != null) sb.append(" (").append(book.eco).append(")")
            sb.append('\n')
        }
        if (stats != null) {
            sb.append("Game di line ini — Putih ").append(stats.white)
                .append(" • Remis ").append(stats.draws)
                .append(" • Hitam ").append(stats.black)
                .append("\n(sumber: Lichess explorer)")
        } else if (book == null) {
            sb.append("Gak ketemu opening yang cocok buat langkah lo.")
            sb.append("\nStats Lichess juga gak bisa diambil (jaringan/blokir).")
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Opening Explorer")
            .setMessage(sb.toString().trim())
            .setPositiveButton("Tutup", null)
            .create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    private fun removeOverlay() {
        rootView?.let { view ->
            getSystemService(WindowManager::class.java).removeView(view)
        }
        rootView = null
    }
}
