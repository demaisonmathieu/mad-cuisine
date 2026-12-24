package com.mathieu.madcuisine.drive

import com.mathieu.madcuisine.data.DriveProduct
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URLEncoder
import kotlin.math.ceil

/** Magasin Leclerc Drive : adresse de base (se termine par « / ») et numéro du point de livraison. */
data class DriveStoreInfo(val base: String, val pointId: String) {
    val origin: String get() = base.substringBefore("/magasin-")
}

/** Produit trouvé sur le site, avec la quantité déjà dans le panier. */
data class DriveHit(val product: DriveProduct, val inCart: Int)

/**
 * Leclerc Drive n'a pas d'API publique : l'appli travaille dans le site, ouvert dans une WebView où l'utilisateur
 * s'est connecté lui-même, comme le ferait la page (mêmes adresses internes que le site, requêtes espacées).
 * Ce fichier ne contient que la partie pure : adresses, lecture des pages, requête d'ajout, quantités.
 * La commande n'est jamais validée par l'appli.
 */
object Leclerc {

    const val HOME = "https://www.leclercdrive.fr/"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val storeRe = Regex("^(https://(?:fd\\d+|m)-courses\\.leclercdrive\\.fr/magasin-(\\d+)-(\\d+)[^/?#.]*)(\\.aspx|/)")

    /**
     * Magasin de la page affichée (site `fdN-courses` ou mobile `m-courses`), s'il s'agit d'une page d'un drive : accueil du magasin
     * `…/magasin-073701-073701-la-riche.aspx` ou page intérieure `…/magasin-073701-073701-La-Riche/rayon-….aspx`.
     */
    fun store(url: String?): DriveStoreInfo? = url?.let { storeRe.find(it) }?.let { DriveStoreInfo(it.groupValues[1] + "/", it.groupValues[2]) }

    /** Magasin trouvé n'importe où dans un texte collé (adresse seule, lien partagé, http au lieu de https…). */
    fun storeIn(text: String): DriveStoreInfo? {
        val at = text.indexOf("leclercdrive.fr/magasin-")
        if (at < 0) return null
        // Hôte « fdN-courses » (ordinateur) ou « m-courses » (site mobile, celui que Chrome ouvre sur un téléphone)
        val hostStart = text.lastIndexOf("-courses.", at).let { dash ->
            if (dash < 0) -1 else (dash - 1 downTo maxOf(0, dash - 6)).lastOrNull { i -> text[i].isLetterOrDigit() && (i == 0 || !text[i - 1].isLetterOrDigit()) } ?: -1
        }
        if (hostStart < 0) return null
        val end = text.indexOfFirst(at) { it.isWhitespace() || it == '"' || it == '>' || it == '<' }
        val candidate = "https://" + text.substring(hostStart, if (end < 0) text.length else end)
        return store(if (candidate.contains(".aspx") || candidate.substringAfter("/magasin-").contains('/')) candidate else "$candidate.aspx")
    }

    private inline fun String.indexOfFirst(from: Int, predicate: (Char) -> Boolean): Int {
        for (i in from until length) if (predicate(this[i])) return i
        return -1
    }

    /** Entités HTML des libellés (« Riz parfum&#233; »). */
    fun decodeHtml(text: String): String {
        if ('&' !in text) return text
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val end = if (c == '&') text.indexOf(';', i) else -1
            if (end in (i + 2)..(i + 10)) {
                val name = text.substring(i + 1, end)
                val decoded = when {
                    name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                    name.startsWith("#") -> name.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                    else -> mapOf("amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ")[name]
                }
                if (decoded != null) {
                    out.append(decoded)
                    i = end + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    /** Identité « ordinateur » du navigateur, avec la version de Chrome de la WebView. */
    fun desktopUserAgent(mobile: String): String {
        val version = mobile.substringAfter("Chrome/", "").substringBefore('.').toIntOrNull() ?: 130
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version.0.0.0 Safari/537.36"
    }

    fun searchUrl(base: String, query: String): String = base + "recherche.aspx?TexteRecherche=" + URLEncoder.encode(query.trim(), "UTF-8")

    fun promosUrl(base: String): String = base + "promotions.aspx"

    fun cartUrl(base: String): String = base + "panier.aspx?op=1"

    /** Page sans résultat : elle ne contient que le panier. */
    fun cartPageUrl(base: String): String = searchUrl(base, "zzqxwmadcuisine")

    /** Corps de la requête d'ajout : [quantity] est la quantité totale voulue dans le panier pour ce produit. */
    fun addBody(productId: String, quantity: Int, pointId: String, query: String = ""): String {
        val d = buildJsonObject {
            put("eTypeAction", 1)
            put("iIdProduit", productId)
            put("iQuantite", quantity)
            put("sNoPointLivraison", pointId)
            putJsonObject("objContexteProvenanceArticle") {
                put("eOrigine", 4)
                put("eTypePage", 3)
                put("sTexteRecherche", query)
                put("eVue", 0)
                put("sInformationsComplementaires", "")
            }
        }
        return "d=" + URLEncoder.encode(d.toString(), "UTF-8")
    }

    fun isConnected(html: String): Boolean = html.contains("\"fClientConnecte\":true")

    /**
     * Bloc JSON qui commence à [start] (« { » ou « [ ») jusqu'à son pendant, chaînes comprises.
     * Pas d'expression régulière : les accolades posent problème aux regex Android.
     */
    fun blockAt(text: String, start: Int): String? {
        if (start !in text.indices) return null
        val open = text[start]
        val close = when (open) { '{' -> '}'; '[' -> ']'; else -> return null }
        var depth = 0
        var inString = false
        var i = start
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                if (c == '\\') i++ else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                open -> depth++
                close -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
            i++
        }
        return null
    }

    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.str(key: String): String? = this[key].str()

    private fun JsonObject.num(key: String): Double? = this[key].str()?.replace(',', '.')?.toDoubleOrNull()

    /** Contenance en grammes (ou ml) ou en unités, d'après « 500 g », « 1,5 kg », « 6 pièces »… */
    fun content(amount: Double?, unit: String?): Pair<Double?, Int?> {
        if (amount == null || amount <= 0) return null to null
        val u = unit?.trim()?.lowercase()?.removeSuffix(".") ?: return null to null
        return when (u) {
            "kg", "kilo", "kilogramme" -> amount * 1000 to null
            "g", "gr", "gramme", "grammes" -> amount to null
            "l", "litre", "litres" -> amount * 1000 to null
            "cl" -> amount * 10 to null
            "ml" -> amount to null
            "p", "pièce", "pièces", "piece", "pieces", "unité", "unités", "u", "pce", "pcs", "x" -> null to amount.toInt()
            else -> null to null
        }
    }

    private fun product(o: JsonObject): DriveHit? {
        val id = o.str("iIdProduit") ?: return null
        val label = listOfNotNull(o.str("sLibelleLigne1"), o.str("sLibelleLigne2"))
            .joinToString(" ") { decodeHtml(it).trim() }.replace(Regex("\\s+"), " ").trim()
        if (label.isEmpty()) return null
        val (grams, units) = content(o.num("nrContenanceTotale"), o.str("sUniteMesureTotale"))
        // Le site renvoie « 0,00 € » comme prix promo quand il n'y en a pas
        val promo = o.str("sPrixPromo")?.takeIf { p -> p.any { it in '1'..'9' } }
        val price = promo ?: o.str("sPrixUnitaire")
        return DriveHit(
            DriveProduct(id, label, price, grams, units, o.str("sUrlVignetteProduit")),
            o.num("iQuantitePanier")?.toInt() ?: 0,
        )
    }

    /**
     * Produits d'une page de recherche : chaque produit est un widget
     * `initOptions('…_pnlElementProduit', {"objContenu":{"lstElements":[{"objElement":{…}}]}})`.
     * Les suggestions d'une recherche sans résultat (widget « ZeroResultat ») sont ignorées.
     */
    fun searchResults(html: String): List<DriveHit> {
        val out = LinkedHashMap<String, DriveHit>()
        val marker = "_pnlElementProduit'"
        var from = 0
        while (true) {
            val at = html.indexOf(marker, from)
            if (at < 0) break
            from = at + marker.length
            val idStart = html.lastIndexOf('\'', at - 1)
            if (idStart >= 0 && html.substring(idStart, at).contains("ZeroResultat", ignoreCase = true)) continue
            val brace = html.indexOf('{', from)
            if (brace < 0) break
            val block = blockAt(html, brace) ?: continue
            val root = runCatching { json.parseToJsonElement(block).jsonObject }.getOrNull() ?: continue
            val elements = runCatching { root["objContenu"]!!.jsonObject["lstElements"]!!.jsonArray }.getOrNull() ?: continue
            for (e in elements) {
                val o = (e as? JsonObject)?.get("objElement") as? JsonObject ?: continue
                product(o)?.let { if (it.product.id !in out) out[it.product.id] = it }
            }
        }
        return out.values.toList()
    }

    /**
     * Produits alimentaires de la page des promotions, « nom · prix · offre » : ils sont dans la liste
     * `lstProduits` du widget `…_pnlElementProduitsPromos`, pas dans les widgets des recherches.
     */
    fun promoProducts(html: String): List<String> {
        val at = html.indexOf("_pnlElementProduitsPromos'")
        if (at < 0) return emptyList()
        val key = "\"lstProduits\":"
        val list = html.indexOf(key, at)
        if (list < 0) return emptyList()
        val block = blockAt(html, html.indexOf('[', list + key.length)) ?: return emptyList()
        val array = runCatching { json.parseToJsonElement(block).jsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val label = listOfNotNull(o.str("sLibelleLigne1"), o.str("sLibelleLigne2"))
                .joinToString(" ") { decodeHtml(it).trim() }.trim()
            if (label.isEmpty() || o.str("fProduitEpuise") == "true" || !isCookable(label)) return@mapNotNull null
            val price = o.num("nrPVUnitaireTTC")?.takeIf { it > 0 }?.let { "%.2f €".format(java.util.Locale.FRANCE, it) }
            val offer = (o["objBrii"] as? JsonObject)?.str("sLibelle1")
                ?.let { decodeHtml(it).substringBefore(", profitez").replace(" (le moins cher des 2)", "").trim() }
            listOfNotNull(label, price, offer).joinToString(" · ")
        }.distinct()
    }

    /** Mots des aliments qu'on cuisine, et ceux qui écartent un article (la page des promos mêle tous les rayons). */
    private val cookWords = (
        "poulet dinde boeuf veau porc agneau canard steak saucisse jambon lardon saumon cabillaud colin lieu thon sardine " +
            "maquereau crevette poisson oeuf tofu riz pates spaghetti penne coquillette tagliatelle nouille gnocchi semoule " +
            "quinoa lentille haricot pois mais pomme pain tortilla wrap pate creme lait yaourt fromage emmental comte " +
            "mozzarella camembert feta parmesan chevre beurre carotte courgette poireau brocoli chou epinard champignon " +
            "oignon tomate poivron aubergine courge butternut endive navet salade legume poelee poire banane clementine " +
            "orange kiwi citron compote coulis huile"
        ).split(' ').toSet()

    private val skipWords = (
        "chat chien chaton chiot litiere shampooing douche savon lessive corporel bebe couche chocolat chocolate " +
            "chocolatee biscuit bonbon " +
            "confiserie glace sorbet dessert gateau coffret biere vin soda sirop jus " +
            "sucette guimauve caramel praline nougat truffe rocher bouchee chewing tartiner confiture cookie gaufre " +
            "madeleine brioche viennoiserie croissant barre chips aperitif champagne whisky rhum vodka liqueur cidre " +
            "cola boisson nectar"
        ).split(' ').toSet()

    fun isCookable(label: String): Boolean {
        val words = java.text.Normalizer.normalize(label.lowercase().replace("œ", "oe"), java.text.Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .map { if (it.isLetter()) it else ' ' }.joinToString("")
            .split(' ').filter { it.isNotEmpty() }
        fun inSet(w: String, set: Set<String>) = w in set || w.removeSuffix("s") in set || w.removeSuffix("x") in set
        return words.any { inSet(it, cookWords) } && words.none { inSet(it, skipWords) }
    }

    /**
     * Résumé d'une page de recherche dont aucun produit n'a été lu, à copier pour corriger la lecture. Seuls le
     * titre, les repères de la page et un extrait autour du premier produit sont gardés (ni compte, ni panier).
     */
    fun describeSearchPage(url: String, status: Int, html: String): String {
        fun count(key: String) = html.split(key).size - 1
        val title = html.substringAfter("<title>", "").substringBefore("</title>").trim().take(120)
        val widgets = html.split("initOptions('").drop(1)
            .map { it.substringBefore('\'').substringAfterLast("_pnl") }
            .distinct().take(30)
        val at = html.indexOf("sLibelleLigne1")
        return buildString {
            appendLine("Adresse : $url")
            appendLine("Code $status, ${html.length} caractères, titre « ${decodeHtml(title)} »")
            listOf("_pnlElementProduit", "iIdProduit", "sLibelleLigne1", "lstElements", "initOptions(", "captcha-delivery")
                .forEach { appendLine("$it : ${count(it)}") }
            appendLine("Widgets : ${widgets.joinToString()}")
            if (at >= 0) appendLine("Extrait : " + html.substring(maxOf(0, at - 600), minOf(html.length, at + 900)))
        }
    }

    /** Panier présent dans chaque page du magasin : id produit → quantité. */
    fun cart(html: String): Map<String, Int> {
        val key = "\"lstProduitsLight\":"
        val at = html.indexOf(key)
        if (at < 0) return emptyMap()
        val bracket = html.indexOf('[', at + key.length)
        val block = blockAt(html, bracket) ?: return emptyMap()
        val arr = runCatching { json.parseToJsonElement(block).jsonArray }.getOrNull() ?: return emptyMap()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.str("iIdProduit") ?: return@mapNotNull null
            id to (o.num("iQtePanier") ?: o.num("iQuantitePanier") ?: 0.0).toInt()
        }.toMap()
    }

    /** Quantité du produit dans le panier d'après la réponse de l'ajout (événement « Produit<id> »), null si absente. */
    fun quantityAfterAdd(response: String, productId: String): Int? {
        val root = runCatching { json.parseToJsonElement(response) }.getOrNull() ?: return null
        var found: Int? = null
        fun visit(e: JsonElement) {
            when (e) {
                is JsonObject -> {
                    val unique = e.str("sIdUnique")
                    val id = e.str("iIdProduit")
                    if ((unique == "Produit$productId" || id == productId) && e["iQuantitePanier"] != null) {
                        found = e.num("iQuantitePanier")?.toInt()
                    }
                    e.values.forEach { visit(it) }
                }
                is JsonArray -> e.forEach { visit(it) }
                else -> Unit
            }
        }
        visit(root)
        return found
    }

    /**
     * Nombre d'articles à mettre au panier : poids à acheter ÷ contenance (ou unités ÷ unités du paquet),
     * arrondi au-dessus avec 5 % de tolérance ; 1 si la contenance est inconnue ; 12 au plus.
     */
    fun quantity(buyGrams: Double, units: Int?, p: DriveProduct): Int {
        val n = when {
            p.contentUnits != null && p.contentUnits > 0 && units != null -> ceil(units * 0.95 / p.contentUnits)
            p.contentGrams != null && p.contentGrams > 0 -> ceil(buyGrams * 0.95 / p.contentGrams)
            else -> 1.0
        }
        return n.toInt().coerceIn(1, 12)
    }

    /** Recherche proposée pour un aliment : son nom en rayon sans les précisions entre parenthèses. */
    fun defaultQuery(shopName: String): String = shopName.substringBefore(" (").trim()
}
