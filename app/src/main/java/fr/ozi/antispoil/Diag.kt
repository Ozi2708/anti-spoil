package fr.ozi.antispoil

import java.util.concurrent.ConcurrentHashMap

/** Infos de diagnostic, remplies par le service et affichées dans l'écran « Diagnostic ». */
object Diag {
    data class WinInfo(
        val pkg: String,
        val type: Int,
        val layer: Int,
        val bounds: String,
        val note: String,
    )

    data class AppScan(
        val pkg: String,
        val time: Long,
        val nodes: Int,
        val texts: Int,
        val hits: Int,
        val hiddenByWindow: Int,
        val samples: List<String>,
    )

    @Volatile var connectedAt = 0L
    @Volatile var lastScanAt = 0L
    @Volatile var scans = 0L
    @Volatile var events = 0L
    @Volatile var lastError: String? = null
    @Volatile var coversShown = 0
    @Volatile var lastWindows: List<WinInfo> = emptyList()

    // Lecture des vidéos
    @Volatile var ocrRuns = 0L
    @Volatile var lastOcrAt = 0L
    @Volatile var lastOcrText: String? = null
    @Volatile var lastOcrMatch: String? = null
    @Volatile var ocrError: String? = null
    val apps = ConcurrentHashMap<String, AppScan>()

    fun typeName(t: Int): String = when (t) {
        1 -> "appli"
        2 -> "clavier"
        3 -> "système"
        4 -> "cache"
        5 -> "séparateur"
        6 -> "loupe"
        else -> "type $t"
    }

    fun record(scan: AppScan) {
        apps[scan.pkg] = scan
        if (apps.size > 10) {
            apps.values.minByOrNull { it.time }?.let { apps.remove(it.pkg) }
        }
    }
}
