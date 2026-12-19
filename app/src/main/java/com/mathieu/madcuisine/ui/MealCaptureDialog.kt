package com.mathieu.madcuisine.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.Food
import com.mathieu.madcuisine.data.FoodPhoto
import com.mathieu.madcuisine.data.MealPlanStore
import com.mathieu.madcuisine.data.MealSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Préparation de la photo pour l'IA : redressée, réduite à 1280 px sur le grand côté, JPEG en base64. */
object MealPhotoImage {
    private const val MAX_SIDE = 1280

    fun encode(context: Context, uri: Uri): String? = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val rotation = resolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val scale = minOf(1f, MAX_SIDE.toFloat() / max(decoded.width, decoded.height))
        val matrix = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
        val bitmap = if (scale < 1f || rotation != 0f) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        } else {
            decoded
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()
}

/** Ce qu'on analyse : une photo du repas, ou le texte d'une dictée (un repas ou toute la journée). */
sealed interface MealCapture {
    data class Photo(val uri: Uri) : MealCapture
    data class Voice(val text: String) : MealCapture
}

/**
 * Reconnaissance vocale du téléphone en français : renvoie une fonction qui ouvre la dictée ; [onText] reçoit le texte
 * reconnu, [onUnavailable] est appelé si aucun service de dictée n'est installé.
 */
@Composable
fun rememberDictation(onText: (String) -> Unit, onUnavailable: () -> Unit = {}): () -> Unit {
    val latest by rememberUpdatedState(onText)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !text.isNullOrBlank()) latest(text)
    }
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Qu'as-tu mangé ? (ex. ce matin un café et 2 tartines, à midi…)")
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
        }
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            onUnavailable()
        }
    }
}

/**
 * Repas en photo ou dicté : la liste des aliments reconnus, avec leur poids ; on coche ceux à garder, on corrige les
 * grammes et le repas (chaque aliment dicté garde le repas qui a été dit), puis tout est ajouté d'un coup au jour [day].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MealCaptureDialog(
    vm: AppViewModel,
    day: Long,
    initialSlot: MealSlot,
    foods: Collection<Food>,
    capture: MealCapture,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val voice = capture is MealCapture.Voice
    val hasAi = vm.hasAi
    var transcript by remember { mutableStateOf((capture as? MealCapture.Voice)?.text.orEmpty()) }
    var attempt by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val items = remember { mutableStateListOf<FoodPhoto.Item>() }
    val kept = remember { mutableStateListOf<Boolean>() }
    val gramsText = remember { mutableStateListOf<String>() }
    val slots = remember { mutableStateListOf<MealSlot>() }
    var unknown by remember { mutableStateOf<List<String>>(emptyList()) }
    val dictateMore = rememberDictation(
        onText = { more -> transcript = (transcript.trimEnd() + ", " + more).trimStart(',', ' '); attempt++ },
        onUnavailable = { error = "Aucun service de dictée sur ce téléphone" },
    )

    LaunchedEffect(capture, attempt) {
        working = true
        error = null
        val found: List<FoodPhoto.Item>? = when (capture) {
            is MealCapture.Photo -> {
                val b64 = withContext(Dispatchers.IO) { MealPhotoImage.encode(context, capture.uri) }
                if (b64 == null) {
                    error = "Impossible de lire la photo"
                    null
                } else {
                    vm.analyzeFoodPhoto(b64, foods)
                        .onFailure { error = it.message ?: "Échec de l'analyse" }
                        .getOrNull()
                }
            }
            is MealCapture.Voice -> vm.analyzeMealText(transcript, foods).also { unknown = it.unknown }.items
        }
        if (found != null) {
            items.clear(); items.addAll(found)
            kept.clear(); kept.addAll(found.map { true })
            gramsText.clear(); gramsText.addAll(found.map { it.grams.roundToInt().toString() })
            slots.clear(); slots.addAll(found.map { it.slot ?: initialSlot })
            if (found.isEmpty() && unknown.isEmpty()) error = "Aucun aliment reconnu"
        }
        working = false
    }

    fun gramsAt(i: Int) = gramsText.getOrNull(i)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }
    val selected = items.indices.filter { kept.getOrElse(it) { false } && gramsAt(it) != null }
        .map { items[it].copy(grams = gramsAt(it)!!, slot = slots.getOrElse(it) { initialSlot }) }
    val total = FoodPhoto.total(selected)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (voice) "Repas dicté" else "Repas en photo") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 520.dp)) {
                if (voice) {
                    item {
                        OutlinedTextField(
                            value = transcript,
                            onValueChange = { transcript = it },
                            label = { Text("Ce que tu as dit") },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = dictateMore, enabled = !working, modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Mic, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Compléter")
                                }
                            }
                            OutlinedButton(
                                onClick = { attempt++ },
                                enabled = !working && transcript.isNotBlank(),
                                modifier = Modifier.weight(1f),
                            ) { Text("Réanalyser") }
                        }
                    }
                }
                if (working) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            Text(if (voice) "Analyse de la dictée…" else "Analyse de la photo…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                error?.let { msg ->
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = Night.Bad, modifier = Modifier.weight(1f))
                            if (!voice) TextButton(onClick = { attempt++ }) { Text("Réessayer") }
                        }
                    }
                }
                if (!working && items.isNotEmpty()) {
                    item {
                        Text(
                            when {
                                !voice -> "Vérifie les poids : l'IA se trompe souvent de 20 à 30 % sur les portions, et ne voit pas l'huile de cuisson."
                                hasAi -> "Vérifie les quantités et le repas de chaque aliment (touche le repas pour le changer)."
                                else -> "Lu d'après le catalogue, sans IA : vérifie les quantités et le repas de chaque aliment."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Night.Muted,
                        )
                    }
                    itemsIndexed(items) { i, item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(kept.getOrElse(i) { false }, { kept[i] = it })
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                                Text(
                                    "${item.nutrients(gramsAt(i) ?: 0.0).kcal.roundToInt()} kcal" +
                                        if (item.catalogId != null) " · catalogue" else " · estimé par l'IA",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Night.Muted,
                                )
                                if (voice) {
                                    val s = slots.getOrElse(i) { initialSlot }
                                    Text(
                                        s.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Night.Accent,
                                        modifier = Modifier.clickable {
                                            slots[i] = MealSlot.entries[(s.ordinal + 1) % MealSlot.entries.size]
                                        },
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = gramsText.getOrElse(i) { "" },
                                onValueChange = { gramsText[i] = it },
                                suffix = { Text("g") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.width(92.dp),
                            )
                        }
                    }
                    item {
                        Text(
                            "Total : ${total.kcal.roundToInt()} kcal · P ${total.protein.roundToInt()} g · " +
                                "G ${total.carbs.roundToInt()} g · L ${total.fat.roundToInt()} g",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    item {
                        Column {
                            Text(if (voice) "Tout mettre dans :" else "Repas :", style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MealSlot.entries.forEach { s ->
                                    FilterChip(
                                        selected = slots.isNotEmpty() && slots.all { it == s },
                                        onClick = { for (i in slots.indices) slots[i] = s },
                                        label = { Text(s.label) },
                                    )
                                }
                            }
                        }
                    }
                }
                if (!working && unknown.isNotEmpty()) {
                    item {
                        Text(
                            "Non reconnu : " + unknown.joinToString(", ") { "« $it »" } +
                                ". Ajoute-le par la saisie rapide" + if (!hasAi) " ou configure une clé API pour l'analyse par l'IA." else ".",
                            style = MaterialTheme.typography.labelSmall,
                            color = Night.Muted,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !working && selected.isNotEmpty(),
                onClick = { MealPlanStore.addPhotoItems(day, initialSlot, selected); onDone() },
            ) { Text("Ajouter ${total.kcal.roundToInt()} kcal") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
