package com.example.dolandiricikoruma

import android.os.SystemClock

enum class RiskLevel { NONE, WATCH, WARN, ALERT }

class Snapshot(val score: Int, val level: RiskLevel, val labels: List<String>)

private class Ev(val at: Long, val label: String, val points: Double)

/**
 * Son 60 saniyedeki olayları (kelime ve ses) puanlar. Puan zamanla azalır.
 * Seviye bir görüşme boyunca yalnızca yükselir; her seviye tek kez tetiklenir.
 */
class RiskEngine(
    private val settings: SettingsRepository,
    private val onLevel: (RiskLevel, Snapshot) -> Unit
) {
    private val windowMs = 60_000L
    private val perLabelCap = 60.0
    private val soundCooldownMs = 10_000L

    private val events = ArrayList<Ev>()
    private val lastSound = HashMap<String, Long>()
    private var level = RiskLevel.NONE
    private var matcher = KeywordMatcher(settings.keywords)

    @Synchronized
    fun reset() {
        events.clear(); lastSound.clear(); level = RiskLevel.NONE
        matcher = KeywordMatcher(settings.keywords)
    }

    @Synchronized
    fun onTranscript(text: String) {
        val now = SystemClock.elapsedRealtime()
        for ((kw, count) in matcher.match(text)) {
            events += Ev(now, kw.text, kw.weight.toDouble() * count)
        }
        evaluate(now)
    }

    @Synchronized
    fun onSound(name: String, weight: Int) {
        val now = SystemClock.elapsedRealtime()
        val last = lastSound[name]
        if (last != null && now - last < soundCooldownMs) return
        lastSound[name] = now
        events += Ev(now, "ses:$name", weight.toDouble())
        evaluate(now)
    }

    private fun evaluate(now: Long) {
        events.removeAll { now - it.at > windowMs }
        val byLabel = events.groupBy { it.label }
        var total = 0.0
        for ((_, list) in byLabel) {
            val s = list.sumOf { it.points * (1.0 - (now - it.at).toDouble() / windowMs) }
            total += minOf(s, perLabelCap)
        }
        val score = (total * settings.sensitivity.factor).toInt()
        val newLevel = when {
            score >= 85 -> RiskLevel.ALERT
            score >= 60 -> RiskLevel.WARN
            score >= 30 -> RiskLevel.WATCH
            else -> RiskLevel.NONE
        }
        if (newLevel.ordinal > level.ordinal) {
            level = newLevel
            onLevel(level, Snapshot(score, level, byLabel.keys.toList()))
        }
    }
}
