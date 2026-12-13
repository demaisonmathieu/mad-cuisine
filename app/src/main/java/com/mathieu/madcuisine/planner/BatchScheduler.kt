package com.mathieu.madcuisine.planner

import com.mathieu.madcuisine.data.Appliance
import com.mathieu.madcuisine.data.BatchBase
import com.mathieu.madcuisine.data.Equipment
import com.mathieu.madcuisine.data.HouseholdSettings
import com.mathieu.madcuisine.data.ScheduledStep

/**
 * Ordre de la séance de batch cooking pour une seule personne en cuisine : d'abord ce qui cuit le plus longtemps
 * sans surveillance (four, mijotés), puis le reste pendant les cuissons. La personne enchaîne les temps actifs ;
 * la place au four et le nombre de feux viennent de l'équipement du foyer (sans four : l'air fryer, un plat à la fois).
 */
object BatchScheduler {

    fun capacity(e: Equipment, s: HouseholdSettings): Int = when (e) {
        Equipment.OVEN -> if (Appliance.OVEN in s.appliances) s.ovenDishes.coerceAtLeast(1) else 1
        Equipment.STOVE -> s.burners.coerceAtLeast(1)
        Equipment.NONE -> Int.MAX_VALUE
    }

    fun schedule(bases: List<BatchBase>, settings: HouseholdSettings = HouseholdSettings()): Pair<List<ScheduledStep>, Int> {
        val order = bases.sortedWith(
            compareByDescending<BatchBase> { it.totalMin - it.activeMin }.thenBy { it.equipment.ordinal }.thenBy { it.id },
        )
        val steps = mutableListOf<ScheduledStep>()
        var cook = 0
        for (b in order) {
            var start = cook
            // Attendre qu'une place se libère sur l'équipement
            while (steps.count { it.equipment == b.equipment && it.startMin <= start && start < it.startMin + it.totalMin } >= capacity(b.equipment, settings)) {
                start = steps.filter { it.equipment == b.equipment && it.startMin + it.totalMin > start }
                    .minOf { it.startMin + it.totalMin }
            }
            steps += ScheduledStep(b.id, b.name, start, b.activeMin, b.totalMin, b.equipment)
            cook = start + b.activeMin
        }
        val duration = steps.maxOfOrNull { it.startMin + it.totalMin } ?: 0
        return steps to maxOf(duration, cook)
    }
}
