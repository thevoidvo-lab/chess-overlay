package com.thevoidvo.chessoverlay

import android.content.Context
import android.graphics.Picture
import com.caverock.androidsvg.SVG
import com.github.bhlangonijr.chesslib.Piece
import java.io.File
import java.util.EnumMap

/**
 * Manajemen tema/set bidak (12 SVG: wP wN wB wR wQ wK bP bN bB bR bQ bK).
 *
 * Sumber tema, urut prioritas:
 *  1. Assets (read-only saat runtime): assets/themes/<nama>/<bidak>.svg — tema bawaan.
 *  2. Downloaded/user: filesDir/themes/<nama>/<bidak>.svg — tema dinamis hasil install.
 *
 * Tema dianggap valid kalau 12 file bidaknya bisa di-load jadi Picture.
 * Kalau tema aktif gagal (kurang dari 12 bidak), fallback ke [DEFAULT_THEME] (cburnett).
 *
 * Tema bawaan (assets/themes/):
 *  - cburnett : set standar (bawaan sejak awal).
 *  - minimal  : set ORIGINAL dibuat untuk app ini (geometri sederhana digambar
 *               sendiri) — bebas dipakai dan dimodifikasi, lihat _license.txt.
 *  - vintage  : set ORIGINAL dibuat untuk app ini (palet sepia) — bebas dipakai
 *               dan dimodifikasi, lihat _license.txt.
 */
object PieceThemeManager {

    const val DEFAULT_THEME = "cburnett"
    const val ASSETS_ROOT = "themes"
    private const val PIECE_COUNT = 12

    val PIECE_FILES: List<String> = listOf(
        "wP", "wN", "wB", "wR", "wQ", "wK", "bP", "bN", "bB", "bR", "bQ", "bK"
    )

    fun pieceFileFor(piece: Piece): String = when (piece) {
        Piece.WHITE_PAWN -> "wP"
        Piece.WHITE_KNIGHT -> "wN"
        Piece.WHITE_BISHOP -> "wB"
        Piece.WHITE_ROOK -> "wR"
        Piece.WHITE_QUEEN -> "wQ"
        Piece.WHITE_KING -> "wK"
        Piece.BLACK_PAWN -> "bP"
        Piece.BLACK_KNIGHT -> "bN"
        Piece.BLACK_BISHOP -> "bB"
        Piece.BLACK_ROOK -> "bR"
        Piece.BLACK_QUEEN -> "bQ"
        Piece.BLACK_KING -> "bK"
        else -> "wP"
    }

    /** Semua tema tersedia: gabungan folder di assets + folder download di filesDir. */
    fun listThemes(context: Context): List<String> {
        val fromAssets = context.assets.list(ASSETS_ROOT)?.toList().orEmpty()
        val fromFiles = File(context.filesDir, ASSETS_ROOT)
            .listFiles { f -> f.isDirectory }
            ?.map { it.name }.orEmpty()
        return (fromAssets + fromFiles).distinct().sorted()
    }

    /** True kalau tema bawaan (ada di assets, read-only). */
    fun isBundled(context: Context, name: String): Boolean =
        context.assets.list(ASSETS_ROOT)?.contains(name) == true

    /** Folder tema download/user di penyimpanan app (bukan assets yang read-only). */
    fun downloadedDir(context: Context, name: String): File =
        File(File(context.filesDir, ASSETS_ROOT), name)

    /**
     * Load bidak dari tema [name] (assets dulu, lalu filesDir).
     * Map berisi bidak yang BERHASIL saja; validasi jumlah di [loadActivePictures].
     */
    fun loadPictures(context: Context, name: String): EnumMap<Piece, Picture> {
        val pictures = EnumMap<Piece, Picture>(Piece::class.java)
        for (piece in Piece.values()) {
            if (piece == Piece.NONE) continue
            val file = pieceFileFor(piece)
            try {
                val svg = loadSvg(context, name, file) ?: continue
                pictures[piece] = svg.renderToPicture()
            } catch (_: Exception) {
                // Bidak ini gagal; sisanya tetap dicoba, validasi di pemanggil.
            }
        }
        return pictures
    }

    private fun loadSvg(context: Context, theme: String, file: String): SVG? {
        // 1) Assets (tema bawaan).
        try {
            return SVG.getFromAsset(context.assets, "$ASSETS_ROOT/$theme/$file.svg")
        } catch (_: Exception) {
        }
        // 2) filesDir (tema download/user). androidsvg 1.4 tidak punya getFromFile,
        // jadi baca isi file lalu parse dari string.
        val f = File(downloadedDir(context, theme), "$file.svg")
        if (f.isFile) {
            return try {
                SVG.getFromString(f.readText())
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    /**
     * Tema valid = semua 12 bidak ke-load. Kalau tema [requested] gagal,
     * fallback ke cburnett. Return Pair(pictures, namaTemaYangDipakai) supaya
     * pemanggil tahu tema mana yang benar-benar aktif.
     */
    fun loadActivePictures(
        context: Context,
        requested: String
    ): Pair<EnumMap<Piece, Picture>, String> {
        val primary = loadPictures(context, requested)
        if (primary.size == PIECE_COUNT) return primary to requested
        val fallback = loadPictures(context, DEFAULT_THEME)
        if (fallback.size == PIECE_COUNT) return fallback to DEFAULT_THEME
        // cburnett juga gagal -> pakai apa adanya; BoardView fallback unicode per bidak.
        return (if (primary.isNotEmpty()) primary else fallback) to requested
    }

    /** Validasi cepat folder tema download: minimal ada 12 file SVG bidak. */
    fun hasAllPieceFiles(context: Context, name: String): Boolean =
        PIECE_FILES.all { File(downloadedDir(context, name), "$it.svg").isFile }
}