package com.mathieu.madcuisine.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.Appliance
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.planner.PortionSplitter
import com.mathieu.madcuisine.update.UpdateState
import com.mathieu.madcuisine.update.Updater
import kotlin.math.roundToInt

@Composable
fun HouseholdScreen(vm: AppViewModel, openRecipes: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Member?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("Foyer", eyebrow = "${s.members.size} personne${if (s.members.size > 1) "s" else ""}") }
        items(s.members, key = { it.id }) { m ->
            NightCard(onClick = { editing = m }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name, style = MaterialTheme.typography.titleMedium)
                        Text(memberSummary(m), style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                    }
                    Text("${PortionSplitter.dailyKcal(m)} kcal/j", color = Night.Soft)
                }
            }
        }
        item {
            Button(onClick = { editing = Member(vm.newMemberId(), "") }) {
                Icon(Icons.Filled.PersonAdd, null)
                Text("  Ajouter une personne")
            }
        }
        item { SettingsCard(vm) }
        item { EquipmentCard(vm) }
        item {
            OutlinedButton(onClick = openRecipes, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, null)
                Text("  Recettes (${vm.book(s).recipes.size})")
            }
        }
        item { UpdateCard(vm) }
    }

    editing?.let { m ->
        MemberEditor(
            vm = vm,
            initial = m,
            isNew = s.members.none { it.id == m.id },
            onSave = { vm.saveMember(it); editing = null },
            onDelete = { vm.deleteMember(m.id); editing = null },
            onDismiss = { editing = null },
        )
    }
}

private fun memberSummary(m: Member): String = buildList {
    add("${m.age} ans")
    add(m.diet.label.lowercase())
    if (m.avoid.isNotEmpty()) add("sans " + m.avoid.joinToString(", ") { it.label.lowercase() })
    val meals = m.presence.count { it }
    if (meals < 14) add("$meals repas sur 14")
}.joinToString(" · ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsCard(vm: AppViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val st = s.settings
    NightCard {
        Eyebrow("Temps en cuisine")
        LabeledSlider("Par repas en semaine", st.maxMinWeekday, 10..60, 5) { v -> vm.updateSettings { it.copy(maxMinWeekday = v) } }
        LabeledSlider("Par repas le week-end", st.maxMinWeekend, 15..90, 5) { v -> vm.updateSettings { it.copy(maxMinWeekend = v) } }
        SwitchRow("Dîner en double", "Une part de plus pour le déjeuner du lendemain", st.cookDouble) { on ->
            vm.updateSettings { it.copy(cookDouble = on) }
        }
        SwitchRow("Batch cooking", "Une séance pour préparer les bases de la semaine", st.batchEnabled) { on ->
            vm.updateSettings { it.copy(batchEnabled = on) }
        }
        if (st.batchEnabled) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(-1 to "Dimanche (veille)", 0 to "Lundi", 2 to "Mercredi", 5 to "Samedi").forEach { (d, label) ->
                    FilterChip(selected = st.batchDay == d, onClick = { vm.updateSettings { it.copy(batchDay = d) } }, label = { Text(label) })
                }
            }
            LabeledSlider("Durée maximale de la séance", st.batchMaxMin, 30..180, 15) { v -> vm.updateSettings { it.copy(batchMaxMin = v) } }
        }
        Text(
            "Les changements s'appliquent à la prochaine génération du menu.",
            style = MaterialTheme.typography.bodySmall,
            color = Night.Muted,
        )
    }
}

/** Équipement de la cuisine : les recettes qui demandent un appareil absent ne sont pas proposées. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EquipmentCard(vm: AppViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val st = s.settings
    val book = vm.book(s)
    val possible = book.recipes.count { st.canMake(it.needs) }
    NightCard {
        Eyebrow("Équipement")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Appliance.entries.forEach { a ->
                FilterChip(
                    selected = a in st.appliances,
                    onClick = { vm.updateSettings { it.copy(appliances = if (a in it.appliances) it.appliances - a else it.appliances + a) } },
                    label = { Text(a.label) },
                )
            }
        }
        LabeledSlider("Feux (plaques)", st.burners, 1..6, 1, suffix = "") { v -> vm.updateSettings { it.copy(burners = v) } }
        if (Appliance.OVEN in st.appliances) {
            LabeledSlider("Plats en même temps au four", st.ovenDishes, 1..4, 1, suffix = "") { v -> vm.updateSettings { it.copy(ovenDishes = v) } }
        }
        Text(
            "$possible recettes sur ${book.recipes.size} réalisables avec cet équipement. Le robot cuiseur, l'autocuiseur " +
                "ou la mijoteuse raccourcissent le temps en cuisine de certaines recettes ; le nombre de feux et la place au four " +
                "règlent la séance de batch.",
            style = MaterialTheme.typography.bodySmall,
            color = Night.Muted,
        )
    }
}

@Composable
fun LabeledSlider(label: String, value: Int, range: IntRange, step: Int, suffix: String = " min", onChange: (Int) -> Unit) {
    Column {
        Row {
            Text(label, modifier = Modifier.weight(1f))
            Text("$value$suffix", fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange((it / step).roundToInt() * step) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / step - 1,
        )
    }
}

@Composable
fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Night.Muted) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun UpdateCard(vm: AppViewModel) {
    val update by vm.update.collectAsStateWithLifecycle()
    NightCard {
        Eyebrow("Mise à jour")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("MAD Cuisine ${Updater.currentVersionName}", fontWeight = FontWeight.SemiBold)
                Text(
                    when (val u = update) {
                        UpdateState.Checking -> "Recherche de mise à jour…"
                        UpdateState.UpToDate -> "À jour"
                        is UpdateState.Available -> "Version ${u.info.versionName} disponible"
                        is UpdateState.Downloading -> "Téléchargement… ${(u.progress * 100).toInt()} %"
                        is UpdateState.ReadyToInstall -> "Version ${u.info.versionName} prête à installer"
                        is UpdateState.Error -> "Erreur : ${u.message}"
                        UpdateState.Idle -> "Appuie sur Vérifier pour chercher une nouvelle version"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Night.Muted,
                )
            }
            when (update) {
                is UpdateState.Available, is UpdateState.ReadyToInstall -> Button(onClick = { vm.downloadAndInstall() }) { Text("Installer") }
                is UpdateState.Downloading, UpdateState.Checking -> Unit
                else -> OutlinedButton(onClick = { vm.checkForUpdate() }) { Text("Vérifier") }
            }
        }
        (update as? UpdateState.Downloading)?.let { d ->
            LinearProgressIndicator(progress = { d.progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}
