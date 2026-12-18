package com.example.dolandiricikoruma

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import org.tensorflow.lite.task.audio.classifier.AudioClassifier
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val MATCH_THRESHOLD = 0.92f // Referans ses eşleşme eşiği; gerçek verilerle ayarlanmalı

interface SoundDetector {
    fun reload()
    fun accept(pcm: ShortArray, len: Int)
}

/**
 * İki yöntem birlikte çalışır:
 * 1) YAMNet (hazır model): siren, acil durum aracı gibi genel sesler.
 * 2) Referans ses kütüphanesi: kullanıcının eklediği telsiz/siren kayıtlarına spektral benzerlik.
 */
class SoundEvents(
    private val context: Context,
    private val settings: SettingsRepository,
    private val onSound: (name: String, weight: Int) -> Unit
) : SoundDetector {

    private val yamnet = YamnetDetector(context)
    private var refs: List<Pair<ReferenceSound, FloatArray>> = emptyList()
    private val window = ShortArray(32_000) // son 2 sn
    private var sinceFingerprint = 0
    private val sirenWords = listOf("siren", "police car", "emergency vehicle", "ambulance", "civil defense")

    override fun reload() {
        refs = ReferenceSoundStore(context, settings).loadFingerprints()
    }

    override fun accept(pcm: ShortArray, len: Int) {
        for ((label, score) in yamnet.classify(pcm, len)) {
            if (score >= 0.35f && sirenWords.any { label.contains(it, ignoreCase = true) }) {
                onSound("siren", 15)
            }
        }

        System.arraycopy(window, len, window, 0, window.size - len)
        System.arraycopy(pcm, 0, window, window.size - len, len)
        sinceFingerprint += len
        if (refs.isNotEmpty() && sinceFingerprint >= 16_000) {
            sinceFingerprint = 0
            val fp = Fingerprint.compute(window, window.size) ?: return
            for ((ref, refFp) in refs) {
                if (Fingerprint.similarity(fp, refFp) >= MATCH_THRESHOLD) onSound(ref.name, ref.weight)
            }
        }
    }
}

/** YAMNet TFLite modeli app/src/main/assets/yamnet.tflite olarak bulunmalı. Yoksa sessizce devre dışı kalır. */
class YamnetDetector(context: Context) {
    private val classifier: AudioClassifier? = try {
        AudioClassifier.createFromFile(context, "yamnet.tflite")
    } catch (e: Exception) {
        Log.w("YamnetDetector", "Model yüklenemedi, siren algılama kapalı: ${e.message}")
        null
    }
    private val tensor = classifier?.createInputTensorAudio()

    fun classify(pcm: ShortArray, len: Int): List<Pair<String, Float>> {
        val c = classifier ?: return emptyList()
        val t = tensor ?: return emptyList()
        return try {
            t.load(pcm, 0, len)
            c.classify(t).flatMap { it.categories }.map { it.label to it.score }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

/**
 * Basit spektral parmak izi: 24 log-aralıklı bandın ortalama log enerjisi, ses şiddetinden
 * bağımsız olacak şekilde ortalaması çıkarılıp normalize edilir. Benzerlik = kosinüs.
 * Bu kaba bir başlangıçtır; sonraki adımda YAMNet gömme vektörleriyle değiştirilmesi önerilir.
 */
object Fingerprint {
    private const val N = 512
    private const val HOP = 256
    private const val BANDS = 24

    private val hann = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / (N - 1))).toFloat() }
    private val edges = IntArray(BANDS + 1) { (4.0 * (N / 2 / 4.0).pow(it.toDouble() / BANDS)).toInt() }

    fun compute(pcm: ShortArray, len: Int): FloatArray? {
        if (len < N) return null
        val acc = DoubleArray(BANDS)
        val re = FloatArray(N)
        val im = FloatArray(N)
        var frames = 0
        var energy = 0.0
        var pos = 0
        while (pos + N <= len) {
            for (i in 0 until N) { re[i] = pcm[pos + i] / 32768f * hann[i]; im[i] = 0f }
            fft(re, im)
            for (b in 0 until BANDS) {
                val from = edges[b]
                val to = maxOf(edges[b + 1], from + 1)
                var e = 0.0
                for (k in from until to) e += (re[k] * re[k] + im[k] * im[k]).toDouble()
                acc[b] += ln(e / (to - from) + 1e-9)
                energy += e
            }
            frames++
            pos += HOP
        }
        if (frames == 0 || energy / frames < 1e-4) return null // çok sessiz
        val mean = acc.sum() / BANDS / frames
        val v = FloatArray(BANDS) { (acc[it] / frames - mean).toFloat() }
        val norm = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        if (norm < 1e-6f) return null
        for (i in v.indices) v[i] /= norm
        return v
    }

    fun similarity(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f
                var ci = 0f
                val half = len / 2
                for (k in 0 until half) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val xr = re[i + k + half]; val xi = im[i + k + half]
                    val vr = xr * cr - xi * ci
                    val vi = xr * ci + xi * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + half] = ur - vr; im[i + k + half] = ui - vi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/** Kullanıcının eklediği referans sesleri (telsiz, siren...) saklar. Şimdilik yalnızca 16 bit PCM WAV. */
class ReferenceSoundStore(private val context: Context, private val settings: SettingsRepository) {
    private val dir = File(context.filesDir, "refs").apply { mkdirs() }

    /** Hata varsa mesajını, başarılıysa null döndürür. */
    fun import(uri: Uri, weight: Int): String? {
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) { null } ?: return "Dosya okunamadı."
        val pcm = WavReader.readMono16k(bytes) ?: return "Yalnızca 16 bit PCM WAV dosyaları destekleniyor."
        if (pcm.size < 8_000) return "Ses çok kısa (en az 0,5 sn olmalı)."

        val name = (displayName(uri) ?: "ses").substringBeforeLast('.')
        val file = File(dir, "${System.currentTimeMillis()}.pcm")
        file.writeBytes(shortsToBytes(pcm))
        settings.referenceSounds = settings.referenceSounds + ReferenceSound(name, file.name, weight)
        return null
    }

    fun remove(sound: ReferenceSound) {
        File(dir, sound.file).delete()
        settings.referenceSounds = settings.referenceSounds - sound
    }

    fun loadFingerprints(): List<Pair<ReferenceSound, FloatArray>> =
        settings.referenceSounds.mapNotNull { rs ->
            val f = File(dir, rs.file)
            if (!f.exists()) return@mapNotNull null
            val pcm = bytesToShorts(f.readBytes())
            Fingerprint.compute(pcm, minOf(pcm.size, 160_000))?.let { rs to it }
        }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun shortsToBytes(s: ShortArray): ByteArray {
        val bb = ByteBuffer.allocate(s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(s)
        return bb.array()
    }

    private fun bytesToShorts(b: ByteArray): ShortArray {
        val out = ShortArray(b.size / 2)
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        return out
    }
}

object WavReader {
    /** 16 bit PCM WAV'ı mono 16 kHz'e çevirir. Desteklenmeyen biçimde null döner. */
    fun readMono16k(b: ByteArray): ShortArray? {
        if (b.size < 44) return null
        if (String(b, 0, 4, Charsets.US_ASCII) != "RIFF" || String(b, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)

        var pos = 12
        var fmtTag = 0; var channels = 0; var rate = 0; var bits = 0
        var dataOff = -1; var dataLen = 0
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.US_ASCII)
            val size = bb.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") {
                fmtTag = bb.getShort(body).toInt()
                channels = bb.getShort(body + 2).toInt()
                rate = bb.getInt(body + 4)
                bits = bb.getShort(body + 14).toInt()
            } else if (id == "data") {
                dataOff = body
                dataLen = if (size in 0..(b.size - body)) size else b.size - body
                break
            }
            if (size < 0) return null
            pos = body + size + (size and 1)
        }
        if (dataOff < 0 || fmtTag != 1 || bits != 16 || channels < 1 || rate <= 0) return null

        val frames = dataLen / (2 * channels)
        if (frames <= 0) return null
        val mono = ShortArray(frames) { f ->
            var s = 0
            for (c in 0 until channels) s += bb.getShort(dataOff + (f * channels + c) * 2)
            (s / channels).toShort()
        }
        if (rate == 16_000) return mono

        val outLen = (frames.toLong() * 16_000 / rate).toInt()
        return ShortArray(outLen) { i ->
            val src = i.toDouble() * rate / 16_000
            val i0 = src.toInt().coerceAtMost(frames - 1)
            val i1 = (i0 + 1).coerceAtMost(frames - 1)
            val t = src - i0
            (mono[i0] * (1 - t) + mono[i1] * t).toInt().toShort()
        }
    }
}
