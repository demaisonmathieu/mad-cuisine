package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.HouseholdSettings
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.RecipeCatalog
import com.mathieu.madcuisine.data.Season
import com.mathieu.madcuisine.data.WeekPlan
import com.mathieu.madcuisine.planner.PlanContext
import com.mathieu.madcuisine.planner.Shopping
import com.mathieu.madcuisine.planner.WeekPlanner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class SeasonTest {

    private val book = RecipeCatalog.parse(File("src/main/assets/recipes.json").readText())
    private val recipes = book.recipes.associateBy { it.id }
    private val ctx = PlanContext(listOf(Member("a", "A")), book, HouseholdSettings(), seed = 1)
    private val december = LocalDate.of(2026, 12, 21).toEpochDay()

    @Test
    fun freshOnlyVegetablesAreAvoidedOutOfSeason() {
        assertFalse(Season.suits(recipes.getValue("taboule_poulet"), 12))
        assertTrue(Season.suits(recipes.getValue("taboule_poulet"), 7))
        // Surgelés et conserves : permis toute l'année
        assertTrue(Season.suits(recipes.getValue("poulet_roti_legumes"), 12))
    }

    @Test
    fun winterWeekHasNoFreshTomatoNorCucumber() {
        val week = WeekPlanner.plan(ctx, WeekPlan(monday = december))
        assertTrue(week.meals.mapNotNull { recipes[it.recipeId] }.all { Season.suits(it, 12) })
    }

    @Test
    fun outOfSeasonVegetablesAreBoughtPreserved() {
        val week = WeekPlanner.plan(ctx, WeekPlan(monday = december), mapOf(0 to "poulet_curry_coco"))
        val item = Shopping.list(ctx, week).single { it.food.id.startsWith("zucchini") }
        assertTrue(item.food.id == "zucchini@conserve")
        assertTrue(item.shopName == "Courgettes surgelées")
    }
}
