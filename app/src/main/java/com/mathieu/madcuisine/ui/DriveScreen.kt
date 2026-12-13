package com.mathieu.madcuisine.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.drive.DriveBridge
import com.mathieu.madcuisine.drive.DriveHit
import com.mathieu.madcuisine.drive.DriveResponse
import com.mathieu.madcuisine.drive.Leclerc
import com.mathieu.madcuisine.planner.Shopping
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private enum class ItemStatus(val label: String, val color: Color) {
    ADDED("Ajouté", Night.Good),
    PARTIAL("Ajouté en partie", Night.AccentText),
    UNAVAILABLE("Indisponible", Night.Bad),
    ERROR("Erreur", Night.Bad),
}

private fun blockedMessage(r: DriveResponse): String = when (r.status) {
    403 -> "Le site demande une vérification. Affiche le site, recharge la page (et réponds au contrôle s'il s'affiche), " +
        "puis relance : ce qui est déjà ajouté ne sera pas ajouté deux fois."
    -1 -> "Le site ne répond pas (${r.body.take(80)}). Affiche le site, recharge la page, puis relance."
    else -> "Erreur du site (${r.status}). Affiche le site, recharge la page, puis relance."
}

/**
 * Remplissage du panier Leclerc Drive avec la liste de courses de la semaine.
 * Le site est ouvert dans l'appli ; l'utilisateur y choisit son magasin et se connecte lui-même.
 * Chaque aliment est associé une fois à un produit du drive (choix gardé pour les semaines suivantes),
 * puis les produits sont ajoutés au panier un par un. La commande se valide sur le site, par l'utilisateur.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DriveScreen(vm: AppViewModel, onBack: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val monday by vm.monday.collectAsStateWithLifecycle()
    val week = vm.week(s, monday)
    val toBuy = remember(s, monday) { Shopping.list(vm.context(s), week).filter { it.food.id !in week.checked } }
    val bridge = remember { DriveBridge() }
    var url by remember { mutableStateOf<String?>(null) }
    var showSite by remember { mutableStateOf(s.driveStore == null) }
    val saved = Leclerc.store(s.driveStore)
    val onStorePage = saved != null && url?.startsWith(saved.origin) == true
    val qty = remember { mutableStateMapOf<String, Int>() }
    val status = remember { mutableStateMapOf<String, ItemStatus>() }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<MealPlan.ShoppingItem?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, pageUrl: String) {
                    url = pageUrl
                }
            }
            bridge.attach(this)
            loadUrl(s.driveStore ?: Leclerc.HOME)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            bridge.detach()
            webView.destroy()
        }
    }
    // Le magasin affiché devient le magasin du foyer
    val detected = Leclerc.store(url)
    LaunchedEffect(detected?.base) {
        detected?.let { if (it.base != vm.state.value.driveStore) vm.saveDriveStore(it.base) }
    }
    BackHandler {
        when {
            showSite && webView.canGoBack() -> webView.goBack()
            showSite && saved != null -> showSite = false
            else -> onBack()
        }
    }

    fun fillCart() = scope.launch {
        val store = Leclerc.store(vm.state.value.driveStore)
        if (store == null || url?.startsWith(store.origin) != true) {
            message = "Affiche d'abord une page de ton magasin dans le site (bouton Site), puis relance."
            return@launch
        }
        running = true
        message = null
        progress = "Lecture du panier…"
        val page = bridge.fetch(Leclerc.cartPageUrl(store.base))
        if (!page.ok) {
            message = blockedMessage(page)
        } else if (!Leclerc.isConnected(page.body)) {
            message = "Connecte-toi d'abord sur le site (bouton Site), puis relance."
        } else {
            val cart = Leclerc.cart(page.body).toMutableMap()
            val todo = toBuy.filter { vm.state.value.driveProducts.containsKey(it.food.id) && status[it.food.id] != ItemStatus.ADDED }
            for ((i, item) in todo.withIndex()) {
                val p = vm.state.value.driveProducts.getValue(item.food.id)
                val n = qty[item.food.id] ?: Leclerc.quantity(item.buyGrams, item.units, p)
                progress = "Ajout ${i + 1} / ${todo.size} : ${p.label}"
                delay(1200) // requêtes espacées, comme une personne sur le site
                val before = cart[p.id] ?: 0
                val target = before + n
                val r = bridge.fetch(Leclerc.cartUrl(store.base), Leclerc.addBody(p.id, target, store.pointId, p.label))
                if (!r.ok) {
                    status[item.food.id] = ItemStatus.ERROR
                    message = blockedMessage(r)
                    break
                }
                val now = Leclerc.quantityAfterAdd(r.body, p.id)
                status[item.food.id] = when {
                    now == null || now >= target -> ItemStatus.ADDED
                    now > before -> ItemStatus.PARTIAL
                    else -> ItemStatus.UNAVAILABLE
                }
                cart[p.id] = now ?: target
            }
            if (message == null) message = "Terminé. Vérifie le panier sur le site, puis valide la commande toi-même."
        }
        progress = ""
        running = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
            Column(Modifier.weight(1f)) {
                Text("Leclerc Drive", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        saved == null -> "Choisis ton magasin et connecte-toi"
                        onStorePage -> "Magasin ${saved.pointId} · site prêt"
                        else -> "Magasin ${saved.pointId}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Night.Muted,
                )
            }
            TextButton(onClick = { showSite = !showSite }) { Text(if (showSite) "Liste" else "Site") }
        }
        Box(Modifier.weight(1f)) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            if (!showSite) {
                Surface(Modifier.fillMaxSize(), color = Night.Bg) {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            NightCard {
                                Text(
                                    "Associe une fois chaque aliment à un produit du drive : le choix est gardé pour les semaines suivantes. " +
                                        "L'appli ajoute ensuite les produits au panier ; la commande se valide sur le site, par toi.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Night.Soft,
                                )
                                if (saved == null || !onStorePage) {
                                    OutlinedButton(onClick = { showSite = true }) {
                                        Text(if (saved == null) "Ouvrir le site et choisir mon magasin" else "Afficher le site (connexion)")
                                    }
                                }
                            }
                        }
                        item {
                            val mapped = toBuy.count { s.driveProducts.containsKey(it.food.id) }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(enabled = !running && mapped > 0 && saved != null, onClick = { fillCart() }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Ajouter au panier ($mapped sur ${toBuy.size})")
                                }
                                if (running) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Text(progress, style = MaterialTheme.typography.bodySmall, color = Night.Soft)
                                    }
                                }
                                message?.let { Text(it, color = Night.AccentText) }
                            }
                        }
                        if (toBuy.isEmpty()) item { Text("Rien à acheter : la liste de courses de la semaine est vide ou cochée.", color = Night.Muted) }
                        items(toBuy, key = { it.food.id }) { item ->
                            val p = s.driveProducts[item.food.id]
                            val st = status[item.food.id]
                            NightCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.shopName, fontWeight = FontWeight.Medium)
                                        Text(item.label, style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                                    }
                                    st?.let { Pill(it.label, it.color) }
                                }
                                if (p == null) {
                                    TextButton(onClick = { choosing = item }) { Text("Choisir le produit") }
                                } else {
                                    Text(
                                        p.label + (p.price?.let { " · $it" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Night.Soft,
                                        modifier = Modifier.clickable { choosing = item },
                                    )
                                    val n = qty[item.food.id] ?: Leclerc.quantity(item.buyGrams, item.units, p)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { qty[item.food.id] = (n - 1).coerceAtLeast(1) }) { Icon(Icons.Filled.Remove, "Moins") }
                                        Text("$n", style = MaterialTheme.typography.titleMedium)
                                        IconButton(onClick = { qty[item.food.id] = (n + 1).coerceAtMost(30) }) { Icon(Icons.Filled.Add, "Plus") }
                                        Text("article${if (n > 1) "s" else ""}", color = Night.Muted, modifier = Modifier.weight(1f))
                                        TextButton(onClick = { choosing = item }) { Text("Changer") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    choosing?.let { item ->
        ProductPicker(
            item = item,
            bridge = bridge,
            ready = onStorePage,
            base = saved?.base,
            onPick = { hit ->
                vm.saveDriveProduct(item.food.id, hit.product)
                qty.remove(item.food.id)
                status.remove(item.food.id)
                choosing = null
            },
            onForget = if (s.driveProducts.containsKey(item.food.id)) ({ vm.forgetDriveProduct(item.food.id); choosing = null }) else null,
            onDismiss = { choosing = null },
        )
    }
}

@Composable
private fun ProductPicker(
    item: MealPlan.ShoppingItem,
    bridge: DriveBridge,
    ready: Boolean,
    base: String?,
    onPick: (DriveHit) -> Unit,
    onForget: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(Leclerc.defaultQuery(item.shopName)) }
    val results = remember { mutableStateListOf<DriveHit>() }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun search() {
        if (!ready || base == null) {
            error = "Affiche d'abord une page de ton magasin dans le site, connecté."
            return
        }
        scope.launch {
            loading = true
            error = null
            val r = bridge.fetch(Leclerc.searchUrl(base, query))
            results.clear()
            if (r.ok) {
                results.addAll(Leclerc.searchResults(r.body))
                if (results.isEmpty()) error = "Aucun produit trouvé : essaie un autre mot."
            } else {
                error = blockedMessage(r)
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { search() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.shopName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Il faut : ${item.label}", style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Recherche") }, modifier = Modifier.weight(1f))
                    TextButton(enabled = !loading && query.isNotBlank(), onClick = { search() }) { Text("OK") }
                }
                if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                error?.let { Text(it, color = Night.AccentText, style = MaterialTheme.typography.bodySmall) }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(results, key = { it.product.id }) { hit ->
                        val p = hit.product
                        Column(Modifier.fillMaxWidth().clickable { onPick(hit) }.padding(vertical = 8.dp)) {
                            Text(p.label)
                            val details = listOfNotNull(
                                p.price,
                                p.contentGrams?.let { if (it >= 1000) "%.1f kg".format(Locale.FRANCE, it / 1000) else "${it.toInt()} g" },
                                p.contentUnits?.let { "$it pièces" },
                                if (hit.inCart > 0) "${hit.inCart} au panier" else null,
                            )
                            if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Night.Muted)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        dismissButton = {
            if (onForget != null) TextButton(onClick = onForget) { Text("Oublier ce produit", color = Night.Bad) }
        },
    )
}
