@file:OptIn(ExperimentalMaterial3Api::class)

package fr.ozi.antispoil

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private fun ago(t: Long, now: Long): String {
    if (t <= 0L) return "jamais"
    val s = ((now - t) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "il y a $s s"
        s < 3600 -> "il y a ${s / 60} min"
        else -> "il y a ${s / 3600} h"
    }
}

private fun appLabel(ctx: Context, pkg: String): String = try {
    val pm = ctx.packageManager
    @Suppress("DEPRECATION")
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
} catch (_: Exception) {
    pkg
}

private fun buildReport(ctx: Context, withTexts: Boolean): String {
    val now = System.currentTimeMillis()
    val sb = StringBuilder()
    sb.append("Anti-Spoil — diagnostic\n")
    sb.append("Service activé dans les réglages : ").append(if (Perms.accessibilityEnabled(ctx)) "oui" else "non").append('\n')
    sb.append("Service en marche : ").append(if (ShieldAccessibilityService.instance != null) "oui" else "non").append('\n')
    sb.append("Bouclier : ").append(if (Store.enabled.value) "actif" else "en pause")
        .append(" · boucliers actifs : ").append(Store.compiled.size).append('\n')
    sb.append("Événements reçus : ").append(Diag.events).append(" · analyses : ").append(Diag.scans)
        .append(" (dernière ").append(ago(Diag.lastScanAt, now)).append(")\n")
    sb.append("Caches affichés : ").append(Diag.coversShown).append('\n')
    sb.append("Mode soirée : ").append(if (Store.currentBlock(now) != null) "actif" else "inactif").append('\n')
    sb.append("Lecture des vidéos : ").append(if (Store.ocrEnabled.value) "activée" else "désactivée")
        .append(" · images lues : ").append(Diag.ocrRuns).append(" (dernière ").append(ago(Diag.lastOcrAt, now)).append(")")
        .append(" · dernier sujet : ").append(Diag.lastOcrMatch ?: "aucun").append('\n')
    if (withTexts) Diag.lastOcrText?.let { sb.append("Texte lu dans l'image : « ").append(it).append(" »\n") }
    Diag.ocrError?.let { sb.append("Erreur lecture vidéo : ").append(it).append('\n') }
    Diag.lastError?.let { sb.append("Erreur : ").append(it).append('\n') }
    sb.append("\nFenêtres (dernière analyse) :\n")
    Diag.lastWindows.forEach {
        sb.append("- ").append(it.pkg).append(" [").append(Diag.typeName(it.type)).append(", couche ")
            .append(it.layer).append("] ").append(it.bounds).append(" → ").append(it.note).append('\n')
    }
    sb.append("\nApplis analysées :\n")
    Diag.apps.values.sortedByDescending { it.time }.forEach { a ->
        sb.append("- ").append(appLabel(ctx, a.pkg)).append(" (").append(ago(a.time, now)).append(") : ")
            .append(a.nodes).append(" éléments, ").append(a.texts).append(" textes, ")
            .append(a.hits).append(" spoil(s)")
        if (a.hiddenByWindow > 0) sb.append(", ").append(a.hiddenByWindow).append(" sous une autre fenêtre")
        sb.append('\n')
        if (withTexts) a.samples.forEach { sb.append("    « ").append(it).append(" »\n") }
    }
    return sb.toString()
}

@Composable
fun DiagScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var showTexts by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }

    // Relu à chaque seconde
    val now = remember(tick) { System.currentTimeMillis() }
    val enabledInSettings = remember(tick) { Perms.accessibilityEnabled(ctx) }
    val running = remember(tick) { ShieldAccessibilityService.instance != null }
    val apps = remember(tick) { Diag.apps.values.sortedByDescending { it.time } }
    val windows = remember(tick) { Diag.lastWindows }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Diagnostic") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = pad.calculateTopPadding() + 4.dp,
                bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "state") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DiagLine("Activé dans Accessibilité", if (enabledInSettings) "✅ oui" else "❌ non")
                        DiagLine("Service en marche", if (running) "✅ oui" else "❌ non")
                        DiagLine("Bouclier", if (Store.enabled.value) "actif" else "en pause")
                        DiagLine("Boucliers actifs", Store.compiled.size.toString())
                        DiagLine("Événements reçus", Diag.events.toString())
                        DiagLine("Analyses d'écran", "${Diag.scans} (${ago(Diag.lastScanAt, now)})")
                        DiagLine("Caches affichés", Diag.coversShown.toString())
                        DiagLine("Mode soirée", if (Store.currentBlock(now) != null) "actif" else "inactif")
                        DiagLine("Lecture des vidéos", if (Store.ocrEnabled.value) "activée" else "désactivée")
                        DiagLine("Images lues", "${Diag.ocrRuns} (${ago(Diag.lastOcrAt, now)})")
                        DiagLine("Dernier sujet vu en vidéo", Diag.lastOcrMatch ?: "aucun")
                        if (showTexts) {
                            Diag.lastOcrText?.let {
                                Text("Texte lu dans l'image : « $it »", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Diag.ocrError?.let {
                            Text("Lecture vidéo : $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Diag.lastError?.let {
                            Text("Erreur : $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item(key = "actions") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val s = ShieldAccessibilityService.instance
                            if (s == null) {
                                Toast.makeText(ctx, "Le service n'est pas en marche", Toast.LENGTH_SHORT).show()
                            } else {
                                s.showTestCover()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Tester l'affichage d'un cache") }
                    OutlinedButton(
                        onClick = {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Diagnostic Anti-Spoil", buildReport(ctx, showTexts)))
                            Toast.makeText(ctx, "Rapport copié", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Copier le rapport") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Montrer les textes lus (peut spoiler)",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = showTexts, onCheckedChange = { showTexts = it })
                    }
                }
            }
            item(key = "t_apps") {
                Text(
                    "Applis analysées",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (apps.isEmpty()) {
                item(key = "noapps") {
                    Text(
                        "Rien pour l'instant. Ouvre Instagram ou TikTok quelques secondes, puis reviens ici.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(apps, key = { it.pkg }) { a ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(appLabel(ctx, a.pkg), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${ago(a.time, now)} · ${a.nodes} éléments · ${a.texts} textes · ${a.hits} spoil(s)" +
                                if (a.hiddenByWindow > 0) " · ${a.hiddenByWindow} sous une autre fenêtre" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (showTexts) {
                            a.samples.forEach {
                                Text("« $it »", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            item(key = "t_win") {
                Text(
                    "Fenêtres à l'écran (dernière analyse)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(windows.size) { i ->
                val w = windows[i]
                Text(
                    "${w.pkg} [${Diag.typeName(w.type)}, couche ${w.layer}] ${w.bounds}\n→ ${w.note}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun DiagLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}
