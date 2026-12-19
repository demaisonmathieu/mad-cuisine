package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.ActivityLevel
import com.mathieu.madcuisine.data.Sex
import com.mathieu.madcuisine.data.CalorieGoal
import com.mathieu.madcuisine.data.DayLoad
import com.mathieu.madcuisine.data.FoodEntry
import com.mathieu.madcuisine.data.MealBalance
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.data.MealSlot
import com.mathieu.madcuisine.data.NutritionTargets
import com.mathieu.madcuisine.data.Smoothing
import com.mathieu.madcuisine.data.SmoothingKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MealPlanTest {
    private val man = NutritionTargets(Sex.MALE, 30, 80.0, 180, ActivityLevel.MODERATE, CalorieGoal.MAINTAIN)

    @Test
    fun mifflinAndTdee() {
        // 10 × 80 + 6,25 × 180 − 5 × 30 + 5 = 1780
        assertEquals(1780, MealPlan.bmr(man))
        assertEquals(1614, MealPlan.bmr(man.copy(sex = Sex.FEMALE)))
        assertEquals(2759, MealPlan.tdee(man)) // × 1,55
        assertEquals(2259, MealPlan.targetKcal(man.copy(goal = CalorieGoal.LOSS)))
        assertEquals(3059, MealPlan.targetKcal(man.copy(goal = CalorieGoal.GAIN)))
        assertEquals(1900, MealPlan.targetKcal(man.copy(goal = CalorieGoal.CUSTOM, customKcal = 1900)))
        // Jamais sous le métabolisme de base
        assertEquals(1780, MealPlan.targetKcal(man.copy(activity = ActivityLevel.SEDENTARY, goal = CalorieGoal.LOSS)))
    }

    @Test
    fun macroGramsFromPercentages() {
        val g = MealPlan.macroGrams(man.copy(goal = CalorieGoal.CUSTOM, customKcal = 2000, proteinPct = 30, carbsPct = 45, fatPct = 25))
        assertEquals(150.0, g.protein, 0.01)
        assertEquals(225.0, g.carbs, 0.01)
        assertEquals(55.6, g.fat, 0.1)
    }

    @Test
    fun slidersStaySynchronisedAt100() {
        assertEquals(Triple(40, 39, 21), MealPlan.rebalance(Triple(30, 45, 25), 0, 40))
        assertEquals(Triple(15, 70, 15), MealPlan.rebalance(Triple(30, 40, 30), 1, 70))
        val r = MealPlan.rebalance(Triple(0, 100, 0), 1, 60)
        assertEquals(Triple(20, 60, 20), r)
        for (i in 0..2) for (v in 0..100 step 7) {
            val t = MealPlan.rebalance(Triple(33, 33, 34), i, v)
            assertEquals(100, t.first + t.second + t.third)
        }
    }

    @Test
    fun entriesInGramsOrUnits() {
        val foods = MealPlan.foodsById(emptyList())
        val egg = foods.getValue("egg")
        val twoEggs = FoodEntry(1, "egg", MealSlot.BREAKFAST, 2.0, inUnits = true)
        assertEquals(110.0, MealPlan.grams(twoEggs, egg), 0.01)
        assertEquals(154.0, MealPlan.nutrients(twoEggs, egg).kcal, 0.01)
        val grams = MealPlan.toggleUnits(twoEggs, egg)
        assertEquals(110.0, grams.quantity, 0.01)
        assertEquals(twoEggs.quantity, MealPlan.toggleUnits(grams, egg).quantity, 0.01)

        val day = listOf(twoEggs, FoodEntry(2, "rice", MealSlot.LUNCH, 200.0))
        assertEquals(414.0, MealPlan.total(day, foods).kcal, 0.01)
        assertEquals(260.0, MealPlan.bySlot(day, foods).getValue(MealSlot.LUNCH).kcal, 0.01)
    }

    @Test
    fun weekStartsOnMonday() {
        val saturday = java.time.LocalDate.of(2026, 11, 28).toEpochDay()
        val monday = java.time.LocalDate.of(2026, 11, 23).toEpochDay()
        assertEquals(monday, MealPlan.weekStart(saturday))
        assertEquals(monday, MealPlan.weekStart(monday))
    }

    @Test
    fun shoppingListAddsUpAndConvertsToRawWeight() {
        val foods = MealPlan.foodsById(emptyList())
        val week = listOf(
            FoodEntry(1, "egg", MealSlot.BREAKFAST, 2.0, inUnits = true),
            FoodEntry(2, "egg", MealSlot.BREAKFAST, 110.0), // 2 œufs saisis en grammes un autre jour
            FoodEntry(3, "rice", MealSlot.LUNCH, 200.0),
            FoodEntry(4, "rice", MealSlot.DINNER, 200.0),
            FoodEntry(5, "olive_oil", MealSlot.LUNCH, 10.0, inUnits = false),
        )
        val list = MealPlan.shoppingList(week, foods)
        assertEquals(listOf("egg", "rice", "olive_oil"), list.map { it.food.id }) // par rayon
        val eggs = list[0]
        assertEquals(220.0, eggs.plannedGrams, 0.01)
        assertEquals(4, eggs.units)
        assertEquals(2, eggs.uses)
        val rice = list[1]
        assertEquals(160.0, rice.buyGrams, 0.01) // 400 g cuit → 160 g sec
        assertEquals("160 g sec", rice.label)
        assertEquals(null, rice.units)
        val text = MealPlan.shoppingText("Courses", list)
        assertTrue(text.contains("PROTÉINES\n☐ Œuf : 4 × œuf"))
        assertTrue(text.contains("☐ Riz blanc : 160 g sec"))
    }

    @Test
    fun templatesVaryFromDayToDay() {
        val foods = MealPlan.foodsById(emptyList())
        MealPlan.templates.forEach { tpl ->
            val days = (0L until 7L).map { MealPlan.applyTemplate(tpl, 2300, foods, 1, variant = 20_000 + it) }
            fun mainProtein(day: List<FoodEntry>, slot: MealSlot) =
                day.first { it.slot == slot && foods.getValue(it.foodId).category == com.mathieu.madcuisine.data.FoodCategory.PROTEIN }.foodId
            // Plat du midi différent chaque jour de la semaine, et différent de celui du soir
            assertEquals(7, days.map { mainProtein(it, MealSlot.LUNCH) }.toSet().size)
            days.forEach { assertTrue(mainProtein(it, MealSlot.LUNCH) != mainProtein(it, MealSlot.DINNER)) }
            // Chaque déclinaison reste proche de l'apport visé
            days.forEach { d ->
                val kcal = MealPlan.total(d, foods).kcal
                assertTrue("${tpl.name} : $kcal kcal", kcal in 1950.0..2650.0)
            }
        }
    }

    @Test
    fun catalogAndTemplatesAreConsistent() {
        assertTrue(MealPlan.catalog.size >= 100)
        assertEquals(MealPlan.catalog.size, MealPlan.catalog.map { it.id }.toSet().size)
        val foods = MealPlan.foodsById(emptyList())
        MealPlan.templates.forEach { tpl ->
            tpl.items.forEach { (_, id, _) -> assertTrue("$id inconnu", id in foods) }
            val entries = MealPlan.applyTemplate(tpl, 2500, foods, 1)
            assertEquals(tpl.items.size, entries.size)
            val kcal = MealPlan.total(entries, foods).kcal
            assertTrue("${tpl.name} : $kcal kcal", kcal in 2150.0..2850.0)
        }
    }

    // --- Écarts ---

    @Test
    fun catchUpSpreadsOnRestDaysFirstAndNeverOnHardDays() {
        val load = { d: Long -> when (d) { 11L -> DayLoad.HARD; 13L -> DayLoad.EASY; else -> DayLoad.REST } }
        val p = MealBalance.catchUp(10, 700, 2500, 1780, load, emptyList(), today = 10)
        assertEquals(null, p.shifts[11L])
        assertEquals(-250, p.shifts[12L]) // −10 %
        assertEquals(-250, p.shifts[14L])
        assertEquals(-120, p.shifts[13L]) // jour facile : −5 %, arrondi à 10
        assertEquals(620, p.smoothed)
        assertEquals(80, p.left)
    }

    @Test
    fun catchUpIsCappedAndRespectsBmrAndExistingCuts() {
        val rest = { _: Long -> DayLoad.REST }
        val big = MealBalance.catchUp(10, 2000, 2500, 1780, rest, emptyList(), today = 10)
        assertEquals(1000, big.smoothed) // 4 × 250, et jamais plus de 1 000
        assertEquals(1000, big.left)
        // Objectif proche du métabolisme de base : 1 900 − 1 780 = 120 kcal au plus
        val nearBmr = MealBalance.catchUp(10, 300, 1900, 1780, rest, emptyList(), today = 10)
        assertTrue(nearBmr.shifts.values.all { it >= -120 })
        // Jour déjà allégé de 250 : plus de baisse possible ce jour-là
        val existing = listOf(Smoothing(9, SmoothingKind.CATCH_UP, 500, mapOf(12L to -250)))
        val p = MealBalance.catchUp(10, 400, 2500, 1780, rest, existing, today = 10)
        assertEquals(null, p.shifts[12L])
        // Jours passés exclus
        val late = MealBalance.catchUp(10, 400, 2500, 1780, rest, emptyList(), today = 13)
        assertEquals(setOf(13L, 14L), late.shifts.keys)
    }

    @Test
    fun bankAndPendingExcess() {
        val rest = { _: Long -> DayLoad.REST }
        val p = MealBalance.bank(20, 600, 2500, 1780, rest, emptyList(), today = 18)
        assertEquals(mapOf(18L to -150, 19L to -150, 20L to 300), p.shifts)
        assertEquals(300, p.left)
        val banked = MealBalance.record(20, SmoothingKind.BANK, 600, p)
        assertEquals(0, MealBalance.pendingExcess(20, 3100.0, 2500, listOf(banked)))
        // Après compensation, plus rien en attente ; un nouvel excès réapparaît
        val catchUp = MealBalance.record(10, SmoothingKind.CATCH_UP, 700, MealBalance.catchUp(10, 700, 2500, 1780, rest, emptyList(), 10))
        assertEquals(0, MealBalance.pendingExcess(10, 3200.0, 2500, listOf(catchUp)))
        assertEquals(400, MealBalance.pendingExcess(10, 3600.0, 2500, listOf(catchUp)))
        assertEquals(-180, MealBalance.shiftOn(listOf(catchUp, banked), 11)) // 700 = 180 + 180 + 170 + 170
    }

    @Test
    fun adjustedGoalKeepsProtein() {
        val base = MealPlan.macroGrams(man)
        val g = MealBalance.goalFor(man, -250)
        assertEquals(base.protein, g.protein, 0.01)
        assertEquals(base.kcal - 250, g.kcal, 0.01)
        assertEquals(g.kcal, g.protein * 4 + g.carbs * 4 + g.fat * 9, 0.5)
        assertTrue(g.carbs < base.carbs && g.fat < base.fat)
    }

    @Test
    fun outingsAreNotInShoppingList() {
        val foods = MealPlan.foodsById(emptyList())
        val outings = MealPlan.catalog.filter { it.category == com.mathieu.madcuisine.data.FoodCategory.OUTING }
        assertTrue(outings.size >= 10)
        val list = MealPlan.shoppingList(listOf(FoodEntry(1, "out_pizza", MealSlot.DINNER, 1.0, inUnits = true), FoodEntry(2, "rice", MealSlot.LUNCH, 200.0)), foods)
        assertEquals(listOf("rice"), list.map { it.food.id })
        assertEquals(900.0, MealPlan.nutrients(FoodEntry(1, "out_pizza", MealSlot.DINNER, 1.0, inUnits = true), foods.getValue("out_pizza")).kcal, 0.01)
    }
}
