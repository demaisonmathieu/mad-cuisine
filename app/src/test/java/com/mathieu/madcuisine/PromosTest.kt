package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.Promos
import org.junit.Assert.assertEquals
import org.junit.Test

class PromosTest {

    @Test
    fun productsAreMatchedByTheirName() {
        assertEquals(setOf("salmon"), Promos.foodsOf("Pavé de saumon x2"))
        assertEquals(setOf("coconut_milk"), Promos.foodsOf("Lait de coco 400ml"))
        assertEquals(setOf("potato"), Promos.foodsOf("Pommes de terre 2,5kg"))
        assertEquals(setOf("shortcrust"), Promos.foodsOf("Pâte brisée pur beurre"))
        assertEquals(setOf("pork_loin"), Promos.foodsOf("Filet mignon de porc"))
        assertEquals(emptySet<String>(), Promos.foodsOf("Sauce aux poireaux"))
    }

    @Test
    fun oldPromosAreIgnored() {
        assertEquals(listOf("a"), Promos.current(listOf("a"), 100, 106))
        assertEquals(emptyList<String>(), Promos.current(listOf("a"), 100, 107))
    }
}
