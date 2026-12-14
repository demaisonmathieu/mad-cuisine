package com.mathieu.madcuisine.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.HouseholdState
import com.mathieu.madcuisine.data.Meal
import com.mathieu.madcuisine.data.PlannedMeal
import com.mathieu.madcuisine.data.WeekPlan
import com.mathieu.madcuisine.planner.WeekPlanner

@Composable
fun WeekScreen(vm: AppViewModel, openRecipes: () -> Unit, openCook: () -> Unit, openHousehold: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val monday by vm.monday.collectAsStateWithLifecycle()
    val week = vm.week(s, monday)
    var sheetSlot by remember { mutableStateOf<Int?>(null) }
    var confirmRegen by remember { mutableStateOf(false) }
    var askAi by remember { mutableStateOf(false) }
    val aiBusy by vm.aiBusy.collectAsStateWithLifecycle()
    val aiReport by vm.aiReport.collectAsStateWithLifecycle()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader("Menu de la semaine", eyebrow = Fmt.week(monday)) {
                Row {
                    IconButton(onClick = { vm.shiftWeek(-1) }) { Icon(Icons.Filled.ChevronLeft, "Semaine précédente") }
                    IconButton(onClick = { vm.shiftWeek(1) }) { Icon(Icons.Filled.ChevronRight, "Semaine suivante") }
                }
            }
        }
        if (s.members.isEmpty()) {
            item {
                NightCard(highlight = true, onClick = openHousehold) {
                    Text("Commence par le foyer", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Ajoute les personnes qui mangent à la maison : régime, allergies, goûts et présences aux repas. " +
                            "Le menu est calculé pour tout le monde.",
                        color = Night.Muted,
                    )
                    Button(onClick = openHousehold) { Text("Ajouter les membres") }
                }
            }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { if (week.meals.isEmpty()) vm.generateWeek() else confirmRegen = true }) {
                        Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (week.meals.isEmpty()) "Générer la semaine" else "Régénérer")
                    }
                    OutlinedButton(onClick = openRecipes) {
                        Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Recettes")
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(enabled = aiBusy == null, onClick = { askAi = true }) {
                        Icon(Icons.Filled.Psychology, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Semaine par l'IA")
                    }
                    aiBusy?.let {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Night.Soft)
                        }
                    }
                    aiReport?.let { report ->
                        NightCard {
                            Row(verticalAlignment = Alignment.Top) {
                                Text(report, style = MaterialTheme.typography.bodySmall, color = Night.Soft, modifier = Modifier.weight(1f))
                                TextButton(onClick = { vm.aiReport.value = null }) { Text("OK") }
                            }
                        }
                    }
                }
            }
            if (week.meals.isNotEmpty()) item { WeekSummary(s, week, openCook) }
            items(7) { day -> DayCard(vm, s, week, day) { sheetSlot = it } }
        }
    }

    if (askAi) {
        AiWeekDialog(
            hasKey = vm.hasAi,
            replacing = week.meals.any { !it.locked },
            onGenerate = { wish -> askAi = false; vm.generateWeekAi(wish) },
            openHousehold = { askAi = false; openHousehold() },
            onDismiss = { askAi = false },
        )
    }
    sheetSlot?.let { slot -> MealSheet(vm, slot, onDismiss = { sheetSlot = null }) }
    if (confirmRegen) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRegen = false },
            title = { Text("Régénérer la semaine ?") },
            text = { Text("Les repas verrouillés (cadenas) sont gardés ; tous les autres sont recalculés.") },
            confirmButton = { TextButton(onClick = { vm.generateWeek(); confirmRegen = false }) { Text("Régénérer") } },
            dismissButton = { TextButton(onClick = { confirmRegen = false }) { Text("Annuler") } },
        )
    }
}

/** Temps en cuisine de la semaine, restes, séance de batch. */
@Composable
private fun WeekSummary(s: HouseholdState, week: WeekPlan, openCook: () -> Unit) {
    val cooked = week.meals.filter { !it.isLeftover && it.recipeId != null }
    val leftovers = week.meals.count { it.isLeftover }
    val total = week.meals.sumOf { it.cookMin } + (week.batch?.steps?.sumOf { it.activeMin } ?: 0)
    NightCard {
        Eyebrow("Bilan")
        SummaryRow(
            listOf(
                "${cooked.size}" to "repas cuisinés",
                "$leftovers" to "restes",
                Fmt.minutes(total) to "en cuisine",
            ),
        )
        week.batch?.let { b ->
            NightCard(highlight = true, onClick = openCook) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Kitchen, null, tint = Night.Accent)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Batch cooking · ${Fmt.batchDay(week.monday, b.day)}", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${Fmt.minutes(b.durationMin)} · " + b.steps.joinToString(", ") { it.name.lowercase() },
                            style = MaterialTheme.typography.bodySmall,
                            color = Night.Soft,
                        )
                    }
                }
            }
        }
        if (s.settings.cookDouble && leftovers == 0) {
            Text("Aucun dîner ne se garde pour le lendemain cette semaine.", style = MaterialTheme.typography.bodySmall, color = Night.Muted)
        }
    }
}

@Composable
fun SummaryRow(values: List<Pair<String, String>>) {
    Row(Modifier.fillMaxWidth()) {
        values.forEach { (v, label) ->
            Column(Modifier.weight(1f)) {
                Text(v, style = MaterialTheme.typography.titleLarge)
                Text(label, style = MaterialTheme.typography.bodySmall, color = Night.Muted)
            }
        }
    }
}

@Composable
private fun DayCard(vm: AppViewModel, s: HouseholdState, week: WeekPlan, day: Int, onOpen: (Int) -> Unit) {
    val today = week.monday + day == java.time.LocalDate.now().toEpochDay()
    NightCard(highlight = today) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.day(week.monday, day), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Pill("≤ ${WeekPlanner.maxMin(s.settings, day)} min")
        }
        Meal.entries.forEach { meal ->
            val slot = day * 2 + meal.ordinal
            MealRow(vm, s, week.meals.firstOrNull { it.slot == slot }, meal, week, slot) { onOpen(slot) }
        }
    }
}

@Composable
private fun MealRow(vm: AppViewModel, s: HouseholdState, m: PlannedMeal?, meal: Meal, week: WeekPlan, slot: Int, onClick: () -> Unit) {
    val recipe = m?.recipeId?.let { id -> vm.book(s).recipes.firstOrNull { it.id == id } }
    val present = WeekPlanner.attendees(s.members, week, slot)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(meal.label, color = Night.Muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(44.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    present.isEmpty() && m == null -> "Personne à la maison"
                    recipe != null -> recipe.name
                    m != null -> "À choisir"
                    else -> "—"
                },
                fontWeight = if (recipe != null) FontWeight.Medium else FontWeight.Normal,
                color = if (recipe != null) Night.Text else Night.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val names = (m?.attendees ?: present).mapNotNull { id -> s.members.firstOrNull { it.id == id }?.name }
            if (names.isNotEmpty() && names.size < s.members.size) {
                Text(names.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Night.Muted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (m?.locked == true) Icon(Icons.Filled.Lock, "Verrouillé", tint = Night.Muted, modifier = Modifier.size(16.dp))
            when {
                m == null || recipe == null -> Unit
                m.isLeftover -> Pill("Restes", Night.Good, Night.GoodContainer)
                else -> {
                    if (m.usesBases.isNotEmpty()) Pill("Batch", Night.AccentText, Night.AccentContainer)
                    if (m.leftoverFor.isNotEmpty()) Pill("×2", Night.Good, Night.GoodContainer)
                    Pill(Fmt.minutes(m.cookMin))
                }
            }
        }
    }
}

@Composable
private fun AiWeekDialog(hasKey: Boolean, replacing: Boolean, onGenerate: (String) -> Unit, openHousehold: () -> Unit, onDismiss: () -> Unit) {
    var wish by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Semaine par l'IA") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasKey) {
                    Text("Ajoute d'abord ta clé d'API dans Foyer › IA.", color = Night.AccentText)
                } else {
                    Text(
                        "L'IA choisit les recettes de la semaine (et en invente quelques-unes si besoin) selon les goûts et la demande ; " +
                            "l'appli vérifie ensuite allergies, équipement et temps, et calcule restes, batch, portions et courses.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Night.Soft,
                    )
                    androidx.compose.material3.OutlinedTextField(
                        wish,
                        { wish = it },
                        label = { Text("Envie pour cette semaine (facultatif)") },
                        placeholder = { Text("Plus de poisson, cuisine du monde, rien de lourd…") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (replacing) Text("Les repas non verrouillés seront remplacés.", style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                }
            }
        },
        confirmButton = {
            if (hasKey) TextButton(onClick = { onGenerate(wish) }) { Text("Générer") } else TextButton(onClick = openHousehold) { Text("Aller dans Foyer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
