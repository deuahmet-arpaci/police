package com.example.dolandiricikoruma

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Eşik aşılana kadar yalnızca son ~15 saniyeyi BELLEKTE tutar (diske yazmaz).
 * Seviye 1 tetiklenince tamponu ve sonrasını WAV olarak uygulamanın özel klasörüne yazar.
 * TODO: dosyaları EncryptedFile ile şifrele.
 */
class CallRecorder(context: Context) {
    private val dir = File(context.filesDir, "recordings").apply { mkdirs() }
    private val ring = ArrayDeque<ShortArray>()
    private val ringMax = 30 // 30 x 0,5 sn
    private var raf: RandomAccessFile? = null
    private var dataBytes = 0L

    @Synchronized
    fun write(pcm: ShortArray, len: Int) {
        val copy = pcm.copyOf(len)
        val f = raf
        if (f == null) {
            ring.addLast(copy)
            while (ring.size > ringMax) ring.removeFirst()
        } else append(f, copy)
    }

    @Synchronized
    fun startRecording() {
        if (raf != null) return
        val file = File(dir, "call_${System.currentTimeMillis()}.wav")
        val f = RandomAccessFile(file, "rw")
        f.write(ByteArray(44)) // başlık sonra yazılacak
        dataBytes = 0
        raf = f
        while (ring.isNotEmpty()) append(f, ring.removeFirst())
    }

    @Synchronized
    fun stop() {
        val f = raf
        ring.clear()
        if (f == null) return
        writeHeader(f, dataBytes)
        f.close()
        raf = null
    }

    fun purgeOld(days: Int) {
        val limit = System.currentTimeMillis() - days * 86_400_000L
        dir.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
    }

    private fun append(f: RandomAccessFile, s: ShortArray) {
        val bb = ByteBuffer.allocate(s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.asShortBuffer().put(s)
        f.write(bb.array())
        dataBytes += s.size * 2
    }

    private fun writeHeader(f: RandomAccessFile, dataLen: Long) {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt(36 + dataLen.toInt())
        h.put("WAVE".toByteArray()); h.put("fmt ".toByteArray())
        h.putInt(16); h.putShort(1); h.putShort(1)
        h.putInt(16_000); h.putInt(32_000); h.putShort(2); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(dataLen.toInt())
        f.seek(0); f.write(h.array())
    }
}
