package com.mathieu.madcuisine.data

import java.time.LocalDate

/**
 * Saisons des légumes en France. Un légume qui existe surgelé ou en conserve reste utilisable toute l'année
 * (acheté sous cette forme hors saison) ; ceux qui ne se mangent que frais (tomate, concombre) sont évités
 * hors saison par le planificateur.
 */
object Season {

    private val months: Map<String, Set<Int>> = mapOf(
        "tomato" to (6..9).toSet(),
        "cucumber" to (5..9).toSet(),
        "zucchini" to (6..9).toSet(),
        "eggplant" to (6..9).toSet(),
        "pepper" to (6..9).toSet(),
        "green_beans" to (6..9).toSet(),
        "peas" to (5..7).toSet(),
        "corn" to (8..10).toSet(),
        "spinach" to setOf(3, 4, 5, 9, 10, 11),
        "broccoli" to (6..11).toSet(),
        "cauliflower" to setOf(9, 10, 11, 12, 1, 2, 3, 4),
        "leek" to setOf(9, 10, 11, 12, 1, 2, 3, 4),
        "butternut" to setOf(9, 10, 11, 12, 1, 2),
        "endive" to setOf(10, 11, 12, 1, 2, 3, 4),
        "cabbage" to setOf(10, 11, 12, 1, 2, 3),
        "turnip" to setOf(10, 11, 12, 1, 2, 3, 4, 5),
    )

    private val freshOnly = setOf("tomato", "cucumber", "endive", "cabbage", "turnip")

    /** Nom à acheter hors saison. */
    private val preserved: Map<String, String> = mapOf(
        "zucchini" to "Courgettes surgelées",
        "eggplant" to "Aubergines surgelées",
        "pepper" to "Poivrons surgelés",
        "green_beans" to "Haricots verts surgelés",
        "peas" to "Petits pois surgelés",
        "corn" to "Maïs en conserve",
        "spinach" to "Épinards surgelés",
        "broccoli" to "Brocolis surgelés",
        "cauliflower" to "Chou-fleur surgelé",
        "leek" to "Poireaux surgelés",
        "butternut" to "Courge butternut surgelée",
    )

    /** Mois d'une semaine : celui de son jeudi. */
    fun monthOf(monday: Long): Int = LocalDate.ofEpochDay(monday + 3).monthValue

    fun inSeason(foodId: String, month: Int): Boolean = months[foodId]?.contains(month) ?: true

    /** Légume qui a une saison et qui est dans la sienne. */
    fun isSeasonal(foodId: String, month: Int): Boolean = months[foodId]?.contains(month) == true

    /** Recette sans légume frais hors saison parmi ses ingrédients indispensables ou non. */
    fun suits(r: Recipe, month: Int): Boolean = r.ingredients.none { it.foodId in freshOnly && !inSeason(it.foodId, month) }

    /** Bonus des produits de saison, petit malus pour ceux à prendre surgelés ou en conserve. */
    fun score(r: Recipe, month: Int): Double {
        val ids = r.ingredients.map { it.foodId }
        return 0.8 * minOf(3, ids.count { isSeasonal(it, month) }) - 0.4 * ids.count { !inSeason(it, month) }
    }

    /** Ligne de courses : hors saison, l'article devient sa version surgelée ou en conserve (produit du drive à part). */
    fun forMonth(item: MealPlan.ShoppingItem, month: Int): MealPlan.ShoppingItem {
        val name = preserved[item.food.id]?.takeIf { !inSeason(item.food.id, month) } ?: return item
        val food = item.food.copy(id = item.food.id + "@conserve", name = name, unitName = null, unitGrams = 0.0)
        return item.copy(food = food, units = null)
    }
}
