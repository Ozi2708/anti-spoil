package fr.ozi.antispoil

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Créneau du mode soirée : pendant ce créneau, les applis choisies sont entièrement masquées.
 * days : 1 = lundi … 7 = dimanche. Minutes depuis minuit.
 */
data class Slot(
    val id: String,
    val name: String,
    val days: Set<Int>,
    val startMin: Int,
    val endMin: Int,
    /** true = dure jusqu'à ce qu'on touche « J'ai vu » (48 h max). */
    val untilSeen: Boolean,
    val enabled: Boolean,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("days", JSONArray(days.toList()))
        put("startMin", startMin)
        put("endMin", endMin)
        put("untilSeen", untilSeen)
        put("enabled", enabled)
    }

    companion object {
        fun fromJson(o: JSONObject): Slot {
            val arr = o.optJSONArray("days")
            val days = HashSet<Int>()
            if (arr != null) for (i in 0 until arr.length()) days.add(arr.optInt(i))
            return Slot(
                id = o.getString("id"),
                name = o.optString("name", "Créneau"),
                days = days,
                startMin = o.optInt("startMin", 21 * 60),
                endMin = o.optInt("endMin", 60),
                untilSeen = o.optBoolean("untilSeen", true),
                enabled = o.optBoolean("enabled", false),
            )
        }
    }
}

/** État courant du mode soirée. until = fin prévue (ms), null si « jusqu'à J'ai vu ». */
data class BlockState(val name: String, val until: Long?)

object Soiree {
    const val UNTIL_SEEN_MAX_MS = 48L * 3600 * 1000

    /** Applis masquées par défaut pendant le mode soirée (et lues par l'OCR vidéo). */
    val DEFAULT_APPS = setOf(
        "com.zhiliaoapp.musically", // TikTok
        "com.ss.android.ugc.trill", // TikTok (autres régions)
        "com.instagram.android",
        "com.instagram.barcelona", // Threads
        "com.twitter.android", // X
        "com.google.android.youtube",
        "com.facebook.katana",
        "com.snapchat.android",
        "com.reddit.frontpage",
    )

    val DAY_LETTERS = listOf("L", "M", "M", "J", "V", "S", "D")
    val DAY_NAMES = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

    fun defaultSlots(): List<Slot> = listOf(
        Slot(
            id = "prime-starac",
            name = "Prime Star Academy",
            days = setOf(6),
            startMin = 21 * 60,
            endMin = 60,
            untilSeen = true,
            enabled = false,
        ),
    )

    private val zone: ZoneId get() = ZoneId.systemDefault()

    /** Dernier début (ms) de ce créneau, au plus tard maintenant. */
    private fun lastStart(slot: Slot, now: Long): Long? {
        if (slot.days.isEmpty()) return null
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        for (back in 0..7) {
            val date: LocalDate = today.minusDays(back.toLong())
            if (date.dayOfWeek.value !in slot.days) continue
            val start = date.atStartOfDay(zone).plusMinutes(slot.startMin.toLong()).toInstant().toEpochMilli()
            if (start <= now) return start
        }
        return null
    }

    private fun durationMs(slot: Slot): Long {
        var d = (slot.endMin - slot.startMin) % (24 * 60)
        if (d <= 0) d += 24 * 60
        return d * 60_000L
    }

    fun current(
        slots: List<Slot>,
        manualUntil: Long,
        manualUntilSeen: Boolean,
        seenAt: Long,
        now: Long = System.currentTimeMillis(),
    ): BlockState? {
        if (manualUntil > now) {
            return BlockState("Mode soirée", if (manualUntilSeen) null else manualUntil)
        }
        for (s in slots) {
            if (!s.enabled) continue
            val start = lastStart(s, now) ?: continue
            if (seenAt >= start) continue
            val end = start + if (s.untilSeen) UNTIL_SEEN_MAX_MS else durationMs(s)
            if (now < end) return BlockState(s.name, if (s.untilSeen) null else end)
        }
        return null
    }

    fun hhmm(min: Int): String = String.format(Locale.FRANCE, "%02d:%02d", min / 60, min % 60)

    fun untilText(state: BlockState): String =
        if (state.until == null) "jusqu'à ce que tu touches « J'ai vu »"
        else "jusqu'à " + DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(state.until).atZone(zone))

    fun describe(slot: Slot): String {
        val days = (1..7).filter { it in slot.days }.joinToString(", ") { DAY_NAMES[it - 1] }
        val end = if (slot.untilSeen) "jusqu'à « J'ai vu »" else "→ " + hhmm(slot.endMin)
        return (if (days.isEmpty()) "aucun jour" else days) + " · " + hhmm(slot.startMin) + " " + end
    }
}
