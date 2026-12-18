package com.example.dolandiricikoruma

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Ön plan servisi. Arama başlayınca (OFFHOOK) ses hattını açar, bitince kapatır.
 * Servis, kullanıcı uygulamayı AÇIKKEN başlatılmalıdır (Android'in mikrofon/konum
 * "yalnızca ön plan" kuralı). Telefon yeniden başlayınca elle açılması gerekir.
 */
class ProtectionService : Service() {

    companion object {
        const val ACTION_STOP_VIBRATION = "com.example.dolandiricikoruma.STOP_VIBRATION"
        private const val TAG = "ProtectionService"

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, ProtectionService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var settings: SettingsRepository
    private lateinit var recorder: CallRecorder
    private lateinit var alerter: Alerter
    private lateinit var engine: RiskEngine
    private lateinit var spotter: VoskSpotter
    private lateinit var sounds: SoundEvents
    private lateinit var pipeline: AudioPipeline

    private var telephonyCallback: TelephonyCallback? = null
    private var legacyListener: PhoneStateListener? = null
    private var inCall = false
    @Volatile private var modelReady = false

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        Notif.ensureChannels(this)

        recorder = CallRecorder(this).also { it.purgeOld(settings.retentionDays) }
        alerter = Alerter(this)
        engine = RiskEngine(settings) { level, snap -> main.post { onLevel(level, snap) } }
        spotter = VoskSpotter(this) { text -> engine.onTranscript(text) }
        sounds = SoundEvents(this, settings) { name, weight -> engine.onSound(name, weight) }
        pipeline = AudioPipeline(spotter, sounds, recorder) {
            main.post { showStatus("Bu telefon arama sırasında mikrofonu sessize alıyor. Hoparlörü açıp deneyin.") }
        }

        try {
            startForegroundCompat("Koruma açık. Arama sırasında dinler.")
        } catch (e: Exception) {
            Log.e(TAG, "Ön plan servisi başlatılamadı (izinler?)", e)
            stopSelf(); return
        }

        spotter.load(
            onReady = { modelReady = true },
            onError = { err -> main.post { showStatus("Konuşma modeli yüklenemedi: $err") } }
        )
        registerCallState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_VIBRATION) alerter.stopVibration()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        val tm = getSystemService(TelephonyManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            telephonyCallback?.let { tm.unregisterTelephonyCallback(it) }
        } else {
            @Suppress("DEPRECATION")
            legacyListener?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
        }
        if (this::pipeline.isInitialized) pipeline.stop()
        if (this::recorder.isInitialized) recorder.stop()
        if (this::alerter.isInitialized) alerter.stopAll()
        if (this::spotter.isInitialized) spotter.close()
        super.onDestroy()
    }

    // ---- Arama durumu ----

    private fun registerCallState() {
        val tm = getSystemService(TelephonyManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) = handleState(state)
            }
            telephonyCallback = cb
            tm.registerTelephonyCallback(mainExecutor, cb)
        } else {
            @Suppress("DEPRECATION")
            val l = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) = handleState(state)
            }
            legacyListener = l
            @Suppress("DEPRECATION")
            tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
        }
    }

    private fun handleState(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> if (!inCall) { inCall = true; beginCall() }
            TelephonyManager.CALL_STATE_IDLE -> if (inCall) { inCall = false; endCall() }
        }
    }

    private fun beginCall() {
        engine.reset()
        sounds.reload()
        spotter.reset()
        if (!modelReady) showStatus("Konuşma modeli hazır değil; yalnızca sesler izleniyor.")
        pipeline.start()
    }

    private fun endCall() {
        pipeline.stop()
        recorder.stop()
        alerter.stopAll()
        showStatus("Koruma açık. Arama sırasında dinler.")
    }

    // ---- Seviyeler ----

    private fun onLevel(level: RiskLevel, snap: Snapshot) {
        Log.i(TAG, "Seviye $level, puan ${snap.score}, ${snap.labels}")
        if (level >= RiskLevel.WATCH) recorder.startRecording()
        if (level >= RiskLevel.WARN) alerter.startWarning()
        if (level == RiskLevel.ALERT) {
            sendAlert(snap)
            if (settings.autoHangUp) hangUp()
        }
    }

    private fun sendAlert(snap: Snapshot) {
        LocationHelper(this).get { loc ->
            val text = AlertMessage.build(settings.ownerName, snap, loc)
            if (settings.trustedPhone.isNotBlank()) SmsNotifier(this).send(settings.trustedPhone, text)
            TelegramNotifier.send(settings.telegramToken, settings.telegramChatId, text)
        }
    }

    private fun hangUp() {
        try {
            getSystemService(TelecomManager::class.java).endCall()
        } catch (e: SecurityException) {
            Log.w(TAG, "Arama sonlandırılamadı: ANSWER_PHONE_CALLS izni yok")
        }
    }

    // ---- Bildirim ----

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, Notif.CH_SERVICE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Dolandırıcılık Koruma")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun startForegroundCompat(text: String) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else 0
        ServiceCompat.startForeground(this, 1, buildNotification(text), type)
    }

    private fun showStatus(text: String) {
        getSystemService(NotificationManager::class.java).notify(1, buildNotification(text))
    }
}
