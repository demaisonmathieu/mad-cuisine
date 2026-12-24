package com.mathieu.madcuisine

import com.mathieu.madcuisine.ai.HouseholdAi
import com.mathieu.madcuisine.data.Appliance
import com.mathieu.madcuisine.data.Component
import com.mathieu.madcuisine.data.Diet
import com.mathieu.madcuisine.data.HouseholdSettings
import com.mathieu.madcuisine.data.Season
import com.mathieu.madcuisine.data.Ingredient
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.Recipe
import com.mathieu.madcuisine.data.RecipeBook
import com.mathieu.madcuisine.data.RecipeCatalog
import com.mathieu.madcuisine.data.Sex
import com.mathieu.madcuisine.data.Trait
import com.mathieu.madcuisine.data.WeekPlan
import com.mathieu.madcuisine.planner.Compatibility
import com.mathieu.madcuisine.planner.PlanContext
import com.mathieu.madcuisine.planner.WeekPlanner
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HouseholdAiTest {

    private val book: RecipeBook = RecipeCatalog.parse(File("src/main/assets/recipes.json").readText())

    private val dad = Member("dad", "Mathieu", Sex.MALE, 40, 82.0, 180)
    private val mum = Member("mum", "Julie", Sex.FEMALE, 38, 62.0, 168, diet = Diet.VEGETARIAN)
    private val kid = Member("kid", "Léo", Sex.MALE, 7, avoid = setOf(Trait.NUTS), dislikes = listOf("mushrooms"))
    private val family = listOf(dad, mum, kid)

    private fun ctx(
        members: List<Member> = family,
        settings: HouseholdSettings = HouseholdSettings(),
        recipeBook: RecipeBook = book,
    ) = PlanContext(members, recipeBook, settings, seed = 1)

    private fun slotMeal(week: WeekPlan, slot: Int) = week.meals.first { it.slot == slot }

    // --- parseRecipe ---

    @Test
    fun recipeIsReadFromTextAndCodeBlockAndChecked() {
        val reply = """
            Voici ma proposition :
            ```json
            {"id": "x", "name": "Courgettes au jambon", "activeMin": 10, "totalMin": 25, "keepsDays": 1, "freezes": true,
             "tags": ["Rapide", "enfants"], "needs": [["OVEN", "AIRFRYER"], ["LASER"], ["blender"]],
             "ingredients": [
               {"food": "zucchini", "grams": 150, "component": "VEGETABLE"},
               {"food": "ham", "grams": 5000, "component": "PROTEIN", "optional": true},
               {"food": "egg", "grams": 100, "component": "protein"},
               {"food": "xylophone_cosmique", "grams": 30}
             ],
             "steps": ["Couper", "Cuire"]}
            ```
            Bon appétit {merci} !
        """.trimIndent()
        val res = HouseholdAi.parseRecipe(reply, ctx())
        val r = res.recipe
        assertNotNull(r)
        r!!
        assertEquals("ia_courgettes_au_jambon", r.id)
        assertEquals("Courgettes au jambon", r.name)
        assertTrue(r.custom)
        assertEquals(listOf("zucchini", "ham", "egg"), r.ingredients.map { it.foodId })
        // Grammes bornés à 600, facultatif conservé, composant lu sans tenir compte de la casse
        val ham = r.ingredients.first { it.foodId == "ham" }
        assertEquals(600.0, ham.grams, 0.001)
        assertTrue(ham.optional)
        assertEquals(Component.PROTEIN, r.ingredients.first { it.foodId == "egg" }.component)
        assertEquals(150.0, r.ingredients.first { it.foodId == "zucchini" }.grams, 0.001)
        // Aliment inconnu retiré avec avertissement
        assertEquals(1, res.warnings.size)
        assertTrue(res.warnings.single().contains("xylophone_cosmique"))
        // Appareils : inconnus ignorés, groupe sans appareil connu supprimé
        assertEquals(listOf(listOf(Appliance.OVEN, Appliance.AIRFRYER), listOf(Appliance.BLENDER)), r.needs)
        assertEquals(listOf("rapide", "enfants", "ia"), r.tags)
        assertEquals(1, r.keepsDays)
        assertTrue(r.freezes)
        assertEquals(10, r.activeMin)
        assertEquals(25, r.totalMin)
        assertEquals(listOf("Couper", "Cuire"), r.steps)
    }

    @Test
    fun foodGivenByNameIsMatchedAndDuplicatesAreMerged() {
        val reply = """{"name": "Poêlée", "ingredients": [
            {"food": "Courgettes", "grams": 100}, {"food": "zucchini", "grams": 120}, {"foodId": "Jambon blanc", "grams": 40}]}"""
        val r = HouseholdAi.parseRecipe(reply, ctx()).recipe
        assertNotNull(r)
        r!!
        assertEquals(listOf("zucchini", "ham"), r.ingredients.map { it.foodId })
        assertEquals(220.0, r.ingredients.first { it.foodId == "zucchini" }.grams, 0.001)
        // Composant déduit de la catégorie quand l'IA n'en donne pas
        assertEquals(Component.VEGETABLE, r.ingredients.first { it.foodId == "zucchini" }.component)
        assertEquals(Component.PROTEIN, r.ingredients.first { it.foodId == "ham" }.component)
    }

    @Test
    fun missingGramsDefaultAndTinyGramsAreRaised() {
        val reply = """{"name": "Test", "ingredients": [{"food": "rice"}, {"food": "tofu", "grams": -5}]}"""
        val r = HouseholdAi.parseRecipe(reply, ctx()).recipe!!
        assertEquals(50.0, r.ingredients.first { it.foodId == "rice" }.grams, 0.001)
        assertEquals(1.0, r.ingredients.first { it.foodId == "tofu" }.grams, 0.001)
    }

    @Test
    fun timesAreBounded() {
        val ing = """"ingredients": [{"food": "rice", "grams": 100}, {"food": "egg", "grams": 100}]"""
        val high = HouseholdAi.parseRecipe("""{"name": "A", "activeMin": 400, "totalMin": 10, $ing}""", ctx()).recipe!!
        assertEquals(240, high.activeMin)
        assertEquals(240, high.totalMin)
        val low = HouseholdAi.parseRecipe("""{"name": "B", "activeMin": 1, "totalMin": 2, $ing}""", ctx()).recipe!!
        assertEquals(3, low.activeMin)
        assertEquals(3, low.totalMin)
        val shortTotal = HouseholdAi.parseRecipe("""{"name": "C", "activeMin": 20, "totalMin": 5, $ing}""", ctx()).recipe!!
        assertEquals(20, shortTotal.activeMin)
        assertEquals(20, shortTotal.totalMin)
        val none = HouseholdAi.parseRecipe("""{"name": "D", $ing}""", ctx()).recipe!!
        assertEquals(20, none.activeMin)
        assertEquals(20, none.totalMin)
        assertTrue(none.totalMin >= none.activeMin)
    }

    @Test
    fun recipeIdIsUniqueFacingExistingRecipes() {
        val existing = Recipe("ia_courgettes_au_jambon", "Déjà là", 10, 20, emptyList(), custom = true)
        val c = ctx(recipeBook = RecipeBook(book.recipes + existing, book.bases))
        val reply = """{"name": "Courgettes au jambon", "ingredients": [{"food": "zucchini", "grams": 100}, {"food": "ham", "grams": 40}]}"""
        val r = HouseholdAi.parseRecipe(reply, c).recipe!!
        assertEquals("ia_courgettes_au_jambon_2", r.id)
        assertTrue("ia" in r.tags)
    }

    @Test
    fun usefulBatchBasesSaveActiveTime() {
        val reply = """{"name": "Riz sauté", "activeMin": 30, "ingredients": [{"food": "rice", "grams": 200}, {"food": "egg", "grams": 100}]}"""
        val r = HouseholdAi.parseRecipe(reply, ctx()).recipe!!
        assertEquals(10, r.bases["b_rice"])
    }

    @Test
    fun recipeWithTooFewKnownIngredientsIsRejected() {
        val reply = """{"name": "Vide", "ingredients": [{"food": "zucchini", "grams": 100}, {"food": "xylophone_cosmique", "grams": 30}]}"""
        val res = HouseholdAi.parseRecipe(reply, ctx())
        assertNull(res.recipe)
        assertTrue(res.warnings.any { it.contains("xylophone_cosmique") })
        assertTrue(res.warnings.any { it.contains("pas assez") })
    }

    @Test
    fun unreadableOrNamelessReplyGivesNoRecipe() {
        val res = HouseholdAi.parseRecipe("Désolé, je ne peux pas.", ctx())
        assertNull(res.recipe)
        assertEquals(listOf("Réponse de l'IA illisible"), res.warnings)
        val nameless = HouseholdAi.parseRecipe("""{"ingredients": [{"food": "rice"}, {"food": "egg"}]}""", ctx())
        assertNull(nameless.recipe)
        assertTrue(nameless.warnings.single().contains("sans nom"))
    }

    @Test
    fun recipeWrappedInAnObjectIsAccepted() {
        val reply = """{"recipe": {"name": "Enveloppée", "ingredients": [{"food": "rice", "grams": 150}, {"food": "tofu", "grams": 100}]}}"""
        val r = HouseholdAi.parseRecipe(reply, ctx()).recipe
        assertNotNull(r)
        assertEquals("ia_enveloppee", r!!.id)
    }

    @Test
    fun slugIsAsciiAndShort() {
        assertEquals("creme_brulee_aux_oeufs", HouseholdAi.slug("Crème brûlée aux œufs !"))
        assertEquals("recette", HouseholdAi.slug("???"))
        assertTrue(HouseholdAi.slug("Un nom vraiment très très long pour une recette de cuisine").length <= 30)
    }

    // --- parseWeek ---

    @Test
    fun weekPicksExistingAndNewRecipes() {
        val reply = """
            ```json
            {"meals": [
              {"slot": 0, "recipe": "bowl_poulet_riz"},
              {"slot": 1, "recipe": "nouvelle_a"},
              {"slot": 2, "recipe": "recette_fantome"},
              {"slot": 14, "recipe": "chili"},
              {"slot": -1, "recipe": "chili"},
              {"slot": "3", "recipe": "Pâtes à la bolognaise"},
              {"slot": 4, "recipe_id": "chili"},
              {"slot": 5, "recipe": "Omelette jambon courgettes"},
              {"slot": 6}
             ],
             "new_recipes": [
              {"id": "nouvelle_a", "name": "Omelette jambon courgettes", "activeMin": 10,
               "ingredients": [{"food": "egg", "grams": 120}, {"food": "ham", "grams": 40}, {"food": "zucchini", "grams": 100}]},
              {"id": "nouvelle_b", "name": "Jamais servie",
               "ingredients": [{"food": "rice", "grams": 120}, {"food": "tofu", "grams": 100}]}
             ],
             "comment": "Semaine variée"}
            ```
        """.trimIndent()
        val res = HouseholdAi.parseWeek(reply, ctx())
        val omelette = "ia_omelette_jambon_courgettes"
        assertEquals(
            mapOf(0 to "bowl_poulet_riz", 1 to omelette, 3 to "pates_bolo", 4 to "chili", 5 to omelette),
            res.picks,
        )
        // Seule la nouvelle recette utilisée est gardée
        assertEquals(listOf(omelette), res.newRecipes.map { it.id })
        assertEquals("Semaine variée", res.comment)
        // Recette inconnue : avertissement, case absente
        assertFalse(2 in res.picks)
        assertEquals(1, res.warnings.size)
        assertTrue(res.warnings.single().contains("recette_fantome"))
        assertTrue(res.warnings.single().contains("mardi midi"))
    }

    @Test
    fun weekWithRealIdsAndNoNewRecipes() {
        val reply = """{"meals": [{"slot": 0, "recipe": "poulet_curry_coco"}, {"slot": 1, "recipe": "pates_bolo"}]}"""
        val res = HouseholdAi.parseWeek(reply, ctx())
        assertEquals(mapOf(0 to "poulet_curry_coco", 1 to "pates_bolo"), res.picks)
        assertTrue(res.newRecipes.isEmpty())
        assertNull(res.comment)
        assertTrue(res.warnings.isEmpty())
    }

    @Test
    fun unreadableWeekGivesNothing() {
        val res = HouseholdAi.parseWeek("Je ne sais pas.", ctx())
        assertTrue(res.picks.isEmpty())
        assertEquals(listOf("Réponse de l'IA illisible"), res.warnings)
    }

    // --- extractObject ---

    @Test
    fun truncatedReplyIsRepaired() {
        val reply = "```json\n{\"meals\": [{\"slot\": 0, \"recipe\": \"chili\"}, {\"slot\": 1, \"recipe\": \"pates_bolo\"}, {\"slot\": 2, \"rec"
        val o: JsonObject? = HouseholdAi.extractObject(reply)
        assertNotNull(o)
        assertEquals(2, (o!!["meals"] as JsonArray).size)
        val week = HouseholdAi.parseWeek(reply, ctx())
        assertEquals(mapOf(0 to "chili", 1 to "pates_bolo"), week.picks)
    }

    @Test
    fun extractObjectIgnoresTextAroundAndRejectsGarbage() {
        assertNotNull(HouseholdAi.extractObject("Voilà : {\"a\": \"}\"} fin"))
        assertNull(HouseholdAi.extractObject("pas de json"))
        assertNull(HouseholdAi.extractObject("{\"a\": 1"))
    }

    // --- WeekPlanner.plan avec picks ---

    @Test
    fun compatiblePicksAreFollowed() {
        val c = ctx()
        listOf("chili", "poulet_curry_coco", "pates_bolo").forEach {
            assertTrue(it, Compatibility.fitAll(c.recipesById.getValue(it), family).first)
        }
        val week = WeekPlanner.plan(c, WeekPlan(0), mapOf(0 to "chili", 1 to "poulet_curry_coco", 3 to "pates_bolo"))
        assertEquals("chili", slotMeal(week, 0).recipeId)
        assertEquals("poulet_curry_coco", slotMeal(week, 1).recipeId)
        assertEquals("pates_bolo", slotMeal(week, 3).recipeId)
    }

    @Test
    fun picksAreOptionalAndPlanStaysFull() {
        val week = WeekPlanner.plan(ctx(), WeekPlan(0), emptyMap())
        assertEquals(WeekPlanner.plan(ctx(), WeekPlan(0)), week)
        assertTrue(week.meals.all { it.recipeId != null })
    }

    @Test
    fun pickWithMeatIsReplacedForAVegetarian() {
        val meatOnly = Recipe(
            "viande_seule", "Poulet nature", 10, 15,
            listOf(Ingredient("chicken", 150.0, Component.PROTEIN), Ingredient("rice", 200.0, Component.STARCH)),
        )
        val c = ctx(members = listOf(mum), recipeBook = RecipeBook(book.recipes + meatOnly, book.bases))
        assertFalse(Compatibility.fit(meatOnly, mum).ok)
        val week = WeekPlanner.plan(c, WeekPlan(0), mapOf(0 to "viande_seule"))
        val id = slotMeal(week, 0).recipeId
        assertNotNull(id)
        assertNotEquals("viande_seule", id)
        assertTrue(Compatibility.fitAll(c.recipesById.getValue(id!!), listOf(mum)).first)
    }

    @Test
    fun pickNeedingAnOvenIsReplacedWithoutOven() {
        val noOven = HouseholdSettings(appliances = setOf(Appliance.MICROWAVE))
        val lasagnes = book.recipes.first { it.id == "lasagnes" }
        assertFalse(noOven.canMake(lasagnes.needs))
        val week = WeekPlanner.plan(ctx(members = listOf(dad), settings = noOven), WeekPlan(0), mapOf(0 to "lasagnes"))
        val id = slotMeal(week, 0).recipeId
        assertNotNull(id)
        assertNotEquals("lasagnes", id)
        // Avec un four, le même choix est suivi
        val withOven = WeekPlanner.plan(ctx(members = listOf(dad)), WeekPlan(0), mapOf(0 to "lasagnes"))
        assertEquals("lasagnes", slotMeal(withOven, 0).recipeId)
    }

    // --- Consignes ---

    @Test
    fun pantryPromptAndAnswer() {
        val prompt = HouseholdAi.pantryPrompt(ctx(), "des œufs et du riz", listOf("Filet de dinde · 4,50 €"), 12)
        assertTrue(prompt.contains("des œufs et du riz"))
        assertTrue(prompt.contains("Filet de dinde · 4,50 €"))
        assertTrue(prompt.contains("décembre"))
        val reply = """{"recipes": [{"name": "Riz aux œufs", "activeMin": 10, "totalMin": 15,
            "ingredients": [{"food": "rice", "grams": 180}, {"food": "egg", "grams": 110}], "steps": ["Cuire."]}]}"""
        val result = HouseholdAi.parseRecipes(reply, ctx())
        assertTrue(result.recipes.single().name == "Riz aux œufs")
    }

    @Test
    fun weekPromptContainsMembersCatalogAndWish() {
        // Semaine de juillet : aucune recette écartée par la saison
        val summer = java.time.LocalDate.of(2026, 7, 6).toEpochDay()
        val prompt = HouseholdAi.weekPrompt(ctx(), WeekPlan(summer), "plus de poisson cette semaine")
        listOf("Mathieu", "Julie", "Léo").forEach { assertTrue(it, prompt.contains(it)) }
        book.recipes.filter { HouseholdSettings().canMake(it.needs) && Season.suits(it, 7) }.forEach { assertTrue(it.id, prompt.contains(it.id)) }
        assertTrue(prompt.contains("zucchini : Courgettes (cuites)"))
        assertTrue(prompt.contains("plus de poisson cette semaine"))
        assertTrue(prompt.contains("lundi midi"))
        assertTrue(prompt.contains("\"new_recipes\""))
        // Les recettes impossibles pour un convive sont signalées
        val line = prompt.lines().first { it.startsWith("gnocchis_pesto |") }
        assertTrue(line, line.contains("pas pour Léo"))
        // En janvier, les recettes à la tomate fraîche ne sont pas proposées à l'IA
        val winter = HouseholdAi.weekPrompt(ctx(), WeekPlan(0), "")
        assertTrue(winter.lines().none { it.startsWith("gnocchis_pesto |") })
    }

    @Test
    fun weekPromptSkipsRecipesTheKitchenCannotMake() {
        val prompt = HouseholdAi.weekPrompt(ctx(settings = HouseholdSettings(appliances = emptySet())), WeekPlan(0), "")
        assertFalse(prompt.lines().any { it.startsWith("lasagnes |") })
        assertFalse(prompt.contains("Demande du foyer"))
    }

    @Test
    fun recipePromptContainsMembersCatalogRequestAndBase() {
        val fresh = HouseholdAi.recipePrompt(ctx(), "avec 2 courgettes et du jambon", null)
        listOf("Mathieu", "Julie", "Léo").forEach { assertTrue(it, fresh.contains(it)) }
        assertTrue(fresh.contains("avec 2 courgettes et du jambon"))
        assertTrue(fresh.contains("zucchini : Courgettes (cuites)"))
        assertTrue(fresh.contains("Crée une recette"))

        val base = book.recipes.first { it.id == "bowl_poulet_riz" }
        val adapted = HouseholdAi.recipePrompt(ctx(), "sans four", base)
        assertTrue(adapted.contains("Adapte cette recette"))
        assertTrue(adapted.contains(base.name))
        assertTrue(adapted.contains("chicken 130 g"))
        assertTrue(adapted.contains("sans four"))

        val empty = HouseholdAi.recipePrompt(ctx(), "  ", null)
        assertTrue(empty.contains("recette rapide"))
    }

    @Test
    fun catalogTextListsFoodsAsIdAndName() {
        val text = HouseholdAi.catalogText()
        assertTrue(text.lines().contains("zucchini : Courgettes (cuites)"))
        assertTrue(text.lines().contains("chicken : Blanc de poulet (cuit)"))
    }
}
