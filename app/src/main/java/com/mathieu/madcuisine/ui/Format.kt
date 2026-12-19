package com.mathieu.madcuisine.ui

import com.mathieu.madcuisine.data.Ingredients
import com.mathieu.madcuisine.data.Meal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

object Fmt {
    private val dayFmt = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRANCE)
    private val shortFmt = DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE)

    fun date(monday: Long, day: Int): LocalDate = LocalDate.ofEpochDay(monday + day)

    /** « Lundi 14 décembre ». */
    fun day(monday: Long, day: Int): String = dayFmt.format(date(monday, day)).replaceFirstChar { it.uppercase() }

    /** « Semaine du 14 déc. au 20 déc. ». */
    fun week(monday: Long): String = "Du ${shortFmt.format(date(monday, 0))} au ${shortFmt.format(date(monday, 6))}"

    fun slot(monday: Long, slot: Int): String = "${day(monday, slot / 2)} · ${Meal.entries[slot % 2].label.lowercase()}"

    /** Jour du batch : -1 = dimanche précédant la semaine. */
    fun batchDay(monday: Long, day: Int): String = day(monday, day)

    fun minutes(m: Int): String = if (m >= 60) "${m / 60} h ${(m % 60).toString().padStart(2, '0')}" else "$m min"

    /** Quantité lisible : unités si l'aliment se compte (« 3 œufs »), sinon grammes ou kilos. */
    fun qty(foodId: String, grams: Double): String {
        val f = Ingredients.foods[foodId]
        if (f != null && f.unitGrams > 0 && f.unitName != null && grams >= f.unitGrams * 0.5) {
            val n = (grams / f.unitGrams * 2).roundToInt() / 2.0
            val num = if (n % 1.0 == 0.0) n.toInt().toString() else "%.1f".format(Locale.FRANCE, n)
            return "$num × ${f.unitName}"
        }
        return when {
            grams >= 1000 -> "%.1f kg".format(Locale.FRANCE, grams / 1000)
            grams >= 20 -> "${(grams / 5).roundToInt() * 5} g"
            else -> "${grams.roundToInt()} g"
        }
    }

    /** Nombre à une décimale, virgule française. */
    fun dec(v: Double): String = "%.1f".format(Locale.FRANCE, v)

    fun foodName(foodId: String): String = Ingredients.foods[foodId]?.name ?: foodId
}
