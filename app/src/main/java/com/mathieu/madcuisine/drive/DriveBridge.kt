package com.mathieu.madcuisine.drive

import android.webkit.JavascriptInterface
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Réponse d'une requête faite depuis la page : code HTTP (-1 si la requête n'a pas abouti) et texte. */
data class DriveResponse(val status: Int, val body: String) {
    val ok: Boolean get() = status in 200..299
}

/**
 * Requêtes envoyées **depuis la page du drive** (fetch avec les cookies de la session de l'utilisateur),
 * résultat renvoyé à l'appli par l'interface JavaScript `MadDrive`.
 */
class DriveBridge {
    private var web: WebView? = null
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<DriveResponse>>()
    private val next = AtomicInteger()

    fun attach(view: WebView) {
        web = view
        view.addJavascriptInterface(this, "MadDrive")
    }

    fun detach() {
        web = null
        pending.values.forEach { it.complete(DriveResponse(-1, "Page fermée")) }
        pending.clear()
    }

    @JavascriptInterface
    fun onResult(id: Int, status: Int, body: String?) {
        pending.remove(id)?.complete(DriveResponse(status, body ?: ""))
    }

    /** GET (ou POST si [formBody]) vers [url], même origine que la page affichée. */
    suspend fun fetch(url: String, formBody: String? = null, timeoutMs: Long = 30_000): DriveResponse {
        val id = next.incrementAndGet()
        val deferred = CompletableDeferred<DriveResponse>()
        pending[id] = deferred
        val u = JsonPrimitive(url).toString()
        val b = formBody?.let { JsonPrimitive(it).toString() } ?: "null"
        val js = """
            (function(){
              var o = {credentials: 'include'};
              var b = $b;
              if (b !== null) {
                o.method = 'POST';
                o.headers = {'X-Requested-With': 'XMLHttpRequest', 'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8'};
                o.body = b;
              }
              fetch($u, o).then(function(r){
                return r.text().then(function(t){ MadDrive.onResult($id, r.status, t); });
              }).catch(function(e){ MadDrive.onResult($id, -1, String(e)); });
            })();
        """.trimIndent()
        val view = web
        if (view == null) {
            pending.remove(id)
            return DriveResponse(-1, "Site non affiché")
        }
        withContext(Dispatchers.Main) { view.evaluateJavascript(js, null) }
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: run {
            pending.remove(id)
            DriveResponse(-1, "Pas de réponse du site")
        }
    }
}
