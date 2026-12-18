package com.example.dolandiricikoruma

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlin.math.abs

/**
 * Mikrofondan 16 kHz mono ses okur ve üç tüketiciye dağıtır:
 * konuşma tanıma, ses olayı tanıma, kayıt tamponu.
 *
 * ÖNEMLİ: Birçok Android sürümünde arama sırasında üçüncü taraf uygulamanın mikrofonu
 * sessize alınır (sıfır dolu örnekler gelir). Bu durum burada tespit edilir ve bildirilir.
 */
class AudioPipeline(
    private val spotter: KeywordSpotter,
    private val sounds: SoundDetector,
    private val recorder: CallRecorder,
    private val onMicSilenced: () -> Unit
) {
    private val sampleRate = 16_000
    @Volatile private var running = false
    private var thread: Thread? = null

    @Synchronized
    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "audio-pipeline").also { it.start() }
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.join(800)
        thread = null
    }

    @SuppressLint("MissingPermission")
    private fun loop() {
        val chunk = ShortArray(sampleRate / 2) // 0,5 sn
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        // Kaynak denemesi: VOICE_RECOGNITION. Cihaza göre MIC veya VOICE_COMMUNICATION denenebilir.
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf, chunk.size * 4)
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord başlatılamadı"); rec.release(); running = false; return
        }
        var silentChunks = 0
        var warned = false
        try {
            rec.startRecording()
            while (running) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n < 0) break
                if (n == 0) continue

                var peak = 0
                for (i in 0 until n) peak = maxOf(peak, abs(chunk[i].toInt()))
                if (peak == 0) {
                    silentChunks++
                    if (silentChunks >= 8 && !warned) { warned = true; onMicSilenced() }
                } else silentChunks = 0

                spotter.accept(chunk, n)
                sounds.accept(chunk, n)
                recorder.write(chunk, n)
            }
        } catch (e: Exception) {
            Log.e(TAG, "ses döngüsü hatası", e)
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
    }

    private companion object { const val TAG = "AudioPipeline" }
}
