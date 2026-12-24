package com.mathieu.madcuisine.data

import kotlinx.serialization.Serializable

/** Ce qu'un aliment contient : sert aux régimes, allergies et aliments évités. */
@Serializable
enum class Trait(val label: String) {
    MEAT("Viande"),
    PORK("Porc"),
    FISH("Poisson"),
    SHELLFISH("Crustacés"),
    EGG("Œufs"),
    MILK("Lait, lactose"),
    GLUTEN("Gluten"),
    NUTS("Fruits à coque"),
    PEANUT("Arachide"),
    SOY("Soja"),
    ALCOHOL("Alcool"),
}

@Serializable
enum class Diet(val label: String, val forbidden: Set<Trait>) {
    OMNIVORE("Omnivore", emptySet()),
    PESCETARIAN("Pescétarien", setOf(Trait.MEAT, Trait.PORK)),
    VEGETARIAN("Végétarien", setOf(Trait.MEAT, Trait.PORK, Trait.FISH, Trait.SHELLFISH)),
    VEGAN("Végan", setOf(Trait.MEAT, Trait.PORK, Trait.FISH, Trait.SHELLFISH, Trait.EGG, Trait.MILK)),
}

/** Rôle d'un ingrédient dans le plat : c'est ce qu'on ajuste d'une assiette à l'autre. */
@Serializable
enum class Component(val label: String) {
    PROTEIN("Protéine"),
    STARCH("Féculent"),
    VEGETABLE("Légumes"),
    SAUCE("Sauce"),
    TOPPING("Garniture"),
}

/** Appareils de cuisine du foyer : une recette n'est proposée que si le foyer a ce qu'il faut. */
@Serializable
enum class Appliance(val label: String) {
    OVEN("Four"),
    MICROWAVE("Micro-ondes"),
    AIRFRYER("Air fryer"),
    BLENDER("Mixeur"),
    PRESSURE_COOKER("Autocuiseur, Cookeo"),
    FOOD_PROCESSOR("Robot cuiseur (Thermomix…)"),
    STEAMER("Cuiseur vapeur"),
    RICE_COOKER("Cuiseur à riz"),
    SLOW_COOKER("Mijoteuse"),
}

/** Repas planifiés : midi et soir (le petit-déjeuner reste libre). */
@Serializable
enum class Meal(val label: String) { LUNCH("Midi"), DINNER("Soir") }

@Serializable
data class Member(
    val id: String,
    val name: String,
    val sex: Sex = Sex.OTHER,
    val age: Int = 35,
    /** Poids et taille facultatifs : sans eux (ou pour un enfant), besoins estimés d'après l'âge. */
    val weightKg: Double? = null,
    val heightCm: Int? = null,
    val activity: ActivityLevel = ActivityLevel.MODERATE,
    val goal: CalorieGoal = CalorieGoal.MAINTAIN,
    val customKcal: Int = 2200,
    val proteinPct: Int = 25,
    val carbsPct: Int = 50,
    val fatPct: Int = 25,
    val diet: Diet = Diet.OMNIVORE,
    /** Allergies et interdits (en plus du régime). */
    val avoid: Set<Trait> = emptySet(),
    /** Aliments du catalogue qu'il n'aime pas / qu'il aime. */
    val dislikes: List<String> = emptyList(),
    val likes: List<String> = emptyList(),
    val favoriteRecipes: List<String> = emptyList(),
    val rejectedRecipes: List<String> = emptyList(),
    /** Facteur de portion (petit mangeur 0,8, gros appétit 1,2) appliqué aux besoins calculés. */
    val appetite: Double = 1.0,
    /** Présence par défaut : 14 cases, lundi midi, lundi soir, mardi midi… */
    val presence: List<Boolean> = List(14) { true },
) {
    val forbidden: Set<Trait> get() = diet.forbidden + avoid
    val isChild: Boolean get() = age < 12
}

/**
 * Ingrédient pour **une portion adulte de référence**, en grammes tels que mangés (cuits pour les féculents,
 * comme dans le catalogue). [optional] : peut être retiré d'une assiette ; [substitute] : aliment de remplacement
 * pour les convives qui ne peuvent pas ou ne veulent pas le manger.
 */
@Serializable
data class Ingredient(
    val foodId: String,
    val grams: Double,
    val component: Component,
    val optional: Boolean = false,
    val substitute: String? = null,
)

@Serializable
data class Recipe(
    val id: String,
    val name: String,
    /** Temps passé en cuisine (préparation + surveillance). */
    val activeMin: Int,
    /** Du début jusqu'à table, cuisson passive comprise. */
    val totalMin: Int,
    val ingredients: List<Ingredient>,
    val steps: List<String> = emptyList(),
    /** Nombre de jours où le plat se garde au frigo une fois cuit (0 = à manger tout de suite). */
    val keepsDays: Int = 0,
    val freezes: Boolean = false,
    val tags: List<String> = emptyList(),
    /** Bases de batch utilisables → minutes de temps actif économisées si elles sont prêtes. */
    val bases: Map<String, Int> = emptyMap(),
    /** Appareils nécessaires : chaque groupe demande l'un de ses appareils (ex. four ou air fryer). */
    val needs: List<List<Appliance>> = emptyList(),
    /** Minutes de temps actif économisées avec un appareil (robot cuiseur, autocuiseur…). */
    val faster: Map<Appliance, Int> = emptyMap(),
    /** Recette perso ou générée par l'IA (sinon base intégrée). */
    val custom: Boolean = false,
)

@Serializable
enum class Equipment(val label: String) { OVEN("Four"), STOVE("Plaque"), NONE("Plan de travail") }

/** Préparation faite à l'avance pendant la séance de batch cooking (riz cuit, sauce tomate…). */
@Serializable
data class BatchBase(
    val id: String,
    val name: String,
    val activeMin: Int,
    val totalMin: Int,
    val equipment: Equipment,
    val keepsDays: Int,
    /** Aliments préparés par cette base : leurs quantités dans les repas de la semaine donnent les quantités du batch. */
    val foodIds: List<String>,
    val steps: List<String> = emptyList(),
    val freezes: Boolean = false,
    /** Appareils nécessaires, comme pour une recette. */
    val needs: List<List<Appliance>> = emptyList(),
)

@Serializable
data class RecipeBook(val recipes: List<Recipe>, val bases: List<BatchBase>)

@Serializable
data class HouseholdSettings(
    /** Temps actif maximum pour un repas, en semaine et le week-end. */
    val maxMinWeekday: Int = 25,
    val maxMinWeekend: Int = 45,
    val batchEnabled: Boolean = true,
    /** Jour de la séance de batch : -1 = dimanche précédant la semaine, 0 = lundi … 6 = dimanche. */
    val batchDay: Int = -1,
    val batchMaxMin: Int = 90,
    /** Cuisiner le dîner en double pour le déjeuner du lendemain. */
    val cookDouble: Boolean = true,
    /** Équipement de la cuisine. */
    val appliances: Set<Appliance> = setOf(Appliance.OVEN, Appliance.MICROWAVE, Appliance.BLENDER),
    /** Nombre de feux (plaques) et de plats qui tiennent ensemble dans le four. */
    val burners: Int = 4,
    val ovenDishes: Int = 2,
) {
    /** Tous les groupes d'appareils sont couverts. */
    fun canMake(needs: List<List<Appliance>>): Boolean = needs.all { group -> group.any { it in appliances } }
}

/** Repas d'une case de la semaine. [day] 0 = lundi. [leftoverFromDay] : restes du dîner de ce jour. */
@Serializable
data class PlannedMeal(
    val day: Int,
    val meal: Meal,
    val recipeId: String? = null,
    val attendees: List<String> = emptyList(),
    val leftoverFromDay: Int? = null,
    /** Convives qui mangeront les restes (dîner cuisiné en double). */
    val leftoverFor: List<String> = emptyList(),
    /** Bases du batch utilisées par ce repas. */
    val usesBases: List<String> = emptyList(),
    /** Temps actif prévu (bases du batch déduites ; restes = réchauffage). */
    val cookMin: Int = 0,
    val locked: Boolean = false,
) {
    val slot: Int get() = day * 2 + meal.ordinal
    val isLeftover: Boolean get() = leftoverFromDay != null
}

@Serializable
data class ScheduledStep(val baseId: String, val name: String, val startMin: Int, val activeMin: Int, val totalMin: Int, val equipment: Equipment)

@Serializable
data class BatchItem(val baseId: String, val grams: Map<String, Double>)

@Serializable
data class BatchSession(val day: Int, val items: List<BatchItem>, val steps: List<ScheduledStep>, val durationMin: Int)

@Serializable
data class WeekPlan(
    val monday: Long,
    val meals: List<PlannedMeal> = emptyList(),
    val batch: BatchSession? = null,
    /** Absences de la semaine : "memberId:slot" (slot = jour × 2 + 0 midi / 1 soir). */
    val absences: List<String> = emptyList(),
    /** Présences exceptionnelles (membre absent par défaut). */
    val extras: List<String> = emptyList(),
    /** Courses cochées (ids d'aliments). */
    val checked: List<String> = emptyList(),
    /** Étapes du batch cochées (ids de bases). */
    val batchDone: List<String> = emptyList(),
)

/** Tout ce que le foyer partage. */
@Serializable
data class HouseholdState(
    val settings: HouseholdSettings = HouseholdSettings(),
    val members: List<Member> = emptyList(),
    val customRecipes: List<Recipe> = emptyList(),
    val weeks: List<WeekPlan> = emptyList(),
    /** Leclerc Drive : adresse du magasin (…/magasin-XXXXXX-XXXXXX-Ville/) et produit choisi pour chaque aliment. */
    val driveStore: String? = null,
    val driveProducts: Map<String, DriveProduct> = emptyMap(),
    /** Ce qu'on a déjà à la maison (texte libre). */
    val stock: String = "",
    /** Produits en promotion relevés sur le drive, et jour du relevé (epochDay). */
    val promos: List<String> = emptyList(),
    val promosDay: Long = 0,
)

/** Produit Leclerc Drive associé à un aliment ; contenance en grammes (ou ml) ou en unités si connue. */
@Serializable
data class DriveProduct(
    val id: String,
    val label: String,
    val price: String? = null,
    val contentGrams: Double? = null,
    val contentUnits: Int? = null,
    val image: String? = null,
)
