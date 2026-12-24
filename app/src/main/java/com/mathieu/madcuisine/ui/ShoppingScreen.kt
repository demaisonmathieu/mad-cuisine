package com.mathieu.madcuisine.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mathieu.madcuisine.AppViewModel
import com.mathieu.madcuisine.drive.Leclerc
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.planner.Shopping
import java.time.LocalDate

/** Liste de courses de la semaine, par rayon ; les cases cochées sont partagées avec le foyer. */
@Composable
fun ShoppingScreen(vm: AppViewModel, openDrive: () -> Unit, openPromos: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val monday by vm.monday.collectAsStateWithLifecycle()
    val week = vm.week(s, monday)
    val ctx = remember(s, monday) { vm.context(s) }
    val todayIndex = (LocalDate.now().toEpochDay() - monday).toInt()
    var fromToday by remember(monday) { mutableStateOf(false) }
    val from = if (fromToday && todayIndex in 1..6) todayIndex else 0
    val items = remember(s, monday, from) { Shopping.list(ctx, week, from) }
    val staples = remember(s, monday) { Shopping.staples(ctx, week) }
    val context = LocalContext.current
    val storeBase = Leclerc.store(s.driveStore)?.base
    fun listText() = MealPlan.shoppingText("Courses · ${Fmt.week(monday)}", items.filter { it.food.id !in week.checked })
    fun share() = context.startActivity(
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, listText()), "Envoyer la liste"),
    )
    fun copy() {
        (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Courses", listText()))
        Toast.makeText(context, "Liste copiée", Toast.LENGTH_SHORT).show()
    }
    /** Ouvre la recherche du drive dans le navigateur du téléphone, où l'utilisateur est déjà connecté. */
    fun searchInBrowser(query: String) {
        val base = storeBase ?: return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Leclerc.searchUrl(base, query)))) }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            ScreenHeader("Courses", eyebrow = Fmt.week(monday)) {
                IconButton(enabled = items.isNotEmpty(), onClick = { copy() }) { Icon(Icons.Filled.ContentCopy, "Copier") }
                IconButton(enabled = items.isNotEmpty(), onClick = { share() }) { Icon(Icons.Filled.Share, "Partager") }
            }
        }
        if (items.isEmpty()) {
            item { Text("La liste se remplit quand le menu de la semaine est prêt.", color = Night.Muted) }
        } else {
            item {
                Button(onClick = { share() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Share, null)
                    Text("  Envoyer la liste (Keep, Bring!, messages…)")
                }
            }
            item {
                OutlinedButton(onClick = openPromos, modifier = Modifier.fillMaxWidth()) { Text("Promos Leclerc") }
            }
            item {
                OutlinedButton(onClick = openDrive, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.LocalGroceryStore, null)
                    Text("  Remplir mon panier Leclerc Drive")
                }
            }
            if (todayIndex in 1..6) item {
                FilterChip(selected = fromToday, onClick = { fromToday = !fromToday }, label = { Text("À partir d'aujourd'hui seulement") })
            }
            item {
                val left = items.count { it.food.id !in week.checked }
                Text("$left article${if (left > 1) "s" else ""} à prendre sur ${items.size}", color = Night.Soft)
            }
            items.groupBy { it.food.category }.forEach { (cat, list) ->
                item(key = cat.name) {
                    NightCard {
                        Eyebrow(cat.label)
                        list.forEach { entry ->
                            val done = entry.food.id in week.checked
                            Row(
                                Modifier.fillMaxWidth().clickable { vm.toggleChecked(entry.food.id) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = done, onCheckedChange = { _ -> vm.toggleChecked(entry.food.id) })
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        entry.shopName,
                                        textDecoration = if (done) TextDecoration.LineThrough else null,
                                        color = if (done) Night.Muted else Night.Text,
                                    )
                                    Text(
                                        entry.label + if (entry.uses > 1) " · ${entry.uses} repas" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Night.Muted,
                                    )
                                }
                                if (storeBase != null) {
                                    IconButton(onClick = { searchInBrowser(Leclerc.defaultQuery(entry.shopName)) }) {
                                        Icon(Icons.Filled.Search, "Chercher sur Leclerc Drive")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (storeBase == null) item {
                Text(
                    "Ouvre une fois le Leclerc Drive dans l'appli pour retenir ton magasin : une loupe apparaîtra alors sur chaque article pour le chercher dans ton navigateur.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Night.Muted,
                )
            }
            if (staples.isNotEmpty()) item {
                NightCard {
                    Eyebrow("Au placard (à vérifier)")
                    Text(staples.joinToString(", ") { it.name }, color = Night.Soft)
                }
            }
        }
    }
}
