package com.thevoidvo.chessoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextPaint
import android.util.AttributeSet
import android.view.View

/**
 * Papan catur 8x8 sederhana pakai View biasa + Canvas.
 * Sengaja tidak pakai Compose di dalam Service.
 */
class BoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF0D9B5.toInt()
        style = Paint.Style.FILL
    }
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB58863.toInt()
        style = Paint.Style.FILL
    }
    private val piecePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
    }

    // Posisi awal, 0 = rank 8 (atas), 7 = rank 1 (bawah). Unicode bidak.
    private val pieces = arrayOf(
        "♜♞♝♛♚♝♞♜",
        "♟♟♟♟♟♟♟♟",
        "        ",
        "        ",
        "        ",
        "        ",
        "♙♙♙♙♙♙♙♙",
        "♖♘♗♕♔♗♘♖"
    )
    private val whitePieces = setOf('♔', '♕', '♖', '♗', '♘', '♙')

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desired = (320 * resources.displayMetrics.density).toInt()
        val w = resolveSize(desired, widthMeasureSpec)
        val h = resolveSize(desired, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        piecePaint.textSize = minOf(w, h) / 8f * 0.72f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val boardSize = minOf(width, height).toFloat()
        val cell = boardSize / 8f
        for (row in 0..7) {
            for (col in 0..7) {
                val paint = if ((row + col) % 2 == 0) lightPaint else darkPaint
                canvas.drawRect(
                    col * cell,
                    row * cell,
                    (col + 1) * cell,
                    (row + 1) * cell,
                    paint
                )
            }
        }
        for (row in 0..7) {
            val line = pieces[row]
            for (col in 0..7) {
                val ch = line[col]
                if (ch == ' ') continue
                val isWhite = ch in whitePieces
                piecePaint.color = if (isWhite) Color.WHITE else Color.BLACK
                if (isWhite) {
                    piecePaint.setShadowLayer(2f, 1f, 1f, Color.BLACK)
                } else {
                    piecePaint.clearShadowLayer()
                }
                val x = col * cell + cell / 2f
                val y = row * cell + cell / 2f - (piecePaint.ascent() + piecePaint.descent()) / 2f
                canvas.drawText(ch.toString(), x, y, piecePaint)
            }
        }
    }
}
