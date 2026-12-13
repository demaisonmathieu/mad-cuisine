package com.mathieu.madcuisine.planner

import com.mathieu.madcuisine.data.FoodCategory
import com.mathieu.madcuisine.data.Ingredient
import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.Recipe

/** Changement de l'assiette d'un convive : ingrédient retiré ([to] = null) ou remplacé. */
data class Variation(val from: String, val to: String?, val reason: Reason) {
    enum class Reason { FORBIDDEN, DISLIKED }
}

/**
 * Ce que donne une recette pour un convive : [ok] faux si elle est impossible (allergie, régime) même en déclinant
 * son assiette ; [score] mesure l'envie (goûts, favoris) ; [variations] décrit son assiette déclinée.
 */
data class Fit(val ok: Boolean, val score: Double, val variations: List<Variation>, val reason: String? = null)

object Compatibility {

    private fun forbiddenFor(foodId: String, m: Member) = Ingredients.traitsOf(foodId).any { it in m.forbidden }

    private fun acceptable(foodId: String, m: Member) = !forbiddenFor(foodId, m) && foodId !in m.dislikes

    fun fit(recipe: Recipe, m: Member): Fit {
        if (recipe.id in m.rejectedRecipes) return Fit(false, -10.0, emptyList(), "${m.name} ne veut plus de ce plat")
        val variations = mutableListOf<Variation>()
        var score = 0.0
        for (ing in recipe.ingredients) {
            val forbidden = forbiddenFor(ing.foodId, m)
            val disliked = !forbidden && ing.foodId in m.dislikes
            if (!forbidden && !disliked) continue
            val reason = if (forbidden) Variation.Reason.FORBIDDEN else Variation.Reason.DISLIKED
            val sub = ing.substitute?.takeIf { acceptable(it, m) }
            when {
                sub != null -> variations += Variation(ing.foodId, sub, reason)
                ing.optional || ing.component == com.mathieu.madcuisine.data.Component.TOPPING ->
                    variations += Variation(ing.foodId, null, reason)
                forbidden -> {
                    val name = Ingredients.foods[ing.foodId]?.name ?: ing.foodId
                    return Fit(false, -10.0, emptyList(), "${m.name} : ${name.lowercase()}")
                }
                // Aliment pas aimé mais indispensable : on garde le plat, avec une forte pénalité
                else -> score -= 3.0
            }
        }
        // Une déclinaison coûte un peu (assiette différente à préparer)
        score -= 0.3 * variations.size
        val liked = recipe.ingredients.count { it.foodId in m.likes }
        score += minOf(3, liked).toDouble()
        if (recipe.id in m.favoriteRecipes) score += 3.0
        if (m.isChild && "enfants" in recipe.tags) score += 1.0
        return Fit(true, score, variations)
    }

    /** Recette possible pour tous les convives. */
    fun fitAll(recipe: Recipe, members: List<Member>): Pair<Boolean, Double> {
        var total = 0.0
        for (m in members) {
            val f = fit(recipe, m)
            if (!f.ok) return false to f.score
            total += f.score
        }
        return true to total
    }

    /** Grammes de remplacement : à protéines égales entre deux sources de protéines, sinon même poids. */
    fun substituteGrams(ing: Ingredient, to: String): Double {
        val a = Ingredients.foods[ing.foodId] ?: return ing.grams
        val b = Ingredients.foods[to] ?: return ing.grams
        val proteinSwap = a.category == FoodCategory.PROTEIN || ing.component == com.mathieu.madcuisine.data.Component.PROTEIN
        return if (proteinSwap && b.protein >= 5 && a.protein >= 5) ing.grams * (a.protein / b.protein).coerceIn(0.7, 1.4)
        else ing.grams
    }
}
