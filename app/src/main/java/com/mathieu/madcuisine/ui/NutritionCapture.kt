package com.mathieu.madcuisine.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.Food
import com.mathieu.madcuisine.data.MealPlanStore
import com.mathieu.madcuisine.data.MealSlot
import com.mathieu.madcuisine.data.OpenFoodFacts
import java.io.File
import kotlin.math.roundToInt

/**
 * Scanner de codes-barres de Google Play services (EAN/UPC des produits alimentaires) : renvoie une fonction qui
 * ouvre la caméra ; [onCode] reçoit le code lu, [onError] un message si le scanner est indisponible.
 */
@Composable
fun rememberBarcodeScanner(onCode: (String) -> Unit, onError: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val latestCode by rememberUpdatedState(onCode)
    val latestError by rememberUpdatedState(onError)
    return remember(context) {
        val launch: () -> Unit = {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .enableAutoZoom()
                .allowManualInput()
                .build()
            GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { barcode ->
                    val code = barcode.rawValue?.let { OpenFoodFacts.normalize(it) }
                    if (code != null) latestCode(code) else latestError("Code-barres illisible")
                }
                .addOnFailureListener { latestError("Scanner indisponible : ${it.message ?: "Google Play services requis"}") }
        }
        launch
    }
}

/** Ouverture de l'appareil photo ([camera]) ou de la galerie ([gallery]) ; [onPhoto] reçoit l'image choisie. */
class PhotoLaunchers(val camera: () -> Unit, val gallery: () -> Unit)

@Composable
fun rememberMealPhoto(onPhoto: (Uri) -> Unit): PhotoLaunchers {
    val context = LocalContext.current
    val latest by rememberUpdatedState(onPhoto)
    var pendingShot by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) pendingShot?.let { latest(it) }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) latest(uri)
    }
    return PhotoLaunchers(
        camera = {
            val dir = File(context.cacheDir, "photos").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(dir, "meal_${System.currentTimeMillis()}.jpg"))
            pendingShot = uri
            takePicture.launch(uri)
        },
        gallery = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
    )
}

/**
 * Raccourcis de saisie de l'onglet Nutrition : code-barres (Open Food Facts), photo du repas (IA), dictée, saisie
 * rapide. Chaque voie ouvre son écran de vérification avant d'ajouter au jour [day].
 */
@Composable
fun CaptureCard(vm: AppViewModel, day: Long, initialSlot: MealSlot, foods: Map<String, Food>) {
    val aiKey by vm.aiKey.collectAsStateWithLifecycle()
    val hasAi = aiKey.isNotBlank()
    var barcode by remember { mutableStateOf<String?>(null) }
    var typeCode by remember { mutableStateOf(false) }
    var capture by remember { mutableStateOf<MealCapture?>(null) }
    var quick by remember { mutableStateOf(false) }
    var askKey by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scan = rememberBarcodeScanner(onCode = { message = null; barcode = it }, onError = { message = it })
    val photo = rememberMealPhoto { capture = MealCapture.Photo(it) }
    val dictate = rememberDictation(onText = { capture = MealCapture.Voice(it) }, onUnavailable = { message = "Aucun service de dictée sur ce téléphone" })

    NightCard {
        Eyebrow("Ajouter ce que j'ai mangé")
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CaptureTile(Icons.Filled.QrCodeScanner, "Code-barres", Modifier.weight(1f)) { scan() }
            CaptureTile(Icons.Filled.PhotoCamera, "Photo", Modifier.weight(1f)) { if (hasAi) photo.camera() else askKey = true }
            CaptureTile(Icons.Filled.Mic, "Dicter", Modifier.weight(1f)) { dictate() }
            CaptureTile(Icons.Filled.Bolt, "Saisir", Modifier.weight(1f)) { quick = true }
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { if (hasAi) photo.gallery() else askKey = true }) {
                Icon(Icons.Filled.Image, null, Modifier.size(16.dp))
                Text("  Photo de la galerie", style = MaterialTheme.typography.labelMedium)
            }
            TextButton(onClick = { typeCode = true }) {
                Icon(Icons.Filled.Keyboard, null, Modifier.size(16.dp))
                Text("  Taper un code", style = MaterialTheme.typography.labelMedium)
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Night.Bad) }
    }

    val code = barcode
    if (code != null || typeCode) {
        BarcodeDialog(
            day = day,
            initialSlot = initialSlot,
            initialCode = code,
            onRescan = { barcode = null; typeCode = false; scan() },
            onDone = { barcode = null; typeCode = false },
        )
    }
    capture?.let { c ->
        MealCaptureDialog(
            vm = vm,
            day = day,
            initialSlot = initialSlot,
            foods = foods.values,
            capture = c,
            onDone = { capture = null },
            onDismiss = { capture = null },
        )
    }
    if (quick) {
        QuickFoodDialog(
            vm = vm,
            initialSlot = initialSlot,
            initialText = "",
            foods = foods.values,
            day = day,
            onSave = { food, slot -> MealPlanStore.addNewFood(day, food, slot); quick = false },
            onDismiss = { quick = false },
        )
    }
    if (askKey) {
        AiKeyDialog(
            current = aiKey,
            onSave = { key -> vm.setAiKey(key); askKey = false },
            onDismiss = { askKey = false },
        )
    }
}

@Composable
private fun CaptureTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Night.Surface2)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = Night.Accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** Clé API Claude, nécessaire à la reconnaissance des aliments en photo (la même que celle du coach). */
@Composable
private fun AiKeyDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Photo des repas") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Les aliments de la photo sont reconnus par Claude : colle ta clé API Anthropic (la même que pour le coach, " +
                        "réglable aussi dans Plan › Coach).",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(key, { key = it.trim() }, label = { Text("Clé API (sk-ant-…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = key.isNotBlank(), onClick = { onSave(key) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/**
 * Produit scanné : recherche dans les aliments déjà scannés puis sur Open Food Facts, choix de la quantité et du repas.
 * Produit inconnu : saisie de ses valeurs pour 100 g (lues sur l'emballage), gardées pour les prochains scans.
 * Sans [initialCode], on commence par taper le code.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BarcodeDialog(day: Long, initialSlot: MealSlot, initialCode: String?, onRescan: () -> Unit, onDone: () -> Unit) {
    val state by MealPlanStore.state.collectAsStateWithLifecycle()
    var code by remember { mutableStateOf(initialCode) }
    var typed by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<OpenFoodFacts.Result?>(null) }
    var slot by remember { mutableStateOf(initialSlot) }
    var grams by remember { mutableStateOf("") }

    LaunchedEffect(code, attempt) {
        val c = code
        if (c != null) {
            val known = state.customFoods.firstOrNull { it.id == OpenFoodFacts.foodId(c) }
            result = known?.let { OpenFoodFacts.Result.Found(it, it.unitGrams.takeIf { u -> u > 0 }) } ?: run {
                result = null
                OpenFoodFacts.lookup(c)
            }
            (result as? OpenFoodFacts.Result.Found)?.let { grams = (it.servingGrams ?: 100.0).roundToInt().toString() }
        }
    }

    val current = result
    val found = current as? OpenFoodFacts.Result.Found
    val g = grams.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 5000 }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (found != null) "Produit scanné" else "Code-barres") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 480.dp)) {
                val c = code
                if (c == null) {
                    item {
                        OutlinedTextField(
                            typed, { typed = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Code (chiffres sous les barres)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else when (current) {
                    null -> item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("  Recherche du produit $c…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is OpenFoodFacts.Result.Error -> item {
                        Column {
                            Text(current.message, color = Night.Bad, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { attempt++ }) { Text("Réessayer") }
                        }
                    }
                    OpenFoodFacts.Result.NotFound -> item {
                        UnknownProduct(c) { food -> result = OpenFoodFacts.Result.Found(food, null); grams = "100" }
                    }
                    is OpenFoodFacts.Result.Found -> {
                        val f = current.food
                        item {
                            Column {
                                Text(f.name, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Pour 100 g : ${f.kcal.roundToInt()} kcal · P ${Fmt.dec(f.protein)} · G ${Fmt.dec(f.carbs)} · L ${Fmt.dec(f.fat)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Night.Muted,
                                )
                                Text("Code $c · ${f.category.label}", style = MaterialTheme.typography.labelSmall, color = Night.Muted)
                            }
                        }
                        item {
                            OutlinedTextField(
                                grams, { grams = it },
                                label = { Text("Quantité mangée (g)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        item {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                current.servingGrams?.let { s ->
                                    FilterChip(selected = g == s, onClick = { grams = s.roundToInt().toString() }, label = { Text("1 portion (${s.roundToInt()} g)") })
                                    FilterChip(selected = g == s * 2, onClick = { grams = (s * 2).roundToInt().toString() }, label = { Text("2 portions") })
                                }
                                listOf(50.0, 100.0, 200.0).forEach { q ->
                                    FilterChip(selected = g == q, onClick = { grams = q.roundToInt().toString() }, label = { Text("${q.roundToInt()} g") })
                                }
                            }
                        }
                        if (g != null) {
                            item {
                                val r = g / 100.0
                                Text(
                                    "${(f.kcal * r).roundToInt()} kcal · P ${Fmt.dec(f.protein * r)} · G ${Fmt.dec(f.carbs * r)} · L ${Fmt.dec(f.fat * r)}",
                                    fontWeight = FontWeight.SemiBold,
                                    color = Night.AccentText,
                                )
                            }
                        }
                        item {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MealSlot.entries.forEach { s -> FilterChip(selected = slot == s, onClick = { slot = s }, label = { Text(s.label) }) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                code == null -> TextButton(
                    enabled = OpenFoodFacts.normalize(typed) != null,
                    onClick = { code = OpenFoodFacts.normalize(typed) },
                ) { Text("Rechercher") }
                found != null -> TextButton(
                    enabled = g != null,
                    onClick = { MealPlanStore.addScanned(day, found.food, slot, g ?: 100.0); onDone() },
                ) { Text("Ajouter ${g?.let { (found.food.kcal * it / 100).roundToInt() } ?: 0} kcal") }
                else -> {}
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDone) { Text("Annuler") }
                TextButton(onClick = onRescan) { Text("Scanner") }
            }
        },
    )
}

/** Produit absent d'Open Food Facts : valeurs pour 100 g lues sur l'emballage. */
@Composable
private fun UnknownProduct(code: String, onCreate: (Food) -> Unit) {
    var name by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    fun num(s: String) = s.replace(',', '.').toDoubleOrNull()
    val p = num(protein) ?: 0.0
    val c = num(carbs) ?: 0.0
    val l = num(fat) ?: 0.0
    val k = num(kcal) ?: (p * 4 + c * 4 + l * 9)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Produit $code inconnu d'Open Food Facts : recopie les valeurs pour 100 g de l'emballage, il sera reconnu au prochain scan.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(name, { name = it }, label = { Text("Nom du produit") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberBox("Prot.", protein, Modifier.weight(1f)) { protein = it }
            NumberBox("Gluc.", carbs, Modifier.weight(1f)) { carbs = it }
            NumberBox("Lip.", fat, Modifier.weight(1f)) { fat = it }
        }
        NumberBox("kcal / 100 g (sinon ${k.roundToInt()})", kcal, Modifier.fillMaxWidth()) { kcal = it }
        OutlinedButton(
            enabled = name.isNotBlank() && k > 0,
            onClick = {
                onCreate(
                    Food(
                        id = OpenFoodFacts.foodId(code),
                        name = name.trim(),
                        category = com.mathieu.madcuisine.data.FoodCategory.OTHER,
                        kcal = k,
                        protein = p,
                        carbs = c,
                        fat = l,
                        custom = true,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Valider le produit") }
    }
}

@Composable
private fun NumberBox(label: String, value: String, modifier: Modifier, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}
