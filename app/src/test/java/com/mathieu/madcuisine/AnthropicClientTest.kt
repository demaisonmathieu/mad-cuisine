package com.mathieu.madcuisine

import com.mathieu.madcuisine.ai.AnthropicClient
import com.mathieu.madcuisine.ai.JsonRepair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicClientTest {

    @Test
    fun continuationPromptCarriesRequestAndPartialAnswer() {
        val p = AnthropicClient.continuationPrompt("Fais un plan", "{\"workouts\": [{\"name\": \"Footing\"")
        assertTrue(p.startsWith("Fais un plan"))
        assertTrue(p.contains("<debut>\n{\"workouts\": [{\"name\": \"Footing\"\n</debut>"))
    }

    @Test
    fun joinsPlainContinuation() {
        assertEquals("{\"a\": 1, \"b\": 2}", AnthropicClient.joinContinuation("{\"a\": 1, ", "\"b\": 2}"))
        // Coupure au milieu d'un mot : aucun espace ajouté
        assertEquals("Footing tranquille", AnthropicClient.joinContinuation("Footing tranq", "uille"))
        // Espace final du texte reçu conservé
        assertEquals("le riz", AnthropicClient.joinContinuation("le ", "riz"))
    }

    @Test
    fun removesRepeatedOverlap() {
        val prev = "{\"workouts\": [{\"name\": \"Footing\", \"minutes\": 4"
        val next = "\"name\": \"Footing\", \"minutes\": 45}]}"
        assertEquals("{\"workouts\": [{\"name\": \"Footing\", \"minutes\": 45}]}", AnthropicClient.joinContinuation(prev, next))
    }

    @Test
    fun stripsCodeFenceAroundContinuation() {
        val next = "```json\n\"b\": 2}\n```"
        assertEquals("{\"a\": 1, \"b\": 2}", AnthropicClient.joinContinuation("{\"a\": 1, ", next))
    }
}
