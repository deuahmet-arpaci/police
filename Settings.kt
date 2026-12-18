package com.example.dolandiricikoruma

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Keyword(val text: String, val weight: Int)
data class ReferenceSound(val name: String, val file: String, val weight: Int)

enum class Sensitivity(val factor: Double, val label: String) {
    LOW(0.8, "Düşük"), MEDIUM(1.0, "Orta"), HIGH(1.25, "Yüksek")
}

/** Tüm ayarlar burada. Sade tutmak için SharedPreferences + JSON kullanıyoruz. */
class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun str(key: String) = prefs.getString(key, "") ?: ""
    private fun put(key: String, v: String) = prefs.edit().putString(key, v).apply()

    var protectionEnabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()

    var ownerName: String
        get() = str("owner_name")
        set(v) = put("owner_name", v)

    var trustedName: String
        get() = str("trusted_name")
        set(v) = put("trusted_name", v)

    var trustedPhone: String
        get() = str("trusted_phone")
        set(v) = put("trusted_phone", v)

    var telegramToken: String
        get() = str("tg_token")
        set(v) = put("tg_token", v)

    var telegramChatId: String
        get() = str("tg_chat")
        set(v) = put("tg_chat", v)

    var autoHangUp: Boolean
        get() = prefs.getBoolean("auto_hangup", false)
        set(v) = prefs.edit().putBoolean("auto_hangup", v).apply()

    var retentionDays: Int
        get() = prefs.getInt("retention_days", 7)
        set(v) = prefs.edit().putInt("retention_days", v).apply()

    var sensitivity: Sensitivity
        get() = runCatching { Sensitivity.valueOf(str("sensitivity")) }.getOrDefault(Sensitivity.MEDIUM)
        set(v) = put("sensitivity", v.name)

    var keywords: List<Keyword>
        get() {
            val raw = prefs.getString("keywords", null) ?: return DEFAULT_KEYWORDS
            return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    Keyword(o.getString("t"), o.getInt("w"))
                }
            }.getOrDefault(DEFAULT_KEYWORDS)
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(JSONObject().put("t", it.text).put("w", it.weight)) }
            put("keywords", arr.toString())
        }

    var referenceSounds: List<ReferenceSound>
        get() {
            val raw = prefs.getString("ref_sounds", null) ?: return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    ReferenceSound(o.getString("n"), o.getString("f"), o.getInt("w"))
                }
            }.getOrDefault(emptyList())
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { arr.put(JSONObject().put("n", it.name).put("f", it.file).put("w", it.weight)) }
            put("ref_sounds", arr.toString())
        }

    companion object {
        /** Ağırlıklar örnektir: 10 düşük, 20 orta, 35+ yüksek. Gerçek verilerle ayarlanmalı. */
        val DEFAULT_KEYWORDS = listOf(
            Keyword("polis", 10), Keyword("jandarma", 10), Keyword("savcı", 15),
            Keyword("hakim", 10), Keyword("mahkeme", 10), Keyword("soruşturma", 15),
            Keyword("terör örgütü", 40), Keyword("gizli soruşturma", 25),
            Keyword("kimseye söylemeyin", 35), Keyword("telefonu kapatmayın", 35),
            Keyword("güvenli hesap", 40), Keyword("iban", 15), Keyword("kara para", 30),
            Keyword("uzaktan erişim", 25), Keyword("anydesk", 30), Keyword("tutuklama", 20)
        )
    }
}
