# Minimal ProGuard rules untuk Chess Manual Overlay.
# Fase awal: release masih isMinifyEnabled = false, jadi file ini sengaja ringan
# dan fokus menjaga library inti tetap aman kalau nanti minify diaktifkan.

# chesslib dipakai untuk logika catur/FEN; lindungi dari rename/refleksi agresif.
-keep class com.github.bhlangonijr.chesslib.** { *; }

# Lindungi class app sendiri selama fase awal (bisa dipersempit nanti).
-keep class com.thevoidvo.chessoverlay.** { *; }

# OkHttp/Okio kadang pakai refleksi internal; jaga nama agar log/error tetap jelas.
-keepnames class okhttp3.** { *; }
-keepnames class okio.** { *; }
