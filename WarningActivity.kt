package com.example.dolandiricikoruma

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Seviye 2'de tam ekran açılan uyarı ekranı. */
class WarningActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        val settings = SettingsRepository(this)
        setContent {
            MaterialTheme {
                WarningScreen(
                    trustedName = settings.trustedName,
                    onHangUp = { hangUp() },
                    onCallTrusted = { callTrusted(settings.trustedPhone) },
                    onDismiss = { stopVibration(); finish() }
                )
            }
        }
    }

    private fun stopVibration() {
        startService(
            Intent(this, ProtectionService::class.java).setAction(ProtectionService.ACTION_STOP_VIBRATION)
        )
    }

    private fun hangUp() {
        try {
            getSystemService(TelecomManager::class.java).endCall()
            stopVibration()
        } catch (e: SecurityException) {
            Toast.makeText(this, "Arama sonlandırma izni verilmemiş. Lütfen kırmızı tuşla kapatın.", Toast.LENGTH_LONG).show()
        }
    }

    private fun callTrusted(phone: String) {
        if (phone.isBlank()) return
        stopVibration()
        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
    }
}

@Composable
private fun WarningScreen(
    trustedName: String,
    onHangUp: () -> Unit,
    onCallTrusted: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFB71C1C)) {
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, androidx.compose.ui.Alignment.CenterVertically)
        ) {
            Text("DOLANDIRILIYOR OLABİLİRSİNİZ", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                "Polis, savcı veya jandarma telefonla para, şifre ya da hesap bilgisi istemez. " +
                    "Hiçbir şey göndermeyin, kimseye bilgi vermeyin.",
                color = Color.White, fontSize = 20.sp
            )
            Button(
                onClick = onHangUp, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFFB71C1C))
            ) { Text("Görüşmeyi kapat", fontSize = 20.sp) }
            OutlinedButton(onClick = onCallTrusted, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Yakınımı ara" + if (trustedName.isNotBlank()) " ($trustedName)" else "",
                    color = Color.White, fontSize = 18.sp
                )
            }
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("Anladım, titreşimi durdur", color = Color.White, fontSize = 16.sp)
            }
        }
    }
}
