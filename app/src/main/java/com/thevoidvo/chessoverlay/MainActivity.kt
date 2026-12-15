package com.thevoidvo.chessoverlay

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private lateinit var prefs: SharedPreferences
    private var canDraw by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("chess_overlay_prefs", MODE_PRIVATE)
        canDraw = Settings.canDrawOverlays(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF4CAF50),
                    secondary = Color(0xFF81C784),
                    background = Color(0xFF121212),
                    surface = Color(0xFF1E1E1E)
                )
            ) {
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
        startForegroundService(Intent(this, OverlayService::class.java))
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
    var depth by remember { mutableStateOf(prefs.getInt("depth", 12)) }
    var autoAnalyze by remember { mutableStateOf(prefs.getBoolean("autoAnalyze", false)) }
    var overlayRunning by remember { mutableStateOf(false) }
    val version = remember {
        try {
            @Suppress("DEPRECATION")
            packageManagerVersion(context)
        } catch (_: Exception) {
            "0.1.0"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chess Manual Overlay") },
                navigationIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_board),
                        contentDescription = "Papan catur"
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.elevatedCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("VPS Settings", style = MaterialTheme.typography.titleMedium)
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
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = {
                                    val clean = url.trim()
                                    prefs.edit().putString("vpsBaseUrl", clean).apply()
                                    savedUrl = clean
                                    Toast.makeText(context, "URL VPS tersimpan", Toast.LENGTH_SHORT).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            ) { Text("Simpan URL VPS") }
                            Text(
                                text = if (savedUrl.isBlank()) "Not set" else "Saved",
                                modifier = Modifier.padding(start = 12.dp),
                                color = if (savedUrl.isBlank()) Color.Gray else Color(0xFF4CAF50),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.elevatedCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Overlay Control", style = MaterialTheme.typography.titleMedium)
                        Button(
                            onClick = {
                                onStartOverlay()
                                overlayRunning = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                        ) { Text("Start Overlay") }
                        Button(
                            onClick = {
                                onStopOverlay()
                                overlayRunning = false
                            },
                            enabled = overlayRunning,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF44336))
                        ) { Text("Stop Overlay") }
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
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.elevatedCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Preferences", style = MaterialTheme.typography.titleMedium)
                        Text("Tim kamu", style = MaterialTheme.typography.bodyMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(
                                selected = myColor == "w",
                                onClick = {
                                    myColor = "w"
                                    prefs.edit().putString("myColor", myColor).apply()
                                }
                            )
                            Text("Saya Putih", modifier = Modifier.padding(end = 16.dp))
                            RadioButton(
                                selected = myColor == "b",
                                onClick = {
                                    myColor = "b"
                                    prefs.edit().putString("myColor", myColor).apply()
                                }
                            )
                            Text("Saya Hitam")
                        }
                        Text("Tema warna", style = MaterialTheme.typography.bodyMedium)
                        listOf("Klasik", "Hijau", "Neon").forEach { t ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = theme == t,
                                    onClick = {
                                        theme = t
                                        prefs.edit().putString("theme", t).apply()
                                    }
                                )
                                Text(t)
                            }
                        }
                        Text("Depth Stockfish: $depth", style = MaterialTheme.typography.bodyMedium)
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
                            Text("Auto Analyze", modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }

            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.elevatedCardElevation()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("About", style = MaterialTheme.typography.titleMedium)
                        Text("Versi: $version", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "GitHub: github.com/thevoidvo-lab/chess-overlay",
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

@Suppress("DEPRECATION")
private fun packageManagerVersion(context: android.content.Context): String {
    return context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.1.0"
}
