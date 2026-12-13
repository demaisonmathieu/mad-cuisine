package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.FoodEstimator
import com.mathieu.madcuisine.data.MealPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FoodEstimatorTest {
    private val foods = MealPlan.catalog

    @Test
    fun matchesCatalogIgnoringAccentsAndPlural() {
        assertEquals("rice", FoodEstimator.match("150 g de riz", foods)?.id)
        assertEquals("egg", FoodEstimator.match("2 oeufs", foods)?.id)
        assertEquals("apple", FoodEstimator.match("2 pommes", foods)?.id)
        assertEquals("potato", FoodEstimator.match("pommes de terre", foods)?.id)
        assertNull(FoodEstimator.match("zzz", foods))
    }

    @Test
    fun readsQuantity() {
        val rice = foods.first { it.id == "rice" }
        val egg = foods.first { it.id == "egg" }
        assertEquals(150.0, FoodEstimator.grams("150 g de riz", rice), 0.01)
        assertEquals(100.0, FoodEstimator.grams("riz", rice), 0.01)
        assertEquals(110.0, FoodEstimator.grams("2 œufs", egg), 0.01)
        assertEquals(27.5, FoodEstimator.grams("un demi œuf", egg), 0.01)
        val milk = foods.first { it.id == "milk" }
        assertEquals(200.0, FoodEstimator.grams("20 cl de lait", milk), 0.01)
    }

    @Test
    fun localEstimateComputesCalories() {
        val e = FoodEstimator.local("150 g de riz", foods)
        assertNotNull(e)
        assertEquals(195.0, e!!.nutrients.kcal, 0.5)
    }

    @Test
    fun parsesAiReply() {
        val e = FoodEstimator.parse("Voici : {\"kcal\": 420, \"protein\": 22.5, \"carbs\": 38, \"fat\": 19, \"portion\": \"1 part (300 g)\"}")
        assertNotNull(e)
        assertEquals(420.0, e!!.nutrients.kcal, 0.01)
        assertEquals(22.5, e.nutrients.protein, 0.01)
        assertEquals("Estimé par l'IA · 1 part (300 g)", e.source)
        assertNull(FoodEstimator.parse("je ne sais pas"))
    }

    @Test
    fun quickFoodCountsItsPortion() {
        val f = MealPlan.quickFood("q1", "Croissant", 260.0, 5.0, 28.0, 14.0, keep = false)
        val entry = MealPlan.defaultEntry(1, f, com.mathieu.madcuisine.data.MealSlot.BREAKFAST)
        assertEquals(260.0, MealPlan.nutrients(entry, f).kcal, 0.01)
        assertEquals(true, MealPlan.isPortionFood(f))
        assertEquals(emptyList<Any>(), MealPlan.shoppingList(listOf(entry), mapOf("q1" to f)))
    }
}
