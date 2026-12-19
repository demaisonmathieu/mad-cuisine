package com.mathieu.madcuisine.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/**
 * Produits emballés par code-barres (EAN-13, EAN-8, UPC) : base ouverte Open Food Facts, sans clé d'API.
 * Le produit trouvé devient un aliment perso d'identifiant `off_<code>` : un nouveau scan le retrouve sans réseau.
 */
object OpenFoodFacts {
    private const val API = "https://world.openfoodfacts.org/api/v2/product/"
    private const val FIELDS = "product_name,product_name_fr,generic_name_fr,brands,nutriments,serving_quantity,categories_tags"
    private val json = Json { ignoreUnknownKeys = true }

    sealed interface Result {
        data class Found(val food: Food, val servingGrams: Double?) : Result
        data object NotFound : Result
        data class Error(val message: String) : Result
    }

    fun foodId(code: String) = "off_$code"

    /** Garde les chiffres d'un code saisi ou scanné ; null si ce n'est pas un code produit (8 à 14 chiffres). */
    fun normalize(code: String): String? = code.filter { it.isDigit() }.takeIf { it.length in 8..14 }

    suspend fun lookup(code: String): Result = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("$API$code?fields=$FIELDS").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "MADPersonalTrainer/1.0 (Android)")
            }
            try {
                when (conn.responseCode) {
                    404 -> Result.NotFound
                    in 200..299 -> {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        parse(body, code)?.let { Result.Found(it, servingGrams(body)) } ?: Result.NotFound
                    }
                    else -> Result.Error("Open Food Facts indisponible (${conn.responseCode})")
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse { Result.Error("Pas de connexion à Open Food Facts") }
    }

    private fun obj(body: String): JsonObject? = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.num(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.replace(',', '.')?.toDoubleOrNull()

    /** Poids d'une portion indiqué sur l'emballage, en grammes. */
    fun servingGrams(body: String): Double? {
        val product = obj(body)?.get("product") as? JsonObject ?: return null
        return product.num("serving_quantity")?.takeIf { it in 1.0..2000.0 }
    }

    /**
     * Réponse de l'API → aliment (valeurs pour 100 g). Null si le produit est absent ou sans calories
     * (les kilojoules seuls sont convertis).
     */
    fun parse(body: String, code: String): Food? {
        val root = obj(body) ?: return null
        if (root.num("status")?.toInt() == 0) return null
        val product = root["product"] as? JsonObject ?: return null
        val n = product["nutriments"] as? JsonObject ?: return null
        val kcal = n.num("energy-kcal_100g") ?: n.num("energy_100g")?.let { it / 4.184 } ?: return null
        if (kcal < 0 || kcal > 950) return null
        val name = product.str("product_name_fr") ?: product.str("product_name") ?: product.str("generic_name_fr") ?: "Produit $code"
        val brand = product.str("brands")?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val label = if (brand != null && !name.contains(brand, ignoreCase = true)) "$name · $brand" else name
        val serving = product.num("serving_quantity")?.takeIf { it in 1.0..2000.0 }
        val tags = (product["categories_tags"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        fun r1(v: Double?) = ((v ?: 0.0) * 10).roundToInt() / 10.0
        return Food(
            id = foodId(code),
            name = label,
            category = category(tags),
            kcal = kcal.roundToInt().toDouble(),
            protein = r1(n.num("proteins_100g")),
            carbs = r1(n.num("carbohydrates_100g")),
            fat = r1(n.num("fat_100g")),
            // « portion » de 100 g est réservé aux saisies rapides (MealPlan.isPortionFood)
            unitName = serving?.let { if (it == 100.0) "portion de 100 g" else "portion" },
            unitGrams = serving ?: 0.0,
            custom = true,
        )
    }

    /** Rayon d'après les catégories Open Food Facts (pour la liste de courses). */
    fun category(tags: List<String>): FoodCategory {
        fun has(vararg keys: String) = tags.any { t -> keys.any { t.contains(it) } }
        return when {
            has("en:fats", "en:vegetable-oils", "en:butters", "en:margarines") -> FoodCategory.FAT
            has("en:dairies", "en:cheeses", "en:yogurts", "en:milks", "en:fermented-milk") -> FoodCategory.DAIRY
            has("en:meats", "en:fishes", "en:seafood", "en:eggs", "en:poultries", "en:hams", "en:tofu") -> FoodCategory.PROTEIN
            has("en:fruits", "en:fruit-based", "en:compotes") -> FoodCategory.FRUIT
            has("en:vegetables", "en:vegetable-based", "en:salads", "en:soups") -> FoodCategory.VEGETABLE
            has("en:cereals", "en:breads", "en:pastas", "en:rices", "en:potatoes", "en:legumes", "en:breakfast-cereals") -> FoodCategory.STARCH
            else -> FoodCategory.OTHER
        }
    }
}
