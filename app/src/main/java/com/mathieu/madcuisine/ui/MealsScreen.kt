package com.mathieu.madcuisine.ui

import android.content.Intent
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.Sex
import com.mathieu.madcuisine.data.ActivityLevel
import com.mathieu.madcuisine.data.CalorieGoal
import com.mathieu.madcuisine.data.DayLoad
import com.mathieu.madcuisine.data.Food
import com.mathieu.madcuisine.data.FoodCategory
import com.mathieu.madcuisine.data.FoodEntry
import com.mathieu.madcuisine.data.FoodEstimator
import com.mathieu.madcuisine.data.MealBalance
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.data.MealPlanStore
import com.mathieu.madcuisine.data.MealSlot
import com.mathieu.madcuisine.data.NutritionTargets
import com.mathieu.madcuisine.data.Nutrients
import com.mathieu.madcuisine.data.SmoothingKind
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import kotlin.math.atan2
import kotlin.math.roundToInt

private val ProteinColor = Color(0xFF4FA3FF)
private val CarbsColor = Color(0xFFFFB020)
private val FatColor = Color(0xFFB9A6F2)
private val SlotColors = listOf(Color(0xFFFFB27A), Color(0xFF3DDC97), Color(0xFF4FC3F7), Color(0xFFFF6B81))
private val dayFmt = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRANCE)

/** Objectifs caloriques (Mifflin-St Jeor), planificateur de repas et tableau de bord du jour. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealsScreen(vm: AppViewModel) {
    val state by MealPlanStore.state.collectAsStateWithLifecycle()
    val household by vm.state.collectAsStateWithLifecycle()
    // Le journal suit le premier adulte du foyer dont le poids et la taille sont renseignés
    val journalMember = household.members.firstOrNull { !it.isChild && it.weightKg != null && it.heightCm != null }
    val today = LocalDate.now().toEpochDay()
    var day by rememberSaveable { mutableLongStateOf(today) }
    var addTo by remember { mutableStateOf<MealSlot?>(null) }
    var pendingTemplate by remember { mutableStateOf<MealPlan.Template?>(null) }
    var view by rememberSaveable { mutableStateOf(MealView.DAY) }
    var copyFrom by remember { mutableStateOf<Long?>(null) }
    var weekTemplate by remember { mutableStateOf<MealPlan.Template?>(null) }
    var confirmClearWeek by remember { mutableStateOf(false) }
    var outingFor by remember { mutableStateOf<MealSlot?>(null) }
    var quickFor by remember { mutableStateOf<Pair<MealSlot, String>?>(null) }
    // Code-barres lu depuis le choix d'un aliment : repas visé et code (saisie à la main si le scanner échoue)
    var scanSlot by remember { mutableStateOf(MealSlot.LUNCH) }
    var scanned by remember { mutableStateOf<String?>(null) }
    var typeCode by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    val scan = rememberBarcodeScanner(onCode = { scanned = it }, onError = { scanError = it })

    val targets = MealPlanStore.targetsFor(state, journalMember)
    val baseKcal = MealPlan.targetKcal(targets)
    // Pas de plan d'entraînement ici : tous les jours comptent comme des jours « faciles »
    val loadOf: (Long) -> DayLoad = { DayLoad.EASY }
    // Objectif du jour affiché, ajusté des compensations d'écarts et sorties prévues
    fun goalOn(d: Long): Nutrients = MealBalance.goalFor(targets, MealBalance.shiftOn(state.smoothings, d))
    val goal = goalOn(day)
    val foods = remember(state.customFoods) { MealPlan.foodsById(state.customFoods) }
    val entries = MealPlanStore.entries(state, day)
    val eaten = MealPlan.total(entries, foods)
    val bySlot = MealPlan.bySlot(entries, foods)
    val week = MealPlan.weekStart(day)
    val weekDays = (0L..6L).map { week + it }
    // Aliments ajoutés récemment (hors saisies rapides et sorties), du plus récent au plus ancien
    val recentFoods = remember(state.days, foods) {
        state.days.sortedByDescending { it.epochDay }
            .flatMap { d -> d.entries.sortedByDescending { it.id } }
            .map { it.foodId }
            .distinct()
            .mapNotNull { foods[it] }
            .filter { !it.quick && it.category != FoodCategory.OUTING }
            .take(8)
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ScreenHeader("Journal")
        }
        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                MealView.entries.forEachIndexed { i, v ->
                    SegmentedButton(
                        selected = view == v,
                        onClick = { view = v },
                        shape = SegmentedButtonDefaults.itemShape(i, MealView.entries.size),
                        icon = {},
                    ) { Text(v.label, maxLines = 1) }
                }
            }
        }
        when (view) {
            MealView.DAY -> {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { day -= 1 }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Jour précédent") }
                        Text(
                            when (day) {
                                today -> "Aujourd'hui"
                                today - 1 -> "Hier"
                                today + 1 -> "Demain"
                                else -> LocalDate.ofEpochDay(day).format(dayFmt).replaceFirstChar { it.uppercase() }
                            },
                            fontFamily = Display,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).clickable { day = today },
                        )
                        IconButton(onClick = { day += 1 }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Jour suivant") }
                    }
                }
                item { DashboardCard(goal, eaten, bySlot) }
                item { CaptureCard(vm, day, if (day == today) slotAt(LocalTime.now()) else MealSlot.LUNCH, foods) }
                item {
                    BalanceCard(
                        day = day,
                        today = today,
                        eatenKcal = eaten.kcal,
                        baseKcal = baseKcal,
                        bmr = MealPlan.bmr(targets),
                        smoothings = state.smoothings,
                        loadOf = loadOf,
                    )
                }
                // Journée vide : les journées types sont proposées avant les repas, sinon reléguées en bas
                if (entries.isEmpty()) item { TemplatesRow("Journée vide : partir d'une journée type") { pendingTemplate = it } }
                MealSlot.entries.forEachIndexed { i, slot ->
                    item(key = "slot-$slot") {
                        MealCard(
                            slot = slot,
                            color = SlotColors[i],
                            entries = entries.filter { it.slot == slot },
                            foods = foods,
                            total = bySlot[slot] ?: Nutrients(),
                            onAdd = { addTo = slot },
                            onOuting = { outingFor = slot },
                            onChange = { MealPlanStore.replace(day, it) },
                            onRemove = { MealPlanStore.remove(day, it) },
                        )
                    }
                }
                if (entries.isNotEmpty()) {
                    item { TemplatesRow("Remplacer par une journée type") { pendingTemplate = it } }
                    item {
                        TextButton(onClick = { MealPlanStore.clear(day) }) { Text("Vider la journée", color = Night.Bad) }
                    }
                }
            }
            MealView.GOALS -> {
                item { TargetsCard(targets) { MealPlanStore.setTargets(it) } }
            }
            MealView.WEEK -> {
                item { WeekNavigator(week, today, onMove = { day += it * 7 }) }
                run {
                    item { WeekSummary(weekDays, state, foods, baseKcal) { goalOn(it).kcal } }
                    weekDays.forEach { d ->
                        item(key = "day-$d") {
                            WeekDayCard(
                                day = d,
                                today = today,
                                eaten = MealPlan.total(MealPlanStore.entries(state, d), foods),
                                goal = goalOn(d),
                                onOpen = { day = d; view = MealView.DAY },
                                onCopy = { copyFrom = d },
                            )
                        }
                    }
                    item {
                        Column {
                            Eyebrow("Remplir la semaine avec une journée type", modifier = Modifier.padding(top = 4.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                                items(MealPlan.templates) { tpl ->
                                    NightCard(Modifier.width(200.dp), onClick = { weekTemplate = tpl }) {
                                        Text(tpl.name, fontWeight = FontWeight.SemiBold)
                                        Text(tpl.detail, style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                                    }
                                }
                            }
                        }
                    }
                    if (weekDays.any { MealPlanStore.entries(state, it).isNotEmpty() }) {
                        item {
                            TextButton(onClick = { confirmClearWeek = true }) { Text("Vider la semaine", color = Night.Bad) }
                        }
                    }
                }
            }
        }
        item {
            Text(
                "Valeurs moyennes pour 100 g (tables de composition arrondies). Tout est enregistré automatiquement sur le téléphone.",
                style = MaterialTheme.typography.labelSmall,
                color = Night.Muted,
            )
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    outingFor?.let { slot ->
        OutingPicker(
            slot = slot,
            onPick = { food, size -> MealPlanStore.addOuting(day, food, slot, size); outingFor = null },
            onDismiss = { outingFor = null },
        )
    }
    addTo?.let { slot ->
        FoodPicker(
            slot = slot,
            customFoods = state.customFoods,
            recent = recentFoods,
            onPick = { MealPlanStore.add(day, it, slot); addTo = null },
            onCreate = { MealPlanStore.addNewFood(day, it, slot); addTo = null },
            onQuick = { text -> quickFor = slot to text; addTo = null },
            onScan = { scanSlot = slot; addTo = null; scan() },
            onTypeCode = { scanSlot = slot; addTo = null; typeCode = true },
            onDeleteCustom = { MealPlanStore.removeCustomFood(it) },
            onDismiss = { addTo = null },
        )
    }
    if (scanned != null || typeCode) {
        BarcodeDialog(
            day = day,
            initialSlot = scanSlot,
            initialCode = scanned,
            onRescan = { scanned = null; typeCode = false; scan() },
            onDone = { scanned = null; typeCode = false },
        )
    }
    scanError?.let { msg ->
        AlertDialog(
            onDismissRequest = { scanError = null },
            title = { Text("Code-barres") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { scanError = null; typeCode = true }) { Text("Taper le code") } },
            dismissButton = { TextButton(onClick = { scanError = null }) { Text("Fermer") } },
        )
    }
    quickFor?.let { (slot, text) ->
        QuickFoodDialog(
            vm = vm,
            initialSlot = slot,
            initialText = text,
            foods = foods.values,
            day = day,
            onSave = { food, s -> MealPlanStore.addNewFood(day, food, s); quickFor = null },
            onDismiss = { quickFor = null },
        )
    }
    pendingTemplate?.let { tpl ->
        AlertDialog(
            onDismissRequest = { pendingTemplate = null },
            title = { Text("Journée « ${tpl.name} »") },
            text = {
                Text(
                    "Remplace les repas de ce jour par une journée type, quantités ajustées à ${goal.kcal.roundToInt()} kcal. " +
                        "Tu pourras ensuite modifier chaque aliment.",
                )
            },
            confirmButton = {
                TextButton(onClick = { MealPlanStore.applyTemplate(day, tpl, goal.kcal.roundToInt()); pendingTemplate = null }) { Text("Appliquer") }
            },
            dismissButton = { TextButton(onClick = { pendingTemplate = null }) { Text("Annuler") } },
        )
    }
    copyFrom?.let { from ->
        CopyDayDialog(
            from = from,
            today = today,
            onCopy = { targets -> MealPlanStore.copyDay(from, targets); copyFrom = null },
            onDismiss = { copyFrom = null },
        )
    }
    weekTemplate?.let { tpl ->
        val kcal = baseKcal
        AlertDialog(
            onDismissRequest = { weekTemplate = null },
            title = { Text("Semaine « ${tpl.name} »") },
            text = { Text("Journée type ajustée à $kcal kcal, appliquée à chaque jour de la semaine du ${shortFmt.format(LocalDate.ofEpochDay(week))}.") },
            confirmButton = {
                TextButton(onClick = { MealPlanStore.applyTemplateToDays(weekDays, tpl, kcal, onlyEmpty = true); weekTemplate = null }) {
                    Text("Jours vides")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { weekTemplate = null }) { Text("Annuler") }
                    TextButton(onClick = { MealPlanStore.applyTemplateToDays(weekDays, tpl, kcal, onlyEmpty = false); weekTemplate = null }) {
                        Text("Toute la semaine")
                    }
                }
            },
        )
    }
    if (confirmClearWeek) {
        AlertDialog(
            onDismissRequest = { confirmClearWeek = false },
            title = { Text("Vider la semaine ?") },
            text = { Text("Tous les repas du ${shortFmt.format(LocalDate.ofEpochDay(week))} au ${shortFmt.format(LocalDate.ofEpochDay(week + 6))} seront retirés.") },
            confirmButton = {
                TextButton(onClick = { MealPlanStore.clearDays(weekDays); confirmClearWeek = false }) { Text("Vider", color = Night.Bad) }
            },
            dismissButton = { TextButton(onClick = { confirmClearWeek = false }) { Text("Annuler") } },
        )
    }
}

private enum class MealView(val label: String) { DAY("Jour"), WEEK("Semaine"), GOALS("Objectifs") }

private val shortFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRANCE)

// --- Semaine ---

@Composable
private fun WeekNavigator(week: Long, today: Long, onMove: (Int) -> Unit) {
    val thisWeek = MealPlan.weekStart(today)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onMove(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Semaine précédente") }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when (week) {
                    thisWeek -> "Cette semaine"
                    thisWeek + 7 -> "Semaine prochaine"
                    thisWeek - 7 -> "Semaine dernière"
                    else -> "Semaine"
                },
                fontFamily = Display,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "du ${shortFmt.format(LocalDate.ofEpochDay(week))} au ${shortFmt.format(LocalDate.ofEpochDay(week + 6))}",
                style = MaterialTheme.typography.labelSmall,
                color = Night.Muted,
            )
        }
        IconButton(onClick = { onMove(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Semaine suivante") }
    }
}

@Composable
private fun WeekSummary(
    days: List<Long>,
    state: com.mathieu.madcuisine.data.MealPlanState,
    foods: Map<String, Food>,
    baseKcal: Int,
    goalOn: (Long) -> Double,
) {
    val totals = days.map { MealPlan.total(MealPlanStore.entries(state, it), foods) }
    val planned = totals.filter { it.kcal > 0 }
    val plannedDays = days.filterIndexed { i, _ -> totals[i].kcal > 0 }
    // Repas libres : repas (jour × moment) contenant une sortie
    val freeMeals = days.sumOf { d ->
        MealPlanStore.entries(state, d).filter { foods[it.foodId]?.category == FoodCategory.OUTING }.map { it.slot }.distinct().size
    }
    NightCard {
        Eyebrow("Bilan de la semaine")
        if (plannedDays.isNotEmpty()) {
            val eatenSum = planned.sumOf { it.kcal }
            val goalSum = plannedDays.sumOf { goalOn(it) }
            val ratio = if (goalSum > 0) eatenSum / goalSum else 0.0
            val diff = (eatenSum - goalSum).roundToInt()
            Text(
                "${eatenSum.roundToInt()} / ${goalSum.roundToInt()} kcal sur ${plannedDays.size} jour${if (plannedDays.size > 1) "s" else ""} · " +
                    (if (diff >= 0) "+$diff" else "$diff") + " kcal",
                style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
            )
            LinearProgressIndicator(
                progress = { ratio.toFloat().coerceIn(0f, 1f) },
                color = when {
                    ratio > 1.05 -> Night.Bad
                    ratio >= 0.95 -> Night.Good
                    else -> Color(0xFFFFB020)
                },
                trackColor = Night.Line,
                modifier = Modifier.fillMaxWidth().height(6.dp),
            )
        }
        SummaryGrid(
            buildList {
                add("Jours prévus" to "${planned.size} / 7")
                add("Moyenne" to if (planned.isEmpty()) "—" else "${planned.map { it.kcal }.average().roundToInt()} kcal")
                add("Objectif" to "$baseKcal kcal")
                add("Repas libres" to "$freeMeals / ${MealBalance.FREE_MEALS_PER_WEEK}")
                if (planned.isNotEmpty()) {
                    add("Protéines" to "${planned.map { it.protein }.average().roundToInt()} g/j")
                    add("Glucides" to "${planned.map { it.carbs }.average().roundToInt()} g/j")
                    add("Lipides" to "${planned.map { it.fat }.average().roundToInt()} g/j")
                }
            },
        )
        Text(
            "Le bilan compte sur la semaine, pas jour par jour. Jusqu'à ${MealBalance.FREE_MEALS_PER_WEEK} repas libres sur les 28 de la semaine, " +
                "c'est le repère habituel (règle 80/20).",
            style = MaterialTheme.typography.labelSmall,
            color = Night.Muted,
        )
    }
}

@Composable
private fun WeekDayCard(day: Long, today: Long, eaten: Nutrients, goal: Nutrients, onOpen: () -> Unit, onCopy: () -> Unit) {
    val date = LocalDate.ofEpochDay(day)
    NightCard(highlight = day == today, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(date.format(dayFmt).replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.SemiBold)
                if (eaten.kcal > 0) {
                    Text(
                        "${eaten.kcal.roundToInt()} / ${goal.kcal.roundToInt()} kcal · P ${eaten.protein.roundToInt()} · G ${eaten.carbs.roundToInt()} · L ${eaten.fat.roundToInt()}",
                        style = MaterialTheme.typography.labelSmall.merge(NumberStyle),
                        color = Night.Muted,
                    )
                } else {
                    Text("Rien de prévu · toucher pour composer", style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                }
            }
            if (eaten.kcal > 0) {
                IconButton(onClick = onCopy) { Icon(Icons.Filled.ContentCopy, "Copier ce jour", tint = Night.Muted) }
            }
        }
        if (eaten.kcal > 0) {
            val ratio = if (goal.kcal > 0) eaten.kcal / goal.kcal else 0.0
            LinearProgressIndicator(
                progress = { ratio.toFloat().coerceIn(0f, 1f) },
                color = when {
                    ratio > 1.1 -> Night.Bad
                    ratio >= 0.9 -> Night.Good
                    else -> Color(0xFFFFB020)
                },
                trackColor = Night.Line,
                modifier = Modifier.fillMaxWidth().height(4.dp),
            )
        }
    }
}

/** Choix des jours (cette semaine et la suivante) qui reçoivent une copie des repas de [from]. */
@Composable
private fun CopyDayDialog(from: Long, today: Long, onCopy: (List<Long>) -> Unit, onDismiss: () -> Unit) {
    val start = MealPlan.weekStart(maxOf(from, today))
    val candidates = (0L..13L).map { start + it }.filter { it != from }
    var picked by remember { mutableStateOf(setOf<Long>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Copier le ${shortFmt.format(LocalDate.ofEpochDay(from))}") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item {
                    Text("Les repas des jours cochés seront remplacés.", style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                }
                items(candidates) { d ->
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = if (d in picked) picked - d else picked + d },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = d in picked, onCheckedChange = { picked = if (it) picked + d else picked - d })
                        Text(LocalDate.ofEpochDay(d).format(dayFmt).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = picked.isNotEmpty(), onClick = { onCopy(picked.sorted()) }) { Text("Copier (${picked.size})") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

// --- Tableau de bord ---

@Composable
private fun TemplatesRow(title: String, onPick: (MealPlan.Template) -> Unit) {
    Column {
        Eyebrow(title, modifier = Modifier.padding(top = 4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            items(MealPlan.templates) { tpl ->
                NightCard(Modifier.width(200.dp), onClick = { onPick(tpl) }) {
                    Text(tpl.name, fontWeight = FontWeight.SemiBold)
                    Text(tpl.detail, style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                }
            }
        }
    }
}

/** Repas correspondant à l'heure : petit-déjeuner avant 10 h 30, déjeuner jusqu'à 15 h, collation jusqu'à 18 h 30, puis dîner. */
internal fun slotAt(t: LocalTime): MealSlot = when {
    t < LocalTime.of(10, 30) -> MealSlot.BREAKFAST
    t < LocalTime.of(15, 0) -> MealSlot.LUNCH
    t < LocalTime.of(18, 30) -> MealSlot.SNACK
    else -> MealSlot.DINNER
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DashboardCard(
    goal: Nutrients,
    eaten: Nutrients,
    bySlot: Map<MealSlot, Nutrients>,
    header: (@Composable () -> Unit)? = null,
) {
    var showRemaining by rememberSaveable { mutableStateOf(true) }
    var byMeal by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    NightCard {
        header?.invoke()
        Row(verticalAlignment = Alignment.CenterVertically) {
            CalorieGauge(goal.kcal, eaten.kcal, showRemaining, Modifier.size(150.dp).clickable { showRemaining = !showRemaining })
            Column(Modifier.padding(start = 16.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MacroBar("Protéines", eaten.protein, goal.protein, ProteinColor)
                MacroBar("Glucides", eaten.carbs, goal.carbs, CarbsColor)
                MacroBar("Lipides", eaten.fat, goal.fat, FatColor)
            }
        }
        // Répartition (anneau) repliée par défaut : l'essentiel tient dans la jauge et les barres
        TextButton(onClick = { details = !details }, modifier = Modifier.fillMaxWidth()) {
            Text(if (details) "Masquer la répartition" else "Répartition par macro ou par repas", style = MaterialTheme.typography.labelMedium)
            Icon(if (details) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(18.dp))
        }
        if (details) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(false, true).forEachIndexed { i, meal ->
                SegmentedButton(
                    selected = byMeal == meal,
                    onClick = { byMeal = meal },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                    icon = {},
                ) { Text(if (meal) "Par repas" else "Par macro") }
            }
        }
        val slices = if (byMeal) {
            MealSlot.entries.mapIndexed { i, s -> Slice(s.label, bySlot[s]?.kcal ?: 0.0, SlotColors[i], "${(bySlot[s]?.kcal ?: 0.0).roundToInt()} kcal") }
        } else {
            listOf(
                Slice("Protéines", eaten.protein * 4, ProteinColor, "${eaten.protein.roundToInt()} g"),
                Slice("Glucides", eaten.carbs * 4, CarbsColor, "${eaten.carbs.roundToInt()} g"),
                Slice("Lipides", eaten.fat * 9, FatColor, "${eaten.fat.roundToInt()} g"),
            )
        }
        DonutChart(slices)
        }
    }
}

/** Jauge circulaire : calories restantes (ou consommées), arc rouge au-delà de l'objectif. */
@Composable
private fun CalorieGauge(goal: Double, eaten: Double, remaining: Boolean, modifier: Modifier) {
    val ratio = if (goal > 0) (eaten / goal).toFloat() else 0f
    val over = eaten > goal
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(Night.Line, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            if (ratio > 0f) {
                drawArc(
                    if (over) Night.Bad else Night.Good,
                    135f, 270f * ratio.coerceAtMost(1f), false, Offset(inset, inset), arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val value = if (remaining) goal - eaten else eaten
            Text(
                "${kotlin.math.abs(value).roundToInt()}",
                fontFamily = Display,
                fontWeight = FontWeight.Bold,
                fontSize = 30.sp,
                style = NumberStyle,
                color = if (remaining && value < 0) Night.Bad else Night.Text,
            )
            Text(
                when {
                    !remaining -> "kcal mangées"
                    value < 0 -> "kcal en trop"
                    else -> "kcal restantes"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Night.Muted,
            )
            Text("sur ${goal.roundToInt()}", style = MaterialTheme.typography.labelSmall, color = Night.Muted)
        }
    }
}

@Composable
private fun MacroBar(label: String, eaten: Double, goal: Double, color: Color) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.labelMedium, color = color, modifier = Modifier.weight(1f))
            Text("${eaten.roundToInt()} / ${goal.roundToInt()} g", style = MaterialTheme.typography.labelMedium.merge(NumberStyle))
        }
        LinearProgressIndicator(
            progress = { if (goal > 0) (eaten / goal).toFloat().coerceIn(0f, 1f) else 0f },
            color = if (eaten > goal * 1.1) Night.Bad else color,
            trackColor = Night.Line,
            modifier = Modifier.fillMaxWidth().height(6.dp).padding(top = 2.dp),
        )
    }
}

private data class Slice(val label: String, val value: Double, val color: Color, val detail: String)

/** Anneau interactif : toucher une part (ou sa légende) l'isole et affiche sa valeur au centre. */
@Composable
private fun DonutChart(slices: List<Slice>) {
    val total = slices.sumOf { it.value }
    var selected by remember(slices.map { it.label }) { mutableStateOf<Int?>(null) }
    val current by rememberUpdatedState(slices)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(130.dp), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures { p ->
                        val sum = current.sumOf { it.value }
                        if (sum <= 0) return@detectTapGestures
                        val dx = p.x - size.width / 2f
                        val dy = p.y - size.height / 2f
                        // Angle depuis le haut, sens horaire
                        val deg = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 90 + 360) % 360)
                        var acc = 0.0
                        val hit = current.indexOfFirst { s -> acc += s.value / sum * 360; deg < acc }
                        selected = if (hit == selected) null else hit.takeIf { it >= 0 }
                    }
                },
            ) {
                val stroke = 22.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                if (total <= 0) {
                    drawArc(Night.Line, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                } else {
                    var start = -90f
                    slices.forEachIndexed { i, s ->
                        val sweep = (s.value / total * 360).toFloat()
                        val dim = selected != null && selected != i
                        drawArc(
                            s.color.copy(alpha = if (dim) 0.25f else 1f),
                            start, sweep, false, Offset(inset, inset), arcSize,
                            style = Stroke(if (selected == i) stroke * 1.25f else stroke),
                        )
                        start += sweep
                    }
                }
            }
            val sel = selected?.let { slices.getOrNull(it) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (sel != null && total > 0) {
                    Text("${(sel.value / total * 100).roundToInt()} %", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(sel.label, style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                } else {
                    Text(if (total > 0) "Touche" else "Vide", style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                }
            }
        }
        Column(Modifier.padding(start = 16.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            slices.forEachIndexed { i, s ->
                Row(
                    Modifier.fillMaxWidth().clickable { selected = if (selected == i) null else i },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp)) { Canvas(Modifier.fillMaxSize()) { drawCircle(s.color) } }
                    Text(
                        "  ${s.label}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (selected == i) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        s.detail + if (total > 0) " · ${(s.value / total * 100).roundToInt()} %" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = Night.Muted,
                    )
                }
            }
        }
    }
}

// --- Calculateur ---

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TargetsCard(t: NutritionTargets, onChange: (NutritionTargets) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val bmr = MealPlan.bmr(t)
    val tdee = MealPlan.tdee(t)
    val target = MealPlan.targetKcal(t)
    NightCard(onClick = if (open) null else ({ open = true })) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Eyebrow("Objectif · ${t.goal.label}")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$target", fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 32.sp, style = NumberStyle)
                    Text(" kcal / jour", color = Night.Muted, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text(
                    "Métabolisme $bmr kcal · dépense totale $tdee kcal · P ${t.proteinPct} % · G ${t.carbsPct} % · L ${t.fatPct} %",
                    style = MaterialTheme.typography.labelSmall,
                    color = Night.Muted,
                )
            }
            TextButton(onClick = { open = !open }) { Text(if (open) "Fermer" else "Régler") }
        }
        if (open) {
            HorizontalDivider(color = Night.Line)
            Eyebrow("Profil")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val sexes = listOf(Sex.MALE, Sex.FEMALE)
                sexes.forEachIndexed { i, s ->
                    SegmentedButton(
                        selected = t.sex == s,
                        onClick = { onChange(t.copy(sex = s)) },
                        shape = SegmentedButtonDefaults.itemShape(i, sexes.size),
                        icon = {},
                    ) { Text(s.label) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("Âge", t.age.toString(), Modifier.weight(1f)) { v -> v.toIntOrNull()?.takeIf { it in 14..100 }?.let { onChange(t.copy(age = it)) } }
                NumberField("Poids (kg)", Fmt.dec(t.weightKg), Modifier.weight(1f), decimal = true) { v ->
                    v.replace(',', '.').toDoubleOrNull()?.takeIf { it in 30.0..300.0 }?.let { onChange(t.copy(weightKg = it)) }
                }
                NumberField("Taille (cm)", t.heightCm.toString(), Modifier.weight(1f)) { v -> v.toIntOrNull()?.takeIf { it in 120..230 }?.let { onChange(t.copy(heightCm = it)) } }
            }
            Eyebrow("Niveau d'activité")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActivityLevel.entries.forEach { a ->
                    FilterChip(selected = t.activity == a, onClick = { onChange(t.copy(activity = a)) }, label = { Text(a.label) })
                }
            }
            Text("${t.activity.detail} · × ${t.activity.factor}", style = MaterialTheme.typography.labelSmall, color = Night.Muted)
            Eyebrow("Objectif")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CalorieGoal.entries.forEach { g ->
                    FilterChip(
                        selected = t.goal == g,
                        onClick = { onChange(if (g == CalorieGoal.CUSTOM && t.goal != g) t.copy(goal = g, customKcal = target) else t.copy(goal = g)) },
                        label = {
                            Text(
                                when (g) {
                                    CalorieGoal.CUSTOM -> g.label
                                    CalorieGoal.MAINTAIN -> g.label
                                    else -> "${g.label} (${if (g.delta > 0) "+" else ""}${g.delta})"
                                },
                            )
                        },
                    )
                }
            }
            if (t.goal == CalorieGoal.CUSTOM) {
                NumberField("Cible (kcal / jour)", t.customKcal.toString(), Modifier.fillMaxWidth()) { v ->
                    v.toIntOrNull()?.takeIf { it in 800..6000 }?.let { onChange(t.copy(customKcal = it)) }
                }
            }
            Eyebrow("Répartition des macros (total 100 %)")
            val current = Triple(t.proteinPct, t.carbsPct, t.fatPct)
            val grams = MealPlan.macroGrams(t)
            MacroSlider("Protéines", t.proteinPct, grams.protein, ProteinColor) { v ->
                val (p, c, f) = MealPlan.rebalance(current, 0, v); onChange(t.copy(proteinPct = p, carbsPct = c, fatPct = f))
            }
            MacroSlider("Glucides", t.carbsPct, grams.carbs, CarbsColor) { v ->
                val (p, c, f) = MealPlan.rebalance(current, 1, v); onChange(t.copy(proteinPct = p, carbsPct = c, fatPct = f))
            }
            MacroSlider("Lipides", t.fatPct, grams.fat, FatColor) { v ->
                val (p, c, f) = MealPlan.rebalance(current, 2, v); onChange(t.copy(proteinPct = p, carbsPct = c, fatPct = f))
            }
            Text(
                "Repères : protéines 1,6 à 2,2 g/kg (${(t.weightKg * 1.6).roundToInt()}–${(t.weightKg * 2.2).roundToInt()} g), lipides au moins 20 %.",
                style = MaterialTheme.typography.labelSmall,
                color = Night.Muted,
            )
        }
    }
}

@Composable
private fun MacroSlider(label: String, pct: Int, grams: Double, color: Color, onChange: (Int) -> Unit) {
    Column {
        Row {
            Text(label, color = color, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text("$pct % · ${grams.roundToInt()} g", style = MaterialTheme.typography.labelLarge.merge(NumberStyle))
        }
        Slider(
            value = pct.toFloat(),
            onValueChange = { v -> v.roundToInt().let { if (it != pct) onChange(it) } },
            valueRange = 5f..70f,
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color, inactiveTrackColor = Night.Line),
        )
    }
}

/** Champ numérique : garde la saisie en cours et ne transmet que les valeurs valides. */
@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, decimal: Boolean = false, onValue: (String) -> Unit) {
    // Resynchronisé seulement si la valeur numérique change (taper « 80. » ne doit pas effacer le point)
    var text by remember(value.replace(',', '.').toDoubleOrNull()) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onValue(it) },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier,
    )
}

// --- Repas ---

@Composable
private fun MealCard(
    slot: MealSlot,
    color: Color,
    entries: List<FoodEntry>,
    foods: Map<String, Food>,
    total: Nutrients,
    onAdd: () -> Unit,
    onOuting: () -> Unit,
    onChange: (FoodEntry) -> Unit,
    onRemove: (Long) -> Unit,
) {
    NightCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp)) { Canvas(Modifier.fillMaxSize()) { drawCircle(color) } }
            Column(Modifier.padding(start = 8.dp).weight(1f).clickable(onClick = onAdd)) {
                Text(slot.label, fontWeight = FontWeight.SemiBold)
                Text(
                    if (entries.isEmpty()) "Rien pour l'instant · toucher pour ajouter"
                    else "${total.kcal.roundToInt()} kcal · P ${total.protein.roundToInt()} · G ${total.carbs.roundToInt()} · L ${total.fat.roundToInt()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Night.Muted,
                )
            }
            IconButton(onClick = onOuting) { Icon(Icons.Filled.Restaurant, "Repas pris dehors", tint = Night.Muted) }
            IconButton(onClick = onAdd) { Icon(Icons.Filled.Add, "Ajouter un aliment", tint = Night.Accent) }
        }
        entries.forEach { e ->
            val f = foods[e.foodId]
            if (f != null) EntryRow(e, f, onChange, onRemove)
        }
    }
}

/** Quantité lisible : « 150 g », « 2 œufs », « 1 portion », « Copieux ». */
private fun quantityLabel(e: FoodEntry, f: Food): String = when {
    f.category == FoodCategory.OUTING -> MealPlan.outingSizes.minByOrNull { kotlin.math.abs(it.second - e.quantity) }?.first ?: ""
    MealPlan.isPortionFood(f) -> "${Fmt.dec(e.quantity)} portion" + if (e.quantity > 1) "s" else ""
    e.inUnits -> "${Fmt.dec(e.quantity)} ${f.unitName ?: "unité"}"
    else -> "${e.quantity.roundToInt()} g"
}

/** Aliment d'un repas sur une ligne (nom, quantité, kcal) ; un toucher ouvre le réglage de la quantité et la suppression. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryRow(e: FoodEntry, f: Food, onChange: (FoodEntry) -> Unit, onRemove: (Long) -> Unit) {
    val n = MealPlan.nutrients(e, f)
    val step = if (e.inUnits) 0.5 else if (f.category == FoodCategory.FAT) 5.0 else 10.0
    var editing by rememberSaveable(e.id) { mutableStateOf(false) }
    Column {
        HorizontalDivider(color = Night.Line)
        Row(
            Modifier.fillMaxWidth().clickable { editing = !editing }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${quantityLabel(e, f)} · P ${Fmt.dec(n.protein)} · G ${Fmt.dec(n.carbs)} · L ${Fmt.dec(n.fat)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Night.Muted,
                    maxLines = 1,
                )
            }
            Text(
                "${n.kcal.roundToInt()} kcal",
                style = MaterialTheme.typography.bodyMedium.merge(NumberStyle),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp),
            )
            Icon(
                if (editing) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                if (editing) "Fermer" else "Modifier la quantité",
                tint = Night.Muted,
                modifier = Modifier.size(20.dp),
            )
        }
        if (editing) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                if (f.category == FoodCategory.OUTING) {
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MealPlan.outingSizes.forEach { (label, size) ->
                            FilterChip(
                                selected = kotlin.math.abs(e.quantity - size) < 0.01,
                                onClick = { onChange(e.copy(quantity = size, inUnits = true)) },
                                label = { Text(label) },
                            )
                        }
                    }
                } else {
                    IconButton(onClick = { if (e.quantity - step > 0) onChange(e.copy(quantity = e.quantity - step)) }) { Icon(Icons.Filled.Remove, "Moins") }
                    QuantityField(e, Modifier.width(76.dp), onChange)
                    IconButton(onClick = { onChange(e.copy(quantity = e.quantity + step)) }) { Icon(Icons.Filled.Add, "Plus") }
                    Box(Modifier.weight(1f)) {
                        if (MealPlan.isPortionFood(f)) {
                            Text(" portion" + if (e.quantity > 1) "s" else "", color = Night.Muted)
                        } else if (f.unitGrams > 0) {
                            TextButton(onClick = { onChange(MealPlan.toggleUnits(e, f)) }) {
                                Text(if (e.inUnits) "${f.unitName} (${f.unitGrams.roundToInt()} g)" else "grammes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            Text(" g", color = Night.Muted)
                        }
                    }
                }
                IconButton(onClick = { onRemove(e.id) }) { Icon(Icons.Filled.Delete, "Retirer", tint = Night.Bad) }
            }
        }
    }
}

@Composable
private fun QuantityField(e: FoodEntry, modifier: Modifier, onChange: (FoodEntry) -> Unit) {
    val shown = if (e.quantity % 1.0 == 0.0) e.quantity.roundToInt().toString() else Fmt.dec(e.quantity)
    var text by remember(e.id, e.quantity) { mutableStateOf(shown) }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v
            v.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 5000 }?.let { onChange(e.copy(quantity = it)) }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.merge(NumberStyle).copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

// --- Choix d'un aliment ---

/**
 * Choix d'un aliment dans un panneau qui monte du bas : recherche, raccourcis (code-barres, saisie rapide, nouvel
 * aliment), aliments récents puis catalogue complet filtrable par rayon.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FoodPicker(
    slot: MealSlot,
    customFoods: List<Food>,
    recent: List<Food>,
    onPick: (Food) -> Unit,
    onCreate: (Food) -> Unit,
    onQuick: (String) -> Unit,
    onScan: () -> Unit,
    onTypeCode: () -> Unit,
    onDeleteCustom: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<FoodCategory?>(null) }
    var creating by remember { mutableStateOf(false) }
    val collator = remember { java.text.Collator.getInstance(Locale.FRANCE).apply { strength = java.text.Collator.PRIMARY } }
    val all = remember(customFoods) { customFoods.filter { !it.quick } + MealPlan.catalog.sortedWith { a, b -> collator.compare(a.name, b.name) } }
    val shown = all.filter { f ->
        (category == null || f.category == category) && (query.isBlank() || matches(f.name, query))
    }
    val showRecent = query.isBlank() && category == null && recent.isNotEmpty()
    if (creating) {
        CustomFoodDialog(onSave = { onCreate(it); creating = false }, onDismiss = { creating = false })
    } else ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Night.Surface,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ajouter au ${slot.label.lowercase(Locale.FRANCE)}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Fermer") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Rechercher un aliment") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Effacer") }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(
                    onClick = onScan,
                    label = { Text("Code-barres") },
                    leadingIcon = { Icon(Icons.Filled.QrCodeScanner, null, Modifier.size(18.dp), tint = Night.Accent) },
                )
                AssistChip(
                    onClick = { onQuick(query.trim()) },
                    label = { Text(if (query.isBlank()) "Saisie rapide" else "« ${query.trim()} » + kcal", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Bolt, null, Modifier.size(18.dp), tint = Night.Accent) },
                )
                AssistChip(
                    onClick = { creating = true },
                    label = { Text("Nouvel aliment") },
                    leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) },
                )
                AssistChip(
                    onClick = onTypeCode,
                    label = { Text("Taper un code") },
                    leadingIcon = { Icon(Icons.Filled.Keyboard, null, Modifier.size(18.dp)) },
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = category == null, onClick = { category = null }, label = { Text("Tout") }) }
                items(FoodCategory.entries) { c ->
                    FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c.label) })
                }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                if (showRecent) {
                    item { Eyebrow("Récents", modifier = Modifier.padding(vertical = 4.dp)) }
                    items(recent, key = { "recent-" + it.id }) { f -> FoodRow(f, onPick = onPick, onDelete = null) }
                    item { Eyebrow("Tous les aliments", modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
                }
                items(shown, key = { it.id }) { f ->
                    FoodRow(f, onPick = onPick, onDelete = if (f.custom) ({ onDeleteCustom(f.id) }) else null)
                }
                if (shown.isEmpty()) {
                    item {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text("Aucun aliment trouvé.", style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                            TextButton(onClick = { onQuick(query.trim()) }) { Text("Ajouter « ${query.trim()} » avec ses calories") }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun FoodRow(f: Food, onPick: (Food) -> Unit, onDelete: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable { onPick(f) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(f.name + if (f.custom) " ★" else "", style = MaterialTheme.typography.bodyMedium)
            Text(
                "${f.kcal.roundToInt()} kcal · P ${Fmt.dec(f.protein)} · G ${Fmt.dec(f.carbs)} · L ${Fmt.dec(f.fat)}" +
                    if (MealPlan.isPortionFood(f)) " par portion"
                    else " /100 g" + (f.unitName?.let { " · 1 $it = ${f.unitGrams.roundToInt()} g" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = Night.Muted,
            )
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Close, "Supprimer l'aliment", tint = Night.Muted) }
        } else {
            Icon(Icons.Filled.Add, "Ajouter", tint = Night.Accent, modifier = Modifier.padding(horizontal = 12.dp).size(20.dp))
        }
    }
}

/** Recherche sans tenir compte de la casse ni des accents (« oeuf » trouve « Œuf », « epinard » trouve « Épinards »). */
private fun matches(name: String, query: String): Boolean {
    fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(Locale.FRANCE).replace("œ", "oe"), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
    return norm(name).contains(norm(query.trim()))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomFoodDialog(onSave: (Food) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var unitName by remember { mutableStateOf("") }
    var unitGrams by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(FoodCategory.OTHER) }
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    val p = num(protein) ?: 0.0
    val c = num(carbs) ?: 0.0
    val l = num(fat) ?: 0.0
    // Calories déduites des macros si non saisies
    val k = num(kcal) ?: (p * 4 + c * 4 + l * 9)
    val valid = name.isNotBlank() && k > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouvel aliment") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 420.dp)) {
                item { OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                item { Text("Valeurs pour 100 g", style = MaterialTheme.typography.labelSmall, color = Night.Muted) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DialogNumber("Protéines", protein, Modifier.weight(1f)) { protein = it }
                        DialogNumber("Glucides", carbs, Modifier.weight(1f)) { carbs = it }
                        DialogNumber("Lipides", fat, Modifier.weight(1f)) { fat = it }
                    }
                }
                item { DialogNumber("kcal (sinon calculées : ${k.roundToInt()})", kcal, Modifier.fillMaxWidth()) { kcal = it } }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(unitName, { unitName = it }, label = { Text("Unité (option)") }, singleLine = true, modifier = Modifier.weight(1f))
                        DialogNumber("g par unité", unitGrams, Modifier.weight(1f)) { unitGrams = it }
                    }
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FoodCategory.entries.forEach { cat ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val ug = num(unitGrams)?.takeIf { it > 0 && unitName.isNotBlank() } ?: 0.0
                    onSave(
                        Food(
                            id = "custom_${System.currentTimeMillis()}",
                            name = name.trim(),
                            category = category,
                            kcal = k,
                            protein = p,
                            carbs = c,
                            fat = l,
                            unitName = unitName.trim().takeIf { ug > 0 },
                            unitGrams = ug,
                            custom = true,
                        ),
                    )
                },
            ) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/**
 * Saisie rapide de ce qui a été mangé : un nom (« 2 tranches de pizza ») et ses calories. Les calories se calculent
 * toutes seules d'après le catalogue pendant la saisie ; « Estimer » interroge l'IA (si une clé est configurée)
 * pour les plats composés. Les valeurs saisies à la main l'emportent toujours.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickFoodDialog(
    vm: AppViewModel,
    initialSlot: MealSlot,
    initialText: String,
    foods: Collection<Food>,
    day: Long,
    onSave: (Food, MealSlot) -> Unit,
    onDismiss: () -> Unit,
    startDictation: Boolean = false,
) {
    val aiKey by vm.aiKey.collectAsStateWithLifecycle()
    val hasAi = aiKey.isNotBlank()
    val scope = rememberCoroutineScope()
    // Repas en photo (appareil photo ou galerie, analyse par l'IA) ou dicté (IA, ou catalogue sans clé) : MealCaptureDialog
    var capture by remember { mutableStateOf<MealCapture?>(null) }
    var noDictation by remember { mutableStateOf(false) }
    val photo = rememberMealPhoto { capture = MealCapture.Photo(it) }
    val dictate = rememberDictation(onText = { capture = MealCapture.Voice(it) }, onUnavailable = { noDictation = true })
    LaunchedEffect(Unit) { if (startDictation) dictate() }
    var name by remember { mutableStateOf(initialText) }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var slot by remember { mutableStateOf(initialSlot) }
    var keep by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf<FoodEstimator.Estimate?>(null) }
    var estimating by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    // Estimation hors ligne pendant la frappe (remplacée par celle de l'IA si on la demande)
    LaunchedEffect(name) {
        failed = false
        delay(300)
        auto = FoodEstimator.local(name, foods)
    }
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    val a = auto?.nutrients
    val p = num(protein) ?: a?.protein ?: 0.0
    val c = num(carbs) ?: a?.carbs ?: 0.0
    val l = num(fat) ?: a?.fat ?: 0.0
    val typedMacros = listOf(protein, carbs, fat).any { num(it) != null }
    val k = num(kcal) ?: if (typedMacros) p * 4 + c * 4 + l * 9 else a?.kcal ?: 0.0
    val valid = name.isNotBlank() && k > 0
    val current = capture
    if (current != null) {
        MealCaptureDialog(
            vm = vm,
            day = day,
            initialSlot = slot,
            foods = foods,
            capture = current,
            onDone = onDismiss,
            onDismiss = { capture = null },
        )
    } else AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter ce que j'ai mangé") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 460.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = dictate, modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Mic, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Dicter mon repas ou ma journée")
                            }
                        }
                    }
                }
                if (noDictation) {
                    item { Text("Aucun service de dictée sur ce téléphone.", style = MaterialTheme.typography.labelSmall, color = Night.Bad) }
                }
                if (hasAi) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = photo.camera, modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.PhotoCamera, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Photo")
                                }
                            }
                            OutlinedButton(
                                onClick = photo.gallery,
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Image, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Galerie")
                                }
                            }
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        name, { name = it },
                        label = { Text("Aliment et quantité") },
                        placeholder = { Text("ex. 150 g de riz, 2 œufs, part de lasagnes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                estimating -> "Estimation en cours…"
                                failed -> "Pas d'estimation : précise l'aliment ou saisis les calories."
                                auto != null -> "≈ ${auto!!.nutrients.kcal.roundToInt()} kcal · ${auto!!.source}"
                                name.isBlank() -> "Les calories se calculent automatiquement."
                                else -> "Aliment inconnu du catalogue" + if (hasAi) " : touche Estimer." else " : saisis les calories."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Night.Muted,
                            modifier = Modifier.weight(1f),
                        )
                        if (estimating) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else if (hasAi) {
                            TextButton(
                                enabled = name.isNotBlank(),
                                onClick = {
                                    estimating = true
                                    scope.launch {
                                        val e = vm.estimateFood(name, foods)
                                        estimating = false
                                        failed = e == null
                                        if (e != null) {
                                            auto = e
                                            kcal = ""; protein = ""; carbs = ""; fat = ""
                                        }
                                    }
                                },
                            ) { Text("Estimer (IA)") }
                        }
                    }
                }
                item { DialogNumber("kcal (auto : ${k.roundToInt()})", kcal, Modifier.fillMaxWidth()) { kcal = it } }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DialogNumber("Prot. ${Fmt.dec(p)}", protein, Modifier.weight(1f)) { protein = it }
                        DialogNumber("Gluc. ${Fmt.dec(c)}", carbs, Modifier.weight(1f)) { carbs = it }
                        DialogNumber("Lip. ${Fmt.dec(l)}", fat, Modifier.weight(1f)) { fat = it }
                    }
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MealSlot.entries.forEach { s -> FilterChip(selected = slot == s, onClick = { slot = s }, label = { Text(s.label) }) }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().clickable { keep = !keep }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keep, { keep = it })
                        Text("Garder dans mes aliments", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid && !estimating,
                onClick = {
                    onSave(MealPlan.quickFood("custom_${System.currentTimeMillis()}", name, k, p, c, l, keep), slot)
                },
            ) { Text("Ajouter ${k.roundToInt()} kcal") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun DialogNumber(label: String, value: String, modifier: Modifier, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

// --- Écarts et sorties ---

private fun signed(v: Int) = if (v > 0) "+$v" else "$v"

private fun dayLabel(d: Long) = shortFmt.format(LocalDate.ofEpochDay(d))

/**
 * Écart du jour : propose de le répartir sur les jours de repos suivants (ou, pour une sortie à venir, de mettre
 * des calories de côté les jours d'avant), ou de le laisser filer. Affiche aussi les ajustements reçus d'autres jours.
 */
@Composable
private fun BalanceCard(
    day: Long,
    today: Long,
    eatenKcal: Double,
    baseKcal: Int,
    bmr: Int,
    smoothings: List<com.mathieu.madcuisine.data.Smoothing>,
    loadOf: (Long) -> DayLoad,
) {
    val own = smoothings.filter { it.sourceDay == day }
    val incoming = smoothings.filter { it.sourceDay != day && (it.shifts[day] ?: 0) != 0 }
    val pending = MealBalance.pendingExcess(day, eatenKcal, baseKcal, smoothings)
    val future = day > today
    val canAct = pending >= MealBalance.MIN_EXCESS && day > today - MealBalance.CATCH_UP_DAYS
    val plan = when {
        !canAct -> null
        future -> MealBalance.bank(day, pending, baseKcal, bmr, loadOf, smoothings, today)
        else -> MealBalance.catchUp(day, pending, baseKcal, bmr, loadOf, smoothings, today)
    }
    if (own.isNotEmpty() || incoming.isNotEmpty() || plan != null) {
        NightCard {
            if (incoming.isNotEmpty()) {
                Eyebrow("Objectif ajusté")
                incoming.forEach { sm ->
                    val v = sm.shifts[day] ?: 0
                    val why = if (sm.kind == SmoothingKind.BANK) "mis de côté pour la sortie du ${dayLabel(sm.sourceDay)}"
                    else "compensation de l'écart du ${dayLabel(sm.sourceDay)}"
                    Text("${signed(v)} kcal : $why", style = MaterialTheme.typography.bodySmall.merge(NumberStyle))
                }
                Text(
                    "Protéines inchangées : la baisse porte sur les glucides et les lipides. Aucun repas à sauter.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Night.Muted,
                )
            }
            if (own.isNotEmpty()) {
                if (incoming.isNotEmpty()) HorizontalDivider(color = Night.Line)
                Eyebrow(if (own.any { it.kind == SmoothingKind.BANK }) "Sortie prévue" else "Écart du jour")
                own.forEach { sm ->
                    val others = sm.shifts.filterKeys { it != day }.toSortedMap()
                    val text = when (sm.kind) {
                        SmoothingKind.IGNORED -> "Écart de ${signed(sm.absorbed)} kcal laissé filer, sans compensation."
                        SmoothingKind.BANK -> "${signed(sm.shifts[day] ?: 0)} kcal mis de côté : " +
                            others.entries.joinToString(", ") { "${dayLabel(it.key)} ${signed(it.value)}" } +
                            if (sm.absorbed > 0) ". ${sm.absorbed} kcal laissés filer." else "."
                        SmoothingKind.CATCH_UP -> "Écart de ${signed(sm.absorbed)} kcal réparti : " +
                            others.entries.joinToString(", ") { "${dayLabel(it.key)} ${signed(it.value)}" } +
                            (sm.absorbed + others.values.sum()).let { rest -> if (rest > 0) ". $rest kcal laissés filer." else "." }
                    }
                    Text(text, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { MealPlanStore.removeSmoothings(day) }) { Text("Annuler l'ajustement") }
            }
            if (plan != null) {
                if (own.isNotEmpty() || incoming.isNotEmpty()) HorizontalDivider(color = Night.Line)
                Eyebrow(if (future) "Sortie à venir" else "Écart", color = Night.AccentText)
                Text(
                    if (future) "Ce jour-là, ${signed(pending)} kcal au-dessus de l'objectif."
                    else "${signed(pending)} kcal au-dessus de l'objectif ce jour-là.",
                    fontWeight = FontWeight.SemiBold,
                )
                if (plan.smoothed > 0) {
                    Text(
                        (if (future) "Proposition : mettre de côté " else "Proposition : alléger ") +
                            plan.shifts.filterKeys { it != day }.toSortedMap().entries.joinToString(", ") { "${dayLabel(it.key)} ${signed(it.value)}" } +
                            " kcal.",
                        style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                    )
                    if (plan.left > 0) {
                        Text(
                            "Les ${plan.left} kcal restants ne sont pas compensés : un repas isolé ne change pas la tendance de poids.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Night.Muted,
                        )
                    }
                } else {
                    Text(
                        "Pas de jour de repos dans les jours qui viennent pour compenser sans gêner l'entraînement : mieux vaut laisser filer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Night.Muted,
                    )
                }
                Text(
                    "Au plus −10 % par jour, seulement les jours de repos (−5 % les jours d'entraînement facile), jamais sous le " +
                        "métabolisme de base, protéines inchangées. Pas de repas sauté ni de séance « pour brûler ».",
                    style = MaterialTheme.typography.labelSmall,
                    color = Night.Muted,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = {
                        MealPlanStore.addSmoothing(com.mathieu.madcuisine.data.Smoothing(day, SmoothingKind.IGNORED, pending))
                    }) { Text("Laisser filer") }
                    if (plan.smoothed > 0) {
                        TextButton(onClick = {
                            val kind = if (future) SmoothingKind.BANK else SmoothingKind.CATCH_UP
                            MealPlanStore.addSmoothing(MealBalance.record(day, kind, pending, plan))
                        }) { Text(if (future) "Mettre de côté" else "Répartir") }
                    }
                }
            }
        }
    }
}

/** Choix d'un repas pris dehors (estimations moyennes) et de sa taille. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutingPicker(slot: MealSlot, onPick: (Food, Double) -> Unit, onDismiss: () -> Unit) {
    var size by remember { mutableStateOf(1.0) }
    val outings = remember { MealPlan.catalog.filter { it.category == FoodCategory.OUTING } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Repas pris dehors · ${slot.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Estimation moyenne d'un repas entier : inutile de tout peser, un ordre de grandeur suffit.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Night.Muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MealPlan.outingSizes.forEach { (label, s) ->
                        FilterChip(selected = size == s, onClick = { size = s }, label = { Text(label) })
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                    items(outings, key = { it.id }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(f, size) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(f.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(
                                "≈ ${((f.kcal * size) / 10).roundToInt() * 10} kcal",
                                style = MaterialTheme.typography.labelMedium.merge(NumberStyle),
                                color = Night.Muted,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}
