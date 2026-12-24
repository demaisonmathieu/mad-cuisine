package com.mathieu.madcuisine.data

/**
 * Aliments utilisables dans les recettes : catalogue nutritionnel de [MealPlan] (sans les repas pris dehors)
 * complété des ingrédients de cuisine (oignon, crème, pâte brisée…), avec ce qu'ils contiennent.
 */
object Ingredients {

    private fun f(id: String, name: String, c: FoodCategory, kcal: Double, p: Double, g: Double, l: Double, unit: String? = null, ug: Double = 0.0) =
        Food(id, name, c, kcal, p, g, l, unit, ug)

    /** Ingrédients de cuisine absents du catalogue, valeurs pour 100 g. */
    val extra: List<Food> = listOf(
        f("onion", "Oignon", FoodCategory.VEGETABLE, 40.0, 1.2, 7.5, 0.1, "oignon", 100.0),
        f("garlic", "Ail", FoodCategory.VEGETABLE, 130.0, 6.0, 25.0, 0.5, "gousse", 5.0),
        f("leek", "Poireau", FoodCategory.VEGETABLE, 30.0, 1.5, 4.5, 0.3, "poireau", 150.0),
        f("endive", "Endives", FoodCategory.VEGETABLE, 17.0, 1.0, 3.0, 0.1, "endive", 100.0),
        f("cabbage", "Chou vert (cuit)", FoodCategory.VEGETABLE, 25.0, 1.5, 3.5, 0.2),
        f("turnip", "Navet", FoodCategory.VEGETABLE, 20.0, 0.7, 3.5, 0.1, "navet", 100.0),
        f("eggplant", "Aubergine", FoodCategory.VEGETABLE, 25.0, 1.0, 4.0, 0.2, "aubergine", 250.0),
        f("butternut", "Courge butternut (cuite)", FoodCategory.VEGETABLE, 40.0, 1.0, 9.0, 0.1),
        f("tomato_crushed", "Tomates concassées (conserve)", FoodCategory.VEGETABLE, 25.0, 1.2, 4.0, 0.2, "boîte", 400.0),
        f("tomato_sauce", "Coulis de tomate", FoodCategory.VEGETABLE, 35.0, 1.5, 6.0, 0.3),
        f("frozen_veg", "Poêlée de légumes (surgelée)", FoodCategory.VEGETABLE, 45.0, 1.8, 5.0, 1.5),
        f("wok_veg", "Légumes pour wok (surgelés)", FoodCategory.VEGETABLE, 35.0, 2.0, 5.0, 0.3),
        f("herbs", "Herbes fraîches (persil, basilic…)", FoodCategory.VEGETABLE, 40.0, 3.0, 5.0, 0.8, "bouquet", 30.0),
        f("lemon", "Citron", FoodCategory.FRUIT, 30.0, 0.7, 3.0, 0.3, "citron", 100.0),
        f("red_lentils", "Lentilles corail (cuites)", FoodCategory.STARCH, 115.0, 9.0, 18.0, 0.5),
        f("noodles", "Nouilles de blé (cuites)", FoodCategory.STARCH, 140.0, 5.0, 28.0, 1.0),
        f("rice_noodles", "Nouilles de riz (cuites)", FoodCategory.STARCH, 110.0, 1.8, 25.0, 0.2),
        f("gnocchi", "Gnocchis", FoodCategory.STARCH, 150.0, 3.5, 32.0, 0.5),
        f("pizza_dough", "Pâte à pizza", FoodCategory.STARCH, 270.0, 7.5, 48.0, 4.5, "pâte", 260.0),
        f("shortcrust", "Pâte brisée", FoodCategory.STARCH, 410.0, 6.0, 44.0, 23.0, "rouleau", 230.0),
        f("burger_bun", "Pain à burger", FoodCategory.STARCH, 280.0, 9.0, 48.0, 5.0, "pain", 80.0),
        f("chorizo", "Chorizo", FoodCategory.PROTEIN, 450.0, 24.0, 2.0, 38.0),
        f("fish_fingers", "Poisson pané", FoodCategory.PROTEIN, 210.0, 12.0, 18.0, 10.0, "bâtonnet", 30.0),
        f("cream", "Crème fraîche légère 15 %", FoodCategory.DAIRY, 160.0, 2.5, 4.0, 15.0),
        f("cream_cheese", "Fromage frais à tartiner", FoodCategory.DAIRY, 230.0, 7.0, 4.0, 21.0),
        f("grated_cheese", "Fromage râpé", FoodCategory.DAIRY, 380.0, 27.0, 0.5, 30.0),
        f("coconut_milk", "Lait de coco", FoodCategory.FAT, 180.0, 1.5, 3.0, 18.0, "brique", 200.0),
        f("pesto", "Pesto", FoodCategory.FAT, 450.0, 5.0, 6.0, 45.0),
        f("olives", "Olives", FoodCategory.FAT, 145.0, 1.0, 4.0, 15.0),
        f("flour", "Farine de blé", FoodCategory.OTHER, 350.0, 10.0, 73.0, 1.2),
        f("soy_sauce", "Sauce soja", FoodCategory.OTHER, 60.0, 8.0, 6.0, 0.1),
        f("stock", "Bouillon cube", FoodCategory.OTHER, 250.0, 10.0, 20.0, 15.0, "cube", 10.0),
        f("spices", "Épices (curry, paprika, cumin…)", FoodCategory.OTHER, 300.0, 12.0, 50.0, 10.0),
        f("mustard", "Moutarde", FoodCategory.OTHER, 150.0, 7.0, 5.0, 11.0, "c. à café", 5.0),
    )

    /** Aliments utilisables dans les recettes, par id. */
    val foods: Map<String, Food> = (MealPlan.catalog.filter { it.category != FoodCategory.OUTING } + extra).associateBy { it.id }

    /** Produits de placard : pas dans la liste de courses (à vérifier de temps en temps). */
    val staples: Set<String> = setOf(
        "olive_oil", "rapeseed_oil", "spices", "soy_sauce", "stock", "mustard", "flour", "sugar", "honey", "vinaigrette",
    )

    private val meat = listOf("chicken", "beef5", "chicken_thigh", "beef15", "rumsteak", "chicken_slice", "turkey")
    private val pork = listOf("ham", "pork_loin", "sausage", "bacon", "chorizo")
    private val fish = listOf("salmon", "tuna", "cod", "white_fish", "sardines", "mackerel", "surimi", "fish_fingers")
    private val milk = listOf(
        "skyr", "fromage_blanc", "yogurt", "milk", "emmental", "greek_yogurt", "fromage_blanc0", "cottage", "skim_milk",
        "mozzarella", "camembert", "comte", "feta", "parmesan", "butter", "croissant", "pain_choc", "pizza", "cream",
        "cream_cheese", "grated_cheese", "pesto", "shortcrust", "whey",
    )
    private val gluten = listOf(
        "pasta", "wholewheat_pasta", "bread", "baguette", "oats", "semolina", "sandwich_bread", "tortilla", "muesli",
        "croissant", "pain_choc", "pizza", "beer", "cereal_bar", "flour", "shortcrust", "gnocchi", "noodles", "pizza_dough",
        "burger_bun", "soy_sauce", "fish_fingers", "surimi",
    )

    val traits: Map<String, Set<Trait>> = buildMap<String, MutableSet<Trait>> {
        fun add(ids: List<String>, t: Trait) = ids.forEach { getOrPut(it) { mutableSetOf() }.add(t) }
        add(meat + pork, Trait.MEAT)
        add(pork, Trait.PORK)
        add(fish, Trait.FISH)
        add(listOf("shrimp"), Trait.SHELLFISH)
        add(listOf("egg", "egg_white", "croissant", "pain_choc"), Trait.EGG)
        add(milk, Trait.MILK)
        add(gluten, Trait.GLUTEN)
        add(listOf("almonds", "walnuts", "cashews", "hazelnut_spread", "pesto"), Trait.NUTS)
        add(listOf("peanut_butter"), Trait.PEANUT)
        add(listOf("tofu", "soy_drink", "soy_sauce"), Trait.SOY)
        add(listOf("wine", "beer"), Trait.ALCOHOL)
    }

    fun traitsOf(foodId: String): Set<Trait> = traits[foodId] ?: emptySet()

    /** Aliments proposés pour les goûts (« aime » / « n'aime pas ») : ceux qui servent dans les recettes. */
    fun tasteChoices(book: RecipeBook): List<Food> =
        book.recipes.flatMap { r -> r.ingredients.flatMap { listOfNotNull(it.foodId, it.substitute) } }
            .distinct().filter { it !in staples }.mapNotNull { foods[it] }.sortedBy { it.name.lowercase() }
}
