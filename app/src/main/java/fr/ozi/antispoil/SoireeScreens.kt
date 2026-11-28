@file:OptIn(ExperimentalMaterial3Api::class)

package fr.ozi.antispoil

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.UUID

// ======================================================================
// Carte « Mode soirée » de l'accueil
// ======================================================================

@Composable
fun SoireeCard(open: (Screen) -> Unit) {
    val manualUntil by Store.manualUntil
    val manualUntilSeen by Store.manualUntilSeen
    val seenAt by Store.seenAt
    val slots by Store.slots
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tick++
        }
    }
    val state = remember(manualUntil, manualUntilSeen, seenAt, slots, tick) { Store.currentBlock() }
    val active = state != null
    val programmed = slots.filter { it.enabled }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🌙", fontSize = 26.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (active) "Mode soirée actif" else "Mode soirée",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (state != null) "${state.name} · applis masquées ${Soiree.untilText(state)}"
                        else "Masque entièrement TikTok, Insta, X… le temps que tu voies l'émission.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (active) {
                Button(onClick = { Store.markSeen() }, modifier = Modifier.fillMaxWidth()) {
                    Text("J'ai vu l'émission ✓")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { Store.startSoiree(3600_000L) },
                        modifier = Modifier.weight(1f),
                    ) { Text("1 h") }
                    FilledTonalButton(
                        onClick = { Store.startSoiree(3 * 3600_000L) },
                        modifier = Modifier.weight(1f),
                    ) { Text("3 h") }
                }
                FilledTonalButton(onClick = { Store.startSoiree(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Jusqu'à « J'ai vu »")
                }
            }

            Text(
                if (programmed.isEmpty()) "Aucun créneau programmé."
                else "Programmé : " + programmed.joinToString(" · ") { it.name + " (" + Soiree.describe(it) + ")" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                TextButton(onClick = { open(Screen.Schedule) }) { Text("Programmer") }
                TextButton(onClick = { open(Screen.BlockApps) }) { Text("Applis masquées") }
            }
        }
    }
}

// ======================================================================
// Écran « Programmer »
// ======================================================================

@Composable
fun ScheduleScreen(onBack: () -> Unit) {
    val slots by Store.slots

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Programmer") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    Store.upsertSlot(
                        Slot(
                            id = UUID.randomUUID().toString(),
                            name = "Créneau",
                            days = setOf(6),
                            startMin = 21 * 60,
                            endMin = 60,
                            untilSeen = true,
                            enabled = true,
                        ),
                    )
                },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Créneau") },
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
            item(key = "intro") {
                Text(
                    "Pendant un créneau, les applis du mode soirée sont entièrement masquées. " +
                        "Avec « Jusqu'à J'ai vu », le blocage continue après l'émission, jusqu'à ce que tu " +
                        "l'aies regardée en replay (48 h maximum).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (slots.isEmpty()) {
                item(key = "empty") {
                    Text("Aucun créneau. Touche « Créneau » pour en ajouter un.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(slots, key = { it.id }) { s -> SlotCard(s) }
        }
    }
}

private fun pickTime(ctx: Context, min: Int, onPicked: (Int) -> Unit) {
    TimePickerDialog(ctx, { _, h, m -> onPicked(h * 60 + m) }, min / 60, min % 60, true).show()
}

@Composable
private fun SlotCard(s: Slot) {
    val ctx = LocalContext.current
    var name by remember(s.id) { mutableStateOf(s.name) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        Store.upsertSlot(s.copy(name = it.ifBlank { "Créneau" }))
                    },
                    label = { Text("Nom") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Switch(checked = s.enabled, onCheckedChange = { Store.upsertSlot(s.copy(enabled = it)) })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (day in 1..7) {
                    val sel = day in s.days
                    FilterChip(
                        selected = sel,
                        onClick = { Store.upsertSlot(s.copy(days = if (sel) s.days - day else s.days + day)) },
                        label = { Text(Soiree.DAY_LETTERS[day - 1]) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Début", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { pickTime(ctx, s.startMin) { Store.upsertSlot(s.copy(startMin = it)) } }) {
                    Text(Soiree.hhmm(s.startMin))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Jusqu'à « J'ai vu »", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Sinon, fin à une heure fixe",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = s.untilSeen, onCheckedChange = { Store.upsertSlot(s.copy(untilSeen = it)) })
            }
            if (!s.untilSeen) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Fin", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { pickTime(ctx, s.endMin) { Store.upsertSlot(s.copy(endMin = it)) } }) {
                        Text(Soiree.hhmm(s.endMin))
                    }
                }
            }
            TextButton(onClick = { Store.deleteSlot(s.id) }) {
                Text("Supprimer ce créneau", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
