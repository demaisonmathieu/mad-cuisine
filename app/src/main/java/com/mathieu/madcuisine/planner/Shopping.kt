package com.mathieu.madcuisine.planner

import com.mathieu.madcuisine.data.Food
import com.mathieu.madcuisine.data.FoodEntry
import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.data.MealSlot
import com.mathieu.madcuisine.data.Season
import com.mathieu.madcuisine.data.WeekPlan

/** Courses de la semaine : somme des quantités à cuisiner (restes compris), produits de placard à part. */
object Shopping {

    fun cookedEntries(ctx: PlanContext, week: WeekPlan, fromDay: Int = 0): List<FoodEntry> {
        var id = 0L
        return week.meals.filter { !it.isLeftover && it.day >= fromDay }.flatMap { m ->
            val recipe = ctx.recipesById[m.recipeId] ?: return@flatMap emptyList<FoodEntry>()
            PortionSplitter.cookList(PortionSplitter.plates(m, recipe, ctx.membersById))
                .map { FoodEntry(id++, it.foodId, MealSlot.DINNER, it.grams) }
        }
    }

    fun list(ctx: PlanContext, week: WeekPlan, fromDay: Int = 0): List<MealPlan.ShoppingItem> =
        MealPlan.shoppingList(cookedEntries(ctx, week, fromDay).filter { it.foodId !in Ingredients.staples }, Ingredients.foods)
            .map { Season.forMonth(it, Season.monthOf(week.monday)) }

    /** Produits de placard utilisés dans la semaine (à vérifier, pas dans la liste). */
    fun staples(ctx: PlanContext, week: WeekPlan): List<Food> =
        cookedEntries(ctx, week).map { it.foodId }.distinct().filter { it in Ingredients.staples }
            .mapNotNull { Ingredients.foods[it] }.sortedBy { it.name }
}
