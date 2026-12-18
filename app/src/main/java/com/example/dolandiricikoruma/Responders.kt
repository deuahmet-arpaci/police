package com.example.dolandiricikoruma

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.telephony.SmsManager
import android.util.Log
import androidx.core.app.NotificationCompat
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Notif {
    const val CH_SERVICE = "service"
    const val CH_WARN = "warning"

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "Koruma durumu", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_WARN, "Dolandırıcılık uyarısı", NotificationManager.IMPORTANCE_HIGH)
        )
    }
}

/** Seviye 2: sürekli titreşim + tam ekran uyarı. */
class Alerter(private val context: Context) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    fun startWarning() {
        // 0 = tekrar et: titreşim biz iptal edene kadar sürer
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 250), 0))

        val intent = Intent(context, WarningActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, Notif.CH_WARN)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Dolandırıcılık şüphesi!")
            .setContentText("Para veya bilgi vermeyin. Görüşmeyi kapatın.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        nm.notify(2, n)
        // Android 14+ ve arka plan kısıtları nedeniyle doğrudan açma garanti değildir; bildirim yedektir.
        runCatching { context.startActivity(intent) }
    }

    fun stopVibration() = vibrator.cancel()

    fun stopAll() {
        vibrator.cancel()
        nm.cancel(2)
    }
}

/** Seviye 3: güvendiğiniz kişiye SMS. */
class SmsNotifier(private val context: Context) {
    fun send(phone: String, text: String): Boolean = try {
        val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION") SmsManager.getDefault()
        }
        // Türkçe karakterli mesaj UCS-2 olur (parça başına ~70 karakter); çok parçalı gönderilir.
        sms.sendMultipartTextMessage(phone, null, sms.divideMessage(text), null, null)
        true
    } catch (e: Exception) {
        Log.e("SmsNotifier", "SMS gönderilemedi (izin/kısıtlı ayar?)", e)
        false
    }
}

class LocationHelper(private val context: Context) {
    @SuppressLint("MissingPermission")
    fun get(callback: (Location?) -> Unit) {
        val lm = context.getSystemService(LocationManager::class.java)
        val last = lm.getProviders(true)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }

        if (last != null && System.currentTimeMillis() - last.time < 120_000) { callback(last); return }

        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) { callback(last); return }

        val signal = CancellationSignal()
        Handler(Looper.getMainLooper()).postDelayed({ signal.cancel() }, 10_000)
        lm.getCurrentLocation(provider, signal, context.mainExecutor) { loc -> callback(loc ?: last) }
    }
}

/** İnternet üzerinden yedek bildirim (isteğe bağlı). */
object TelegramNotifier {
    fun send(token: String, chatId: String, text: String) {
        if (token.isBlank() || chatId.isBlank()) return
        Thread {
            runCatching {
                val conn = URL("https://api.telegram.org/bot$token/sendMessage")
                    .openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                val body = "chat_id=" + URLEncoder.encode(chatId, "UTF-8") +
                    "&text=" + URLEncoder.encode(text, "UTF-8")
                conn.outputStream.use { it.write(body.toByteArray()) }
                conn.responseCode
                conn.disconnect()
            }
        }.start()
    }
}

object AlertMessage {
    /** Gizlilik gereği tam konuşma değil, yalnızca özet gönderilir. */
    fun build(owner: String, snap: Snapshot, loc: Location?): String {
        val labels = snap.labels.joinToString(", ") {
            if (it.startsWith("ses:")) it.removePrefix("ses:") + " sesi" else it
        }
        val time = SimpleDateFormat("HH:mm", Locale("tr", "TR")).format(Date())
        val where = loc?.let { "https://maps.google.com/?q=${it.latitude},${it.longitude}" } ?: "Konum alınamadı"
        val who = owner.ifBlank { "Yakınınız" }
        return "DOLANDIRICILIK ŞÜPHESİ: $who şu an kurum adıyla dolandırıcılık şüphesi taşıyan " +
            "bir görüşmede ($time).\nTespit: $labels\nKonum: $where\nLütfen hemen arayın."
    }
}
