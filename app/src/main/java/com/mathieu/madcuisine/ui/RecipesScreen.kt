package com.mathieu.madcuisine.ui

import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.mathieu.madcuisine.ai.HouseholdAi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.runtime.mutableStateListOf
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.Component
import com.mathieu.madcuisine.data.Ingredient
import com.mathieu.madcuisine.data.Promos
import com.mathieu.madcuisine.data.Recipe
import com.mathieu.madcuisine.data.RecipeCatalog
import com.mathieu.madcuisine.planner.Compatibility
import java.util.UUID

@Composable
fun RecipesScreen(vm: AppViewModel, onBack: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var quickOnly by remember { mutableStateOf(false) }
    var mineOnly by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<Recipe?>(null) }
    var editing by remember { mutableStateOf<Recipe?>(null) }
    var aiOpen by remember { mutableStateOf(false) }
    var aiBase by remember { mutableStateOf<Recipe?>(null) }
    var pantryOpen by remember { mutableStateOf(false) }
    val book = vm.book(s)
    var promoOnly by remember { mutableStateOf(false) }
    val promos = remember(s.promos, s.promosDay) { Promos.byFood(Promos.current(s.promos, s.promosDay, LocalDate.now().toEpochDay())) }
    fun onPromo(r: Recipe) = r.ingredients.map { it.foodId }.filter { it in promos }
    val list = RecipeCatalog.search(book.recipes, query)
        .filter { !quickOnly || it.activeMin <= s.settings.maxMinWeekday }
        .filter { !mineOnly || it.custom }
        .let { l -> if (promoOnly) l.filter { onPromo(it).isNotEmpty() }.sortedByDescending { onPromo(it).size } else l }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                ScreenHeader("Recettes", eyebrow = "${list.size} sur ${book.recipes.size}", modifier = Modifier.weight(1f)) {
                    IconButton(onClick = { pantryOpen = true }) {
                        Icon(Icons.Filled.Kitchen, "Cuisiner avec mon stock et les promos")
                    }
                    IconButton(onClick = { aiBase = null; aiOpen = true }) {
                        Icon(Icons.Filled.Psychology, "Créer avec l'IA")
                    }
                    IconButton(onClick = { editing = Recipe("r_" + UUID.randomUUID().toString().take(8), "", 15, 20, emptyList(), custom = true) }) {
                        Icon(Icons.Filled.Add, "Nouvelle recette")
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text("Nom, ingrédient, « végétarien »…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = quickOnly, onClick = { quickOnly = !quickOnly }, label = { Text("≤ ${s.settings.maxMinWeekday} min") })
                    FilterChip(selected = mineOnly, onClick = { mineOnly = !mineOnly }, label = { Text("Mes recettes") })
                    if (promos.isNotEmpty()) FilterChip(selected = promoOnly, onClick = { promoOnly = !promoOnly }, label = { Text("En promo") })
                }
            }
        }
        items(list, key = { it.id }) { r ->
            val blocked = s.members.filter { !Compatibility.fit(r, it).ok }.map { it.name }
            val missing = if (s.settings.canMake(r.needs)) null else needsText(r)
            NightCard(onClick = { shown = r }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, fontWeight = FontWeight.Medium)
                        val info = buildList {
                            add("${r.activeMin} min actives")
                            if (r.keepsDays > 0) add("se garde ${r.keepsDays} j")
                            if (r.bases.isNotEmpty()) add("batch")
                            if (r.custom) add("perso")
                        }
                        Text(info.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                        if (blocked.isNotEmpty()) {
                            Text("Pas pour : " + blocked.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Night.Bad)
                        }
                        missing?.let { Text("Il faut : $it", style = MaterialTheme.typography.bodySmall, color = Night.Bad) }
                        val cheap = onPromo(r)
                        if (cheap.isNotEmpty()) {
                            Text(
                                "En promo : " + cheap.joinToString(", ") { Fmt.foodName(it).substringBefore(" (").lowercase() },
                                style = MaterialTheme.typography.bodySmall,
                                color = Night.Good,
                            )
                        }
                    }
                    Text("${RecipeCatalog.kcal(r)} kcal", style = MaterialTheme.typography.bodySmall, color = Night.Soft)
                }
            }
        }
    }

    shown?.let { r ->
        RecipeDetail(
            vm,
            r,
            onEdit = { editing = r.copy(custom = true); shown = null },
            onAiAdapt = { aiBase = r; aiOpen = true; shown = null },
            onDismiss = { shown = null },
        )
    }
    if (aiOpen) {
        AiRecipeDialog(
            vm = vm,
            base = aiBase,
            onSaved = { r -> aiOpen = false; shown = r },
            onEdit = { r -> aiOpen = false; editing = r },
            onDismiss = { aiOpen = false },
        )
    }
    if (pantryOpen) PantryDialog(vm, onDismiss = { pantryOpen = false })
    editing?.let { r ->
        RecipeEditor(vm, r, onDismiss = { editing = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeDetail(vm: AppViewModel, r: Recipe, onEdit: () -> Unit, onAiAdapt: () -> Unit, onDismiss: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val ctx = vm.context(s)
    val promos = remember(s.promos, s.promosDay) { Promos.byFood(Promos.current(s.promos, s.promosDay, LocalDate.now().toEpochDay())) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Night.Bg) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Fermer") }
                    Text(r.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("${r.activeMin} min actives")
                    Pill("${r.totalMin} min au total")
                    Pill(if (r.keepsDays > 0) "Se garde ${r.keepsDays} j" else "À manger tout de suite")
                    if (r.freezes) Pill("Se congèle")
                    if (r.needs.isNotEmpty()) {
                        Pill(needsText(r), if (s.settings.canMake(r.needs)) Night.Soft else Night.Bad)
                    }
                    r.faster.filterKeys { it in s.settings.appliances }.forEach { (a, min) -> Pill("${a.label} : −$min min", Night.Good, Night.GoodContainer) }
                    r.tags.forEach { Pill(it) }
                }
                NightCard {
                    Eyebrow("Pour une portion adulte · ${RecipeCatalog.kcal(r)} kcal")
                    r.ingredients.forEach { i ->
                        Row {
                            Column(Modifier.weight(1f)) {
                                Text(Fmt.foodName(i.foodId) + if (i.optional) " (facultatif)" else "")
                                i.substitute?.let { Text("ou ${Fmt.foodName(it).lowercase()}", style = MaterialTheme.typography.bodySmall, color = Night.Muted) }
                                promos[i.foodId]?.let { list ->
                                    Text(
                                        "Promo : " + list.first() + if (list.size > 1) " (+${list.size - 1})" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Night.Good,
                                    )
                                }
                            }
                            Text(Fmt.qty(i.foodId, i.grams), fontWeight = FontWeight.Medium)
                        }
                    }
                }
                if (r.bases.isNotEmpty()) {
                    NightCard {
                        Eyebrow("Plus rapide avec le batch")
                        r.bases.forEach { (id, saved) ->
                            Text("${ctx.basesById[id]?.name ?: id} : −$saved min", color = Night.Soft)
                        }
                    }
                }
                if (r.steps.isNotEmpty()) {
                    NightCard {
                        Eyebrow("Étapes")
                        r.steps.forEachIndexed { i, step -> Text("${i + 1}. $step") }
                    }
                }
                if (s.members.isNotEmpty()) {
                    NightCard {
                        Eyebrow("Pour le foyer")
                        s.members.forEach { m ->
                            val fit = Compatibility.fit(r, m)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.name)
                                    Text(
                                        when {
                                            !fit.ok -> fit.reason ?: "Impossible"
                                            fit.variations.isEmpty() -> "Plat tel quel"
                                            else -> fit.variations.joinToString(", ", transform = ::variationText)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (fit.ok) Night.Muted else Night.Bad,
                                    )
                                }
                                FilterChip(
                                    selected = r.id in m.favoriteRecipes,
                                    onClick = { vm.toggleFavorite(m.id, r.id) },
                                    label = { Text("Favori") },
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onEdit) { Text(if (r.custom) "Modifier" else "Adapter (copie perso)") }
                    TextButton(onClick = onAiAdapt) { Text("Adapter avec l'IA") }
                    if (r.custom) TextButton(onClick = { confirmDelete = true }) { Text("Supprimer", color = Night.Bad) }
                }
            }
        }
    }
    if (confirmDelete) {
        ConfirmDeleteDialog(
            "Supprimer « ${r.name} » ?",
            "La recette disparaît pour tout le foyer.",
            onConfirm = { vm.deleteRecipe(r.id); onDismiss() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Création ou modification d'une recette perso (une recette intégrée modifiée devient une copie perso de même id). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecipeEditor(vm: AppViewModel, initial: Recipe, onDismiss: () -> Unit) {
    var r by remember { mutableStateOf(initial) }
    var active by remember { mutableStateOf(initial.activeMin.toString()) }
    var total by remember { mutableStateOf(initial.totalMin.toString()) }
    var keeps by remember { mutableStateOf(initial.keepsDays.toString()) }
    var steps by remember { mutableStateOf(initial.steps.joinToString("\n")) }
    var tags by remember { mutableStateOf(initial.tags.joinToString(", ")) }
    var picking by remember { mutableStateOf(false) }

    fun result(): Recipe {
        val a = active.toIntOrNull()?.coerceIn(1, 300) ?: r.activeMin
        return r.copy(
            name = r.name.trim(),
            activeMin = a,
            totalMin = maxOf(a, total.toIntOrNull() ?: r.totalMin),
            keepsDays = keeps.toIntOrNull()?.coerceIn(0, 7) ?: 0,
            steps = steps.lines().map { it.trim() }.filter { it.isNotEmpty() },
            tags = tags.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() },
            custom = true,
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Night.Bg) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Fermer") }
                    Text("Recette", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    TextButton(
                        enabled = r.name.isNotBlank() && r.ingredients.isNotEmpty(),
                        onClick = { vm.saveRecipe(result()); onDismiss() },
                    ) { Text("Enregistrer") }
                }
                OutlinedTextField(r.name, { v -> r = r.copy(name = v) }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IntField("Min actives", active, Modifier.weight(1f)) { active = it }
                    IntField("Min au total", total, Modifier.weight(1f)) { total = it }
                    IntField("Se garde (j)", keeps, Modifier.weight(1f)) { keeps = it }
                }
                SwitchRow("Se congèle", null, r.freezes) { on -> r = r.copy(freezes = on) }

                NightCard {
                    Eyebrow("Ingrédients pour une portion adulte (g)")
                    r.ingredients.forEachIndexed { idx, ing -> IngredientRow(ing, onChange = { n -> r = r.copy(ingredients = r.ingredients.toMutableList().also { it[idx] = n }) }) {
                        r = r.copy(ingredients = r.ingredients.filterIndexed { i, _ -> i != idx })
                    } }
                    TextButton(onClick = { picking = true }) { Text("Ajouter un ingrédient") }
                }
                OutlinedTextField(steps, { steps = it }, label = { Text("Étapes (une par ligne)") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(tags, { tags = it }, label = { Text("Étiquettes (rapide, enfants, été…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (picking) {
        FoodPicker(
            title = "Ingrédient",
            exclude = r.ingredients.map { it.foodId },
            vm = vm,
            all = true,
            onPick = { id -> r = r.copy(ingredients = r.ingredients + Ingredient(id, 100.0, guessComponent(id))) },
            onDismiss = { picking = false },
        )
    }
}

/** « Four ou air fryer · mixeur ». */
fun needsText(r: Recipe): String =
    r.needs.joinToString(" · ") { group -> group.joinToString(" ou ") { it.label.lowercase() } }.replaceFirstChar { it.uppercase() }

private fun guessComponent(foodId: String): Component = when (com.mathieu.madcuisine.data.Ingredients.foods[foodId]?.category) {
    com.mathieu.madcuisine.data.FoodCategory.PROTEIN -> Component.PROTEIN
    com.mathieu.madcuisine.data.FoodCategory.STARCH -> Component.STARCH
    com.mathieu.madcuisine.data.FoodCategory.VEGETABLE, com.mathieu.madcuisine.data.FoodCategory.FRUIT -> Component.VEGETABLE
    com.mathieu.madcuisine.data.FoodCategory.DAIRY -> Component.TOPPING
    else -> Component.SAUCE
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IngredientRow(ing: Ingredient, onChange: (Ingredient) -> Unit, onRemove: () -> Unit) {
    var grams by remember(ing.foodId) { mutableStateOf(ing.grams.toInt().toString()) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Fmt.foodName(ing.foodId), Modifier.weight(1f))
            OutlinedTextField(
                grams,
                { v ->
                    grams = v.filter { it.isDigit() }.take(4)
                    grams.toIntOrNull()?.let { onChange(ing.copy(grams = it.toDouble())) }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(90.dp),
            )
            IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Retirer") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Component.entries.forEach { c ->
                FilterChip(selected = ing.component == c, onClick = { onChange(ing.copy(component = c)) }, label = { Text(c.label) })
            }
            FilterChip(selected = ing.optional, onClick = { onChange(ing.copy(optional = !ing.optional)) }, label = { Text("Facultatif") })
        }
    }
}

@Composable
private fun IntField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        { v -> onChange(v.filter { it.isDigit() }.take(3)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

/** Recette créée ou adaptée par l'IA : demande, aperçu vérifié, puis enregistrement (ou retouche dans l'éditeur). */
@Composable
private fun AiRecipeDialog(vm: AppViewModel, base: Recipe?, onSaved: (Recipe) -> Unit, onEdit: (Recipe) -> Unit, onDismiss: () -> Unit) {
    var request by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<HouseholdAi.RecipeResult?>(null) }
    val scope = rememberCoroutineScope()
    val hasKey = vm.hasAi
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(if (base == null) "Créer une recette avec l'IA" else "Adapter « ${base.name} »") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasKey) {
                    Text("Ajoute d'abord ta clé d'API dans Foyer › IA.", color = Night.AccentText)
                } else {
                    OutlinedTextField(
                        request,
                        { request = it },
                        label = { Text(if (base == null) "Ce que tu veux" else "Ce qu'il faut changer") },
                        placeholder = {
                            Text(
                                if (base == null) "Avec ce qu'il y a dans le frigo : 2 courgettes, du jambon, des œufs…"
                                else "Version végétarienne, plus rapide, sans four…",
                            )
                        },
                        minLines = 2,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (loading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("L'IA cuisine…", style = MaterialTheme.typography.bodySmall, color = Night.Soft)
                        }
                    }
                    result?.let { res ->
                        res.recipe?.let { r -> AiRecipePreview(r) }
                        res.warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = Night.AccentText) }
                    }
                }
            }
        },
        confirmButton = {
            val r = result?.recipe
            Row {
                if (hasKey && !loading) {
                    TextButton(onClick = {
                        scope.launch {
                            loading = true
                            result = null
                            result = vm.aiRecipe(request, base)
                            loading = false
                        }
                    }) { Text(if (result == null) "Proposer" else "Autre proposition") }
                }
                if (r != null && !loading) {
                    TextButton(onClick = { onEdit(r) }) { Text("Retoucher") }
                    TextButton(onClick = { vm.saveRecipe(r); onSaved(r) }) { Text("Enregistrer") }
                }
            }
        },
        dismissButton = { if (!loading) TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

/** Recettes proposées par l'IA à partir du stock de la maison et des promos relevées sur le drive. */
@Composable
private fun PantryDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    var stock by remember { mutableStateOf(s.stock) }
    var useStock by remember { mutableStateOf(true) }
    var usePromos by remember { mutableStateOf(s.promos.isNotEmpty()) }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<HouseholdAi.RecipesResult?>(null) }
    val saved = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    val canAsk = (useStock && stock.isNotBlank()) || (usePromos && s.promos.isNotEmpty())
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text("Stock et promos") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!vm.hasAi) {
                    Text("Ajoute d'abord ta clé d'API dans Foyer › IA.", color = Night.AccentText)
                } else {
                    OutlinedTextField(
                        stock,
                        { stock = it; vm.setStock(it) },
                        label = { Text("Ce que j'ai déjà") },
                        placeholder = { Text("2 courgettes surgelées, des œufs, du riz, une boîte de thon…") },
                        minLines = 3,
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SwitchRow("Utiliser mon stock", null, useStock) { useStock = it }
                    SwitchRow(
                        "Utiliser les promos",
                        if (s.promos.isEmpty()) "Aucune relevée : Courses › Promos Leclerc"
                        else "${s.promos.size} produits relevés le ${LocalDate.ofEpochDay(s.promosDay).format(DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE))}",
                        usePromos,
                    ) { usePromos = it }
                    if (s.promos.isNotEmpty()) TextButton(onClick = { vm.clearPromos() }) { Text("Effacer les promos") }
                    if (loading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("L'IA cuisine…", style = MaterialTheme.typography.bodySmall, color = Night.Soft)
                        }
                    }
                    result?.let { res ->
                        res.recipes.forEach { r ->
                            AiRecipePreview(r)
                            TextButton(enabled = r.id !in saved, onClick = { vm.saveRecipe(r); saved += r.id }) {
                                Text(if (r.id in saved) "Enregistrée" else "Enregistrer")
                            }
                        }
                        res.warnings.take(5).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = Night.AccentText) }
                    }
                }
            }
        },
        confirmButton = {
            if (vm.hasAi && !loading) {
                TextButton(enabled = canAsk, onClick = {
                    scope.launch {
                        loading = true
                        result = null
                        saved.clear()
                        result = vm.aiPantryRecipes(useStock, usePromos)
                        loading = false
                    }
                }) { Text("Proposer") }
            }
        },
        dismissButton = { if (!loading) TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
private fun AiRecipePreview(r: Recipe) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(r.name, style = MaterialTheme.typography.titleMedium)
        Text(
            listOfNotNull(
                "${r.activeMin} min actives",
                "${r.totalMin} min au total",
                if (r.keepsDays > 0) "se garde ${r.keepsDays} j" else null,
                r.needs.takeIf { it.isNotEmpty() }?.let { needsText(r) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = Night.Muted,
        )
        Text("Pour une portion adulte :", style = MaterialTheme.typography.bodySmall, color = Night.Muted)
        r.ingredients.forEach { i ->
            val extra = listOfNotNull(
                if (i.optional) "facultatif" else null,
                i.substitute?.let { "ou ${Fmt.foodName(it).lowercase()}" },
            ).joinToString(", ")
            Text(
                "• ${Fmt.foodName(i.foodId)} — ${i.grams.roundToInt()} g" + if (extra.isNotEmpty()) " ($extra)" else "",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        r.steps.forEachIndexed { n, step -> Text("${n + 1}. $step", style = MaterialTheme.typography.bodySmall, color = Night.Soft) }
    }
}
