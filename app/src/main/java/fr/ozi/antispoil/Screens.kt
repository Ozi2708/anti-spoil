@file:OptIn(ExperimentalMaterial3Api::class)

package fr.ozi.antispoil

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

// ======================================================================
// Accueil
// ======================================================================

@Composable
fun HomeScreen(tick: Int, open: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val a11yOn = remember(tick) { Perms.accessibilityEnabled(ctx) }
    val running = remember(tick) { ShieldAccessibilityService.instance != null }
    val notifOn = remember(tick) { Perms.notificationAccess(ctx) }
    val enabled by Store.enabled
    val shields by Store.shields
    val whole by Store.wholeBlock
    val filterNotifs by Store.filterNotifs
    val excluded by Store.excludedApps
    val hidden by Store.hidden
    val ocrOn by Store.ocrEnabled

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Anti-Spoil", fontWeight = FontWeight.Bold) })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { open(Screen.Catalog) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Ajouter") },
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = pad.calculateTopPadding() + 4.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "status") {
                StatusCard(
                    enabled = enabled,
                    serviceOn = a11yOn && running,
                    stuck = a11yOn && !running,
                    count = shields.count { it.enabled },
                )
            }
            if (!a11yOn || !running) {
                item(key = "setup") { SetupCard() }
            }
            if (a11yOn && filterNotifs && !notifOn) {
                item(key = "notif") { NotifCard() }
            }
            item(key = "soiree") { SoireeCard(open) }

            item(key = "t_shields") { SectionTitle("Mes boucliers") }
            if (shields.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "Aucun bouclier. Touche « Ajouter » pour choisir une émission ou un sport.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(shields, key = { it.id }) { s ->
                ShieldRow(
                    s = s,
                    onClick = { open(Screen.Edit(s.id)) },
                    onToggle = { Store.toggleShield(s.id, it) },
                )
            }
            item(key = "custom") {
                OutlinedButton(onClick = { open(Screen.Edit(null)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Créer un bouclier perso")
                }
            }

            item(key = "t_settings") { SectionTitle("Réglages") }
            item(key = "whole") {
                SettingSwitch(
                    title = "Masquer toute la publication",
                    sub = "Cache le post entier (image et miniature comprises), pas seulement la ligne de texte.",
                    checked = whole,
                    onChange = { Store.setWholeBlock(it) },
                )
            }
            item(key = "notifs") {
                SettingSwitch(
                    title = "Filtrer les notifications",
                    sub = "Retire les notifs qui spoilent. Tu peux les relire plus tard ci-dessous.",
                    checked = filterNotifs,
                    onChange = { Store.setFilterNotifs(it) },
                )
            }
            item(key = "ocr") {
                SettingSwitch(
                    title = "Lire le texte dans les vidéos",
                    sub = "Repère un logo comme « Star Academy » incrusté dans une vidéo (TikTok, Reels…) " +
                        "et la cache entièrement. Utilise un peu plus de batterie.",
                    checked = ocrOn,
                    onChange = { Store.setOcrEnabled(it) },
                )
            }
            item(key = "apps") {
                SettingLink(
                    title = "Applis ignorées",
                    sub = if (excluded.isEmpty()) "Aucune — le bouclier marche partout"
                    else "${excluded.size} appli(s) sans bouclier",
                    onClick = { open(Screen.Apps) },
                )
            }
            item(key = "hidden") {
                SettingLink(
                    title = "Notifications masquées",
                    sub = if (hidden.isEmpty()) "Aucune pour l'instant" else "${hidden.size} à relire quand tu veux",
                    onClick = { open(Screen.Hidden) },
                )
            }
            item(key = "diag") {
                SettingLink(
                    title = "Diagnostic",
                    sub = "Voir ce que le bouclier lit à l'écran, tester un cache",
                    onClick = { open(Screen.Diag) },
                )
            }
            item(key = "tip") {
                Text(
                    "Astuce : ajoute la tuile « Anti-Spoil » dans tes réglages rapides (volet du haut → crayon) " +
                        "pour couper ou remettre le bouclier en un geste, par exemple juste avant de regarder ton replay.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusCard(enabled: Boolean, serviceOn: Boolean, stuck: Boolean, count: Int) {
    val active = enabled && serviceOn
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (active) "🛡️" else "💤", fontSize = 36.sp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        stuck -> "Service arrêté"
                        !serviceOn -> "Service à activer"
                        enabled -> "Bouclier actif"
                        else -> "En pause"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    when {
                        stuck -> "Désactive puis réactive Anti-Spoil dans Accessibilité."
                        !serviceOn -> "Suis les étapes ci-dessous pour commencer."
                        enabled -> if (count > 1) "$count boucliers en marche" else "$count bouclier en marche"
                        else -> "Aucun spoil n'est caché pour l'instant."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = enabled, onCheckedChange = { Store.setEnabled(it) })
        }
    }
}

@Composable
private fun SetupCard() {
    val ctx = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Activer le bouclier", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Anti-Spoil lit le texte affiché à l'écran pour repérer les spoils et poser un cache par-dessus. " +
                    "Tout reste sur ton téléphone : rien n'est enregistré ni envoyé.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Step("1", "Ouvre l'accessibilité, va dans « Applis téléchargées » → Anti-Spoil, et active-le.")
            Button(onClick = { Perms.openAccessibility(ctx) }, modifier = Modifier.fillMaxWidth()) {
                Text("Ouvrir l'accessibilité")
            }
            Step(
                "2",
                "Interrupteur grisé (« paramètre restreint ») ? Ouvre les infos de l'appli → menu ⋮ en haut à droite " +
                    "→ « Autoriser les paramètres restreints », puis refais l'étape 1.",
            )
            OutlinedButton(onClick = { Perms.openAppDetails(ctx) }, modifier = Modifier.fillMaxWidth()) {
                Text("Ouvrir les infos de l'appli")
            }
        }
    }
}

@Composable
private fun NotifCard() {
    val ctx = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Bloquer aussi les notifs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Pour qu'une alerte de score ou d'élimination ne s'affiche pas, autorise Anti-Spoil à lire tes notifications. " +
                    "Même astuce « paramètres restreints » si c'est grisé.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { Perms.openNotificationAccess(ctx) }, modifier = Modifier.fillMaxWidth()) {
                Text("Autoriser l'accès aux notifications")
            }
        }
    }
}

@Composable
private fun Step(num: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text(num, color = MaterialTheme.colorScheme.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ShieldRow(s: Shield, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.emoji, fontSize = 28.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    (if (s.resultsOnly) "Résultats seulement · " else "Tout masquer · ") +
                        s.keywords.take(4).joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = s.enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, start = 4.dp),
    )
}

@Composable
private fun SettingSwitch(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onChange(!checked) }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
private fun SettingLink(title: String, sub: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
    }
}

// ======================================================================
// Création / modification d'un bouclier
// ======================================================================

@Composable
fun EditScreen(id: String?, onBack: () -> Unit) {
    val existing = remember(id) { Store.shields.value.firstOrNull { it.id == id } }
    val newId = remember { UUID.randomUUID().toString() }
    var emoji by remember { mutableStateOf(existing?.emoji ?: "🛡️") }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var keywords by remember { mutableStateOf(existing?.keywords?.joinToString("\n") ?: "") }
    var resultsOnly by remember { mutableStateOf(existing?.resultsOnly ?: false) }
    var spoil by remember {
        mutableStateOf(
            (existing?.spoilWords?.takeIf { it.isNotEmpty() } ?: Presets.DEFAULT_SPOIL_WORDS).joinToString("\n"),
        )
    }
    var test by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    val draft = Shield(
        id = existing?.id ?: newId,
        name = name.trim().ifEmpty { "Mon bouclier" },
        emoji = emoji.trim().ifEmpty { "🛡️" },
        category = existing?.category ?: Presets.PERSO,
        keywords = splitList(keywords),
        spoilWords = splitList(spoil),
        resultsOnly = resultsOnly,
        enabled = existing?.enabled ?: true,
        presetId = existing?.presetId,
    )
    val canSave = draft.keywords.isNotEmpty()
    val saveAndExit: () -> Unit = {
        if (canSave) Store.upsertShield(draft)
        onBack()
    }

    // Swipe retour = on enregistre et on revient.
    BackHandler { saveAndExit() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Nouveau bouclier" else "Modifier") },
                navigationIcon = { BackButton(saveAndExit) },
                actions = {
                    if (existing != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Supprimer")
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it.take(8) },
                    label = { Text("Icône") },
                    singleLine = true,
                    modifier = Modifier.width(88.dp),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nom") },
                    placeholder = { Text("ex. Ma série") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            OutlinedTextField(
                value = keywords,
                onValueChange = { keywords = it },
                label = { Text("Mots du sujet") },
                placeholder = { Text("Star Academy\nStar Ac\nprénom d'un candidat…") },
                supportingText = {
                    Text(
                        "Un par ligne. Majuscules, accents et # ne comptent pas. " +
                            "Finis par * pour un début de mot (ex. élimin* → éliminé, élimination…).",
                    )
                },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Quand masquer ?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            ModeOption(
                selected = !resultsOnly,
                title = "Tout masquer (le plus sûr)",
                sub = "Dès que le sujet est mentionné, même sans résultat.",
                onClick = { resultsOnly = false },
            )
            ModeOption(
                selected = resultsOnly,
                title = "Seulement les résultats",
                sub = "Si le sujet ET un mot de résultat (éliminé, gagne, 2-1…) apparaissent dans la même publication.",
                onClick = { resultsOnly = true },
            )

            if (resultsOnly) {
                OutlinedTextField(
                    value = spoil,
                    onValueChange = { spoil = it },
                    label = { Text("Mots de résultat") },
                    supportingText = { Text("Les scores du type 2-1 ou 6-4 sont repérés automatiquement.") },
                    minLines = 4,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider()

            Text("Tester", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = test,
                onValueChange = { test = it },
                label = { Text("Colle un titre ou un tweet") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (test.isNotBlank()) {
                val blocked = Matcher.check(test, listOf(CompiledShield(draft))) != null
                Text(
                    if (blocked) "✅ Serait masqué" else "❌ Passerait à travers",
                    fontWeight = FontWeight.SemiBold,
                    color = if (blocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = saveAndExit,
                enabled = canSave,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Text("Enregistrer")
            }
            if (!canSave) {
                Text(
                    "Ajoute au moins un mot du sujet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer « ${existing.name} » ?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    Store.deleteShield(existing.id)
                    onBack()
                }) { Text("Supprimer") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Annuler") }
            },
        )
    }
}

@Composable
private fun ModeOption(selected: Boolean, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ======================================================================
// Catalogue
// ======================================================================

@Composable
fun CatalogScreen(onBack: () -> Unit, onCustom: () -> Unit) {
    val shields by Store.shields
    val added = shields.mapNotNull { it.presetId }.toSet()

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Catalogue") }, navigationIcon = { BackButton(onBack) })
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
            item(key = "custom") {
                Card(
                    onClick = onCustom,
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("✏️", fontSize = 26.sp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Bouclier perso", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Tes propres mots : une série, un candidat, un joueur…",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text("›", fontSize = 24.sp)
                    }
                }
            }
            for (cat in listOf(Presets.TV, Presets.SPORT)) {
                item(key = "h_$cat") {
                    SectionTitle(if (cat == Presets.TV) "📺 Télé" else "🏟️ Sport")
                }
                items(Presets.all.filter { it.category == cat }, key = { it.id }) { p ->
                    PresetRow(p = p, isAdded = p.id in added, onAdd = { Store.upsertShield(p.toShield()) })
                }
            }
        }
    }
}

@Composable
private fun PresetRow(p: Preset, isAdded: Boolean, onAdd: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(p.emoji, fontSize = 26.sp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    p.keywords.take(4).joinToString(", "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (isAdded) {
                Text("Ajouté ✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            } else {
                FilledTonalButton(onClick = onAdd) { Text("Ajouter") }
            }
        }
    }
}

// ======================================================================
// Applis ignorées
// ======================================================================

private class AppEntry(val pkg: String, val label: String, val icon: ImageBitmap?)

private fun loadApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    @Suppress("DEPRECATION")
    val resolved = pm.queryIntentActivities(intent, 0)
    return resolved
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != ctx.packageName }
        .mapNotNull { pkg ->
            try {
                @Suppress("DEPRECATION")
                val info = pm.getApplicationInfo(pkg, 0)
                val label = pm.getApplicationLabel(info).toString()
                val icon = try {
                    pm.getApplicationIcon(info).toBitmap(96, 96).asImageBitmap()
                } catch (_: Throwable) {
                    null
                }
                AppEntry(pkg, label, icon)
            } catch (_: Exception) {
                null
            }
        }
        .sortedBy { it.label.lowercase() }
}

@Composable
fun AppsScreen(onBack: () -> Unit) {
    val excluded by Store.excludedApps
    AppPicker(
        title = "Applis ignorées",
        intro = "Le bouclier ne s'applique pas dans les applis cochées. Pratique pour l'appli où tu regardes " +
            "tes replays (TF1+, Canal+…), pour ne pas cacher l'épisode lui-même.",
        selected = excluded,
        selectedLabel = "Bouclier désactivé ici",
        onToggle = { p, on -> Store.setExcluded(p, on) },
        onBack = onBack,
    )
}

@Composable
fun BlockAppsScreen(onBack: () -> Unit) {
    val apps by Store.blockApps
    AppPicker(
        title = "Applis du mode soirée",
        intro = "Ces applis sont entièrement masquées pendant le mode soirée. C'est aussi là que la lecture des vidéos " +
            "repère les logos incrustés (ex. « Star Academy » dans une vidéo TikTok).",
        selected = apps,
        selectedLabel = "Masquée en mode soirée · vidéos lues",
        onToggle = { p, on -> Store.setBlockApp(p, on) },
        onBack = onBack,
    )
}

@Composable
private fun AppPicker(
    title: String,
    intro: String,
    selected: Set<String>,
    selectedLabel: String,
    onToggle: (String, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    // Les applis cochées à l'ouverture apparaissent en premier (l'ordre ne bouge pas quand on coche).
    val initial = remember { selected }
    val apps by produceState<List<AppEntry>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) {
            loadApps(ctx).sortedByDescending { it.pkg in initial }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(onBack) })
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize(),
        ) {
            Text(
                intro,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Rechercher une appli") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            val list = apps
            if (list == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val filtered = if (query.isBlank()) list else list.filter { it.label.contains(query, ignoreCase = true) }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding(),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 24.dp),
                ) {
                    items(filtered, key = { it.pkg }) { a ->
                        val isOn = a.pkg in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onToggle(a.pkg, !isOn) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val icon = a.icon
                            if (icon != null) {
                                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(40.dp))
                            } else {
                                Spacer(Modifier.size(40.dp))
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (isOn) {
                                    Text(selectedLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Checkbox(checked = isOn, onCheckedChange = { onToggle(a.pkg, it) })
                        }
                    }
                }
            }
        }
    }
}

// ======================================================================
// Notifications masquées
// ======================================================================

private fun HiddenNotif.uid(): String = "${time}_${pkg}_${title.hashCode()}_${text.hashCode()}"

@Composable
fun HiddenScreen(onBack: () -> Unit) {
    val hidden by Store.hidden
    var revealed by remember { mutableStateOf(setOf<String>()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notifs masquées") },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (hidden.isNotEmpty()) {
                        TextButton(onClick = { Store.clearHidden() }) { Text("Tout effacer") }
                    }
                },
            )
        },
    ) { pad ->
        if (hidden.isEmpty()) {
            Box(
                Modifier
                    .padding(pad)
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Aucune notification masquée pour l'instant.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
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
                items(hidden, key = { it.uid() }) { n ->
                    val shown = n.uid() in revealed
                    Card(
                        onClick = { revealed = revealed + n.uid() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${n.appLabel} · " + DateUtils.getRelativeTimeSpanString(
                                    n.time,
                                    System.currentTimeMillis(),
                                    DateUtils.MINUTE_IN_MILLIS,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(n.shieldName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            if (shown) {
                                if (n.title.isNotBlank()) {
                                    Text(n.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                }
                                if (n.text.isNotBlank()) {
                                    Text(n.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            } else {
                                Text(
                                    "Touche pour voir le contenu",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontStyle = FontStyle.Italic,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
