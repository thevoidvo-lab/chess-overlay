package com.thevoidvo.chessoverlay

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Kabari overlay yang sedang hidup supaya ganti set bidak langsung ke-render
 * (BoardView reload SVG + invalidate) tanpa rebuild app. Kalau service tidak
 * jalan, cukup simpan di prefs — BoardView akan baca saat overlay berikutnya dibuka.
 */
private fun notifyPieceThemeChange(context: Context, theme: String) {
    if (OverlayService.isRunning) {
        context.startForegroundService(
            Intent(context, OverlayService::class.java)
                .putExtra(OverlayService.EXTRA_PIECE_THEME, theme)
        )
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var prefs: SharedPreferences
    private var canDraw by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("chess_overlay_prefs", MODE_PRIVATE)
        canDraw = Settings.canDrawOverlays(this)
        setContent {
            val scheme = darkColorScheme(
                primary = Color(0xFF4CAF50),
                secondary = Color(0xFF81C784),
                background = Color(0xFF121212),
                surface = Color(0xFF1E1E1E)
            ).copy(surfaceContainer = Color(0xFF1E1E1E), outlineVariant = Color(0xFF3A3A3A))
            MaterialTheme(colorScheme = scheme) {
                DashboardScreen(
                    prefs = prefs,
                    canDrawOverlays = canDraw,
                    onRequestPermission = ::requestOverlayPermission,
                    onStartOverlay = ::startOverlay,
                    onStopOverlay = ::stopOverlay
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        canDraw = Settings.canDrawOverlays(this)
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission()
            return
        }
        startForegroundService(
            Intent(this, OverlayService::class.java)
                .putExtra(OverlayService.EXTRA_RESTART, true)
        )
        Toast.makeText(this, "Overlay dimulai", Toast.LENGTH_SHORT).show()
    }

    private fun stopOverlay() {
        stopService(Intent(this, OverlayService::class.java))
        Toast.makeText(this, "Overlay dihentikan", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardScreen(
    prefs: SharedPreferences,
    canDrawOverlays: Boolean,
    onRequestPermission: () -> Unit,
    onStartOverlay: () -> Unit,
    onStopOverlay: () -> Unit
) {
    val context = LocalContext.current
    var url by remember { mutableStateOf(prefs.getString("vpsBaseUrl", "") ?: "") }
    var savedUrl by remember { mutableStateOf(prefs.getString("vpsBaseUrl", "") ?: "") }
    var myColor by remember { mutableStateOf(prefs.getString("myColor", "w") ?: "w") }
    var theme by remember { mutableStateOf(prefs.getString("theme", "Klasik") ?: "Klasik") }
    var pieceTheme by remember {
        mutableStateOf(
            prefs.getString("pieceTheme", PieceThemeManager.DEFAULT_THEME)
                ?: PieceThemeManager.DEFAULT_THEME
        )
    }
    var themes by remember { mutableStateOf(PieceThemeManager.listThemes(context)) }
    var themeUrl by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var depth by remember { mutableStateOf(prefs.getInt("depth", 12)) }
    var autoAnalyze by remember { mutableStateOf(prefs.getBoolean("autoAnalyze", false)) }
    var overlayRunning by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    val helpText = remember {
        listOf(
            "Undo: undo langkah terakhir",
            "Redo: redo langkah yang di-undo",
            "Analyze: tanya Stockfish langkah terbaik",
            "Team: ganti tim Putih/Hitam",
            "Flip: balik papan supaya sisi kamu di bawah",
            "Copy FEN: copy FEN ke clipboard",
            "Load FEN: load FEN dari clipboard",
            "Explorer: nama opening + stats dari langkah lo",
            "Gambit: library gambit populer (Alien, King's, Evans, dll)",
            "Replay: putar ulang riwayat langkah (play/pause/next/prev)",
            "Lock: kunci overlay (anti-missclick)",
            "Unlock: buka kunci overlay",
            "Minimize: kecilkan overlay",
            "Close: tutup overlay"
        ).joinToString("\n") { "• $it" }
    }
    val version = remember {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0"
        } catch (_: Exception) {
            "0.1.0"
        }
    }
    val startColor by animateColorAsState(if (overlayRunning) Color.Gray else Color(0xFF4CAF50), label = "startColor")
    val stopColor by animateColorAsState(if (overlayRunning) Color(0xFFF44336) else Color.Gray, label = "stopColor")

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text("Tutup") }
            },
            title = { Text("Bantuan ikon overlay") },
            text = { Text(helpText, style = MaterialTheme.typography.bodyMedium) }
        )
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Chess Manual Overlay", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_board),
                        contentDescription = "Papan catur",
                        tint = Color.White
                    )
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(Icons.Filled.Help, contentDescription = "Bantuan ikon", tint = Color.White)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Link, contentDescription = "VPS", tint = MaterialTheme.colorScheme.primary)
                            Text("VPS Settings", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = url,
                                onValueChange = { url = it },
                                label = { Text("URL VPS") },
                                placeholder = { Text("https://xxxxx.trycloudflare.com") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                leadingIcon = { Icon(painterResource(R.drawable.ic_link), contentDescription = "link") },
                                trailingIcon = {
                                    if (url.isNotEmpty()) {
                                        IconButton(onClick = { url = "" }) {
                                            Icon(painterResource(R.drawable.ic_clear), contentDescription = "clear")
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val clean = url.trim()
                                    prefs.edit().putString("vpsBaseUrl", clean).apply()
                                    savedUrl = clean
                                    Toast.makeText(context, "URL VPS tersimpan", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier.padding(start = 8.dp)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Save, contentDescription = "Simpan URL VPS")
                                    Text("Simpan")
                                }
                            }
                        }
                        Text(
                            text = if (savedUrl.isBlank()) "Not set" else "Saved",
                            color = if (savedUrl.isBlank()) Color.Gray else Color(0xFF4CAF50),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Overlay", tint = MaterialTheme.colorScheme.primary)
                            Text("Overlay Control", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onStartOverlay()
                                    overlayRunning = true
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = startColor),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = "Start Overlay")
                                    Text("Start Overlay")
                                }
                            }
                            Button(
                                onClick = {
                                    onStopOverlay()
                                    overlayRunning = false
                                },
                                enabled = overlayRunning,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = stopColor),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Stop, contentDescription = "Stop Overlay")
                                    Text("Stop Overlay")
                                }
                            }
                        }
                        TextButton(
                            onClick = onRequestPermission,
                            enabled = !canDrawOverlays,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Request Overlay Permission") }
                        if (!canDrawOverlays) {
                            Text(
                                "Izin overlay belum aktif.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFFFAB40)
                            )
                        }
                    }
                }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Tune, contentDescription = "Preferences", tint = MaterialTheme.colorScheme.primary)
                            Text("Preferences", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Person, contentDescription = "Tim")
                            Text("Tim kamu", style = MaterialTheme.typography.bodyMedium)
                        }
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            listOf("Putih" to "w", "Hitam" to "b").forEachIndexed { index, (label, value) ->
                                SegmentedButton(
                                    selected = myColor == value,
                                    onClick = {
                                        myColor = value
                                        prefs.edit().putString("myColor", value).apply()
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(index, 2)
                                ) { Text(label) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Palette, contentDescription = "Tema warna")
                            Text("Tema warna", style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Klasik", "Hijau", "Neon").forEach { t ->
                                FilterChip(
                                    selected = theme == t,
                                    onClick = {
                                        theme = t
                                        prefs.edit().putString("theme", t).apply()
                                    },
                                    label = { Text(t) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Style, contentDescription = "Set bidak")
                            Text("Set bidak", style = MaterialTheme.typography.bodyMedium)
                        }
                        // Tema bidak: bawaan (assets) + download (filesDir). Chip horizontal
                        // supaya muat walau tema numpuk. Ganti tema = live ke overlay.
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            themes.forEach { t ->
                                FilterChip(
                                    selected = pieceTheme == t,
                                    onClick = {
                                        pieceTheme = t
                                        prefs.edit().putString("pieceTheme", t).apply()
                                        notifyPieceThemeChange(context, t)
                                    },
                                    label = { Text(t) }
                                )
                            }
                        }
                        Text(
                            "Tambah tema dari URL zip (isi: 12 SVG — wP wN wB wR wQ wK bP bN bB bR bQ bK)",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = themeUrl,
                                onValueChange = { themeUrl = it },
                                label = { Text("URL zip tema bidak") },
                                placeholder = { Text("https://contoh.com/tema.zip") },
                                singleLine = true,
                                enabled = !downloading,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val url = themeUrl.trim()
                                    if (url.isBlank()) {
                                        Toast.makeText(context, "Isi URL zip tema dulu", Toast.LENGTH_SHORT).show()
                                    } else {
                                        downloading = true
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                PieceThemeInstaller.installFromZip(context, url)
                                            }
                                            downloading = false
                                            when (result) {
                                                is ThemeInstallResult.Success -> {
                                                    themes = PieceThemeManager.listThemes(context)
                                                    pieceTheme = result.themeName
                                                    prefs.edit().putString("pieceTheme", result.themeName).apply()
                                                    notifyPieceThemeChange(context, result.themeName)
                                                    Toast.makeText(
                                                        context,
                                                        "Tema '${result.themeName}' terpasang",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                                is ThemeInstallResult.Error -> {
                                                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    }
                                },
                                enabled = !downloading,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                modifier = Modifier.padding(start = 8.dp)
                            ) {
                                Text(if (downloading) "Ngunduh..." else "Download")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Speed, contentDescription = "Depth Stockfish")
                            Text("Depth Stockfish: $depth", style = MaterialTheme.typography.bodyMedium)
                        }
                        Slider(
                            value = depth.toFloat(),
                            onValueChange = { depth = it.toInt() },
                            onValueChangeFinished = {
                                prefs.edit().putInt("depth", depth).apply()
                            },
                            valueRange = 8f..18f,
                            steps = 9
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = autoAnalyze,
                                onCheckedChange = {
                                    autoAnalyze = it
                                    prefs.edit().putBoolean("autoAnalyze", it).apply()
                                }
                            )
                            Icon(Icons.Filled.AutoAwesome, contentDescription = "Auto Analyze", modifier = Modifier.padding(start = 8.dp))
                            Text("Auto Analyze", modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }

            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Info, contentDescription = "About", tint = MaterialTheme.colorScheme.primary)
                            Text("About", style = MaterialTheme.typography.titleMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Versi: $version", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "  •  GitHub: thevoidvo-lab/chess-overlay",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://github.com/thevoidvo-lab/chess-overlay")
                                        )
                                    )
                                }
                            )
                        }
                        Text(
                            "Overlay papan catur manual untuk analisis posisi sendiri/belajar/main vs engine.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                    }
                }
            }
        }
    }
}
