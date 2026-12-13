package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.Appliance
import com.mathieu.madcuisine.data.BatchBase
import com.mathieu.madcuisine.data.Component
import com.mathieu.madcuisine.data.Diet
import com.mathieu.madcuisine.data.Equipment
import com.mathieu.madcuisine.data.HouseholdSettings
import com.mathieu.madcuisine.data.Ingredient
import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.Meal
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.Recipe
import com.mathieu.madcuisine.data.RecipeBook
import com.mathieu.madcuisine.data.RecipeCatalog
import com.mathieu.madcuisine.data.Sex
import com.mathieu.madcuisine.data.Trait
import com.mathieu.madcuisine.data.WeekPlan
import com.mathieu.madcuisine.planner.BatchScheduler
import com.mathieu.madcuisine.planner.Compatibility
import com.mathieu.madcuisine.planner.PlanContext
import com.mathieu.madcuisine.planner.PortionSplitter
import com.mathieu.madcuisine.planner.Shopping
import com.mathieu.madcuisine.planner.WeekPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlannerTest {

    private val book: RecipeBook = RecipeCatalog.parse(File("src/main/assets/recipes.json").readText())
    private val recipes = book.recipes.associateBy { it.id }

    private val dad = Member("dad", "Mathieu", Sex.MALE, 40, 82.0, 180, goal = com.mathieu.madcuisine.data.CalorieGoal.LOSS, proteinPct = 30)
    private val mum = Member("mum", "Julie", Sex.FEMALE, 38, 62.0, 168, diet = Diet.VEGETARIAN)
    private val kid = Member("kid", "Léo", Sex.MALE, 7, avoid = setOf(Trait.NUTS), dislikes = listOf("mushrooms"))
    private val family = listOf(dad, mum, kid)

    private fun ctx(members: List<Member> = family, settings: HouseholdSettings = HouseholdSettings(), seed: Long = 1) =
        PlanContext(members, book, settings, seed = seed)

    @Test
    fun catalogIsConsistent() {
        assertTrue(book.recipes.size >= 50)
        val baseIds = book.bases.map { it.id }.toSet()
        for (r in book.recipes) {
            assertTrue(r.id, r.activeMin <= r.totalMin)
            r.ingredients.forEach { i ->
                assertNotNull("${r.id} : ${i.foodId}", Ingredients.foods[i.foodId])
                i.substitute?.let { assertNotNull("${r.id} : $it", Ingredients.foods[it]) }
            }
            r.bases.keys.forEach { assertTrue("${r.id} : $it", it in baseIds) }
            assertTrue(r.id, RecipeCatalog.kcal(r) in 300..1100)
        }
    }

    @Test
    fun forbiddenIngredientIsSubstitutedRemovedOrExcluded() {
        // Végétarienne : le poulet du bowl est remplacé par le tofu
        val bowl = Compatibility.fit(recipes.getValue("bowl_poulet_riz"), mum)
        assertTrue(bowl.ok)
        assertEquals("tofu", bowl.variations.single { it.from == "chicken" }.to)
        // Lardons facultatifs de la quiche : retirés
        val quiche = Compatibility.fit(recipes.getValue("quiche_poireaux"), mum)
        assertTrue(quiche.ok)
        assertNull(quiche.variations.single { it.from == "bacon" }.to)
        // Allergie aux fruits à coque : pesto indispensable → plat impossible
        assertFalse(Compatibility.fit(recipes.getValue("gnocchis_pesto"), kid).ok)
        // Champignons pas aimés mais indispensables : plat gardé, moins bien noté
        val risotto = Compatibility.fit(recipes.getValue("risotto_champignons"), kid)
        assertTrue(risotto.ok)
        assertTrue(risotto.score < Compatibility.fit(recipes.getValue("risotto_champignons"), dad).score)
        // Recette refusée
        assertFalse(Compatibility.fit(recipes.getValue("chili"), dad.copy(rejectedRecipes = listOf("chili"))).ok)
    }

    @Test
    fun platesFollowEachPersonAndAddUpToWhatIsCooked() {
        val r = recipes.getValue("bowl_poulet_riz")
        val dadPlate = PortionSplitter.plate(r, dad, Meal.DINNER)
        val kidPlate = PortionSplitter.plate(r, kid, Meal.DINNER)
        val mumPlate = PortionSplitter.plate(r, mum, Meal.DINNER)
        // Calories proches de la cible de chacun
        for (p in listOf(dadPlate, kidPlate, mumPlate)) {
            assertEquals(p.memberName, p.targetKcal.toDouble(), p.nutrients.kcal, p.targetKcal * 0.15)
        }
        assertTrue(kidPlate.nutrients.kcal < dadPlate.nutrients.kcal)
        // Plus de protéines pour l'objectif à 30 %
        assertTrue(dadPlate.nutrients.protein / dadPlate.nutrients.kcal > kidPlate.nutrients.protein / kidPlate.nutrients.kcal)
        // Assiette végétarienne : tofu à la place du poulet
        assertTrue(mumPlate.items.none { it.foodId == "chicken" })
        assertTrue(mumPlate.items.any { it.foodId == "tofu" })
        // Somme des assiettes = quantité cuisinée
        val cook = PortionSplitter.cookList(listOf(dadPlate, kidPlate, mumPlate))
        val rice = listOf(dadPlate, kidPlate, mumPlate).sumOf { p -> p.items.filter { it.foodId == "rice" }.sumOf { it.grams } }
        assertEquals(rice, cook.single { it.foodId == "rice" }.grams, 0.01)
    }

    @Test
    fun childNeedsComeFromAge() {
        assertEquals(1700, PortionSplitter.dailyKcal(kid))
        assertEquals(595, PortionSplitter.mealKcal(kid, Meal.LUNCH))
        assertTrue(PortionSplitter.dailyKcal(dad) > PortionSplitter.dailyKcal(mum))
        assertEquals((1700 * 0.8).toInt(), PortionSplitter.dailyKcal(kid.copy(appetite = 0.8)))
    }

    @Test
    fun weekRespectsTimeDietsLeftoversAndNoDuplicates() {
        val c = ctx()
        val week = WeekPlanner.plan(c, WeekPlan(monday = 20_440))
        assertEquals(14, week.meals.size)
        val cooked = week.meals.filter { !it.isLeftover }
        // Pas de recette cuisinée deux fois
        assertEquals(cooked.size, cooked.mapNotNull { it.recipeId }.distinct().size)
        for (m in week.meals) {
            val r = recipes.getValue(m.recipeId!!)
            assertTrue("${m.slot} ${r.id} ${m.cookMin}", m.cookMin <= WeekPlanner.maxMin(c.settings, m.day))
            for (id in m.attendees) assertTrue("${r.id} / $id", Compatibility.fit(r, c.membersById.getValue(id)).ok)
        }
        // Restes : dîner cuisiné en double pour le déjeuner du lendemain, avec une recette qui se garde
        val leftovers = week.meals.filter { it.isLeftover }
        assertTrue(leftovers.isNotEmpty())
        for (l in leftovers) {
            val dinner = week.meals.single { it.day == l.leftoverFromDay && it.meal == Meal.DINNER }
            assertEquals(Meal.LUNCH, l.meal)
            assertEquals(dinner.day + 1, l.day)
            assertEquals(dinner.recipeId, l.recipeId)
            assertEquals(l.attendees, dinner.leftoverFor)
            assertTrue(recipes.getValue(dinner.recipeId!!).keepsDays >= 1)
        }
    }

    @Test
    fun absentPeopleAreNotPlannedAndLeftoversOnlyForThoseWhoAreThere() {
        // Julie ne mange jamais à la maison le midi en semaine
        val presence = List(14) { slot -> !(slot % 2 == 0 && slot / 2 < 5) }
        val c = ctx(listOf(dad, mum.copy(presence = presence), kid))
        val week = WeekPlanner.plan(c, WeekPlan(monday = 20_440, absences = listOf("dad:3")))
        val tuesdayDinner = week.meals.single { it.slot == 3 }
        assertFalse("dad" in tuesdayDinner.attendees)
        for (m in week.meals.filter { it.meal == Meal.LUNCH && it.day < 5 }) assertFalse("mum" in m.attendees)
        week.meals.filter { it.isLeftover }.forEach { l -> assertFalse(l.day < 5 && "mum" in l.attendees) }
    }

    @Test
    fun batchBasesAreReallyUsedAndFitTheSession() {
        val c = ctx(settings = HouseholdSettings(batchMaxMin = 90))
        val week = WeekPlanner.plan(c, WeekPlan(monday = 20_440))
        val batch = week.batch
        assertNotNull(batch)
        batch!!
        assertTrue(batch.durationMin <= 90)
        for (item in batch.items) {
            assertTrue(item.baseId, week.meals.any { item.baseId in it.usesBases })
            assertTrue(item.baseId, item.grams.values.sum() > 0)
        }
        // Un repas n'utilise une base que si elle est encore bonne ce jour-là
        for (m in week.meals) for (b in m.usesBases) {
            assertTrue(m.day - c.settings.batchDay <= c.basesById.getValue(b).keepsDays)
        }
        // Sans batch : aucune base
        val noBatch = WeekPlanner.plan(ctx(settings = HouseholdSettings(batchEnabled = false)), WeekPlan(monday = 20_440))
        assertNull(noBatch.batch)
        assertTrue(noBatch.meals.all { it.usesBases.isEmpty() })
    }

    @Test
    fun batchSchedulerStartsLongCookingFirstAndOverlaps() {
        fun b(id: String, active: Int, total: Int, e: Equipment) = BatchBase(id, id, active, total, e, 3, emptyList())
        val (steps, duration) = BatchScheduler.schedule(
            listOf(b("prep", 20, 20, Equipment.NONE), b("oven", 10, 40, Equipment.OVEN), b("rice", 3, 20, Equipment.STOVE)),
        )
        assertEquals(listOf("oven", "rice", "prep"), steps.map { it.baseId })
        assertEquals(0, steps[0].startMin)
        assertEquals(10, steps[1].startMin)
        assertEquals(13, steps[2].startMin)
        assertEquals(40, duration) // le four finit en dernier ; tout le reste se fait pendant
        // Four : 2 plats à la fois, le 3e attend
        val (oven, _) = BatchScheduler.schedule(listOf(b("a", 5, 30, Equipment.OVEN), b("b", 5, 30, Equipment.OVEN), b("c", 5, 30, Equipment.OVEN)))
        assertEquals(30, oven[2].startMin)
    }

    @Test
    fun replacingADinnerUpdatesItsLeftovers() {
        val c = ctx()
        val week = WeekPlanner.plan(c, WeekPlan(monday = 20_440))
        val dinner = week.meals.first { it.meal == Meal.DINNER && it.leftoverFor.isNotEmpty() }
        val keeps = WeekPlanner.alternatives(c, week, dinner.slot).first { it.recipe.keepsDays >= 1 }
        val w2 = WeekPlanner.replace(c, week, dinner.slot, keeps.recipe.id)
        assertEquals(keeps.recipe.id, w2.meals.single { it.slot == dinner.slot + 1 }.recipeId)
        val fresh = book.recipes.first { it.keepsDays == 0 && Compatibility.fitAll(it, family).first }
        val w3 = WeekPlanner.replace(c, week, dinner.slot, fresh.id)
        val lunch = w3.meals.single { it.slot == dinner.slot + 1 }
        assertFalse(lunch.isLeftover)
        assertNull(lunch.recipeId)
        assertTrue(w3.meals.single { it.slot == dinner.slot }.leftoverFor.isEmpty())
    }

    @Test
    fun shoppingListSumsMealsAndLeavesStaplesOut() {
        val c = ctx()
        val week = WeekPlanner.plan(c, WeekPlan(monday = 20_440))
        val items = Shopping.list(c, week)
        assertTrue(items.isNotEmpty())
        assertTrue(items.none { it.food.id in Ingredients.staples })
        val planned = Shopping.cookedEntries(c, week).filter { it.foodId !in Ingredients.staples }.sumOf { it.quantity }
        assertEquals(planned, items.sumOf { it.plannedGrams }, 0.5)
    }

    @Test
    fun equipmentDecidesRecipesTimesAndBatch() {
        // Sans four ni air fryer : aucun gratin, aucune base rôtie
        val noOven = HouseholdSettings(appliances = setOf(Appliance.MICROWAVE))
        val c = ctx(settings = noOven)
        val week = WeekPlanner.plan(c, WeekPlan(monday = 20_440))
        for (m in week.meals) assertTrue(m.recipeId!!, noOven.canMake(recipes.getValue(m.recipeId!!).needs))
        assertTrue(week.batch?.items.orEmpty().none { it.baseId == "b_roast_veg" || it.baseId == "b_sweet_potato" })
        // Four ou air fryer : l'un suffit
        assertTrue(HouseholdSettings(appliances = setOf(Appliance.AIRFRYER)).canMake(recipes.getValue("steak_frites").needs))
        assertFalse(HouseholdSettings(appliances = setOf(Appliance.AIRFRYER)).canMake(recipes.getValue("lasagnes").needs))
        // Robot cuiseur : risotto beaucoup plus court
        val risotto = recipes.getValue("risotto_champignons")
        val plain = WeekPlanner.cookTime(risotto, 0, ctx(settings = HouseholdSettings(batchEnabled = false)), emptySet()).first
        val robot = WeekPlanner.cookTime(
            risotto, 0, ctx(settings = HouseholdSettings(batchEnabled = false, appliances = setOf(Appliance.FOOD_PROCESSOR))), emptySet(),
        ).first
        assertEquals(25, plain)
        assertEquals(7, robot)
        // Deux feux : la 3e casserole attend
        fun b(id: String) = BatchBase(id, id, 2, 20, Equipment.STOVE, 3, emptyList())
        val (steps, _) = BatchScheduler.schedule(listOf(b("a"), b("b"), b("c")), HouseholdSettings(burners = 2))
        assertEquals(20, steps[2].startMin)
    }

    @Test
    fun customRecipeReplacesBuiltIn() {
        val mine = Recipe("chili", "Mon chili", 10, 20, listOf(Ingredient("red_beans", 200.0, Component.PROTEIN)), custom = true)
        val merged = RecipeCatalog.merge(book, listOf(mine))
        assertEquals("Mon chili", merged.recipes.single { it.id == "chili" }.name)
        assertEquals(book.recipes.size, merged.recipes.size)
        assertEquals("chili", RecipeCatalog.search(merged.recipes, "MON chîli").single().id)
    }
}
