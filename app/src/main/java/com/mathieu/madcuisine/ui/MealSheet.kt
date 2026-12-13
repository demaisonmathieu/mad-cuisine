package com.mathieu.madcuisine.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.planner.Plate
import com.mathieu.madcuisine.planner.PortionSplitter
import com.mathieu.madcuisine.planner.Variation
import com.mathieu.madcuisine.planner.WeekPlanner
import kotlin.math.roundToInt

/** Détail d'une case de la semaine : assiettes de chacun, présences, verrou, autres recettes possibles. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MealSheet(vm: AppViewModel, slot: Int, onDismiss: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val monday by vm.monday.collectAsStateWithLifecycle()
    val week = vm.week(s, monday)
    val ctx = remember(s, monday) { vm.context(s) }
    val meal = week.meals.firstOrNull { it.slot == slot }
    val recipe = meal?.recipeId?.let { ctx.recipesById[it] }
    val alternatives = remember(s, monday, slot) { vm.alternatives(slot) }
    val present = WeekPlanner.attendees(s.members, week, slot)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Night.Surface) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Eyebrow(Fmt.slot(monday, slot))
            Text(recipe?.name ?: "Pas de recette", style = MaterialTheme.typography.headlineSmall)
            if (meal != null && recipe != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (meal.isLeftover) {
                        Pill("Restes du dîner de ${Fmt.day(monday, meal.leftoverFromDay ?: 0).lowercase()}", Night.Good, Night.GoodContainer)
                    } else {
                        Pill("${Fmt.minutes(meal.cookMin)} en cuisine")
                        Pill("${Fmt.minutes(recipe.totalMin)} au total")
                        if (meal.leftoverFor.isNotEmpty()) Pill("Cuisiné en double pour demain midi", Night.Good, Night.GoodContainer)
                        meal.usesBases.mapNotNull { ctx.basesById[it] }.forEach { Pill("Batch : ${it.name.lowercase()}", Night.AccentText, Night.AccentContainer) }
                    }
                }
                Eyebrow("Assiettes")
                val plates = meal.attendees.mapNotNull { ctx.membersById[it] }.map { PortionSplitter.plate(recipe, it, meal.meal) }
                plates.forEach { PlateCard(it) }
            }

            Eyebrow("Qui mange ?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                s.members.forEach { m ->
                    val on = m.id in present
                    FilterChip(selected = on, onClick = { vm.setPresent(m.id, slot, !on) }, label = { Text(m.name) })
                }
            }

            if (meal != null && !meal.isLeftover) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Garder ce repas")
                        Text("Il ne change pas quand on régénère la semaine", style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                    }
                    Switch(checked = meal.locked, onCheckedChange = { vm.toggleLock(slot) })
                }
            }

            HorizontalDivider(color = Night.Line)
            Eyebrow("Changer pour")
            if (present.isEmpty()) Text("Personne n'est présent à ce repas.", color = Night.Muted)
            alternatives.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clickable { vm.replaceMeal(slot, c.recipe.id) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.recipe.name, fontWeight = FontWeight.Medium)
                        val extra = buildList {
                            if (c.usesBases.isNotEmpty()) add("batch")
                            if (c.recipe.keepsDays >= 1) add("se garde ${c.recipe.keepsDays} j")
                            addAll(c.recipe.tags.take(2))
                        }
                        if (extra.isNotEmpty()) Text(extra.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                    }
                    Pill(Fmt.minutes(c.cookMin), color = if (c.overTime) Night.Bad else Night.Soft)
                }
            }
            if (meal?.recipeId != null) {
                TextButton(onClick = { vm.replaceMeal(slot, null) }) { Text("Retirer la recette (repas libre)") }
            }
        }
    }
}

@Composable
fun PlateCard(p: Plate) {
    NightCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.memberName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                "${p.nutrients.kcal.roundToInt()} kcal · ${p.nutrients.protein.roundToInt()} g prot.",
                style = MaterialTheme.typography.bodySmall,
                color = Night.Soft,
            )
        }
        Text(p.items.joinToString(" · ") { "${Fmt.foodName(it.foodId)} ${Fmt.qty(it.foodId, it.grams)}" }, color = Night.Soft)
        if (p.variations.isNotEmpty()) {
            Text(p.variations.joinToString(" · ", transform = ::variationText), style = MaterialTheme.typography.bodySmall, color = Night.AccentText)
        }
    }
}

fun variationText(v: Variation): String {
    val from = Fmt.foodName(v.from).lowercase()
    return if (v.to == null) "sans $from" else "${Fmt.foodName(v.to).lowercase()} au lieu de $from"
}
