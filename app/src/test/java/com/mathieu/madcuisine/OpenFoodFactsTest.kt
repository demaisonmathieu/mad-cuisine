package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.FoodCategory
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.data.OpenFoodFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenFoodFactsTest {
    private val skyr = """
        {"code":"3033490004743","status":1,"product":{
          "product_name":"Skyr nature","product_name_fr":"Skyr nature 0 %","brands":"Siggi's, Arla",
          "serving_quantity":"150","categories_tags":["en:dairies","en:fermented-foods","en:yogurts"],
          "nutriments":{"energy-kcal_100g":62,"proteins_100g":10.5,"carbohydrates_100g":4.1,"fat_100g":0.2}
        }}
    """.trimIndent()

    @Test
    fun readsProductPer100g() {
        val f = OpenFoodFacts.parse(skyr, "3033490004743")
        assertNotNull(f)
        f!!
        assertEquals("off_3033490004743", f.id)
        assertEquals("Skyr nature 0 % · Siggi's", f.name)
        assertEquals(62.0, f.kcal, 0.01)
        assertEquals(10.5, f.protein, 0.01)
        assertEquals(4.1, f.carbs, 0.01)
        assertEquals(0.2, f.fat, 0.01)
        assertEquals(FoodCategory.DAIRY, f.category)
        assertEquals(150.0, f.unitGrams, 0.01)
        assertTrue(f.custom)
        assertFalse(MealPlan.isPortionFood(f))
        assertEquals(150.0, OpenFoodFacts.servingGrams(skyr)!!, 0.01)
    }

    @Test
    fun convertsKilojoulesAndKeepsBrandOutOfName() {
        val body = """{"status":1,"product":{"product_name":"Nutella","brands":"Nutella",
            "nutriments":{"energy_100g":2252,"proteins_100g":6.3,"carbohydrates_100g":57.5,"fat_100g":30.9}}}"""
        val f = OpenFoodFacts.parse(body, "3017620422003")!!
        assertEquals("Nutella", f.name)
        assertEquals(538.0, f.kcal, 1.0)
        assertEquals(0.0, f.unitGrams, 0.01)
        assertNull(f.unitName)
    }

    @Test
    fun servingOf100gIsNotTakenForQuickPortion() {
        val body = """{"status":1,"product":{"product_name":"Compote","serving_quantity":100,
            "categories_tags":["en:compotes"],"nutriments":{"energy-kcal_100g":70}}}"""
        val f = OpenFoodFacts.parse(body, "12345678")!!
        assertFalse(MealPlan.isPortionFood(f))
        assertEquals(FoodCategory.FRUIT, f.category)
    }

    @Test
    fun unknownOrIncompleteProducts() {
        assertNull(OpenFoodFacts.parse("""{"status":0,"status_verbose":"product not found"}""", "12345678"))
        assertNull(OpenFoodFacts.parse("""{"status":1,"product":{"product_name":"Eau","nutriments":{}}}""", "12345678"))
        assertNull(OpenFoodFacts.parse("pas du json", "12345678"))
    }

    @Test
    fun normalizesCodes() {
        assertEquals("3017620422003", OpenFoodFacts.normalize(" 3 017620 422003 "))
        assertNull(OpenFoodFacts.normalize("1234"))
        assertNull(OpenFoodFacts.normalize("abc"))
    }

    @Test
    fun guessesAisleFromCategories() {
        assertEquals(FoodCategory.FAT, OpenFoodFacts.category(listOf("en:plant-based-foods", "en:vegetable-oils")))
        assertEquals(FoodCategory.STARCH, OpenFoodFacts.category(listOf("en:cereals-and-potatoes", "en:pastas")))
        assertEquals(FoodCategory.OTHER, OpenFoodFacts.category(listOf("en:sugary-snacks")))
    }
}
