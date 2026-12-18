package com.example.dolandiricikoruma

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileNotFoundException

interface KeywordSpotter {
    fun load(onReady: () -> Unit, onError: (String) -> Unit)
    fun accept(pcm: ShortArray, len: Int)
    fun reset()
    fun close()
}

/**
 * Vosk ile cihaz içi Türkçe konuşma tanıma. Ses hiçbir yere gönderilmez.
 * Model: app/src/main/assets/model-tr/ içine vosk-model-small-tr-0.3 dosyaları konmalı.
 * Yalnızca "final" sonuçlar kullanılır (konuşma duraklayınca gelir).
 */
class VoskSpotter(
    private val context: Context,
    private val onText: (String) -> Unit
) : KeywordSpotter {

    @Volatile private var model: Model? = null
    @Volatile private var recognizer: Recognizer? = null

    override fun load(onReady: () -> Unit, onError: (String) -> Unit) {
        Thread {
            try {
                val target = File(context.filesDir, "model-tr")
                val marker = File(target, ".copied")
                if (!marker.exists()) {
                    target.deleteRecursively()
                    copyAssetDir("model-tr", target)
                    marker.writeText("ok")
                }
                val m = Model(target.absolutePath)
                model = m
                recognizer = Recognizer(m, 16_000f)
                onReady()
            } catch (e: Exception) {
                onError(e.message ?: e.javaClass.simpleName)
            }
        }.start()
    }

    override fun accept(pcm: ShortArray, len: Int) {
        val r = recognizer ?: return
        if (r.acceptWaveForm(pcm, len)) {
            val text = JSONObject(r.result).optString("text")
            if (text.isNotBlank()) onText(text)
        }
    }

    override fun reset() { recognizer?.reset() }

    override fun close() {
        recognizer?.close(); model?.close()
        recognizer = null; model = null
    }

    private fun copyAssetDir(assetPath: String, out: File) {
        val children = context.assets.list(assetPath) ?: emptyArray()
        if (children.isEmpty()) {
            try {
                out.parentFile?.mkdirs()
                context.assets.open(assetPath).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            } catch (e: FileNotFoundException) {
                out.mkdirs() // boş klasör
            }
        } else {
            out.mkdirs()
            for (name in children) copyAssetDir("$assetPath/$name", File(out, name))
        }
    }
}
