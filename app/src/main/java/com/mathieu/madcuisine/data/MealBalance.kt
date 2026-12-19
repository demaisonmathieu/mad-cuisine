package com.mathieu.madcuisine.data

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** Charge d'un jour : on ne réduit l'apport que les jours de repos (un peu les jours faciles). Ici tous les jours sont « faciles ». */
enum class DayLoad { REST, EASY, HARD }

@Serializable
enum class SmoothingKind {
    /** Écart passé réparti sur les jours suivants. */
    CATCH_UP,

    /** Sortie prévue : calories mises de côté les jours précédents. */
    BANK,

    /** Écart laissé filer, sans compensation. */
    IGNORED,
}

/**
 * Ajustement lié à l'écart (ou la sortie prévue) du jour [sourceDay] : [shifts] = kcal ajoutées (+) ou retirées (−)
 * à l'objectif de chaque jour concerné. [absorbed] = part de l'excédent considérée comme traitée sans relever
 * l'objectif du jour de l'écart (tout l'écart pour CATCH_UP et IGNORED, la part non mise de côté pour BANK).
 */
@Serializable
data class Smoothing(
    val sourceDay: Long,
    val kind: SmoothingKind,
    val absorbed: Int,
    val shifts: Map<Long, Int> = emptyMap(),
)

/**
 * Compensation des écarts (restaurant, apéro, repas de fête), selon des règles admises en diététique :
 * bilan sur la semaine plutôt qu'au jour le jour, jamais de repas sauté ni de jeûne, au plus −10 % par jour,
 * jamais sous le métabolisme de base, protéines inchangées (seuls glucides et lipides baissent), pas de réduction
 * les jours d'entraînement difficile (−5 % au plus les jours faciles), et au-delà de 1 000 kcal on laisse filer.
 */
object MealBalance {
    /** Écart à partir duquel on propose une compensation. */
    const val MIN_EXCESS = 300

    /** Au-delà, le reste n'est pas compensé : un repas isolé ne change pas la tendance de poids. */
    const val MAX_SMOOTHED = 1000

    /** Jours suivants sur lesquels un écart est réparti. */
    const val CATCH_UP_DAYS = 4

    /** Jours précédant une sortie prévue où l'on met des calories de côté, et plafond par jour. */
    const val BANK_DAYS = 3
    const val BANK_MAX_PER_DAY = 150

    /** Repère « 80/20 » : environ 10 à 15 % des 28 repas de la semaine pris librement. */
    const val FREE_MEALS_PER_WEEK = 4

    data class Plan(val shifts: Map<Long, Int>, val smoothed: Int, val left: Int)

    /** Ajustement total de l'objectif du jour [day]. */
    fun shiftOn(smoothings: List<Smoothing>, day: Long): Int = smoothings.sumOf { it.shifts[day] ?: 0 }

    /** Objectifs du jour avec l'ajustement [shift] : protéines identiques, glucides et lipides à l'échelle. */
    fun goalFor(t: NutritionTargets, shift: Int): Nutrients {
        val base = MealPlan.macroGrams(t)
        if (shift == 0) return base
        val kcal = base.kcal + shift
        val cfKcal = base.carbs * 4 + base.fat * 9
        val k = if (cfKcal > 0) ((kcal - base.protein * 4) / cfKcal).coerceAtLeast(0.0) else 1.0
        return Nutrients(kcal, base.protein, base.carbs * k, base.fat * k)
    }

    /** Écart du jour qui n'a encore été ni compensé ni laissé filer (négatif = sous l'objectif). */
    fun pendingExcess(day: Long, eatenKcal: Double, baseKcal: Int, smoothings: List<Smoothing>): Int {
        val target = baseKcal + shiftOn(smoothings, day)
        val absorbed = smoothings.filter { it.sourceDay == day }.sumOf { it.absorbed }
        return (eatenKcal - target).roundToInt() - absorbed
    }

    /** Baisse possible un jour donné, arrondie à 10 kcal. */
    fun dayCap(baseKcal: Int, bmr: Int, load: DayLoad, existingShift: Int, perDayMax: Int = Int.MAX_VALUE): Int {
        val pct = when (load) { DayLoad.REST -> 0.10; DayLoad.EASY -> 0.05; DayLoad.HARD -> 0.0 }
        // Les baisses déjà prévues ce jour-là comptent dans les 10 %
        val byPct = (baseKcal * pct).toInt() + minOf(existingShift, 0)
        val byFloor = baseKcal + existingShift - bmr
        return (minOf(byPct, byFloor, perDayMax).coerceAtLeast(0) / 10) * 10
    }

    /** Répartit [amount] le plus également possible sans dépasser les plafonds (multiples de 10). */
    private fun waterFill(amount: Int, caps: List<Pair<Long, Int>>): Map<Long, Int> {
        val out = mutableMapOf<Long, Int>()
        var left = amount
        var open = caps.filter { it.second >= 10 }.sortedBy { it.second }
        while (open.isNotEmpty() && left >= 10) {
            val share = left / open.size
            val (d, cap) = open.first()
            if (cap <= share) {
                out[d] = cap
                left -= cap
                open = open.drop(1)
            } else {
                // Part égale arrondie à 10, puis les dizaines restantes une par une (chaque plafond le permet : cap > part)
                val s = share / 10 * 10
                val extra = (left - s * open.size) / 10
                open.forEachIndexed { i, (day, _) -> if (s > 0 || i < extra) out[day] = s + if (i < extra) 10 else 0 }
                break
            }
        }
        return out
    }

    /** Répartit sur les jours de repos d'abord, puis sur les jours d'entraînement facile ; jamais les jours difficiles. */
    private fun distribute(
        amount: Int,
        days: List<Long>,
        baseKcal: Int,
        bmr: Int,
        load: (Long) -> DayLoad,
        existing: List<Smoothing>,
        perDayMax: Int,
    ): Map<Long, Int> {
        fun caps(l: DayLoad) = days.filter { load(it) == l }.map { it to dayCap(baseKcal, bmr, l, shiftOn(existing, it), perDayMax) }
        val rest = waterFill(amount, caps(DayLoad.REST))
        val easy = waterFill(amount - rest.values.sum(), caps(DayLoad.EASY))
        return rest + easy
    }

    /** Écart de [excess] kcal le jour [sourceDay] : baisse répartie sur les [CATCH_UP_DAYS] jours suivants (à partir d'aujourd'hui). */
    fun catchUp(
        sourceDay: Long,
        excess: Int,
        baseKcal: Int,
        bmr: Int,
        load: (Long) -> DayLoad,
        existing: List<Smoothing>,
        today: Long,
    ): Plan {
        val days = (sourceDay + 1..sourceDay + CATCH_UP_DAYS).filter { it >= today }
        val cut = distribute(minOf(excess, MAX_SMOOTHED), days, baseKcal, bmr, load, existing, Int.MAX_VALUE)
        val smoothed = cut.values.sum()
        return Plan(cut.mapValues { -it.value }, smoothed, excess - smoothed)
    }

    /** Sortie prévue le jour [outingDay] avec [extra] kcal au-dessus de l'objectif : calories mises de côté les jours précédents. */
    fun bank(
        outingDay: Long,
        extra: Int,
        baseKcal: Int,
        bmr: Int,
        load: (Long) -> DayLoad,
        existing: List<Smoothing>,
        today: Long,
    ): Plan {
        val days = (outingDay - BANK_DAYS until outingDay).filter { it >= today }
        val cut = distribute(minOf(extra, MAX_SMOOTHED), days, baseKcal, bmr, load, existing, BANK_MAX_PER_DAY)
        val smoothed = cut.values.sum()
        val shifts = cut.mapValues { -it.value } + if (smoothed > 0) mapOf(outingDay to smoothed) else emptyMap()
        return Plan(shifts, smoothed, extra - smoothed)
    }

    /** Smoothing enregistré pour un plan : part non reportée = laissée filer. */
    fun record(sourceDay: Long, kind: SmoothingKind, excess: Int, plan: Plan): Smoothing = when (kind) {
        SmoothingKind.BANK -> Smoothing(sourceDay, kind, absorbed = plan.left, shifts = plan.shifts)
        else -> Smoothing(sourceDay, kind, absorbed = excess, shifts = plan.shifts)
    }
}
