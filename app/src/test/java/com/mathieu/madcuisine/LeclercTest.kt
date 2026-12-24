package com.mathieu.madcuisine

import com.mathieu.madcuisine.data.DriveProduct
import com.mathieu.madcuisine.drive.Leclerc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class LeclercTest {

    private val base = "https://fd9-courses.leclercdrive.fr/magasin-053701-053701-La-Ville-aux-Dames/"

    @Test
    fun storeIsReadFromTheUrl() {
        val s = Leclerc.store(base + "recherche.aspx?TexteRecherche=lait")!!
        assertEquals(base, s.base)
        assertEquals("053701", s.pointId)
        assertEquals("https://fd9-courses.leclercdrive.fr", s.origin)
        assertNull(Leclerc.store("https://www.leclercdrive.fr/"))
        // Accueil du magasin, tel que le site y mène après le choix du drive
        val home = Leclerc.store("https://fd2-courses.leclercdrive.fr/magasin-073701-073701-la-riche.aspx?RedirectByUAFromMobile=1")!!
        assertEquals("https://fd2-courses.leclercdrive.fr/magasin-073701-073701-la-riche/", home.base)
        assertEquals("073701", home.pointId)
        assertEquals("073701", Leclerc.store("https://fd2-courses.leclercdrive.fr/magasin-073701-073701-La-Riche/rayon-327594-Chocolats.aspx")!!.pointId)
        assertEquals(base + "recherche.aspx?TexteRecherche=lait+demi-%C3%A9cr%C3%A9m%C3%A9", Leclerc.searchUrl(base, " lait demi-écrémé "))
    }

    @Test
    fun storeFromPastedText() {
        val base = "https://fd2-courses.leclercdrive.fr/magasin-073701-073701-la-riche/"
        assertEquals(base, Leclerc.storeIn("https://fd2-courses.leclercdrive.fr/magasin-073701-073701-la-riche.aspx?RedirectByUAFromMobile=1")?.base)
        assertEquals(base, Leclerc.storeIn("Mon drive : fd2-courses.leclercdrive.fr/magasin-073701-073701-la-riche.aspx merci")?.base)
        assertEquals(base, Leclerc.storeIn("http://fd2-courses.leclercdrive.fr/magasin-073701-073701-la-riche")?.base)
        assertEquals("073701", Leclerc.storeIn("https://fd2-courses.leclercdrive.fr/magasin-073701-073701-La-Riche/rayon-1-Lait.aspx")?.pointId)
        // Site mobile, tel que Chrome le donne sur un téléphone
        val mobile = Leclerc.storeIn("https://m-courses.leclercdrive.fr/magasin-028711-028711-limoges---nord")!!
        assertEquals("https://m-courses.leclercdrive.fr/magasin-028711-028711-limoges---nord/", mobile.base)
        assertEquals("028711", mobile.pointId)
        assertEquals("https://m-courses.leclercdrive.fr", mobile.origin)
        assertEquals("https://fd14-courses.leclercdrive.fr/magasin-028711-028711-x/", Leclerc.storeIn("https://fd14-courses.leclercdrive.fr/magasin-028711-028711-x.aspx")?.base)
        assertNull(Leclerc.storeIn("https://www.leclercdrive.fr/"))
        assertNull(Leclerc.storeIn(""))
    }

    private fun widget(id: String, vararg products: String) =
        "Utilitaires.widget.initOptions('$id" + "_pnlElementProduit', {\"objContenu\":{\"lstElements\":[" +
            products.joinToString(",") { "{\"objElement\":$it}" } + "]}});"

    private val milkJson =
        """{"iIdProduit":"2612","sLibelleLigne1":"Lait demi-écrémé","sLibelleLigne2":"Marque Repère, 6 x 1 L",""" +
            """"sPrixUnitaire":"5,34 €","nrContenanceTotale":6,"sUniteMesureTotale":"L","iQuantitePanier":2,"note":"a } in { text"}"""
    private val eggsJson =
        """{"iIdProduit":3001,"sLibelleLigne1":"Oeufs frais De Nos R&#233;gions ","sLibelleLigne2":"Plein Air - x12","sPrixUnitaire":"2,92 €",""" +
            """"sPrixPromo":"0,00 €","nrContenanceTotale":12,"sUniteMesureTotale":"p"}"""
    private val suggestionJson = """{"iIdProduit":"999","sLibelleLigne1":"Suggestion"}"""
    private val cartJson =
        """var x = {"fClientConnecte":true,"lstProduitsLight":[{"iIdProduit":"2612","iQtePanier":2,"rTotalAPayer":3.1},""" +
            """{"iIdProduit":"77","iQtePanier":1}]};"""

    private val page = "<html><script>\n" + cartJson + "\n" +
        widget("ctl00_main_ucResultats_1", milkJson) + "\n" +
        widget("ctl00_main_ucResultats_2", eggsJson) + "\n" +
        widget("ctl00_main_ucZeroResultat_3", suggestionJson) + "\n</script></html>"

    @Test
    fun searchResultsComeFromProductWidgetsOnly() {
        val hits = Leclerc.searchResults(page)
        assertEquals(listOf("2612", "3001"), hits.map { it.product.id })
        val milk = hits[0]
        assertEquals("Lait demi-écrémé Marque Repère, 6 x 1 L", milk.product.label)
        assertEquals("5,34 €", milk.product.price)
        assertEquals(6000.0, milk.product.contentGrams!!, 0.01)
        assertEquals(2, milk.inCart)
        assertEquals(12, hits[1].product.contentUnits)
        assertEquals("Oeufs frais De Nos Régions Plein Air - x12", hits[1].product.label)
        assertEquals("2,92 €", hits[1].product.price)
        assertEquals("Tom & Jerry's", Leclerc.decodeHtml("Tom &amp; Jerry&#39;s"))
    }

    @Test
    fun cartAndLoginAreReadFromAnyPage() {
        assertEquals(mapOf("2612" to 2, "77" to 1), Leclerc.cart(page))
        assertTrue(Leclerc.isConnected(page))
        assertFalse(Leclerc.isConnected("<html></html>"))
        assertEquals(emptyMap<String, Int>(), Leclerc.cart("<html></html>"))
    }

    @Test
    fun addRequestAndResponse() {
        val body = Leclerc.addBody("2612", 3, "053701", "lait")
        assertTrue(body.startsWith("d="))
        val json = URLDecoder.decode(body.removePrefix("d="), "UTF-8")
        assertTrue(json.contains("\"eTypeAction\":1"))
        assertTrue(json.contains("\"iIdProduit\":\"2612\""))
        assertTrue(json.contains("\"iQuantite\":3"))
        assertTrue(json.contains("\"sNoPointLivraison\":\"053701\""))
        val response = """[{"sIdUnique":"Panier053701","eTypeEvenement":1,"iQuantitePanier":5},
            {"sIdUnique":"Produit2612","eTypeEvenement":101,"iQuantitePanier":3}]"""
        assertEquals(3, Leclerc.quantityAfterAdd(response, "2612"))
        assertNull(Leclerc.quantityAfterAdd(response, "1"))
        assertNull(Leclerc.quantityAfterAdd("<html>", "2612"))
    }

    @Test
    fun quantitiesFromWhatTheMenuNeeds() {
        val rice = DriveProduct("1", "Riz basmati 1 kg", contentGrams = 1000.0)
        assertEquals(1, Leclerc.quantity(960.0, null, rice)) // 5 % de tolérance
        assertEquals(2, Leclerc.quantity(1200.0, null, rice))
        val eggs = DriveProduct("2", "Œufs x12", contentUnits = 12)
        assertEquals(2, Leclerc.quantity(900.0, 14, eggs))
        assertEquals(1, Leclerc.quantity(500.0, null, DriveProduct("3", "Inconnu")))
        assertEquals(12, Leclerc.quantity(99_000.0, null, rice))
        assertEquals(1500.0, Leclerc.content(1.5, "kg").first!!, 0.01)
        assertEquals(250.0, Leclerc.content(25.0, "cl").first!!, 0.01)
        assertEquals("Tomates concassées", Leclerc.defaultQuery("Tomates concassées (conserve)"))
    }

    @Test
    fun promoPageKeepsCookableProducts() {
        val html = """x.initOptions('ctl00_main_pnlElementProduitsPromos',{"objContenu":{"objFiltres":{"lstProduits":[
            {"sLibelleLigne1":"Filet de poulet","sLibelleLigne2":"x4","nrPVUnitaireTTC":6.5,"fProduitEpuise":false,
             "objBrii":{"sLibelle1":"Le 2&#232;me est &#224; -59% (le moins cher des 2), profitez-en !"}},
            {"sLibelleLigne1":"Coffret prestige Lindt Lindor","sLibelleLigne2":"247g","nrPVUnitaireTTC":13.97},
            {"sLibelleLigne1":"Croquettes au poulet pour chat","nrPVUnitaireTTC":3.0},
            {"sLibelleLigne1":"Bonbons au caramel et lait","nrPVUnitaireTTC":2.0},
            {"sLibelleLigne1":"Barres chocolatées au lait","nrPVUnitaireTTC":2.5},
            {"sLibelleLigne1":"Carottes","fProduitEpuise":true}]}}});"""
        assertEquals(listOf("Filet de poulet x4 · 6,50 € · Le 2ème est à -59%"), Leclerc.promoProducts(html))
    }
}
