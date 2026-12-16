package com.thevoidvo.chessoverlay

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

sealed class ThemeInstallResult {
    data class Success(val themeName: String) : ThemeInstallResult()
    data class Error(val message: String) : ThemeInstallResult()
}

/**
 * Install tema bidak dinamis dari URL zip.
 *
 * Zip harus berisi 12 file SVG bidak (wP wN wB wR wQ wK bP bN bB bR bQ bK),
 * boleh nested di folder apa pun di dalam zip. Tema disimpan ke
 * filesDir/themes/<nama>/ (bukan assets, karena assets read-only saat runtime).
 *
 * Validasi sebelum diterima:
 *  1. Nama tema tidak boleh bentrok dengan tema bawaan (assets).
 *  2. Semua 12 file bidak harus ada di dalam zip.
 *  3. Semua 12 bidak harus bisa di-render jadi Picture (SVG tidak rusak).
 */
object PieceThemeInstaller {
    private const val TAG = "PieceThemeInstaller"

    suspend fun installFromZip(context: Context, url: String): ThemeInstallResult =
        withContext(Dispatchers.IO) {
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .build()
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext ThemeInstallResult.Error("HTTP ${resp.code} saat download tema")
                    }
                    val body = resp.body
                        ?: return@withContext ThemeInstallResult.Error("Response kosong dari server")
                    val themeName = deriveThemeName(url)
                    if (themeName.isBlank()) {
                        return@withContext ThemeInstallResult.Error("Nama tema tidak valid dari URL")
                    }
                    if (PieceThemeManager.isBundled(context, themeName)) {
                        return@withContext ThemeInstallResult.Error(
                            "Nama tema '$themeName' bentrok dengan tema bawaan"
                        )
                    }

                    val tmpDir = File(context.cacheDir, "theme_tmp_${System.currentTimeMillis()}")
                    try {
                        tmpDir.mkdirs()
                        // Extract semua .svg ke tmp (flatten + lowercase; nama file
                        // diambil dari basename entry supaya aman dari zip-slip).
                        val svgFiles = mutableMapOf<String, File>()
                        body.byteStream().buffered().use { input ->
                            ZipInputStream(input).use { zip ->
                                var entry = zip.nextEntry
                                while (entry != null) {
                                    if (!entry.isDirectory) {
                                        val base = File(entry.name).name.lowercase()
                                        if (base.endsWith(".svg")) {
                                            val outFile = File(tmpDir, base)
                                            outFile.outputStream().use { os -> zip.copyTo(os) }
                                            svgFiles[base] = outFile
                                        }
                                    }
                                    zip.closeEntry()
                                    entry = zip.nextEntry
                                }
                            }
                        }

                        val missing = PieceThemeManager.PIECE_FILES.filter {
                            svgFiles["${it.lowercase()}.svg"] == null
                        }
                        if (missing.isNotEmpty()) {
                            return@withContext ThemeInstallResult.Error(
                                "Zip bukan tema valid, kurang file bidak: ${missing.joinToString()}"
                            )
                        }

                        // Pass ke folder tema download di filesDir.
                        val targetDir = PieceThemeManager.downloadedDir(context, themeName)
                        if (targetDir.exists()) targetDir.deleteRecursively()
                        targetDir.mkdirs()
                        for (file in PieceThemeManager.PIECE_FILES) {
                            svgFiles["${file.lowercase()}.svg"]!!
                                .copyTo(File(targetDir, "$file.svg"), overwrite = true)
                        }

                        // Validasi akhir: semua 12 bidak harus bisa di-render.
                        val pictures = PieceThemeManager.loadPictures(context, themeName)
                        if (pictures.size != PieceThemeManager.PIECE_FILES.size) {
                            targetDir.deleteRecursively()
                            return@withContext ThemeInstallResult.Error(
                                "SVG gagal di-render (${pictures.size}/12 bidak), tema dibatalkan"
                            )
                        }
                        ThemeInstallResult.Success(themeName)
                    } finally {
                        tmpDir.deleteRecursively()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Install tema gagal untuk $url", e)
                ThemeInstallResult.Error("Gagal install tema: ${e.message}")
            }
        }

    /** Nama tema dari URL: basename tanpa .zip, disanitasi [a-z0-9-_]. */
    private fun deriveThemeName(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        var name = path.substringAfterLast('/')
        name = name.substringBeforeLast(".zip", missingDelimiterValue = name)
        name = name.lowercase().filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        return name.ifBlank { "tema_${System.currentTimeMillis()}" }
    }
}