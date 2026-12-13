package com.mathieu.madcuisine.planner

import com.mathieu.madcuisine.data.CalorieGoal
import com.mathieu.madcuisine.data.Component
import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.Meal
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.NutritionTargets
import com.mathieu.madcuisine.data.Nutrients
import com.mathieu.madcuisine.data.PlannedMeal
import com.mathieu.madcuisine.data.Recipe
import com.mathieu.madcuisine.data.Sex
import kotlin.math.abs
import kotlin.math.roundToInt

data class PlateItem(val foodId: String, val grams: Double, val component: Component)

/** Assiette d'un convive : le plat commun, décliné (ingrédients retirés ou remplacés) et dosé selon ses besoins. */
data class Plate(
    val memberId: String,
    val memberName: String,
    val meal: Meal,
    val items: List<PlateItem>,
    val nutrients: Nutrients,
    val targetKcal: Int,
    val targetProtein: Int,
    val variations: List<Variation>,
)

/**
 * « Plat commun décliné » : chaque convive reçoit la même recette, dosée pour approcher ses calories et ses
 * protéines du repas (la part protéine et le reste du plat ont chacun leur coefficient), avec ses déclinaisons.
 * La quantité à cuisiner est la somme des assiettes.
 */
object PortionSplitter {

    /** Part de la journée pour le déjeuner et le dîner (le reste : petit-déjeuner et collations). */
    fun share(meal: Meal): Double = when (meal) { Meal.LUNCH -> 0.35; Meal.DINNER -> 0.35 }

    fun targets(m: Member): NutritionTargets = NutritionTargets(
        sex = m.sex, age = m.age, weightKg = m.weightKg ?: 70.0, heightCm = m.heightCm ?: 170, activity = m.activity,
        goal = m.goal, customKcal = m.customKcal, proteinPct = m.proteinPct, carbsPct = m.carbsPct, fatPct = m.fatPct,
    )

    /** Besoins de la journée : Mifflin-St Jeor pour un adulte mesuré, sinon repères par âge (enfants compris). */
    fun dailyKcal(m: Member): Int {
        val measured = m.age >= 16 && m.weightKg != null && m.heightCm != null
        val base = when {
            measured -> MealPlan.targetKcal(targets(m))
            m.goal == CalorieGoal.CUSTOM -> m.customKcal
            else -> {
                val girl = m.sex == Sex.FEMALE
                val byAge = when {
                    m.age < 4 -> 1100
                    m.age < 7 -> 1400
                    m.age < 10 -> 1700
                    m.age < 13 -> if (girl) 1850 else 2000
                    m.age < 16 -> if (girl) 2000 else 2400
                    else -> when (m.sex) { Sex.MALE -> 2400; Sex.FEMALE -> 1900; Sex.OTHER -> 2150 }
                }
                if (m.age >= 16) byAge + m.goal.delta else byAge
            }
        }
        return (base * m.appetite).roundToInt()
    }

    fun mealKcal(m: Member, meal: Meal): Int = (dailyKcal(m) * share(meal)).roundToInt()

    fun mealProtein(m: Member, meal: Meal): Int = (mealKcal(m, meal) * m.proteinPct / 100.0 / 4).roundToInt()

    /** Ingrédients de la recette après déclinaison pour ce convive (portion de référence). */
    fun declined(recipe: Recipe, variations: List<Variation>): List<PlateItem> = recipe.ingredients.mapNotNull { ing ->
        val v = variations.firstOrNull { it.from == ing.foodId }
        when {
            v == null -> PlateItem(ing.foodId, ing.grams, ing.component)
            v.to == null -> null
            else -> PlateItem(v.to, Compatibility.substituteGrams(ing, v.to), ing.component)
        }
    }

    fun nutrients(items: List<PlateItem>): Nutrients = items.fold(Nutrients()) { acc, it ->
        val f = Ingredients.foods[it.foodId] ?: return@fold acc
        val r = it.grams / 100
        acc + Nutrients(f.kcal * r, f.protein * r, f.carbs * r, f.fat * r)
    }

    fun plate(recipe: Recipe, m: Member, meal: Meal): Plate {
        val fit = Compatibility.fit(recipe, m)
        val items = declined(recipe, if (fit.ok) fit.variations else emptyList())
        val kt = mealKcal(m, meal).toDouble()
        val pt = mealProtein(m, meal).toDouble()
        val prot = nutrients(items.filter { it.component == Component.PROTEIN })
        val rest = nutrients(items.filter { it.component != Component.PROTEIN })
        val (fp, fo) = factors(prot, rest, kt, pt)
        val scaled = items.map { it.copy(grams = round(it.grams * if (it.component == Component.PROTEIN) fp else fo)) }
            .filter { it.grams > 0 }
        return Plate(m.id, m.name, meal, scaled, nutrients(scaled), kt.roundToInt(), pt.roundToInt(), if (fit.ok) fit.variations else emptyList())
    }

    /**
     * Coefficients (protéine, reste) pour atteindre [kt] kcal et [pt] g de protéines :
     * système 2 × 2, borné ; sans solution raisonnable, même coefficient pour tout le plat.
     */
    fun factors(prot: Nutrients, rest: Nutrients, kt: Double, pt: Double): Pair<Double, Double> {
        val total = prot.kcal + rest.kcal
        if (total <= 0) return 1.0 to 1.0
        val uniform = (kt / total).coerceIn(0.4, 2.0)
        val det = prot.protein * rest.kcal - rest.protein * prot.kcal
        if (prot.kcal <= 0 || rest.kcal <= 0 || abs(det) < 1e-6) return uniform to uniform
        val fpRaw = (pt * rest.kcal - rest.protein * kt) / det
        if (fpRaw.isNaN()) return uniform to uniform
        val fp = fpRaw.coerceIn(uniform * 0.6, uniform * 1.6).coerceIn(0.4, 2.2)
        val fo = ((kt - prot.kcal * fp) / rest.kcal).coerceIn(0.35, 2.0)
        return fp to fo
    }

    private fun round(g: Double): Double = when {
        g >= 20 -> (g / 5).roundToInt() * 5.0
        else -> g.roundToInt().toDouble()
    }

    /** Assiettes d'un repas cuisiné : convives du repas, plus ceux qui mangeront les restes le lendemain midi. */
    fun plates(meal: PlannedMeal, recipe: Recipe, members: Map<String, Member>): List<Plate> =
        meal.attendees.mapNotNull { members[it] }.map { plate(recipe, it, meal.meal) } +
            meal.leftoverFor.mapNotNull { members[it] }.map { plate(recipe, it, Meal.LUNCH) }

    /** Quantités à cuisiner : somme des assiettes, par aliment. */
    fun cookList(plates: List<Plate>): List<PlateItem> =
        plates.flatMap { it.items }.groupBy { it.foodId }
            .map { (id, list) -> PlateItem(id, list.sumOf { it.grams }, list.first().component) }
            .sortedBy { it.component.ordinal }
}
