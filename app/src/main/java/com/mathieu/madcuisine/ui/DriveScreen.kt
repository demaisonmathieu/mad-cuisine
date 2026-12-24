package com.mathieu.madcuisine.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** Titre | longueur du texte | contrôle anti-robot (oui/non) | nombre de cadres. */
private const val PAGE_CHECK_JS = "(function(){var d=document,h=d.documentElement?d.documentElement.outerHTML:'';" +
    "return [d.title,(d.body?d.body.innerText.trim().length:0),(h.indexOf('captcha-delivery')>=0?'oui':'non')," +
    "d.getElementsByTagName('iframe').length].join('|');})()"

private fun shortUrl(u: String): String = u.substringAfter("://").substringBefore("?").take(70)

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
fun DriveScreen(vm: AppViewModel, onBack: () -> Unit, openPromos: Boolean = false) {
    val s by vm.state.collectAsStateWithLifecycle()
    val monday by vm.monday.collectAsStateWithLifecycle()
    val week = vm.week(s, monday)
    val toBuy = remember(s, monday) { Shopping.list(vm.context(s), week).filter { it.food.id !in week.checked } }
    val bridge = remember { DriveBridge() }
    var url by remember { mutableStateOf<String?>(null) }
    var showSite by remember { mutableStateOf(s.driveStore == null) }
    var promosOpen by remember { mutableStateOf(openPromos) }
    var promosLoading by remember { mutableStateOf(false) }
    var promosError by remember { mutableStateOf<String?>(null) }
    val saved = Leclerc.store(s.driveStore)
    val onStorePage = saved != null && url?.startsWith(saved.origin) == true
    val qty = remember { mutableStateMapOf<String, Int>() }
    val status = remember { mutableStateMapOf<String, ItemStatus>() }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<MealPlan.ShoppingItem?>(null) }
    var askAddress by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Diagnostic : ce que fait le site dans l'appli (chargements, erreurs, contrôle anti-robot), copiable
    val log = remember { mutableStateListOf<String>() }
    var loadingPct by remember { mutableIntStateOf(100) }
    var pageInfo by remember { mutableStateOf<String?>(null) }
    var showLog by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    fun note(msg: String) {
        log += SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(Date()) + " " + msg
        if (log.size > 80) log.removeAt(0)
    }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Version pour ordinateur du site : la version mobile (m-courses) charge ses produits autrement,
            // l'appli ne sait pas les lire
            settings.userAgentString = Leclerc.desktopUserAgent(settings.userAgentString)
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            note("WebView ${WebView.getCurrentWebViewPackage()?.versionName ?: "?"} · Android ${Build.VERSION.RELEASE}")
            note("Navigateur : ${settings.userAgentString}")
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, pageUrl: String, favicon: Bitmap?) {
                    pageInfo = null
                    note("Chargement : ${shortUrl(pageUrl)}")
                }

                override fun onPageFinished(view: WebView, pageUrl: String) {
                    url = pageUrl
                    note("Chargée : ${shortUrl(pageUrl)}")
                    view.evaluateJavascript(PAGE_CHECK_JS) { raw ->
                        val info = runCatching { Json.parseToJsonElement(raw).jsonPrimitive.content }.getOrNull()
                        val parts = info?.split("|") ?: emptyList()
                        if (parts.size >= 4) {
                            val (title, textLen, captcha, frames) = parts
                            note("Page : titre « $title », $textLen caractères de texte, $frames cadre(s), contrôle anti-robot : $captcha")
                            pageInfo = when {
                                captcha == "oui" -> "Le site affiche son contrôle anti-robot. S'il te pose une question, réponds-y ; " +
                                    "si la page reste blanche, le site refuse le navigateur de l'appli (essaie Chrome pour comparer)."
                                textLen == "0" -> "La page est vide (aucun texte)."
                                else -> null
                            }
                        } else {
                            note("Contenu de la page illisible ($raw)")
                        }
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    val where = if (request.isForMainFrame) "page" else "élément de la page"
                    note("Erreur ${error.errorCode} « ${error.description} » ($where, ${request.method}) : ${shortUrl(request.url.toString())}")
                    if (request.isForMainFrame) pageInfo = "Le site ne s'est pas chargé : ${error.description}"
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    // Toutes les requêtes refusées, y compris celles faites par la page en arrière-plan (fiche du magasin…)
                    val where = if (request.isForMainFrame) "page" else "élément de la page"
                    note("HTTP ${response.statusCode} ($where, ${request.method}) : ${shortUrl(request.url.toString())}")
                    if (response.statusCode == 403) {
                        pageInfo = "Le site refuse une partie de la page à l'appli (contrôle anti-robot). " +
                            "Contournement : « Adresse du magasin » pour ouvrir directement ton drive."
                    }
                }

                override fun onLoadResource(view: WebView, resUrl: String) {
                    // Contrôle anti-robot affiché dans un cadre (case à glisser, image…)
                    if (resUrl.contains("captcha-delivery.com") && !resUrl.endsWith(".js") && !resUrl.contains("/i.js")) {
                        note("Contrôle anti-robot : ${shortUrl(resUrl)}")
                    }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val scheme = request.url.scheme ?: ""
                    if (scheme == "http" || scheme == "https") return false
                    note("Lien vers une autre appli ignoré : $scheme:")
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    loadingPct = newProgress
                }

                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                        note("Erreur de script : ${m.message().take(160)} (${m.sourceId().substringAfterLast('/').take(40)}:${m.lineNumber()})")
                    }
                    return true
                }
            }
            bridge.attach(this)
            loadUrl(s.driveStore?.let { it.removeSuffix("/") + ".aspx" } ?: Leclerc.HOME)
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
    /** Relève les produits de la page affichée (à utiliser sur la page des promotions du drive). */
    fun readPromos() = scope.launch {
        val address = url ?: return@launch
        val html = CompletableDeferred<String>()
        webView.evaluateJavascript("document.documentElement.outerHTML") { raw ->
            html.complete(runCatching { Json.parseToJsonElement(raw).jsonPrimitive.content }.getOrDefault(""))
        }
        var body = html.await()
        // La page des promotions pèse plusieurs mégaoctets : lecture hors du fil d'affichage
        suspend fun read(page: String) = withContext(Dispatchers.Default) {
            Leclerc.promoProducts(page).ifEmpty {
                Leclerc.searchResults(page).map { h -> h.product.label + (h.product.price?.let { " · $it" } ?: "") }
            }
        }
        var found = read(body)
        if (found.isEmpty() && onStorePage) {
            body = bridge.fetch(address).body
            found = read(body)
        }
        if (found.isEmpty()) {
            note(Leclerc.describeSearchPage(address, 200, body))
            pageInfo = "Aucun produit lu sur cette page : ouvre la liste des promos, ou copie le Diagnostic."
        } else {
            vm.addPromos(found)
            pageInfo = "${found.size} produits relevés (${vm.state.value.promos.size} en tout). Utilise-les dans Recettes › Stock et promos."
        }
    }

    /** Relevé des promotions sans quitter la liste : la page est demandée depuis le site affiché. */
    fun refreshPromos() = scope.launch {
        val store = saved
        if (store == null || !onStorePage) {
            promosError = "Affiche d'abord une page de ton magasin (bouton Site)."
            return@launch
        }
        promosLoading = true
        promosError = null
        val r = bridge.fetch(Leclerc.promosUrl(store.base), timeoutMs = 90_000)
        if (!r.ok) {
            promosError = blockedMessage(r)
        } else {
            val found = withContext(Dispatchers.Default) { Leclerc.promoProducts(r.body) }
            if (found.isEmpty()) {
                note(Leclerc.describeSearchPage(Leclerc.promosUrl(store.base), r.status, r.body))
                promosError = "Aucune promo lue : ouvre la page dans « Site », puis copie le Diagnostic."
            } else {
                vm.addPromos(found)
            }
        }
        promosLoading = false
    }
    // Ouvert pour voir les promos : relevé dès que le magasin est affiché, une fois par jour
    LaunchedEffect(promosOpen, onStorePage) {
        if (promosOpen && onStorePage && !promosLoading && s.promosDay != java.time.LocalDate.now().toEpochDay()) refreshPromos()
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
        if (showSite && saved == null) {
            TextButton(onClick = { askAddress = true }, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text("Page blanche ? Coller l'adresse de mon magasin")
            }
        }
        if (showSite) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (loadingPct < 100) "Chargement $loadingPct %" else (url?.let { shortUrl(it) } ?: "…"),
                    style = MaterialTheme.typography.bodySmall,
                    color = Night.Muted,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { note("Rechargement demandé"); webView.reload() }) { Text("Recharger") }
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url ?: Leclerc.HOME))) }
                }) { Text("Chrome") }
                TextButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Masquer" else "Diagnostic") }
            }
            if (loadingPct < 100) LinearProgressIndicator(progress = { loadingPct / 100f }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(enabled = saved != null, onClick = { saved?.let { webView.loadUrl(Leclerc.promosUrl(it.base)) } }) {
                    Text("Ouvrir les promos")
                }
                TextButton(enabled = loadingPct >= 100, onClick = { readPromos() }) { Text("Relever cette page") }
            }
            pageInfo?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = Night.AccentText, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
        Box(Modifier.weight(1f)) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
            if (showSite && showLog) {
                Surface(Modifier.fillMaxWidth().align(Alignment.BottomCenter).heightIn(max = 320.dp), color = Night.Bg.copy(alpha = 0.96f)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Diagnostic", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { clipboard.setText(AnnotatedString(log.joinToString("\n"))) }) { Text("Copier") }
                        }
                        LazyColumn(reverseLayout = true) {
                            items(log.reversed()) { line ->
                                Text(line, style = MaterialTheme.typography.bodySmall, color = Night.Soft, modifier = Modifier.padding(vertical = 2.dp))
                            }
                        }
                    }
                }
            }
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
                                OutlinedButton(onClick = { promosOpen = true }) {
                                    Text("Voir les promos" + if (s.promos.isNotEmpty()) " (${s.promos.size})" else "")
                                }
                                TextButton(onClick = { askAddress = true }) {
                                    Text(if (saved == null) "Coller l'adresse de mon magasin" else "Changer de magasin (adresse)")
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

    if (promosOpen) {
        PromosDialog(
            promos = s.promos,
            day = s.promosDay,
            loading = promosLoading,
            error = promosError,
            onRefresh = { refreshPromos() },
            onSite = { promosOpen = false; showSite = true },
            onDismiss = { promosOpen = false },
        )
    }

    if (askAddress) {
        StoreAddressDialog(
            onOpen = { store ->
                askAddress = false
                vm.saveDriveStore(store.base)
                note("Magasin collé : ${shortUrl(store.base)}")
                showSite = true
                webView.loadUrl(store.base.removeSuffix("/") + ".aspx")
            },
            onChrome = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Leclerc.HOME))) }
            },
            onDismiss = { askAddress = false },
        )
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

/** Promotions alimentaires relevées sur le drive, avec recherche. */
@Composable
private fun PromosDialog(
    promos: List<String>,
    day: Long,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onSite: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = promos.filter { it.contains(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Promos du drive") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (promos.isNotEmpty()) {
                    Text(
                        "${promos.size} produits, relevés le ${java.time.LocalDate.ofEpochDay(day).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", Locale.FRANCE))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Night.Muted,
                    )
                    OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Chercher") }, modifier = Modifier.fillMaxWidth())
                }
                if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                error?.let { Text(it, color = Night.AccentText, style = MaterialTheme.typography.bodySmall) }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(shown) { Text(it, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall) }
                }
            }
        },
        confirmButton = { TextButton(enabled = !loading, onClick = onRefresh) { Text("Actualiser") } },
        dismissButton = {
            Row {
                TextButton(onClick = onSite) { Text("Site") }
                TextButton(onClick = onDismiss) { Text("Fermer") }
            }
        },
    )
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
    val clipboard = LocalClipboardManager.current
    var diagnostic by remember { mutableStateOf<String?>(null) }

    fun search() {
        if (!ready || base == null) {
            error = "Affiche d'abord une page de ton magasin dans le site, connecté."
            return
        }
        scope.launch {
            loading = true
            error = null
            diagnostic = null
            val address = Leclerc.searchUrl(base, query)
            val r = bridge.fetch(address)
            results.clear()
            if (r.ok) {
                results.addAll(Leclerc.searchResults(r.body))
                if (results.isEmpty()) {
                    error = "Aucun produit trouvé : essaie un autre mot."
                    diagnostic = Leclerc.describeSearchPage(address, r.status, r.body)
                }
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
                diagnostic?.let { d ->
                    TextButton(onClick = { clipboard.setText(AnnotatedString(d)) }) { Text("Copier le diagnostic") }
                }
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

/**
 * Choix du magasin sans passer par l'accueil du site : l'adresse de la page du drive, copiée depuis Chrome
 * (ou tout texte qui la contient, comme un lien partagé).
 */
@Composable
private fun StoreAddressDialog(onOpen: (com.mathieu.madcuisine.drive.DriveStoreInfo) -> Unit, onChrome: () -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val found = Leclerc.storeIn(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adresse de mon magasin") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "1. Ouvre le site dans Chrome et choisis ton drive (« Commencer mes courses »).\n" +
                        "2. Copie l'adresse de la page (elle contient « magasin- »).\n" +
                        "3. Reviens ici et colle-la.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Night.Soft,
                )
                OutlinedButton(onClick = onChrome) { Text("Ouvrir le site dans Chrome") }
                OutlinedTextField(
                    text,
                    { text = it },
                    label = { Text("Adresse") },
                    placeholder = { Text("https://fd…-courses.leclercdrive.fr/magasin-…") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { clipboard.getText()?.text?.let { text = it } }) { Text("Coller") }
                when {
                    found != null -> Text("Magasin ${found.pointId} reconnu", color = Night.Good, style = MaterialTheme.typography.bodySmall)
                    text.isNotBlank() -> Text("Adresse non reconnue : elle doit contenir « …-courses.leclercdrive.fr/magasin-… ».", color = Night.Bad, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(enabled = found != null, onClick = { found?.let(onOpen) }) { Text("Ouvrir") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
