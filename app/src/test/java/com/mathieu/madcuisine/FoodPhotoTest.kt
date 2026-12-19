package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.FoodPhoto
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.data.MealSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodPhotoTest {
    private val foods = MealPlan.catalog

    @Test
    fun promptListsCatalogNames() {
        assertTrue(FoodPhoto.prompt(foods).contains("Riz blanc (cuit)"))
    }

    @Test
    fun usesCatalogValuesWhenMatched() {
        val reply = """Voici : [{"name": "Riz", "grams": 200, "kcal": 250, "protein": 5, "carbs": 55, "fat": 1, "catalog": "riz blanc (cuit)"}]"""
        val items = FoodPhoto.parse(reply, foods)!!
        assertEquals(1, items.size)
        assertEquals("rice", items[0].catalogId)
        assertEquals(260.0, items[0].nutrients().kcal, 0.01) // 130 kcal/100 g × 200 g
    }

    @Test
    fun keepsAiValuesWithoutCatalogOrWhenCaloriesDisagree() {
        val reply = """[{"name": "Sauce curry", "grams": 50, "kcal": 80, "protein": 1, "carbs": 4, "fat": 7, "catalog": null},
            {"name": "Riz frit", "grams": 100, "kcal": 400, "protein": 5, "carbs": 50, "fat": 18, "catalog": "Riz blanc (cuit)"}]"""
        val items = FoodPhoto.parse(reply, foods)!!
        assertNull(items[0].catalogId)
        assertEquals(160.0, items[0].per100.kcal, 0.01)
        assertEquals(80.0, items[0].nutrients().kcal, 0.01)
        assertNull(items[1].catalogId) // 130 kcal au catalogue contre 400 estimées : rapprochement écarté
        assertEquals(400.0, items[1].nutrients(100.0).kcal, 0.01)
        assertEquals(800.0, items[1].nutrients(200.0).kcal, 0.01)
    }

    @Test
    fun handlesEmptyTruncatedAndInvalidReplies() {
        assertEquals(0, FoodPhoto.parse("[]", foods)!!.size)
        assertNull(FoodPhoto.parse("Je ne vois pas de repas.", foods))
        val cut = """[{"name": "Pomme", "grams": 150, "kcal": 78, "protein": 0.4, "carbs": 18, "fat": 0.3, "catalog": null}, {"name": "Yaou"""
        assertEquals(listOf("Pomme"), FoodPhoto.parse(cut, foods)!!.map { it.name })
    }

    @Test
    fun readsSlotFromAiReply() {
        val reply = """[{"name": "Banane", "grams": 120, "kcal": 108, "protein": 1, "carbs": 24, "fat": 0, "catalog": "Banane", "slot": "BREAKFAST"},
            {"name": "Pizza", "grams": 300, "kcal": 800, "protein": 30, "carbs": 90, "fat": 30, "catalog": null, "slot": null}]"""
        val items = FoodPhoto.parse(reply, foods)!!
        assertEquals(MealSlot.BREAKFAST, items[0].slot)
        assertNull(items[1].slot)
    }

    @Test
    fun parsesDictatedDayOffline() {
        val d = FoodPhoto.parseDictation(
            "Ce matin une banane et un yaourt nature, à midi 150 g de riz avec du poulet, ce soir zorglub",
            foods,
        )
        assertEquals(listOf("banana", "yogurt", "rice"), d.items.take(3).map { it.catalogId })
        assertEquals(listOf(MealSlot.BREAKFAST, MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.LUNCH), d.items.map { it.slot })
        assertEquals(120.0, d.items[0].grams, 0.01)
        assertEquals(150.0, d.items[2].grams, 0.01)
        assertEquals(listOf("zorglub"), d.unknown)
    }

    @Test
    fun dictationWithoutMealWordHasNoSlot() {
        val d = FoodPhoto.parseDictation("deux œufs et une pomme", foods)
        assertEquals(listOf("egg", "apple"), d.items.map { it.catalogId })
        assertEquals(110.0, d.items[0].grams, 0.01)
        assertTrue(d.items.all { it.slot == null })
    }
}
