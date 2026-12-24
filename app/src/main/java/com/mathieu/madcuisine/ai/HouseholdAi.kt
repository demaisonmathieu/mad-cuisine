package com.mathieu.madcuisine.ai

import com.mathieu.madcuisine.data.Appliance
import com.mathieu.madcuisine.data.Component
import com.mathieu.madcuisine.data.FoodCategory
import com.mathieu.madcuisine.data.FoodEstimator
import com.mathieu.madcuisine.data.Ingredient
import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.Recipe
import com.mathieu.madcuisine.data.Season
import com.mathieu.madcuisine.data.WeekPlan
import com.mathieu.madcuisine.planner.Compatibility
import com.mathieu.madcuisine.planner.PlanContext
import com.mathieu.madcuisine.planner.PortionSplitter
import com.mathieu.madcuisine.planner.WeekPlanner
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.roundToInt

/**
 * IA du foyer : consignes envoyées à l'IA (semaine, nouvelle recette, recette adaptée) et lecture de ses réponses.
 * Tout ce que rend l'IA est vérifié : aliments du catalogue (sinon rapprochés par leur nom, sinon retirés),
 * temps et quantités bornés, appareils connus ; la semaine passe ensuite par le planificateur
 * (allergies, régimes, équipement, restes, batch, portions par personne).
 */
object HouseholdAi {

    data class RecipeResult(val recipe: Recipe?, val warnings: List<String>)

    data class WeekResult(
        /** Case (jour × 2 + repas) → recette choisie. */
        val picks: Map<Int, String>,
        val newRecipes: List<Recipe>,
        val comment: String?,
        val warnings: List<String>,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val dayNames = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

    fun slotName(slot: Int): String = dayNames[slot / 2] + if (slot % 2 == 0) " midi" else " soir"

    // --- Consignes ---

    private fun householdText(ctx: PlanContext): String = buildString {
        appendLine("Foyer :")
        for (m in ctx.members) {
            val details = listOfNotNull(
                "${m.age} ans",
                if (m.isChild) "enfant" else null,
                "régime ${m.diet.label.lowercase()}",
                m.avoid.takeIf { it.isNotEmpty() }?.let { a -> "exclut " + a.joinToString(", ") { it.label.lowercase() } },
                m.dislikes.takeIf { it.isNotEmpty() }?.let { d -> "n'aime pas " + d.joinToString(", ") { foodLabel(it) } },
                m.likes.takeIf { it.isNotEmpty() }?.let { l -> "aime " + l.joinToString(", ") { foodLabel(it) } },
                "objectif ${m.goal.label.lowercase()}",
                "environ ${PortionSplitter.dailyKcal(m)} kcal/jour",
            )
            appendLine("- ${m.name} : ${details.joinToString(", ")}")
        }
        val s = ctx.settings
        appendLine(
            "Temps actif maximum par repas : ${s.maxMinWeekday} min en semaine, ${s.maxMinWeekend} min le week-end. " +
                "Équipement : ${s.appliances.joinToString(", ") { it.label.lowercase() }.ifEmpty { "plaques seulement" }}, ${s.burners} feux.",
        )
    }

    private fun seasonRule(month: Int): String {
        val names = listOf("", "janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
        return "Mois : ${names[month]}. Privilégie les fruits et légumes de saison en France. Hors saison, pas de légume qui ne se mange " +
            "que frais (tomate, concombre) ; les surgelés et les conserves sont permis toute l'année."
    }

    private fun foodLabel(id: String): String = Ingredients.foods[id]?.name ?: id

    /** Aliments utilisables dans une recette (id : nom), par rayon. */
    fun catalogText(): String = Ingredients.foods.values
        .filter { !it.quick && !it.custom }
        .sortedWith(compareBy({ it.category.ordinal }, { it.name }))
        .joinToString("\n") { "${it.id} : ${it.name}" }

    private val recipeFormat = """
        {"id": "identifiant_court", "name": "Nom de la recette", "activeMin": 15, "totalMin": 30, "keepsDays": 2,
         "freezes": false, "tags": ["rapide", "enfants"], "needs": [["OVEN", "AIRFRYER"]],
         "ingredients": [{"food": "id_du_catalogue", "grams": 120, "component": "PROTEIN", "optional": false, "substitute": "id_ou_null"}],
         "steps": ["Étape 1", "Étape 2"]}
    """.trimIndent()

    private val recipeRules = """
        Règles d'une recette :
        - "food" : uniquement un id de la liste d'aliments ci-dessous. "grams" : quantité pour UNE portion adulte, telle que mangée (féculents cuits).
        - "component" : PROTEIN (viande, poisson, œufs, légumineuses, tofu), STARCH (féculent), VEGETABLE, SAUCE (sauce, matière grasse, condiment), TOPPING (garniture qui se retire : fromage râpé, herbes, graines).
        - "optional": true pour ce qui peut être retiré sans gâcher le plat ; "substitute" : un aliment qui remplace celui-ci pour une personne qui ne peut pas le manger (ex. tofu pour le poulet).
        - "activeMin" : temps où l'on est occupé en cuisine ; "totalMin" : temps total, cuisson comprise. "keepsDays" : jours de conservation au frigo (0 si à manger tout de suite).
        - "needs" : appareils nécessaires, chaque groupe = l'un de ces appareils, parmi ${Appliance.entries.joinToString(", ") { it.name }}. Liste vide si une plaque suffit.
        - Recettes françaises du quotidien, simples, avec des produits de supermarché. 3 à 8 étapes courtes.
    """.trimIndent()

    private fun recipeLine(r: Recipe, ctx: PlanContext): String {
        val notFor = ctx.members.filter { !Compatibility.fit(r, it).ok }.map { it.name }
        return listOfNotNull(
            r.id,
            r.name,
            "${r.activeMin} min actives",
            if (r.keepsDays > 0) "se garde ${r.keepsDays} j" else null,
            r.tags.takeIf { it.isNotEmpty() }?.joinToString(" "),
            notFor.takeIf { it.isNotEmpty() }?.let { "pas pour ${it.joinToString(", ")}" },
        ).joinToString(" | ")
    }

    /** Consigne pour planifier la semaine : recettes existantes de préférence, quelques nouvelles si utile. */
    fun weekPrompt(ctx: PlanContext, week: WeekPlan, wish: String): String = buildString {
        appendLine("Tu planifies les repas d'une semaine pour un foyer, en limitant le temps passé en cuisine.")
        appendLine()
        append(householdText(ctx))
        val month = Season.monthOf(week.monday)
        appendLine(seasonRule(month))
        val s = ctx.settings
        if (s.batchEnabled) appendLine("Une séance de batch cooking prépare des bases (riz, légumes rôtis, sauce…) le ${if (s.batchDay in 0..6) dayNames[s.batchDay] else "dimanche"} : l'appli la calcule elle-même.")
        if (s.cookDouble) appendLine("Un dîner qui se garde est cuisiné en double et sert au déjeuner du lendemain : l'appli le fait elle-même, choisis quand même une recette pour chaque case.")
        appendLine()
        appendLine("Cases à remplir (numéro : convives) :")
        for (slot in 0 until 14) {
            val existing = week.meals.firstOrNull { it.slot == slot }
            if (existing != null && existing.locked) {
                appendLine("$slot (${slotName(slot)}) : déjà fixé, ${ctx.recipesById[existing.recipeId]?.name ?: "rien"}")
                continue
            }
            val att = WeekPlanner.attendees(ctx.members, week, slot).mapNotNull { ctx.membersById[it]?.name }
            if (att.isEmpty()) continue
            appendLine("$slot (${slotName(slot)}) : ${att.joinToString(", ")}")
        }
        if (ctx.recent.isNotEmpty()) {
            appendLine()
            appendLine("Servies les semaines précédentes (à éviter) : ${ctx.recent.mapNotNull { ctx.recipesById[it]?.name }.joinToString(", ")}")
        }
        appendLine()
        appendLine("Recettes disponibles (id | nom | temps | conservation | tags | exclusions) :")
        ctx.book.recipes.filter { s.canMake(it.needs) && Season.suits(it, month) }.forEach { appendLine(recipeLine(it, ctx)) }
        if (wish.isNotBlank()) {
            appendLine()
            appendLine("Demande du foyer pour cette semaine : ${wish.trim()}")
        }
        appendLine()
        appendLine(
            "Choisis une recette par case : variée (pas deux fois la même, protéines alternées), adaptée à tous les convives " +
                "(une recette « pas pour » quelqu'un ne va pas s'il est à table), dans le temps maximum, avec des ingrédients qui reviennent " +
                "dans la semaine pour limiter le gaspillage. Utilise surtout les recettes disponibles ; propose au plus 3 nouvelles recettes " +
                "si elles répondent mieux à la demande ou aux goûts.",
        )
        appendLine()
        appendLine(recipeRules)
        appendLine()
        appendLine("Aliments (id : nom) :")
        appendLine(catalogText())
        appendLine()
        appendLine("Réponds uniquement avec ce JSON, sans texte autour :")
        appendLine("""{"meals": [{"slot": 0, "recipe": "id_de_recette"}], "new_recipes": [$recipeFormat], "comment": "Une phrase sur la semaine"}""")
        append("Une nouvelle recette utilisée dans \"meals\" y est désignée par son \"id\".")
    }

    /** Consigne pour une nouvelle recette (demande libre, frigo…) ou pour adapter [base]. */
    fun recipePrompt(ctx: PlanContext, request: String, base: Recipe?): String = buildString {
        if (base == null) {
            appendLine("Crée une recette pour ce foyer, selon sa demande.")
        } else {
            appendLine("Adapte cette recette pour ce foyer, selon sa demande. Garde l'esprit du plat.")
            appendLine("Recette d'origine : ${base.name}, ${base.activeMin} min actives, ${base.totalMin} min au total.")
            appendLine("Ingrédients (pour une portion adulte) : " + base.ingredients.joinToString(", ") { "${it.foodId} ${it.grams.roundToInt()} g (${it.component.name})" })
            appendLine("Étapes : " + base.steps.joinToString(" / "))
        }
        appendLine()
        append(householdText(ctx))
        appendLine()
        appendLine(seasonRule(java.time.LocalDate.now().monthValue))
        appendLine("Demande : ${request.trim().ifEmpty { "une recette rapide qui plaît à tout le monde" }}")
        appendLine()
        appendLine(recipeRules)
        appendLine("La recette doit convenir à tous les membres du foyer (utilise \"substitute\" ou \"optional\" pour les déclinaisons) et tenir dans le temps maximum de la semaine si possible.")
        appendLine()
        appendLine("Aliments (id : nom) :")
        appendLine(catalogText())
        appendLine()
        appendLine("Réponds uniquement avec le JSON de la recette, sans texte autour :")
        append(recipeFormat)
    }

    /** Consigne pour proposer des recettes à partir du stock de la maison et des promotions du drive. */
    fun pantryPrompt(ctx: PlanContext, stock: String, promos: List<String>, month: Int): String = buildString {
        appendLine("Propose 3 recettes différentes à ce foyer à partir de ce qu'il a ou peut acheter moins cher.")
        appendLine()
        append(householdText(ctx))
        appendLine(seasonRule(month))
        if (stock.isNotBlank()) {
            appendLine()
            appendLine("Déjà à la maison (à utiliser en priorité, pour ne rien perdre) : ${stock.trim()}")
        }
        if (promos.isNotEmpty()) {
            appendLine()
            appendLine("En promotion au drive (à privilégier quand c'est pertinent) :")
            promos.forEach { appendLine("- $it") }
        }
        appendLine()
        appendLine("Complète avec le moins d'achats possible. Chaque recette doit convenir à tous les membres du foyer.")
        appendLine()
        appendLine(recipeRules)
        appendLine()
        appendLine("Aliments (id : nom) :")
        appendLine(catalogText())
        appendLine()
        appendLine("Réponds uniquement avec ce JSON, sans texte autour :")
        append("""{"recipes": [$recipeFormat]}""")
    }

    data class RecipesResult(val recipes: List<Recipe>, val warnings: List<String>)

    fun parseRecipes(reply: String, ctx: PlanContext): RecipesResult {
        val warnings = mutableListOf<String>()
        val o = extractObject(reply) ?: return RecipesResult(emptyList(), listOf("Réponse de l'IA illisible"))
        val taken = ctx.recipesById.keys.toMutableSet()
        val recipes = (o["recipes"] as? JsonArray).orEmpty()
            .mapNotNull { e -> (e as? JsonObject)?.let { recipeFrom(it, ctx, taken, warnings) } }
        return RecipesResult(recipes, warnings)
    }

    // --- Lecture des réponses ---

    /** Premier objet JSON de la réponse (texte ou bloc de code autour ignorés), réparé s'il est coupé. */
    fun extractObject(reply: String): JsonObject? {
        val start = reply.indexOf('{')
        if (start < 0) return null
        val text = reply.substring(start)
        val block = closingBlock(text) ?: JsonRepair.repairTruncated(text.trimEnd().removeSuffix("```").trimEnd()) ?: return null
        return runCatching { json.parseToJsonElement(block) as? JsonObject }.getOrNull()
    }

    private fun closingBlock(text: String): String? {
        var depth = 0
        var inString = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                if (c == '\\') i++ else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return text.substring(0, i + 1)
                }
            }
            i++
        }
        return null
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }

    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.replace(',', '.')?.toDoubleOrNull() }

    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false

    private fun JsonElement?.strings(): List<String> = (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } } ?: emptyList()

    fun slug(name: String): String = FoodEstimator.norm(name).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(30).ifEmpty { "recette" }

    private fun componentOf(text: String?, foodId: String): Component =
        text?.uppercase()?.let { t -> Component.entries.firstOrNull { it.name == t } } ?: when (Ingredients.foods[foodId]?.category) {
            FoodCategory.PROTEIN -> Component.PROTEIN
            FoodCategory.STARCH -> Component.STARCH
            FoodCategory.VEGETABLE, FoodCategory.FRUIT -> Component.VEGETABLE
            FoodCategory.DAIRY -> Component.TOPPING
            else -> Component.SAUCE
        }

    /** Id du catalogue : tel quel s'il existe, sinon l'aliment dont le nom correspond. */
    private fun foodId(text: String): String? {
        if (text in Ingredients.foods) return text
        val byName = Ingredients.foods.values.firstOrNull { FoodEstimator.norm(it.name) == FoodEstimator.norm(text) }
        return (byName ?: FoodEstimator.match(text.replace('_', ' '), Ingredients.foods.values))?.id
    }

    /**
     * Recette vérifiée à partir de l'objet rendu par l'IA ; null si elle est inutilisable (nom ou ingrédients manquants).
     * [taken] : ids déjà pris (l'id rendu est remplacé par « ia_<nom> », rendu unique).
     */
    fun recipeFrom(o: JsonObject, ctx: PlanContext, taken: MutableSet<String>, warnings: MutableList<String>): Recipe? {
        val name = o.str("name") ?: run { warnings += "Recette sans nom ignorée"; return null }
        val ingredients = LinkedHashMap<String, Ingredient>()
        for (e in (o["ingredients"] as? JsonArray).orEmpty()) {
            val i = e as? JsonObject ?: continue
            val raw = i.str("food") ?: i.str("foodId") ?: continue
            val id = foodId(raw)
            if (id == null) {
                warnings += "$name : « $raw » n'est pas dans le catalogue, retiré"
                continue
            }
            val grams = (i.num("grams") ?: 50.0).coerceIn(1.0, 600.0)
            val sub = i.str("substitute")?.let { foodId(it) }?.takeIf { it != id }
            val previous = ingredients[id]
            ingredients[id] = previous?.copy(grams = previous.grams + grams)
                ?: Ingredient(id, grams, componentOf(i.str("component"), id), i.bool("optional"), sub)
        }
        if (ingredients.size < 2) {
            warnings += "$name : pas assez d'ingrédients reconnus, recette ignorée"
            return null
        }
        val active = (o.num("activeMin") ?: 20.0).roundToInt().coerceIn(3, 240)
        val total = (o.num("totalMin") ?: active.toDouble()).roundToInt().coerceIn(active, 600)
        val needs = (o["needs"] as? JsonArray).orEmpty().mapNotNull { g ->
            val group = when (g) {
                is JsonArray -> g.strings()
                is JsonPrimitive -> listOfNotNull(g.contentOrNull)
                else -> emptyList()
            }.mapNotNull { a -> Appliance.entries.firstOrNull { it.name == a.uppercase() } }
            group.takeIf { it.isNotEmpty() }
        }
        var id = "ia_" + slug(name)
        var n = 2
        while (id in taken) id = "ia_" + slug(name) + "_" + n++
        taken += id
        val foods = ingredients.keys
        // Bases du batch utiles à la recette : chacune fait gagner une partie du temps actif
        val bases = ctx.book.bases.filter { b -> b.foodIds.any { it in foods } }
            .take(2).associate { it.id to minOf(10, active / 3) }.filterValues { it > 0 }
        return Recipe(
            id = id,
            name = name,
            activeMin = active,
            totalMin = total,
            ingredients = ingredients.values.toList(),
            steps = o["steps"].strings().take(15),
            keepsDays = (o.num("keepsDays") ?: 0.0).roundToInt().coerceIn(0, 4),
            freezes = o.bool("freezes"),
            tags = (o["tags"].strings().map { it.lowercase() } + "ia").distinct().take(6),
            bases = bases,
            needs = needs,
            custom = true,
        )
    }

    fun parseRecipe(reply: String, ctx: PlanContext): RecipeResult {
        val warnings = mutableListOf<String>()
        val o = extractObject(reply) ?: return RecipeResult(null, listOf("Réponse de l'IA illisible"))
        val root = (o["recipe"] as? JsonObject) ?: o
        val taken = ctx.recipesById.keys.toMutableSet()
        return RecipeResult(recipeFrom(root, ctx, taken, warnings), warnings)
    }

    fun parseWeek(reply: String, ctx: PlanContext): WeekResult {
        val warnings = mutableListOf<String>()
        val o = extractObject(reply) ?: return WeekResult(emptyMap(), emptyList(), null, listOf("Réponse de l'IA illisible"))
        val taken = ctx.recipesById.keys.toMutableSet()
        val declared = HashMap<String, String>()
        val newRecipes = mutableListOf<Recipe>()
        for (e in (o["new_recipes"] as? JsonArray).orEmpty()) {
            val ro = e as? JsonObject ?: continue
            val r = recipeFrom(ro, ctx, taken, warnings) ?: continue
            newRecipes += r
            declared[ro.str("id") ?: r.id] = r.id
            declared[r.name] = r.id
        }
        val known = ctx.recipesById.keys + newRecipes.map { it.id }
        val picks = LinkedHashMap<Int, String>()
        for (e in (o["meals"] as? JsonArray).orEmpty()) {
            val m = e as? JsonObject ?: continue
            val slot = (m["slot"] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: continue
            if (slot !in 0..13) continue
            val raw = m.str("recipe") ?: m.str("recipe_id") ?: continue
            val id = declared[raw] ?: raw.takeIf { it in known }
                ?: ctx.book.recipes.firstOrNull { FoodEstimator.norm(it.name) == FoodEstimator.norm(raw) }?.id
            if (id == null) {
                warnings += "${slotName(slot)} : recette « $raw » inconnue, remplacée par le planificateur"
                continue
            }
            picks[slot] = id
        }
        // Nouvelles recettes jamais choisies : inutile de les garder
        val used = picks.values.toSet()
        return WeekResult(picks, newRecipes.filter { it.id in used }, o.str("comment"), warnings)
    }
}
