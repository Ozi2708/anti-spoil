package fr.ozi.antispoil

import org.json.JSONArray
import org.json.JSONObject

/** Un « bouclier » = un sujet à ne pas se faire spoiler (une émission, une équipe, un sport…). */
data class Shield(
    val id: String,
    val name: String,
    val emoji: String,
    val category: String,
    /** Mots qui désignent le sujet (« Star Academy », « PSG »…). */
    val keywords: List<String>,
    /** Mots de résultat, utilisés seulement en mode « Seulement les résultats ». */
    val spoilWords: List<String>,
    /** false = tout masquer dès que le sujet apparaît ; true = seulement si un mot de résultat apparaît aussi. */
    val resultsOnly: Boolean,
    val enabled: Boolean,
    val presetId: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("emoji", emoji)
        put("category", category)
        put("keywords", JSONArray(keywords))
        put("spoilWords", JSONArray(spoilWords))
        put("resultsOnly", resultsOnly)
        put("enabled", enabled)
        if (presetId != null) put("presetId", presetId)
    }

    companion object {
        fun fromJson(o: JSONObject): Shield = Shield(
            id = o.getString("id"),
            name = o.optString("name", "Bouclier"),
            emoji = o.optString("emoji", "🛡️"),
            category = o.optString("category", Presets.PERSO),
            keywords = o.optJSONArray("keywords").toStringList(),
            spoilWords = o.optJSONArray("spoilWords").toStringList(),
            resultsOnly = o.optBoolean("resultsOnly", false),
            enabled = o.optBoolean("enabled", true),
            presetId = if (o.has("presetId")) o.optString("presetId") else null,
        )
    }
}

/** Notification masquée, gardée pour pouvoir la lire plus tard. */
data class HiddenNotif(
    val time: Long,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val shieldName: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("time", time)
        put("pkg", pkg)
        put("appLabel", appLabel)
        put("title", title)
        put("text", text)
        put("shieldName", shieldName)
    }

    companion object {
        fun fromJson(o: JSONObject): HiddenNotif = HiddenNotif(
            time = o.optLong("time"),
            pkg = o.optString("pkg"),
            appLabel = o.optString("appLabel"),
            title = o.optString("title"),
            text = o.optString("text"),
            shieldName = o.optString("shieldName"),
        )
    }
}

fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = optString(i)
        if (s.isNotBlank()) out.add(s)
    }
    return out
}

/** Découpe une saisie (une entrée par ligne ou séparée par des virgules). */
fun splitList(raw: String): List<String> =
    raw.split('\n', ',', ';')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
