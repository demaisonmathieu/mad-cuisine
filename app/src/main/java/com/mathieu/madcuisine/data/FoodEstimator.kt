package com.mathieu.madcuisine.data

import java.text.Normalizer
import java.util.Locale

/**
 * Estimation automatique des calories d'un aliment décrit en texte libre (« 150 g de riz », « 2 œufs »,
 * « une part de lasagnes ») : d'abord par le catalogue (hors ligne), sinon par l'IA si une clé est configurée.
 */
object FoodEstimator {

    data class Estimate(val nutrients: Nutrients, val source: String)

    private val stopWords = setOf(
        "de", "du", "des", "la", "le", "les", "un", "une", "au", "aux", "avec", "et", "en", "d", "l",
        "g", "gr", "gramme", "grammes", "kg", "ml", "cl", "portion", "portions", "part", "parts",
    )

    fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.FRANCE).replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

    private fun tokens(s: String): List<String> =
        norm(s).split(Regex("[^a-z0-9]+")).filter { it.length >= 2 && it !in stopWords && it.any(Char::isLetter) }

    /** Singulier approximatif : « pommes » → « pomme », « choux » → « chou ». */
    private fun stem(t: String) = if (t.length > 3 && (t.endsWith('s') || t.endsWith('x'))) t.dropLast(1) else t

    /** Aliment du catalogue le plus proche du texte, ou null si aucun mot ne correspond. */
    fun match(text: String, foods: Collection<Food>): Food? {
        val query = tokens(text).map(::stem).distinct()
        if (query.isEmpty()) return null
        return foods.filter { !it.quick }
            .map { f ->
                val name = tokens(f.name.substringBefore('(')).map(::stem)
                val all = name + tokens(f.name.substringAfter('(', "")).map(::stem)
                val hits = query.count { q -> all.any { it == q || (q.length >= 4 && it.startsWith(q)) } }
                val missing = name.count { n -> query.none { q -> n == q || (q.length >= 4 && n.startsWith(q)) } }
                Triple(f, hits, missing)
            }
            .filter { it.second > 0 }
            .maxWithOrNull(compareBy<Triple<Food, Int, Int>> { it.second }.thenBy { -it.third }.thenBy { -it.first.name.length })
            ?.first
    }

    /** Quantité lue dans le texte, en grammes, pour l'aliment [f] ; portion par défaut sinon. */
    fun grams(text: String, f: Food): Double {
        val t = norm(text).replace(',', '.')
        val m = Regex("(\\d+(?:\\.\\d+)?)\\s*(kg|grammes?|gr|g|ml|cl|l)?(?![a-z])").find(t)
        val default = if (f.unitGrams > 0) f.unitGrams else if (f.category == FoodCategory.FAT) 10.0 else 100.0
        if (Regex("(^|\\s)(une?|1)\\s+demi").containsMatchIn(t) || t.contains("1/2")) return default * 0.5
        if (m == null) return default
        val n = m.groupValues[1].toDoubleOrNull() ?: return default
        return when (m.groupValues[2]) {
            "kg", "l" -> n * 1000
            "cl" -> n * 10
            "g", "gr", "gramme", "grammes", "ml" -> n
            else -> if (f.unitGrams <= 0 && n >= 20) n else n * default
        }
    }

    /** Estimation hors ligne d'après le catalogue (et les aliments perso). */
    fun local(text: String, foods: Collection<Food>): Estimate? {
        val f = match(text, foods) ?: return null
        val g = grams(text, f)
        if (g <= 0) return null
        val r = g / 100
        return Estimate(
            Nutrients(f.kcal * r, f.protein * r, f.carbs * r, f.fat * r),
            "D'après « ${f.name} », ${"%.1f".format(java.util.Locale.FRANCE, g)} g",
        )
    }

    /** Consigne pour l'IA : une seule ligne JSON avec les valeurs de la quantité décrite. */
    fun prompt(text: String): String =
        "Estime les valeurs nutritionnelles de ce que j'ai mangé : « ${text.trim()} ». " +
            "Si la quantité n'est pas précisée, prends une portion adulte courante en France. " +
            "Réponds uniquement par un objet JSON sur une ligne, sans texte autour : " +
            "{\"kcal\": nombre, \"protein\": grammes, \"carbs\": grammes, \"fat\": grammes, \"portion\": \"quantité retenue\"}"

    /** Lit la réponse de l'IA ; null si les calories manquent. */
    fun parse(reply: String): Estimate? {
        fun num(key: String) = Regex("\"$key\"\\s*:\\s*\"?(\\d+(?:[.,]\\d+)?)").find(reply)
            ?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        val kcal = num("kcal")?.takeIf { it > 0 && it < 10000 } ?: return null
        val portion = Regex("\"portion\"\\s*:\\s*\"([^\"]*)\"").find(reply)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
        return Estimate(
            Nutrients(kcal, num("protein") ?: 0.0, num("carbs") ?: 0.0, num("fat") ?: 0.0),
            "Estimé par l'IA" + (portion?.let { " · $it" } ?: ""),
        )
    }
}
