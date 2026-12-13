package com.mathieu.madcuisine.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.ActivityLevel
import com.mathieu.madcuisine.data.CalorieGoal
import com.mathieu.madcuisine.data.Diet
import com.mathieu.madcuisine.data.FoodEstimator
import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.Meal
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.Sex
import com.mathieu.madcuisine.data.Trait
import com.mathieu.madcuisine.planner.PortionSplitter
import kotlin.math.roundToInt

private val dayNames = listOf("Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche")

/** Fiche d'un membre du foyer : besoins, régime, allergies, goûts, présences aux repas. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemberEditor(vm: AppViewModel, initial: Member, isNew: Boolean, onSave: (Member) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var m by remember { mutableStateOf(initial) }
    var age by remember { mutableStateOf(initial.age.toString()) }
    var weight by remember { mutableStateOf(initial.weightKg?.let { "%.0f".format(it) } ?: "") }
    var height by remember { mutableStateOf(initial.heightCm?.toString() ?: "") }
    var picker by remember { mutableStateOf<Boolean?>(null) } // true = aime, false = n'aime pas
    var confirmDelete by remember { mutableStateOf(false) }

    fun current(): Member = m.copy(
        name = m.name.trim(),
        age = age.toIntOrNull()?.coerceIn(1, 110) ?: m.age,
        weightKg = weight.replace(',', '.').toDoubleOrNull()?.takeIf { it in 10.0..300.0 },
        heightCm = height.toIntOrNull()?.takeIf { it in 50..250 },
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Night.Bg) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Fermer") }
                    Text(if (isNew) "Nouvelle personne" else m.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    TextButton(enabled = m.name.isNotBlank(), onClick = { onSave(current()) }) { Text("Enregistrer") }
                }
                OutlinedTextField(m.name, { v -> m = m.copy(name = v) }, label = { Text("Prénom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Âge", age, Modifier.weight(1f)) { age = it }
                    NumberField("Poids (kg)", weight, Modifier.weight(1f)) { weight = it }
                    NumberField("Taille (cm)", height, Modifier.weight(1f)) { height = it }
                }
                ChipGroup(Sex.entries, m.sex, { it.label }) { m = m.copy(sex = it) }

                NightCard {
                    Eyebrow("Besoins")
                    val preview = current()
                    val daily = PortionSplitter.dailyKcal(preview)
                    Text(
                        "$daily kcal par jour · environ ${PortionSplitter.mealKcal(preview, Meal.LUNCH)} kcal par repas",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (preview.age < 16 || preview.weightKg == null || preview.heightCm == null) {
                        Text("Estimés d'après l'âge (poids et taille facultatifs).", style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                    }
                    ChipGroup(CalorieGoal.entries.filter { it != CalorieGoal.CUSTOM }, m.goal, { it.label }) { m = m.copy(goal = it) }
                    ChipGroup(ActivityLevel.entries, m.activity, { it.label }) { m = m.copy(activity = it) }
                    LabeledSlider("Protéines", m.proteinPct, 15..40, 5, suffix = " %") { v ->
                        val rest = 100 - v
                        m = m.copy(proteinPct = v, carbsPct = (rest * 2 / 3.0).roundToInt(), fatPct = rest - (rest * 2 / 3.0).roundToInt())
                    }
                    LabeledSlider("Appétit", (m.appetite * 100).roundToInt(), 50..150, 10, suffix = " %") { v -> m = m.copy(appetite = v / 100.0) }
                }

                NightCard {
                    Eyebrow("Régime")
                    ChipGroup(Diet.entries, m.diet, { it.label }) { m = m.copy(diet = it) }
                    Eyebrow("Allergies et interdits")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Trait.entries.forEach { t ->
                            val implied = t in m.diet.forbidden
                            FilterChip(
                                selected = implied || t in m.avoid,
                                enabled = !implied,
                                onClick = { m = m.copy(avoid = if (t in m.avoid) m.avoid - t else m.avoid + t) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }

                NightCard {
                    Eyebrow("Goûts")
                    TasteRow("N'aime pas", m.dislikes, onRemove = { id -> m = m.copy(dislikes = m.dislikes - id) }) { picker = false }
                    TasteRow("Adore", m.likes, onRemove = { id -> m = m.copy(likes = m.likes - id) }) { picker = true }
                    Text(
                        "Un aliment pas aimé est retiré ou remplacé dans son assiette quand c'est possible ; sinon le plat est moins souvent proposé.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Night.Muted,
                    )
                }

                NightCard {
                    Eyebrow("Mange à la maison")
                    Row {
                        Text("", Modifier.weight(1f))
                        Meal.entries.forEach { Text(it.label, Modifier.width(64.dp), color = Night.Muted) }
                    }
                    dayNames.forEachIndexed { d, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            Meal.entries.forEach { meal ->
                                val slot = d * 2 + meal.ordinal
                                Row(Modifier.width(64.dp)) {
                                    Checkbox(
                                        checked = m.presence.getOrElse(slot) { true },
                                        onCheckedChange = { on -> m = m.copy(presence = m.presence.toMutableList().also { it[slot] = on }) },
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "Présences habituelles ; une absence ponctuelle se règle sur le repas, dans la semaine.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Night.Muted,
                    )
                }

                if (!isNew) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Retirer du foyer", color = Night.Bad) }
                }
            }
        }
    }

    picker?.let { likes ->
        FoodPicker(
            title = if (likes) "Adore" else "N'aime pas",
            exclude = m.likes + m.dislikes,
            vm = vm,
            onPick = { id -> m = if (likes) m.copy(likes = m.likes + id) else m.copy(dislikes = m.dislikes + id) },
            onDismiss = { picker = null },
        )
    }
    if (confirmDelete) {
        ConfirmDeleteDialog("Retirer ${m.name} ?", "Ses goûts et présences seront perdus.", onConfirm = onDelete, onDismiss = { confirmDelete = false })
    }
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        { v -> onChange(v.filter { it.isDigit() || it == ',' || it == '.' }.take(5)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipGroup(values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { v -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(label(v)) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteRow(title: String, ids: List<String>, onRemove: (String) -> Unit, onAdd: () -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f))
            TextButton(onClick = onAdd) { Text("Ajouter") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ids.forEach { id ->
                InputChip(
                    selected = false,
                    onClick = { onRemove(id) },
                    label = { Text(Fmt.foodName(id)) },
                    trailingIcon = { Icon(Icons.Filled.Close, "Retirer") },
                )
            }
        }
    }
}

/** Choix d'un aliment (goûts, ingrédients) parmi ceux des recettes, avec recherche sans accents. */
@Composable
fun FoodPicker(title: String, exclude: List<String>, vm: AppViewModel, all: Boolean = false, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val choices = remember(all) { if (all) Ingredients.foods.values.sortedBy { it.name.lowercase() } else Ingredients.tasteChoices(vm.book()) }
    val q = FoodEstimator.norm(query.trim())
    val shown = choices.filter { it.id !in exclude && (q.isEmpty() || q in FoodEstimator.norm(it.name)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Rechercher") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.id }) { f ->
                        Text(
                            f.name,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(f.id); onDismiss() }.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
