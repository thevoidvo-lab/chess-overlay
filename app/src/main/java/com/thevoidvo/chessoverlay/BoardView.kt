package com.thevoidvo.chessoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import kotlin.math.hypot

/**
 * Papan catur interaktif pakai View biasa + Canvas + chesslib.
 * Tidak pakai Compose di dalam Service.
 */
class BoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val board = Board()
    private var selected: Square? = null
    private var legalTargets: Set<Square> = emptySet()
    private var arrow: Pair<Int, Int>? = null
    private val history = ArrayDeque<Move>()
    private val redoStack = ArrayDeque<Move>()

    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF0D9B5.toInt()
        style = Paint.Style.FILL
    }
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB58863.toInt()
        style = Paint.Style.FILL
    }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0x66, 0xFF, 0xD5, 0x00)
        style = Paint.Style.FILL
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0x55, 0x00, 0x80, 0x00)
        style = Paint.Style.FILL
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
    }

    fun onSquareTapped(col: Int, row: Int) {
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
                selected = null
                legalTargets = emptySet()
                arrow = null
            } else {
                selected = null
                legalTargets = emptySet()
            }
        }
        invalidate()
    }

    fun undo() {
        if (history.isNotEmpty()) {
            val move = history.removeLast()
            board.undoMove()
            redoStack.addLast(move)
            selected = null
            legalTargets = emptySet()
            arrow = null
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
            invalidate()
        }
    }

    fun currentFen(): String = board.getFen()

    fun loadFen(fen: String) {
        board.loadFromFen(fen)
        history.clear()
        redoStack.clear()
        selected = null
        legalTargets = emptySet()
        arrow = null
        invalidate()
    }

    fun setBestMoveArrow(fromSq: String, toSq: String) {
        arrow = sqToIndex(fromSq) to sqToIndex(toSq)
        invalidate()
    }

    fun clearBestMoveArrow() {
        arrow = null
        invalidate()
    }

    private fun sqToIndex(sq: String): Int {
        val file = sq[0] - 'a'
        val rank = sq[1] - '1'
        val col = file.coerceIn(0, 7)
        val row = (7 - rank).coerceIn(0, 7)
        return row * 8 + col
    }

    private fun toSquare(col: Int, row: Int): Square {
        return Square.valueOf("${('A' + col)}${8 - row}")
    }

    private fun squareToColRow(square: Square): Pair<Int, Int> {
        val name = square.name
        val col = name[0] - 'A'
        val row = 8 - (name[1] - '0')
        return col to row
    }

    private fun pieceAt(col: Int, row: Int): Pair<Char, Boolean>? {
        val piece = board.getPiece(toSquare(col, row))
        if (piece == Piece.NONE) return null
        return when (piece) {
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
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val boardSize = minOf(width, height).toFloat()
        val cell = boardSize / 8f

        for (row in 0..7) {
            for (col in 0..7) {
                val paint = if ((row + col) % 2 == 0) lightPaint else darkPaint
                canvas.drawRect(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell, paint)
            }
        }

        selected?.let { sq ->
            val (col, row) = squareToColRow(sq)
            canvas.drawRect(col * cell, row * cell, (col + 1) * cell, (row + 1) * cell, selectedPaint)
        }
        legalTargets.forEach { sq ->
            val (col, row) = squareToColRow(sq)
            canvas.drawCircle(col * cell + cell / 2f, row * cell + cell / 2f, cell * 0.12f, targetPaint)
        }

        for (row in 0..7) {
            for (col in 0..7) {
                val piece = pieceAt(col, row) ?: continue
                val (ch, isWhite) = piece
                piecePaint.color = if (isWhite) Color.WHITE else Color.BLACK
                if (isWhite) piecePaint.setShadowLayer(2f, 1f, 1f, Color.BLACK)
                else piecePaint.clearShadowLayer()
                val x = col * cell + cell / 2f
                val y = row * cell + cell / 2f - (piecePaint.ascent() + piecePaint.descent()) / 2f
                canvas.drawText(ch.toString(), x, y, piecePaint)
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
    }
}
