package com.thevoidvo.chessoverlay

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private lateinit var prefs: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("chess_overlay_prefs", MODE_PRIVATE)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    HomeScreen(
                        savedUrl = prefs.getString("vpsBaseUrl", "") ?: "",
                        onSaveUrl = { url ->
                            prefs.edit().putString("vpsBaseUrl", url.trim()).apply()
                            Toast.makeText(this, "VPS URL tersimpan", Toast.LENGTH_SHORT).show()
                        },
                        onStartOverlay = ::startOverlayFlow
                    )
                }
            }
        }
    }

    private fun startOverlayFlow() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            return
        }
        startForegroundService(Intent(this, OverlayService::class.java))
    }
}

@Composable
private fun HomeScreen(savedUrl: String, onSaveUrl: (String) -> Unit, onStartOverlay: () -> Unit) {
    var url by remember { mutableStateOf(savedUrl) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = "Chess Manual Overlay", style = MaterialTheme.typography.headlineMedium)
        Text(
            text = "Nyalakan overlay papan catur manual di atas aplikasi lain.",
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
            style = MaterialTheme.typography.bodyMedium
        )
        TextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("VPS base URL (tanpa token)") },
            placeholder = { Text("https://xxxxx.trycloudflare.com") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { onSaveUrl(url) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
        ) { Text("Simpan URL VPS") }
        Button(
            onClick = onStartOverlay,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
        ) { Text("Start Overlay") }
    }
}
