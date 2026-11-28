package fr.ozi.antispoil

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.service.quicksettings.TileService
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList

/** Réglages + boucliers, partagés entre l'écran, le service d'accessibilité et le filtre de notifications. */
object Store {
    private lateinit var prefs: SharedPreferences
    private lateinit var appContext: Context

    val shields = mutableStateOf<List<Shield>>(emptyList())
    val enabled = mutableStateOf(true)
    val wholeBlock = mutableStateOf(true)
    val filterNotifs = mutableStateOf(true)
    val excludedApps = mutableStateOf<Set<String>>(emptySet())
    val hidden = mutableStateOf<List<HiddenNotif>>(emptyList())

    // ---- Mode soirée ----
    val blockApps = mutableStateOf<Set<String>>(Soiree.DEFAULT_APPS)
    val slots = mutableStateOf<List<Slot>>(emptyList())
    val manualUntil = mutableStateOf(0L)
    val manualUntilSeen = mutableStateOf(false)
    val seenAt = mutableStateOf(0L)

    // ---- Lecture des vidéos (OCR) ----
    val ocrEnabled = mutableStateOf(true)

    /** Version compilée des boucliers actifs, lue par le service (thread de scan). */
    @Volatile
    var compiled: List<CompiledShield> = emptyList()
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Synchronized
    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        appContext = ctx.applicationContext
        prefs = appContext.getSharedPreferences("antispoil", Context.MODE_PRIVATE)

        val raw = prefs.getString("shields", null)
        shields.value = if (raw == null) Presets.defaultShields() else parseShields(raw)
        if (raw == null) saveShields()

        enabled.value = prefs.getBoolean("enabled", true)
        wholeBlock.value = prefs.getBoolean("wholeBlock", true)
        filterNotifs.value = prefs.getBoolean("filterNotifs", true)
        excludedApps.value = prefs.getStringSet("excluded", emptySet())?.toSet() ?: emptySet()
        hidden.value = parseHidden(prefs.getString("hidden", null))

        blockApps.value = prefs.getStringSet("blockApps", null)?.toSet() ?: Soiree.DEFAULT_APPS
        val rawSlots = prefs.getString("slots", null)
        slots.value = if (rawSlots == null) Soiree.defaultSlots() else parseSlots(rawSlots)
        manualUntil.value = prefs.getLong("manualUntil", 0L)
        manualUntilSeen.value = prefs.getBoolean("manualUntilSeen", false)
        seenAt.value = prefs.getLong("seenAt", 0L)
        ocrEnabled.value = prefs.getBoolean("ocrEnabled", true)
        recompile()
    }

    // ---------- Mode soirée ----------

    fun currentBlock(now: Long = System.currentTimeMillis()): BlockState? =
        Soiree.current(slots.value, manualUntil.value, manualUntilSeen.value, seenAt.value, now)

    /** Démarre le mode soirée maintenant. durationMs = null → jusqu'à « J'ai vu ». */
    fun startSoiree(durationMs: Long?) {
        val now = System.currentTimeMillis()
        manualUntil.value = now + (durationMs ?: Soiree.UNTIL_SEEN_MAX_MS)
        manualUntilSeen.value = durationMs == null
        prefs.edit()
            .putLong("manualUntil", manualUntil.value)
            .putBoolean("manualUntilSeen", manualUntilSeen.value)
            .apply()
        changed()
    }

    /** « J'ai vu » : termine le blocage en cours (manuel ou programmé). */
    fun markSeen() {
        seenAt.value = System.currentTimeMillis()
        manualUntil.value = 0L
        prefs.edit().putLong("seenAt", seenAt.value).putLong("manualUntil", 0L).apply()
        changed()
    }

    fun setBlockApp(pkg: String, on: Boolean) {
        val s = blockApps.value.toMutableSet()
        if (on) s.add(pkg) else s.remove(pkg)
        blockApps.value = s
        prefs.edit().putStringSet("blockApps", s).apply()
        changed()
    }

    fun upsertSlot(slot: Slot) {
        val list = slots.value.toMutableList()
        val i = list.indexOfFirst { it.id == slot.id }
        if (i >= 0) list[i] = slot else list.add(slot)
        slots.value = list
        saveSlots()
        changed()
    }

    fun deleteSlot(id: String) {
        slots.value = slots.value.filterNot { it.id == id }
        saveSlots()
        changed()
    }

    private fun saveSlots() {
        val arr = JSONArray()
        slots.value.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("slots", arr.toString()).apply()
    }

    private fun parseSlots(raw: String): List<Slot> = try {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            try {
                Slot.fromJson(arr.getJSONObject(i))
            } catch (_: Exception) {
                null
            }
        }
    } catch (_: Exception) {
        Soiree.defaultSlots()
    }

    fun setOcrEnabled(v: Boolean) {
        ocrEnabled.value = v
        prefs.edit().putBoolean("ocrEnabled", v).apply()
        changed()
    }

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun changed() {
        recompile()
        for (l in listeners) {
            try {
                l()
            } catch (_: Throwable) {
            }
        }
    }

    private fun recompile() {
        compiled = shields.value
            .filter { it.enabled }
            .map { CompiledShield(it) }
            .filter { it.usable }
    }

    // ---------- Réglages globaux ----------

    fun setEnabled(v: Boolean) {
        enabled.value = v
        prefs.edit().putBoolean("enabled", v).apply()
        changed()
        refreshTile()
    }

    fun setWholeBlock(v: Boolean) {
        wholeBlock.value = v
        prefs.edit().putBoolean("wholeBlock", v).apply()
        changed()
    }

    fun setFilterNotifs(v: Boolean) {
        filterNotifs.value = v
        prefs.edit().putBoolean("filterNotifs", v).apply()
        changed()
    }

    fun setExcluded(pkg: String, excluded: Boolean) {
        val s = excludedApps.value.toMutableSet()
        if (excluded) s.add(pkg) else s.remove(pkg)
        excludedApps.value = s
        prefs.edit().putStringSet("excluded", s).apply()
        changed()
    }

    // ---------- Boucliers ----------

    fun upsertShield(s: Shield) {
        val list = shields.value.toMutableList()
        val i = list.indexOfFirst { it.id == s.id }
        if (i >= 0) list[i] = s else list.add(s)
        shields.value = list
        saveShields()
        changed()
    }

    fun toggleShield(id: String, on: Boolean) {
        shields.value = shields.value.map { if (it.id == id) it.copy(enabled = on) else it }
        saveShields()
        changed()
    }

    fun deleteShield(id: String) {
        shields.value = shields.value.filterNot { it.id == id }
        saveShields()
        changed()
    }

    private fun saveShields() {
        val arr = JSONArray()
        shields.value.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("shields", arr.toString()).apply()
    }

    private fun parseShields(raw: String): List<Shield> = try {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            try {
                Shield.fromJson(arr.getJSONObject(i))
            } catch (_: Exception) {
                null
            }
        }
    } catch (_: Exception) {
        Presets.defaultShields()
    }

    // ---------- Notifications masquées ----------

    fun addHidden(n: HiddenNotif) {
        hidden.value = (listOf(n) + hidden.value).take(100)
        saveHidden()
    }

    fun clearHidden() {
        hidden.value = emptyList()
        saveHidden()
    }

    private fun saveHidden() {
        val arr = JSONArray()
        hidden.value.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("hidden", arr.toString()).apply()
    }

    private fun parseHidden(raw: String?): List<HiddenNotif> {
        if (raw == null) return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { HiddenNotif.fromJson(arr.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun refreshTile() {
        try {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, ShieldTileService::class.java),
            )
        } catch (_: Throwable) {
        }
    }
}
