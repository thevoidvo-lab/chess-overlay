package com.thevoidvo.chessoverlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import java.util.EnumMap
import kotlin.math.hypot
import kotlin.math.max

/**
 * Papan catur interaktif pakai View biasa + Canvas + chesslib.
 * Bidak di-render dari SVG tema bidak aktif via AndroidSVG (lihat PieceThemeManager);
 * fallback unicode kalau tema gagal load. Tidak pakai Compose di dalam Service.
 */
class BoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val START_FEN =
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    }

    private val board = Board()
    private var selected: Square? = null
    private var legalTargets: Set<Square> = emptySet()
    private var arrow: Pair<Int, Int>? = null
    private val history = ArrayDeque<Move>()
    private val redoStack = ArrayDeque<Move>()
    private var startFen = START_FEN
    private var replayLine: List<Move>? = null
    private var replayPos = 0
    private val handler = Handler(Looper.getMainLooper())
    private var autoPlayRunnable: Runnable? = null
    /** pos, total, playing — dipanggil tiap replay maju/mundur/auto-play. */
    var onReplayChanged: ((Int, Int, Boolean) -> Unit)? = null
    val hasReplay: Boolean get() = replayLine != null
    val isAutoPlaying: Boolean get() = autoPlayRunnable != null
    private val pictures = EnumMap<Piece, Picture>(Piece::class.java)
    private var theme = "Klasik"
    private var pieceTheme = PieceThemeManager.DEFAULT_THEME
    private var flip = false
    val isFlipped: Boolean get() = flip
    var onMovePlayed: ((fen: String) -> Unit)? = null
    /** Status posisi: "CHECK" / "CHECKMATE" / "STALEMATE" / "DRAW" / null. */
    var onStatusChanged: ((String?) -> Unit)? = null
    private var arrowAnimator: ValueAnimator? = null

    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF0D9B5.toInt()
        style = Paint.Style.FILL
    }
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB58863.toInt()
        style = Paint.Style.FILL
    }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 255, 255, 0)
        style = Paint.Style.FILL
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 0, 200, 0)
        style = Paint.Style.FILL
    }
    // Highlight langkah terakhir (oranye, beda dari highlight kuning saat selected).
    private val lastMovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(110, 255, 152, 0)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF333333.toInt()
        style = Paint.Style.STROKE
    }
    private val piecePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0xCC, 0x00, 0xA0, 0x00)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        val prefs = context.getSharedPreferences("chess_overlay_prefs", Context.MODE_PRIVATE)
        pieceTheme = prefs.getString("pieceTheme", PieceThemeManager.DEFAULT_THEME)
            ?: PieceThemeManager.DEFAULT_THEME
        loadPictures()
        theme = prefs.getString("theme", "Klasik") ?: "Klasik"
        applyTheme(theme)
    }

    fun setTheme(name: String) {
        theme = name
        applyTheme(name)
        invalidate()
    }

    /** Ganti set bidak (tema SVG) langsung tanpa rebuild: reload Picture + invalidate. */
    fun setPieceTheme(name: String) {
        pieceTheme = name
        loadPictures()
        invalidate()
    }

    fun setFlip(flip: Boolean) {
        this.flip = flip
        invalidate()
    }

    private fun applyTheme(name: String) {
        when (name) {
            "Hijau" -> {
                lightPaint.color = 0xFFEEEED2.toInt()
                darkPaint.color = 0xFF769656.toInt()
            }
            "Neon" -> {
                lightPaint.color = 0xFFE0F7FA.toInt()
                darkPaint.color = 0xFF00B8D4.toInt()
            }
            else -> {
                lightPaint.color = 0xFFF0D9B5.toInt()
                darkPaint.color = 0xFFB58863.toInt()
            }
        }
    }

    /**
     * Load bidak dari tema aktif (assets ATAU filesDir/themes, lihat PieceThemeManager).
     * Kalau tema gagal (<12 bidak), PieceThemeManager fallback ke cburnett;
     * kalau cburnett juga gagal, onDraw pakai unicode fallback per bidak.
     */
    private fun loadPictures() {
        pictures.clear()
        val (loaded, _) = PieceThemeManager.loadActivePictures(context, pieceTheme)
        pictures.putAll(loaded)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (320 * resources.displayMetrics.density).toInt()
        setMeasuredDimension(
            resolveSize(desired, widthMeasureSpec),
            resolveSize(desired, heightMeasureSpec)
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        piecePaint.textSize = minOf(w, h) / 8f * 0.72f
        arrowPaint.strokeWidth = minOf(w, h) / 8f * 0.14f
        borderPaint.strokeWidth = 2 * resources.displayMetrics.density
    }

    fun onSquareTapped(col: Int, row: Int) {
        // Tap papan saat mode replay = keluar replay dulu (balik ke posisi
        // akhir game), baru proses tap seperti biasa.
        if (replayLine != null) endReplay()
        val tapped = toSquare(col, row)
        val sel = selected
        if (sel == null) {
            if (board.getPiece(tapped) != Piece.NONE) {
                selected = tapped
                legalTargets = board.legalMoves().filter { it.from == tapped }.map { it.to }.toSet()
            }
        } else if (tapped == sel) {
            selected = null
            legalTargets = emptySet()
        } else {
            val candidates = board.legalMoves().filter { it.from == sel && it.to == tapped }
            if (candidates.isNotEmpty()) {
                val move = candidates.firstOrNull {
                    it.promotion == Piece.WHITE_QUEEN || it.promotion == Piece.BLACK_QUEEN
                } ?: candidates.first()
                board.doMove(move)
                history.addLast(move)
                redoStack.clear()
                // User main manual = keluar dari mode replay (line tetap tersimpan
                // di board; replayLine cuma penanda stepping).
                replayLine = null
                replayPos = 0
                selected = null
                legalTargets = emptySet()
                arrow = null
                onMovePlayed?.invoke(board.getFen())
                onStatusChanged?.invoke(currentStatus())
            } else {
                selected = null
                legalTargets = emptySet()
            }
        }
        invalidate()
    }

    fun undo() {
        if (replayLine != null) endReplay()
        if (history.isNotEmpty()) {
            val move = history.removeLast()
            board.undoMove()
            redoStack.addLast(move)
            selected = null
            legalTargets = emptySet()
            arrow = null
            onStatusChanged?.invoke(currentStatus())
            invalidate()
        }
    }

    fun redo() {
        if (redoStack.isNotEmpty()) {
            val move = redoStack.removeLast()
            board.doMove(move)
            history.addLast(move)
            selected = null
            legalTargets = emptySet()
            arrow = null
            onStatusChanged?.invoke(currentStatus())
            invalidate()
        }
    }

    fun currentFen(): String = board.getFen()

    fun loadFen(fen: String) {
        board.loadFromFen(fen)
        startFen = fen.trim()
        history.clear()
        redoStack.clear()
        stopAutoPlay()
        replayLine = null
        replayPos = 0
        selected = null
        legalTargets = emptySet()
        arrow = null
        onStatusChanged?.invoke(currentStatus())
        onReplayChanged?.invoke(0, 0, false)
        invalidate()
    }

    /**
     * Muat line (daftar UCI, mis. dari gambit.json) sebagai replay dari posisi
     * awal papan. Papan langsung di-reset ke startFen, replayPos = 0.
     */
    fun loadLineFromStart(uciMoves: List<String>) {
        stopAutoPlay()
        board.loadFromFen(START_FEN)
        startFen = START_FEN
        history.clear()
        redoStack.clear()
        selected = null
        legalTargets = emptySet()
        arrow = null
        val parsed = ArrayList<Move>(uciMoves.size)
        var side = board.getSideToMove()
        for (u in uciMoves) {
            val mv = try {
                Move(u, side)
            } catch (_: Exception) {
                break
            }
            if (!board.doMove(mv)) break
            parsed.add(mv)
            side = board.getSideToMove()
        }
        // Kembalikan papan ke posisi awal, line disimpan buat di-step.
        repeat(parsed.size) { board.undoMove() }
        replayLine = parsed
        replayPos = 0
        onStatusChanged?.invoke(currentStatus())
        onReplayChanged?.invoke(0, parsed.size, false)
        invalidate()
    }

    /** Replay riwayat langkah user dari startFen. False kalau belum ada langkah. */
    fun startHistoryReplay(): Boolean {
        if (history.isEmpty()) return false
        stopAutoPlay()
        replayLine = history.toList()
        replayPos = 0
        board.loadFromFen(startFen)
        history.clear()
        redoStack.clear()
        selected = null
        legalTargets = emptySet()
        arrow = null
        onStatusChanged?.invoke(currentStatus())
        onReplayChanged?.invoke(0, replayLine?.size ?: 0, false)
        invalidate()
        return true
    }

    private fun syncReplayHistory() {
        val line = replayLine ?: return
        history.clear()
        redoStack.clear()
        for (i in 0 until replayPos) history.addLast(line[i])
    }

    /** Satu langkah replay maju. */
    fun replayNext(): Boolean {
        val line = replayLine ?: return false
        if (replayPos >= line.size) return false
        if (!board.doMove(line[replayPos])) return false
        replayPos++
        syncReplayHistory()
        onStatusChanged?.invoke(currentStatus())
        onReplayChanged?.invoke(replayPos, line.size, isAutoPlaying)
        invalidate()
        return true
    }

    /** Satu langkah replay mundur. */
    fun replayPrev(): Boolean {
        val line = replayLine ?: return false
        if (replayPos <= 0) return false
        board.undoMove()
        replayPos--
        syncReplayHistory()
        onStatusChanged?.invoke(currentStatus())
        onReplayChanged?.invoke(replayPos, line.size, isAutoPlaying)
        invalidate()
        return true
    }

    /** Mulai/stop auto-play replay (satu langkah tiap 700ms). */
    fun toggleAutoPlay() {
        val line = replayLine ?: return
        if (autoPlayRunnable != null) {
            stopAutoPlay()
            onReplayChanged?.invoke(replayPos, line.size, false)
            return
        }
        if (replayPos >= line.size) {
            // Sudah di akhir: ulang dari awal.
            board.loadFromFen(startFen)
            replayPos = 0
            syncReplayHistory()
            onStatusChanged?.invoke(currentStatus())
            invalidate()
        }
        val size = line.size
        val runnable = object : Runnable {
            override fun run() {
                if (autoPlayRunnable !== this) return
                if (!replayNext()) {
                    stopAutoPlay()
                    onReplayChanged?.invoke(replayPos, size, false)
                    return
                }
                if (replayPos >= size) {
                    stopAutoPlay()
                    onReplayChanged?.invoke(replayPos, size, false)
                    return
                }
                onReplayChanged?.invoke(replayPos, size, true)
                handler.postDelayed(this, 700)
            }
        }
        autoPlayRunnable = runnable
        onReplayChanged?.invoke(replayPos, size, true)
        handler.postDelayed(runnable, 400)
    }

    fun stopAutoPlay() {
        autoPlayRunnable?.let { handler.removeCallbacks(it) }
        autoPlayRunnable = null
    }

    /** Keluar mode replay: papan tetap di posisi sekarang, history ikut posisi
     *  itu supaya user bisa lanjut main manual dari sini. */
    fun endReplay() {
        if (replayLine == null) return
        stopAutoPlay()
        syncReplayHistory()
        replayLine = null
        onReplayChanged?.invoke(0, 0, false)
        invalidate()
    }

    /** Deteksi status posisi: checkmate / stalemate / check / draw. */
    private fun currentStatus(): String? = try {
        when {
            board.isMated() -> "CHECKMATE"
            board.isStaleMate() -> "STALEMATE"
            board.isKingAttacked() -> "CHECK"
            board.isDraw() -> "DRAW"
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    /** Riwayat langkah dalam UCI (mis. "e2e4,c7c5") buat opening explorer. */
    fun uciMoves(): String = history.joinToString(",") { mv ->
        val promo = if (mv.promotion != Piece.NONE) {
            val n = mv.promotion.name.lowercase()
            when {
                n.contains("queen") -> "q"
                n.contains("knight") -> "n"
                n.contains("rook") -> "r"
                n.contains("bishop") -> "b"
                else -> ""
            }
        } else ""
        "${mv.from.name.lowercase()}${mv.to.name.lowercase()}$promo"
    }

    fun setBestMoveArrow(fromSq: String, toSq: String) {
        arrow = sqToIndex(fromSq) to sqToIndex(toSq)
        arrowAnimator?.cancel()
        arrowPaint.alpha = 0
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300
            addUpdateListener {
                arrowPaint.alpha = (it.animatedValue as Float * 204).toInt()
                invalidate()
            }
        }
        arrowAnimator = animator
        animator.start()
        invalidate()
    }

    fun clearBestMoveArrow() {
        arrowAnimator?.cancel()
        arrow = null
        arrowPaint.alpha = 0
        invalidate()
    }

    private fun sqToIndex(sq: String): Int {
        val file = sq[0] - 'a'
        val rank = sq[1] - '1'
        val col = if (flip) 7 - file else file
        val row = if (flip) rank else 7 - rank
        return row.coerceIn(0, 7) * 8 + col.coerceIn(0, 7)
    }

    private fun toSquare(col: Int, row: Int): Square {
        val file = if (flip) 7 - col else col
        val rank = if (flip) row + 1 else 8 - row
        return Square.valueOf("${('A' + file.coerceIn(0, 7))}${rank.coerceIn(1, 8)}")
    }

    private fun squareToColRow(square: Square): Pair<Int, Int> {
        val name = square.name
        val file = name[0] - 'A'
        val rank = name[1] - '0' - 1
        val col = if (flip) 7 - file else file
        val row = if (flip) rank else 7 - rank
        return col to row
    }

    private fun pieceChar(piece: Piece): Pair<Char, Boolean>? = when (piece) {
        Piece.WHITE_KING -> '♔' to true
        Piece.WHITE_QUEEN -> '♕' to true
        Piece.WHITE_ROOK -> '♖' to true
        Piece.WHITE_BISHOP -> '♗' to true
        Piece.WHITE_KNIGHT -> '♘' to true
        Piece.WHITE_PAWN -> '♙' to true
        Piece.BLACK_KING -> '♚' to false
        Piece.BLACK_QUEEN -> '♛' to false
        Piece.BLACK_ROOK -> '♜' to false
        Piece.BLACK_BISHOP -> '♝' to false
        Piece.BLACK_KNIGHT -> '♞' to false
        Piece.BLACK_PAWN -> '♟' to false
        else -> null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = 8 * resources.displayMetrics.density
        val boardSize = minOf(width, height).toFloat()
        val cell = boardSize / 8f

        val clip = Path().apply {
            addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)

        for (row in 0..7) {
            for (col in 0..7) {
                val paint = if ((row + col) % 2 == 0) lightPaint else darkPaint
                canvas.drawRect(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell, paint)
            }
        }

        // Highlight kotak asal-tujuan langkah terakhir (dari history).
        history.lastOrNull()?.let { mv ->
            val (c1, r1) = squareToColRow(mv.from)
            val (c2, r2) = squareToColRow(mv.to)
            canvas.drawRect(c1 * cell, r1 * cell, (c1 + 1) * cell, (r1 + 1) * cell, lastMovePaint)
            canvas.drawRect(c2 * cell, r2 * cell, (c2 + 1) * cell, (r2 + 1) * cell, lastMovePaint)
        }

        selected?.let { sq ->
            val (col, row) = squareToColRow(sq)
            canvas.drawRect(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell, selectedPaint)
        }
        legalTargets.forEach { sq ->
            val (col, row) = squareToColRow(sq)
            canvas.drawRect(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell, targetPaint)
        }

        for (row in 0..7) {
            for (col in 0..7) {
                val piece = board.getPiece(toSquare(col, row))
                if (piece == Piece.NONE) continue
                val pic = pictures[piece]
                if (pic != null && pic.width > 0 && pic.height > 0) {
                    canvas.save()
                    canvas.translate(col * cell, row * cell)
                    val scale = cell / max(pic.width, pic.height)
                    canvas.scale(scale, scale)
                    pic.draw(canvas)
                    canvas.restore()
                } else {
                    val pc = pieceChar(piece) ?: continue
                    val (ch, isWhite) = pc
                    piecePaint.color = if (isWhite) Color.WHITE else Color.BLACK
                    if (isWhite) piecePaint.setShadowLayer(2f, 1f, 1f, Color.BLACK)
                    else piecePaint.clearShadowLayer()
                    val x = col * cell + cell / 2f
                    val y = row * cell + cell / 2f - (piecePaint.ascent() + piecePaint.descent()) / 2f
                    canvas.drawText(ch.toString(), x, y, piecePaint)
                }
            }
        }

        arrow?.let { (from, to) ->
            val fc = from % 8
            val fr = from / 8
            val tc = to % 8
            val tr = to / 8
            val x1 = fc * cell + cell / 2f
            val y1 = fr * cell + cell / 2f
            val x2 = tc * cell + cell / 2f
            val y2 = tr * cell + cell / 2f
            val dx = x2 - x1
            val dy = y2 - y1
            val len = hypot(dx, dy)
            if (len > 1f) {
                val ux = dx / len
                val uy = dy / len
                val sx = x1 + ux * cell * 0.12f
                val sy = y1 + uy * cell * 0.12f
                val ex = x2 - ux * cell * 0.30f
                val ey = y2 - uy * cell * 0.30f
                canvas.drawLine(sx, sy, ex, ey, arrowPaint)
                val head = cell * 0.30f
                val hx = -ux * head
                val hy = -uy * head
                val px = -uy * head * 0.7f
                val py = ux * head * 0.7f
                canvas.drawLine(ex, ey, ex + hx + px, ey + hy + py, arrowPaint)
                canvas.drawLine(ex, ey, ex + hx - px, ey + hy - py, arrowPaint)
            }
        }
        canvas.restore()

        val bw = borderPaint.strokeWidth
        val borderPath = Path().apply {
            addRoundRect(
                RectF(bw / 2f, bw / 2f, width - bw / 2f, height - bw / 2f),
                radius - bw / 2f,
                radius - bw / 2f,
                Path.Direction.CW
            )
        }
        canvas.drawPath(borderPath, borderPaint)
    }
}
