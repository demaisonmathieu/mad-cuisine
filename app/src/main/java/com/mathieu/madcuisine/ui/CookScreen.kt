package com.mathieu.madcuisine.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.BatchSession
import com.mathieu.madcuisine.data.PlannedMeal
import com.mathieu.madcuisine.data.WeekPlan
import com.mathieu.madcuisine.planner.PlanContext
import com.mathieu.madcuisine.planner.PortionSplitter
import java.time.LocalDate

private const val BATCH = -10

/** Ce qu'il y a à cuisiner : repas du jour choisi (quantités pour tous, assiettes, étapes) ou séance de batch. */
@Composable
fun CookScreen(vm: AppViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val monday by vm.monday.collectAsStateWithLifecycle()
    val week = vm.week(s, monday)
    val ctx = remember(s, monday) { vm.context(s) }
    val todayIndex = (LocalDate.now().toEpochDay() - monday).toInt()
    var day by remember(monday) { mutableIntStateOf(if (todayIndex in 0..6) todayIndex else 0) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ScreenHeader("En cuisine", eyebrow = Fmt.week(monday)) }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (week.batch != null) item {
                    FilterChip(selected = day == BATCH, onClick = { day = BATCH }, label = { Text("Batch") })
                }
                items((0..6).toList()) { d ->
                    val label = Fmt.date(monday, d).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.FRANCE)
                    FilterChip(selected = day == d, onClick = { day = d }, label = { Text(label.replaceFirstChar { it.uppercase() }) })
                }
            }
        }
        if (week.meals.isEmpty()) {
            item { Text("Aucun menu pour cette semaine : génère-le dans l'onglet Semaine.", color = Night.Muted) }
        } else if (day == BATCH) {
            week.batch?.let { b -> item { BatchCard(vm, ctx, week, b) } }
        } else {
            val meals = week.meals.filter { it.day == day && it.recipeId != null }
            if (meals.isEmpty()) item { Text("Rien de prévu ce jour-là.", color = Night.Muted) }
            items(meals, key = { it.slot }) { m -> MealCookCard(ctx, monday, m) }
        }
    }
}

@Composable
private fun MealCookCard(ctx: PlanContext, monday: Long, m: PlannedMeal) {
    val recipe = ctx.recipesById[m.recipeId]
    if (recipe == null) {
        Text("Recette introuvable", color = Night.Muted)
    } else if (m.isLeftover) {
        NightCard {
            Eyebrow(m.meal.label)
            Text(recipe.name, style = MaterialTheme.typography.titleLarge)
            Text("Restes du dîner de ${Fmt.day(monday, m.leftoverFromDay ?: 0).lowercase()} : à réchauffer.", color = Night.Good)
            PortionSplitter.plates(m, recipe, ctx.membersById).forEach { PlateCard(it) }
        }
    } else {
        CookedMeal(ctx, m, recipe)
    }
}

@Composable
private fun CookedMeal(ctx: PlanContext, m: PlannedMeal, recipe: com.mathieu.madcuisine.data.Recipe) {
    val plates = PortionSplitter.plates(m, recipe, ctx.membersById)
    NightCard {
        Eyebrow(m.meal.label)
        Text(recipe.name, style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("${Fmt.minutes(m.cookMin)} en cuisine")
            Pill("${Fmt.minutes(recipe.totalMin)} au total")
        }
        val forLater = m.leftoverFor.size
        Text(
            "Pour ${m.attendees.size} personne${if (m.attendees.size > 1) "s" else ""}" +
                if (forLater > 0) " + $forLater part${if (forLater > 1) "s" else ""} pour demain midi (à mettre en boîte)" else "",
            color = Night.Soft,
        )
        val ready = m.usesBases.mapNotNull { ctx.basesById[it] }
        if (ready.isNotEmpty()) {
            Text("Déjà prêt grâce au batch : " + ready.joinToString(", ") { it.name.lowercase() }, color = Night.AccentText)
        }

        Eyebrow("Quantités à préparer")
        PortionSplitter.cookList(plates).forEach { item ->
            val fromBatch = ready.any { item.foodId in it.foodIds }
            Row {
                Text(Fmt.foodName(item.foodId) + if (fromBatch) " (batch)" else "", modifier = Modifier.weight(1f), color = if (fromBatch) Night.Muted else Night.Text)
                Text(Fmt.qty(item.foodId, item.grams), fontWeight = FontWeight.Medium)
            }
        }

        if (recipe.steps.isNotEmpty()) {
            Eyebrow("Étapes")
            recipe.steps.forEachIndexed { i, step -> Text("${i + 1}. $step") }
        }
        Eyebrow("Assiettes")
        plates.forEach { PlateCard(it) }
    }
}

@Composable
private fun BatchCard(vm: AppViewModel, ctx: PlanContext, week: WeekPlan, b: BatchSession) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    NightCard(highlight = true) {
        Eyebrow("Batch cooking · ${Fmt.batchDay(week.monday, b.day)}")
        Text("Environ ${Fmt.minutes(b.durationMin)}", style = MaterialTheme.typography.titleLarge)
        Text(
            "Commence par ce qui cuit longtemps ; le reste se prépare pendant les cuissons.",
            style = MaterialTheme.typography.bodySmall,
            color = Night.Soft,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        b.steps.forEach { step ->
            val base = ctx.basesById[step.baseId]
            val done = step.baseId in week.batchDone
            val grams = b.items.firstOrNull { it.baseId == step.baseId }?.grams ?: emptyMap()
            val users = week.meals.filter { step.baseId in it.usesBases }
            NightCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = done, onCheckedChange = { vm.toggleBatchDone(step.baseId) })
                    Column(Modifier.weight(1f)) {
                        Text(
                            step.name,
                            style = MaterialTheme.typography.titleMedium,
                            textDecoration = if (done) TextDecoration.LineThrough else null,
                        )
                        Text(
                            "À ${Fmt.minutes(step.startMin)} · ${step.equipment.label.lowercase()} · ${step.activeMin} min actives sur ${step.totalMin}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Night.Muted,
                        )
                    }
                }
                grams.forEach { (foodId, g) ->
                    Row {
                        Text(Fmt.foodName(foodId), modifier = Modifier.weight(1f))
                        Text(Fmt.qty(foodId, g), fontWeight = FontWeight.Medium)
                    }
                }
                base?.steps?.forEachIndexed { i, txt -> Text("${i + 1}. $txt", color = Night.Soft) }
                if (users.isNotEmpty()) {
                    Text(
                        "Pour : " + users.joinToString(", ") { Fmt.slot(week.monday, it.slot).lowercase() },
                        style = MaterialTheme.typography.bodySmall,
                        color = Night.Muted,
                    )
                    base?.let {
                        Text(
                            "Se garde ${it.keepsDays} jours au frigo" + if (it.freezes) ", se congèle" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = Night.Muted,
                        )
                    }
                }
            }
        }
    }
    }
}
