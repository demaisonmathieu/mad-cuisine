package com.mathieu.madcuisine.planner

import com.mathieu.madcuisine.data.BatchBase
import com.mathieu.madcuisine.data.BatchItem
import com.mathieu.madcuisine.data.BatchSession
import com.mathieu.madcuisine.data.Component
import com.mathieu.madcuisine.data.HouseholdSettings
import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.Meal
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.PlannedMeal
import com.mathieu.madcuisine.data.Recipe
import com.mathieu.madcuisine.data.RecipeBook
import com.mathieu.madcuisine.data.Season
import com.mathieu.madcuisine.data.WeekPlan
import kotlin.random.Random

data class PlanContext(
    val members: List<Member>,
    val book: RecipeBook,
    val settings: HouseholdSettings,
    /** Recettes servies les semaines précédentes (pénalisées pour varier). */
    val recent: Set<String> = emptySet(),
    val seed: Long = 0,
) {
    val membersById: Map<String, Member> = members.associateBy { it.id }
    val recipesById: Map<String, Recipe> = book.recipes.associateBy { it.id }
    val basesById: Map<String, BatchBase> = book.bases.associateBy { it.id }
}

data class Candidate(val recipe: Recipe, val score: Double, val cookMin: Int, val usesBases: List<String>, val overTime: Boolean)

/**
 * Planning de la semaine (midi et soir) par un glouton avec score :
 * temps actif maximum du jour (bases du batch déduites), dîners cuisinés en double pour le déjeuner du lendemain,
 * bases de batch choisies pour servir plusieurs repas, ingrédients réutilisés, protéines variées, goûts de chacun.
 */
object WeekPlanner {

    /** Temps compté pour réchauffer des restes. */
    const val REHEAT_MIN = 5

    fun mealOf(slot: Int): Meal = Meal.entries[slot % 2]

    fun attendees(members: List<Member>, week: WeekPlan, slot: Int): List<String> = members.filter { m ->
        val key = "${m.id}:$slot"
        (m.presence.getOrElse(slot) { true } && key !in week.absences) || key in week.extras
    }.map { it.id }

    fun maxMin(s: HouseholdSettings, day: Int): Int = if (day < 5) s.maxMinWeekday else s.maxMinWeekend

    /** Base prête ce jour-là : préparée à la séance de batch (le jour même compris) et encore bonne. */
    fun baseReady(base: BatchBase, day: Int, s: HouseholdSettings, chosen: Set<String>): Boolean =
        s.batchEnabled && base.id in chosen && day >= s.batchDay && day - s.batchDay <= base.keepsDays

    /** Temps actif de la recette ce jour-là et bases du batch qu'elle utilise. */
    fun cookTime(r: Recipe, day: Int, ctx: PlanContext, chosen: Set<String>): Pair<Int, List<String>> {
        val used = r.bases.keys.filter { id -> ctx.basesById[id]?.let { baseReady(it, day, ctx.settings, chosen) } == true }.sorted()
        val saved = used.sumOf { r.bases.getValue(it) } +
            r.faster.filterKeys { it in ctx.settings.appliances }.values.sum()
        return maxOf(5, r.activeMin - saved) to used
    }

    fun mainProtein(r: Recipe): String? = r.ingredients.firstOrNull { it.component == Component.PROTEIN && !it.optional }?.foodId

    /** Bases du batch : les plus utiles aux recettes possibles pour tout le foyer, tant que la séance tient dans sa durée. */
    fun chooseBases(ctx: PlanContext, rnd: Random): Set<String> {
        if (!ctx.settings.batchEnabled) return emptySet()
        val compatible = ctx.book.recipes.filter { ctx.settings.canMake(it.needs) && Compatibility.fitAll(it, ctx.members).first }
        val useful = ctx.book.bases.filter { ctx.settings.canMake(it.needs) }
            .map { b -> b to compatible.sumOf { it.bases[b.id] ?: 0 } * (1 + rnd.nextDouble() * 0.4) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
        val chosen = mutableListOf<BatchBase>()
        for ((b, _) in useful) {
            if (chosen.size >= 4) break
            if (BatchScheduler.schedule(chosen + b, ctx.settings).second <= ctx.settings.batchMaxMin) chosen += b
        }
        return chosen.map { it.id }.toSet()
    }

    /**
     * Candidats pour une case, du meilleur au moins bon. [others] : repas déjà prévus dans la semaine.
     * [relax] 0 = strict, 1 = recette déjà servie dans la semaine autorisée, 2 = temps maximum dépassable.
     */
    fun candidates(
        ctx: PlanContext,
        day: Int,
        att: List<Member>,
        leftoverFor: List<Member>,
        chosen: Set<String>,
        others: List<PlannedMeal>,
        relax: Int,
        rnd: Random?,
        month: Int? = null,
    ): List<Candidate> {
        val cooked = others.filter { !it.isLeftover && it.recipeId != null }
        val usedRecipes = cooked.mapNotNull { it.recipeId }.toSet()
        val usedFoods = cooked.mapNotNull { ctx.recipesById[it.recipeId] }
            .flatMap { r -> r.ingredients.map { it.foodId } }.filter { it !in Ingredients.staples }.toSet()
        val proteins = cooked.mapNotNull { ctx.recipesById[it.recipeId]?.let(::mainProtein) }.groupingBy { it }.eachCount()
        val slot = day * 2
        val prevProtein = cooked.filter { it.slot < slot + 2 }.maxByOrNull { it.slot }
            ?.let { ctx.recipesById[it.recipeId] }?.let(::mainProtein)
        val limit = maxMin(ctx.settings, day)
        val out = mutableListOf<Candidate>()
        for (r in ctx.book.recipes) {
            if (!ctx.settings.canMake(r.needs)) continue
            val offSeason = month != null && !Season.suits(r, month)
            if (relax < 2 && offSeason) continue
            val (ok, fit) = Compatibility.fitAll(r, att)
            if (!ok) continue
            if (relax < 1 && r.id in usedRecipes) continue
            val (time, used) = cookTime(r, day, ctx, chosen)
            if (relax < 2 && time > limit) continue
            var s = fit / maxOf(1, att.size)
            s += 1.5 * used.size
            s += 0.4 * minOf(5, r.ingredients.count { it.foodId !in Ingredients.staples && it.foodId in usedFoods })
            mainProtein(r)?.let { p ->
                s -= 0.8 * (proteins[p] ?: 0)
                if (p == prevProtein) s -= 2.0
            }
            if (r.id in usedRecipes) s -= 4.0
            if (r.id in ctx.recent) s -= 1.5
            s -= time / 15.0
            if (month != null) s += Season.score(r, month)
            if (offSeason) s -= 8.0
            if (time > limit) s -= (time - limit) / 5.0
            if (leftoverFor.isNotEmpty()) {
                s += if (r.keepsDays >= 1 && Compatibility.fitAll(r, leftoverFor).first) 2.5 else -1.0
            }
            if (rnd != null) s += rnd.nextDouble() * 1.5
            out += Candidate(r, s, time, used, time > limit)
        }
        return out.sortedByDescending { it.score }
    }

    private fun best(
        ctx: PlanContext, day: Int, att: List<Member>, leftoverFor: List<Member>, chosen: Set<String>,
        others: List<PlannedMeal>, rnd: Random, month: Int,
    ): Candidate? {
        for (relax in 0..2) {
            candidates(ctx, day, att, leftoverFor, chosen, others, relax, rnd, month).firstOrNull()?.let { return it }
        }
        return null
    }

    /** Bases du batch actuellement prévues pour la semaine. */
    fun chosenBases(week: WeekPlan): Set<String> = week.batch?.items?.map { it.baseId }?.toSet() ?: emptySet()

    /**
     * Planifie la semaine. Les repas verrouillés (et leurs restes) sont gardés ; le reste est recalculé.
     * [picks] (case → recette, choix de l'IA) est suivi quand la recette convient aux convives et à l'équipement.
     */
    fun plan(ctx: PlanContext, week: WeekPlan, picks: Map<Int, String> = emptyMap()): WeekPlan {
        val rnd = Random(ctx.seed)
        val month = Season.monthOf(week.monday)
        val chosen = chooseBases(ctx, rnd)
        val meals = mutableListOf<PlannedMeal>()
        val locked = week.meals.filter { it.locked && !it.isLeftover }
        meals += locked
        meals += week.meals.filter { l ->
            l.isLeftover && locked.any { it.meal == Meal.DINNER && it.day == l.leftoverFromDay && it.leftoverFor.isNotEmpty() }
        }
        for (slot in 0 until 14) {
            if (meals.any { it.slot == slot }) continue
            val day = slot / 2
            val meal = mealOf(slot)
            val att = attendees(ctx.members, week, slot)
            if (att.isEmpty()) continue
            val attM = att.mapNotNull { ctx.membersById[it] }
            val next = slot + 1
            val wantLeftover = meal == Meal.DINNER && day < 6 && ctx.settings.cookDouble && meals.none { it.slot == next }
            val leftoverM = if (wantLeftover) attendees(ctx.members, week, next).mapNotNull { ctx.membersById[it] } else emptyList()
            val c = picked(ctx, picks[slot], day, attM, chosen, month)
                ?: best(ctx, day, attM, leftoverM, chosen, meals, rnd, month)
            if (c == null) {
                meals += PlannedMeal(day, meal, null, att)
                continue
            }
            val lf = if (leftoverM.isNotEmpty() && c.recipe.keepsDays >= 1 && Compatibility.fitAll(c.recipe, leftoverM).first) {
                leftoverM.map { it.id }
            } else emptyList()
            meals += PlannedMeal(day, meal, c.recipe.id, att, leftoverFor = lf, usesBases = c.usesBases, cookMin = c.cookMin)
            if (lf.isNotEmpty()) meals += PlannedMeal(day + 1, Meal.LUNCH, c.recipe.id, lf, leftoverFromDay = day, cookMin = REHEAT_MIN)
        }
        val sorted = meals.sortedBy { it.slot }
        return week.copy(meals = sorted, batch = batchSession(ctx, sorted, chosen), batchDone = emptyList())
    }

    /** Recette imposée pour une case, si elle convient à tous les convives et que le foyer a l'équipement. */
    private fun picked(ctx: PlanContext, recipeId: String?, day: Int, att: List<Member>, chosen: Set<String>, month: Int): Candidate? {
        val r = recipeId?.let { ctx.recipesById[it] } ?: return null
        if (!Season.suits(r, month)) return null
        if (!ctx.settings.canMake(r.needs) || !Compatibility.fitAll(r, att).first) return null
        val (time, used) = cookTime(r, day, ctx, chosen)
        return Candidate(r, 0.0, time, used, time > maxMin(ctx.settings, day))
    }

    /** Alternatives pour une case (hors recette actuelle), sans hasard : les mieux notées d'abord. */
    fun alternatives(ctx: PlanContext, week: WeekPlan, slot: Int, n: Int = 6): List<Candidate> {
        val day = slot / 2
        val current = week.meals.firstOrNull { it.slot == slot }
        val att = (current?.attendees ?: attendees(ctx.members, week, slot)).mapNotNull { ctx.membersById[it] }
        val leftoverM = current?.leftoverFor?.mapNotNull { ctx.membersById[it] } ?: emptyList()
        val others = week.meals.filter { it.slot != slot }
        return candidates(ctx, day, att, leftoverM, chosenBases(week), others, 2, null, Season.monthOf(week.monday))
            .filter { it.recipe.id != current?.recipeId }.take(n)
    }

    /**
     * Remplace la recette d'une case. Un dîner cuisiné en double garde ses restes si la nouvelle recette se garde,
     * sinon le déjeuner du lendemain redevient un repas à cuisiner. Des restes remplacés deviennent un repas cuisiné.
     */
    fun replace(ctx: PlanContext, week: WeekPlan, slot: Int, recipeId: String?): WeekPlan {
        val day = slot / 2
        val meal = mealOf(slot)
        val chosen = chosenBases(week)
        val recipe = recipeId?.let { ctx.recipesById[it] }
        val current = week.meals.firstOrNull { it.slot == slot }
        val att = current?.attendees ?: attendees(ctx.members, week, slot)
        val (time, used) = recipe?.let { cookTime(it, day, ctx, chosen) } ?: (0 to emptyList())
        var meals = week.meals.filter { it.slot != slot }
        // Des restes remplacés : le dîner d'origine n'est plus cuisiné en double
        if (current != null && current.isLeftover) {
            val source = current.leftoverFromDay
            meals = meals.map { if (it.meal == Meal.DINNER && it.day == source) it.copy(leftoverFor = emptyList()) else it }
        }
        var leftoverFor = current?.takeIf { !it.isLeftover }?.leftoverFor ?: emptyList()
        if (meal == Meal.DINNER && leftoverFor.isNotEmpty()) {
            val lfM = leftoverFor.mapNotNull { ctx.membersById[it] }
            val keeps = recipe != null && recipe.keepsDays >= 1 && Compatibility.fitAll(recipe, lfM).first
            meals = meals.map { m ->
                if (m.leftoverFromDay == day && m.meal == Meal.LUNCH) {
                    if (keeps) m.copy(recipeId = recipeId) else m.copy(recipeId = null, leftoverFromDay = null, cookMin = 0)
                } else m
            }
            if (!keeps) leftoverFor = emptyList()
        }
        meals = meals + PlannedMeal(day, meal, recipeId, att, leftoverFor = leftoverFor, usesBases = used, cookMin = time, locked = current?.locked ?: false)
        val sorted = meals.sortedBy { it.slot }
        return week.copy(meals = sorted, batch = batchSession(ctx, sorted, chosen))
    }

    /** Remet les convives à jour après un changement de présence (assiettes et courses suivent). */
    fun refreshAttendees(ctx: PlanContext, week: WeekPlan): WeekPlan {
        val meals = week.meals.map { m ->
            val att = attendees(ctx.members, week, m.slot)
            val leftoverLunch = week.meals.firstOrNull { it.slot == m.slot + 1 && it.leftoverFromDay == m.day }
            if (m.meal == Meal.DINNER && leftoverLunch != null) {
                m.copy(attendees = att, leftoverFor = attendees(ctx.members, week, m.slot + 1))
            } else m.copy(attendees = att)
        }.filter { it.attendees.isNotEmpty() || it.locked }
        return week.copy(meals = meals, batch = batchSession(ctx, meals, chosenBases(week)))
    }

    /** Séance de batch : bases réellement utilisées, quantités tirées des assiettes des repas concernés. */
    fun batchSession(ctx: PlanContext, meals: List<PlannedMeal>, chosen: Set<String>): BatchSession? {
        val usedIds = meals.flatMap { it.usesBases }.filter { it in chosen }.toSet()
        if (usedIds.isEmpty()) return null
        val bases = usedIds.mapNotNull { ctx.basesById[it] }.sortedBy { it.id }
        val grams = mutableMapOf<String, MutableMap<String, Double>>()
        for (m in meals) {
            if (m.isLeftover || m.usesBases.isEmpty()) continue
            val recipe = ctx.recipesById[m.recipeId] ?: continue
            val mBases = m.usesBases.mapNotNull { ctx.basesById[it] }
            for (item in PortionSplitter.cookList(PortionSplitter.plates(m, recipe, ctx.membersById))) {
                val base = mBases.firstOrNull { item.foodId in it.foodIds } ?: continue
                val map = grams.getOrPut(base.id) { mutableMapOf() }
                map[item.foodId] = (map[item.foodId] ?: 0.0) + item.grams
            }
        }
        // Base prévue mais remplacée dans toutes les assiettes : rien à préparer
        val needed = bases.filter { b -> (grams[b.id]?.values?.sum() ?: 0.0) > 0 }
        if (needed.isEmpty()) return null
        val (steps, duration) = BatchScheduler.schedule(needed, ctx.settings)
        return BatchSession(ctx.settings.batchDay, needed.map { BatchItem(it.id, grams.getValue(it.id)) }, steps, duration)
    }
}
