package com.mathieu.madcuisine.data

import kotlinx.serialization.json.Json

/** Recettes intégrées (assets/recipes.json, produit par tools/build_recipes.py) et recettes du foyer. */
object RecipeCatalog {

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun parse(text: String): RecipeBook = json.decodeFromString(RecipeBook.serializer(), text)

    /** Recettes intégrées + recettes du foyer (une recette perso remplace l'intégrée de même id). */
    fun merge(builtIn: RecipeBook, custom: List<Recipe>): RecipeBook {
        val ids = custom.map { it.id }.toSet()
        return RecipeBook(builtIn.recipes.filter { it.id !in ids } + custom, builtIn.bases)
    }

    fun search(recipes: List<Recipe>, query: String): List<Recipe> {
        val q = FoodEstimator.norm(query).trim()
        val base = recipes.sortedBy { it.name.lowercase() }
        if (q.isEmpty()) return base
        return base.filter { r ->
            val text = FoodEstimator.norm(r.name + " " + r.tags.joinToString(" ") + " " +
                r.ingredients.joinToString(" ") { Ingredients.foods[it.foodId]?.name ?: "" })
            q.split(' ').filter { it.isNotBlank() }.all { it in text }
        }
    }

    /** Calories d'une portion de référence. */
    fun kcal(r: Recipe): Int = r.ingredients.sumOf { i -> (Ingredients.foods[i.foodId]?.kcal ?: 0.0) * i.grams / 100 }.toInt()
}
