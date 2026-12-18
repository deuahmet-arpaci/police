package com.example.dolandiricikoruma

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Sade ayar ekranı: koruma, güvendiğim kişi, duyarlılık, kelimeler, sesler, yedek bildirim. */
class MainActivity : ComponentActivity() {
    private lateinit var settings: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsRepository(this)
        setContent { MaterialTheme { Surface { SettingsScreen() } } }
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        return list.toTypedArray()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    @Composable
    private fun SettingsScreen() {
        var enabled by remember { mutableStateOf(settings.protectionEnabled) }
        var owner by remember { mutableStateOf(settings.ownerName) }
        var trustedName by remember { mutableStateOf(settings.trustedName) }
        var trustedPhone by remember { mutableStateOf(settings.trustedPhone) }
        var sensitivity by remember { mutableStateOf(settings.sensitivity) }
        var keywords by remember { mutableStateOf(settings.keywords) }
        var sounds by remember { mutableStateOf(settings.referenceSounds) }
        var autoHangUp by remember { mutableStateOf(settings.autoHangUp) }
        var tgToken by remember { mutableStateOf(settings.telegramToken) }
        var tgChat by remember { mutableStateOf(settings.telegramChatId) }
        var newWord by remember { mutableStateOf("") }
        var newWeight by remember { mutableIntStateOf(20) }

        val permLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { result ->
            if (result.values.all { it }) {
                settings.protectionEnabled = true
                enabled = true
                ProtectionService.start(this) // uygulama açıkken başlatılıyor: gerekli
            } else {
                enabled = false
                toast("Koruma için tüm izinler gerekli.")
            }
        }

        val soundPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                val err = ReferenceSoundStore(this, settings).import(uri, 20)
                sounds = settings.referenceSounds
                toast(err ?: "Ses eklendi.")
            }
        }

        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text("Dolandırıcılık Koruma", style = MaterialTheme.typography.headlineMedium)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()) {
                Text("Korumayı aç", style = MaterialTheme.typography.titleMedium)
                Switch(checked = enabled, onCheckedChange = { on ->
                    if (on) permLauncher.launch(requiredPermissions())
                    else {
                        settings.protectionEnabled = false
                        enabled = false
                        stopService(Intent(this@MainActivity, ProtectionService::class.java))
                    }
                })
            }

            Section("Güvendiğim kişi") {
                OutlinedTextField(owner, { owner = it; settings.ownerName = it },
                    label = { Text("Benim adım (mesajda görünür)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(trustedName, { trustedName = it; settings.trustedName = it },
                    label = { Text("Kişinin adı") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(trustedPhone, { trustedPhone = it; settings.trustedPhone = it },
                    label = { Text("Telefon numarası") }, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedButton(onClick = {
                    val ok = trustedPhone.isNotBlank() &&
                        SmsNotifier(this@MainActivity).send(trustedPhone, "Test: Dolandırıcılık Koruma çalışıyor.")
                    toast(if (ok) "Test mesajı gönderildi." else "Gönderilemedi. İzinleri kontrol edin.")
                }) { Text("Test mesajı gönder") }
            }

            Section("Duyarlılık") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sensitivity.values().forEach { s ->
                        FilterChip(selected = sensitivity == s,
                            onClick = { sensitivity = s; settings.sensitivity = s },
                            label = { Text(s.label) })
                    }
                }
            }

            Section("İzlenen kelimeler") {
                keywords.forEach { kw ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("${kw.text}  (${kw.weight})", modifier = Modifier.weight(1f))
                        TextButton(onClick = { keywords = keywords - kw; settings.keywords = keywords }) { Text("Sil") }
                    }
                }
                OutlinedTextField(newWord, { newWord = it }, label = { Text("Yeni kelime veya kalıp") },
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10 to "Düşük", 20 to "Orta", 35 to "Yüksek").forEach { (w, label) ->
                        FilterChip(selected = newWeight == w, onClick = { newWeight = w }, label = { Text(label) })
                    }
                }
                Button(onClick = {
                    if (newWord.isNotBlank()) {
                        keywords = keywords + Keyword(newWord.trim(), newWeight)
                        settings.keywords = keywords
                        newWord = ""
                    }
                }) { Text("Ekle") }
            }

            Section("Ses kütüphanesi (telsiz, siren)") {
                sounds.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(s.name, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            ReferenceSoundStore(this@MainActivity, settings).remove(s)
                            sounds = settings.referenceSounds
                        }) { Text("Sil") }
                    }
                }
                Button(onClick = { soundPicker.launch(arrayOf("audio/*")) }) { Text("Ses ekle (WAV)") }
            }

            Section("Seçenekler") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Yüksek riskte görüşmeyi otomatik kapat", modifier = Modifier.weight(1f))
                    Switch(checked = autoHangUp, onCheckedChange = { autoHangUp = it; settings.autoHangUp = it })
                }
            }

            Section("Yedek bildirim: Telegram (isteğe bağlı)") {
                OutlinedTextField(tgToken, { tgToken = it; settings.telegramToken = it },
                    label = { Text("Bot anahtarı") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(tgChat, { tgChat = it; settings.telegramChatId = it },
                    label = { Text("Sohbet numarası") }, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    @Composable
    private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
