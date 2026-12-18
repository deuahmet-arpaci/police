package com.example.dolandiricikoruma

import java.util.Locale

/** Türkçe metni karşılaştırmaya hazırlar: küçük harf + aksan sadeleştirme + kelimelere ayırma. */
object Tr {
    private val TR = Locale("tr", "TR")
    private val FOLD = mapOf(
        'ç' to 'c', 'ğ' to 'g', 'ı' to 'i', 'ö' to 'o', 'ş' to 's', 'ü' to 'u',
        'â' to 'a', 'î' to 'i', 'û' to 'u'
    )

    fun tokens(text: String): List<String> {
        val lower = text.lowercase(TR)
        val sb = StringBuilder(lower.length)
        for (ch in lower) sb.append(FOLD[ch] ?: ch)
        return sb.toString().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
    }
}

/**
 * Kelime veya kalıp eşleştirici. Türkçe ekli bir dil olduğu için "kök + herhangi ek" mantığıyla
 * çalışır: "polis" kökü "polisle", "polise", "polisiz" kelimelerini de yakalar.
 */
class KeywordMatcher(keywords: List<Keyword>) {
    private val compiled = keywords
        .map { it to Tr.tokens(it.text) }
        .filter { it.second.isNotEmpty() }

    /** (anahtar kelime, kaç kez geçti) listesi döndürür. */
    fun match(text: String): List<Pair<Keyword, Int>> {
        val toks = Tr.tokens(text)
        val out = ArrayList<Pair<Keyword, Int>>()
        for ((kw, kt) in compiled) {
            var count = 0
            var i = 0
            while (i + kt.size <= toks.size) {
                val hit = kt.indices.all { toks[i + it].startsWith(kt[it]) }
                if (hit) { count++; i += kt.size } else i++
            }
            if (count > 0) out += kw to count
        }
        return out
    }
}
