package com.mathieu.madcuisine.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL

/** Appel direct à l'API Messages d'Anthropic (clé saisie par l'utilisateur dans l'app). */
object AnthropicClient {
    const val DEFAULT_MODEL = "claude-sonnet-5-5"
    private const val URL_MESSAGES = "https://api.anthropic.com/v1/messages"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Envoie le prompt et renvoie la réponse complète. Si la réponse est coupée par la limite de longueur
     * (stop_reason = max_tokens), on demande la suite (jusqu'à 2 fois) : le début déjà reçu est renvoyé dans un
     * nouveau message utilisateur (les modèles récents refusent le pré-remplissage d'un message assistant),
     * et la suite est raccordée en retirant ce que le modèle aurait répété.
     */
    suspend fun complete(apiKey: String, model: String, prompt: String, maxTokens: Int = 16000): String {
        var text = ""
        repeat(3) { attempt ->
            val content = if (attempt == 0) prompt else continuationPrompt(prompt, text)
            val messages = buildJsonArray { add(buildJsonObject { put("role", "user"); put("content", content) }) }
            val (part, stop) = callOnce(apiKey, model, messages, maxTokens)
            text = if (attempt == 0) part else joinContinuation(text, part)
            if (stop != "max_tokens") return text
        }
        return text
    }

    /** Consigne de reprise : la demande d'origine, le début de réponse déjà produit, et la suite à écrire. */
    fun continuationPrompt(prompt: String, partial: String): String =
        prompt +
            "\n\n---\nTa réponse précédente a été coupée par la limite de longueur. Voici ce que tu avais déjà écrit, " +
            "entre les balises <debut> :\n<debut>\n" + partial.trimEnd() + "\n</debut>\n" +
            "Écris uniquement la suite, en reprenant exactement au caractère où le texte s'arrête, " +
            "sans répéter ce qui précède, sans balise ni commentaire, dans le même format."

    /**
     * Raccorde la suite au texte déjà reçu : enlève un éventuel bloc de code ouvrant (```json), les balises
     * de reprise, et le recouvrement si la suite recommence par la fin du texte déjà reçu.
     */
    fun joinContinuation(previous: String, next: String): String {
        var tail = next.removePrefix("<debut>").removeSuffix("</debut>")
        if (tail.trimStart().startsWith("```") && !previous.trimEnd().endsWith("```")) {
            tail = tail.trimStart().substringAfter('\n', "")
            if (!previous.contains("```")) tail = tail.trimEnd().removeSuffix("```").trimEnd()
        }
        // Recouvrement : le plus long début de la suite qui termine déjà le texte reçu (au moins 8 caractères)
        val head = previous.trimEnd()
        val max = minOf(head.length, tail.length, 400)
        for (n in max downTo 8) {
            if (head.endsWith(tail.substring(0, n))) return head + tail.substring(n)
        }
        return previous + tail
    }

    /** Envoie une photo (JPEG en base64) suivie du [prompt] et renvoie la réponse texte. */
    suspend fun completeWithImage(apiKey: String, model: String, prompt: String, jpegBase64: String, maxTokens: Int = 4000): String {
        val messages = buildJsonArray {
            add(
                buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "image")
                                    put(
                                        "source",
                                        buildJsonObject {
                                            put("type", "base64")
                                            put("media_type", "image/jpeg")
                                            put("data", jpegBase64)
                                        },
                                    )
                                },
                            )
                            add(buildJsonObject { put("type", "text"); put("text", prompt) })
                        },
                    )
                },
            )
        }
        return callOnce(apiKey, model, messages, maxTokens).first
    }

    private suspend fun callOnce(
        apiKey: String,
        model: String,
        messages: kotlinx.serialization.json.JsonArray,
        maxTokens: Int,
    ): Pair<String, String?> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", model.ifBlank { DEFAULT_MODEL })
            put("max_tokens", maxTokens)
            put("messages", messages)
        }.toString()

        val conn = (URL(URL_MESSAGES).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 300_000 // un plan complet peut prendre plusieurs minutes
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-api-key", apiKey.trim())
            setRequestProperty("anthropic-version", "2023-06-01")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (code !in 200..299) {
                val msg = root?.get("error")?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                error(
                    when (code) {
                        401 -> "Clé API invalide"
                        404 -> "Modèle inconnu : ${model.ifBlank { DEFAULT_MODEL }}"
                        429 -> "Trop de requêtes, réessaie dans un moment"
                        529 -> "API surchargée, réessaie dans un moment"
                        else -> "Erreur API $code${msg?.let { " : $it" } ?: ""}"
                    },
                )
            }
            val out = root?.get("content")?.jsonArray
                ?.mapNotNull { block ->
                    val o = block.jsonObject
                    if ((o["type"] as? JsonPrimitive)?.contentOrNull == "text") o["text"]?.jsonPrimitive?.contentOrNull else null
                }
                ?.joinToString("\n")
                ?: error("Réponse vide de l'API")
            val stop = root?.get("stop_reason")?.jsonPrimitive?.contentOrNull
            out to stop
        } finally {
            conn.disconnect()
        }
    }
}
