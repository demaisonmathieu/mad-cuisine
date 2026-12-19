package com.mathieu.madcuisine.data

import com.mathieu.madcuisine.ai.JsonRepair
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray

/**
 * Calories d'un repas en photo : l'IA reconnaît les aliments et estime leur poids ; quand un aliment correspond
 * au catalogue, ses valeurs nutritionnelles viennent du catalogue (cohérentes avec le reste de l'appli),
 * sinon de l'IA. Les grammes restent modifiables avant l'ajout.
 */
object FoodPhoto {

    /**
     * Aliment reconnu : [per100] = valeurs pour 100 g ; [catalogId] si les valeurs viennent du catalogue ;
     * [slot] = repas indiqué dans une dictée (« ce midi… »), null si non précisé.
     */
    data class Item(
        val name: String,
        val grams: Double,
        val per100: Nutrients,
        val catalogId: String? = null,
        val slot: MealSlot? = null,
    ) {
        fun nutrients(g: Double = grams): Nutrients {
            val r = g / 100
            return Nutrients(per100.kcal * r, per100.protein * r, per100.carbs * r, per100.fat * r)
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun prompt(foods: Collection<Food>): String {
        val names = foods.filter { !it.quick }.map { it.name }.sorted().joinToString("; ")
        return "Voici la photo d'un repas. Identifie chaque aliment visible et estime son poids en grammes tel que servi " +
            "(cuit s'il est cuit), d'après la taille de l'assiette, des couverts et des contenants. " +
            "Compte à part les matières grasses visibles ou probables (huile, beurre, sauce, vinaigrette). " +
            "Pour chaque aliment, si un aliment de cette liste lui correspond vraiment (même aliment, même état cuit/cru), " +
            "recopie son nom exact dans \"catalog\", sinon mets null : $names. " +
            "Réponds uniquement par un tableau JSON, sans texte autour : " +
            "[{\"name\": \"nom court en français\", \"grams\": nombre, \"kcal\": nombre, \"protein\": grammes, " +
            "\"carbs\": grammes, \"fat\": grammes, \"catalog\": \"nom exact\" ou null}] " +
            "avec les valeurs pour la quantité estimée. Si aucun aliment n'est visible, réponds []."
    }

    /** Consigne pour un repas ou une journée dictés : mêmes champs que pour la photo, plus le repas de chaque aliment. */
    fun textPrompt(text: String, foods: Collection<Food>): String {
        val names = foods.filter { !it.quick }.map { it.name }.sorted().joinToString("; ")
        return "Voici ce que j'ai mangé, dicté à voix haute (la transcription peut contenir des erreurs) : « ${text.trim()} ». " +
            "Liste chaque aliment avec son poids en grammes tel que mangé (cuit s'il est cuit) ; si la quantité n'est pas dite, " +
            "prends une portion adulte courante en France. Décompose les plats composés seulement s'ils correspondent à des aliments " +
            "simples (ex. « steak frites »), sinon garde le plat entier. Indique le repas de chaque aliment dans \"slot\" : " +
            "\"BREAKFAST\" (matin, petit-déjeuner), \"LUNCH\" (midi, déjeuner), \"SNACK\" (goûter, collation, en-cas) ou " +
            "\"DINNER\" (soir, dîner), ou null s'il n'est pas dit. " +
            "Si un aliment de cette liste correspond vraiment (même aliment, même état cuit/cru), recopie son nom exact dans " +
            "\"catalog\", sinon mets null : $names. " +
            "Réponds uniquement par un tableau JSON, sans texte autour : " +
            "[{\"name\": \"nom court en français\", \"grams\": nombre, \"kcal\": nombre, \"protein\": grammes, " +
            "\"carbs\": grammes, \"fat\": grammes, \"catalog\": \"nom exact\" ou null, \"slot\": \"BREAKFAST\" ou null}] " +
            "avec les valeurs pour la quantité retenue. Si rien ne se mange dans le texte, réponds []."
    }

    /** Dictée lue sans IA : aliments reconnus dans le catalogue, et morceaux de phrase non reconnus. */
    data class Dictation(val items: List<Item>, val unknown: List<String>)

    private val numberWords = mapOf(
        "un" to "1", "une" to "1", "deux" to "2", "trois" to "3", "quatre" to "4", "cinq" to "5",
        "six" to "6", "sept" to "7", "huit" to "8", "neuf" to "9", "dix" to "10", "douze" to "12",
    )

    private val slotWords = listOf(
        MealSlot.BREAKFAST to Regex("\\b(ce matin|le matin|au matin|matin|petit[- ]?dej(euner)?)\\b"),
        MealSlot.LUNCH to Regex("\\b(ce midi|le midi|a midi|midi|au dejeuner|dejeuner)\\b"),
        MealSlot.SNACK to Regex("\\b(au gouter|gouter|collation|en[- ]cas|cet apres[- ]midi|l'apres[- ]midi|apres[- ]midi)\\b"),
        MealSlot.DINNER to Regex("\\b(ce soir|le soir|au diner|diner|soir)\\b"),
    )

    private val fillers = Regex(
        "\\b(j'ai mange|j'ai bu|j'ai pris|je mange|j'ai|pris|mange|bu|pour|puis|ensuite|apres|aussi|il y avait|c'etait)\\b",
    )

    /**
     * Lecture hors ligne d'une dictée (« ce matin un café et 2 tartines, à midi 150 g de riz avec du poulet ») :
     * découpe aux virgules, points, « et », « avec », « puis » ; un mot de repas (matin, midi, goûter, soir) vaut pour
     * les aliments qui suivent ; chaque morceau est cherché dans le catalogue, quantité lue comme dans la saisie rapide.
     */
    fun parseDictation(text: String, foods: Collection<Food>): Dictation {
        var slot: MealSlot? = null
        val items = mutableListOf<Item>()
        val unknown = mutableListOf<String>()
        val chunks = FoodEstimator.norm(text)
            .replace(Regex("[’`]"), "'")
            .split(Regex("[,;.!?\\n]|\\s(et|avec|puis|plus)\\s"))
        for (raw in chunks) {
            var chunk = " $raw "
            slotWords.firstOrNull { (_, re) -> re.containsMatchIn(chunk) }?.let { (s, re) ->
                slot = s
                chunk = re.replace(chunk, " ")
            }
            chunk = fillers.replace(chunk, " ")
                .split(Regex("\\s+")).joinToString(" ") { numberWords[it] ?: it }
                .trim()
            if (chunk.isBlank() || chunk.split(' ').all { it.length <= 2 }) continue
            val food = FoodEstimator.match(chunk, foods)
            val grams = food?.let { FoodEstimator.grams(chunk, it) } ?: 0.0
            if (food == null || grams <= 0) {
                unknown += chunk
            } else {
                items += Item(food.name, grams, Nutrients(food.kcal, food.protein, food.carbs, food.fat), food.id, slot)
            }
        }
        return Dictation(items, unknown)
    }

    /** Lit la réponse de l'IA ; null si elle est illisible, liste vide si aucun aliment n'a été vu. */
    fun parse(reply: String, foods: Collection<Food>): List<Item>? {
        val start = reply.indexOf('[')
        if (start < 0) return null
        val end = reply.lastIndexOf(']')
        val raw = if (end > start) reply.substring(start, end + 1) else reply.substring(start)
        val array = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull()
            // Réponse coupée : on garde les aliments complets (JsonRepair attend un objet racine)
            ?: JsonRepair.repairTruncated("{\"items\":" + reply.substring(start))
                ?.let { runCatching { (json.parseToJsonElement(it) as? JsonObject)?.get("items") as? JsonArray }.getOrNull() }
            ?: return null
        val byName = foods.filter { !it.quick }.associateBy { FoodEstimator.norm(it.name.trim()) }
        return array.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
            fun num(k: String) = str(k)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it >= 0 }
            val name = str("name") ?: return@mapNotNull null
            val kcal = num("kcal") ?: return@mapNotNull null
            val grams = num("grams")?.takeIf { it > 0 } ?: 100.0
            val ai = Nutrients(kcal, num("protein") ?: 0.0, num("carbs") ?: 0.0, num("fat") ?: 0.0)
            val per100 = Nutrients(ai.kcal * 100 / grams, ai.protein * 100 / grams, ai.carbs * 100 / grams, ai.fat * 100 / grams)
            val catalog = str("catalog")?.let { byName[FoodEstimator.norm(it)] }
                // Garde-fou : un rapprochement qui donne des calories très différentes de l'estimation est écarté
                ?.takeIf { f -> kcal <= 0 || (f.kcal * grams / 100).let { it in kcal / 2..kcal * 2 } }
            val slot = str("slot")?.uppercase()?.let { s -> MealSlot.entries.firstOrNull { it.name == s } }
            if (catalog != null) {
                Item(name, grams, Nutrients(catalog.kcal, catalog.protein, catalog.carbs, catalog.fat), catalog.id, slot)
            } else {
                Item(name, grams, per100, slot = slot)
            }
        }
    }

    fun total(items: List<Item>): Nutrients = items.fold(Nutrients()) { acc, it -> acc + it.nutrients() }
}
