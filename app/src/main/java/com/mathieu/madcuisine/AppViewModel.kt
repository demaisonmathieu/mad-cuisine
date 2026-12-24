package com.mathieu.madcuisine

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mathieu.madcuisine.ai.AnthropicClient
import com.mathieu.madcuisine.ai.HouseholdAi
import com.mathieu.madcuisine.data.Food
import com.mathieu.madcuisine.data.FoodEstimator
import com.mathieu.madcuisine.data.FoodPhoto
import com.mathieu.madcuisine.data.HouseholdSettings
import com.mathieu.madcuisine.data.HouseholdState
import com.mathieu.madcuisine.data.HouseholdStore
import com.mathieu.madcuisine.data.LocalPrefs
import com.mathieu.madcuisine.data.MealPlan
import com.mathieu.madcuisine.data.MealPlanStore
import com.mathieu.madcuisine.data.Member
import com.mathieu.madcuisine.data.Recipe
import com.mathieu.madcuisine.data.RecipeBook
import com.mathieu.madcuisine.data.RecipeCatalog
import com.mathieu.madcuisine.data.WeekPlan
import com.mathieu.madcuisine.planner.Candidate
import com.mathieu.madcuisine.planner.PlanContext
import com.mathieu.madcuisine.planner.WeekPlanner
import com.mathieu.madcuisine.update.UpdateState
import com.mathieu.madcuisine.update.Updater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val store = HouseholdStore(app)
    val state: StateFlow<HouseholdState> = store.state
    val prefs = LocalPrefs(app)

    /** Clé Anthropic et modèle, gardés sur ce téléphone seulement (jamais partagés avec le foyer). */
    fun saveAi(key: String, model: String) {
        prefs.apiKey = key
        prefs.model = model
        aiKey.value = prefs.apiKey
    }

    /** Clé d'API observable (le journal alimentaire adapte ses boutons selon sa présence). */
    val aiKey = MutableStateFlow(prefs.apiKey)

    fun setAiKey(key: String) = saveAi(key, prefs.model)

    /** Petit appel pour vérifier la clé et le modèle : null si tout va bien, sinon le message d'erreur. */
    suspend fun testAi(key: String, model: String): String? = runCatching {
        com.mathieu.madcuisine.ai.AnthropicClient.complete(key, model.trim().ifEmpty { LocalPrefs.DEFAULT_MODEL }, "Réponds juste OK.", maxTokens = 16)
    }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }

    // --- Journal alimentaire ---

    init {
        MealPlanStore.init(app)
    }

    /**
     * Calories et macros d'un aliment décrit en texte libre : l'IA si une clé est configurée (plats composés),
     * sinon ou en cas d'échec, le catalogue d'aliments.
     */
    suspend fun estimateFood(text: String, foods: Collection<Food>): FoodEstimator.Estimate? {
        if (hasAi) {
            runCatching { AnthropicClient.complete(prefs.apiKey, prefs.model, FoodEstimator.prompt(text), maxTokens = 300) }
                .getOrNull()?.let(FoodEstimator::parse)?.let { return it }
        }
        return FoodEstimator.local(text, foods)
    }

    /** Aliments d'un repas en photo (JPEG en base64) : erreur si pas de clé, échec de l'API ou réponse illisible. */
    suspend fun analyzeFoodPhoto(jpegBase64: String, foods: Collection<Food>): Result<List<FoodPhoto.Item>> {
        if (!hasAi) return Result.failure(IllegalStateException("Configure une clé API Anthropic dans Foyer › IA"))
        return runCatching {
            val reply = AnthropicClient.completeWithImage(prefs.apiKey, prefs.model, FoodPhoto.prompt(foods), jpegBase64)
            FoodPhoto.parse(reply, foods) ?: error("Réponse de l'IA illisible, réessaie")
        }
    }

    /** Repas ou journée dictés : l'IA si une clé est configurée, sinon (ou si elle échoue) lecture hors ligne d'après le catalogue. */
    suspend fun analyzeMealText(text: String, foods: Collection<Food>): FoodPhoto.Dictation {
        if (hasAi) {
            runCatching { AnthropicClient.complete(prefs.apiKey, prefs.model, FoodPhoto.textPrompt(text, foods), maxTokens = 4000) }
                .getOrNull()?.let { FoodPhoto.parse(it, foods) }
                ?.let { return FoodPhoto.Dictation(it, emptyList()) }
        }
        return FoodPhoto.parseDictation(text, foods)
    }

    // --- IA ---

    val hasAi: Boolean get() = prefs.apiKey.isNotBlank()

    /** Génération de la semaine par l'IA en cours : texte d'avancement, null sinon. */
    val aiBusy = MutableStateFlow<String?>(null)

    /** Bilan de la dernière génération IA (commentaire, remarques) ou erreur. */
    val aiReport = MutableStateFlow<String?>(null)

    /**
     * Semaine proposée par l'IA : ses choix de recettes (et ses nouvelles recettes, gardées en recettes perso)
     * passent par le planificateur, qui vérifie convives, équipement et temps, et calcule restes, batch et portions.
     */
    fun generateWeekAi(wish: String) {
        if (aiBusy.value != null) return
        val monday = _monday.value
        viewModelScope.launch {
            aiBusy.value = "L'IA prépare la semaine…"
            aiReport.value = null
            try {
                val ctx = context(seed = System.nanoTime())
                val w = week(monday = monday)
                val reply = AnthropicClient.complete(prefs.apiKey, prefs.model, HouseholdAi.weekPrompt(ctx, w, wish))
                val result = HouseholdAi.parseWeek(reply, ctx)
                if (result.picks.isEmpty()) error(result.warnings.firstOrNull() ?: "L'IA n'a proposé aucun repas")
                result.newRecipes.forEach { saveRecipe(it) }
                val ctx2 = context(seed = ctx.seed)
                val planned = WeekPlanner.plan(ctx2, week(monday = monday), result.picks)
                store.putWeek(planned)
                // Les déjeuners servis en restes ne comptent pas comme des refus
                val refused = result.picks.count { (slot, id) ->
                    val m = planned.meals.firstOrNull { it.slot == slot }
                    m != null && !m.isLeftover && !m.locked && m.recipeId != id
                }
                aiReport.value = buildString {
                    result.comment?.let { appendLine(it) }
                    if (result.newRecipes.isNotEmpty()) appendLine("Nouvelles recettes : " + result.newRecipes.joinToString(", ") { it.name } + " (dans tes recettes).")
                    if (refused > 0) appendLine("$refused choix de l'IA ne convenaient pas (convives, équipement ou restes) et ont été remplacés par le planificateur.")
                    result.warnings.take(5).forEach { appendLine("• $it") }
                }.trim().ifEmpty { "Semaine générée par l'IA." }
            } catch (e: Exception) {
                aiReport.value = "Échec de l'IA : ${e.message ?: e.javaClass.simpleName}"
            } finally {
                aiBusy.value = null
            }
        }
    }

    /** Nouvelle recette (ou [base] adaptée) selon la demande ; rien n'est enregistré avant validation. */
    suspend fun aiRecipe(request: String, base: Recipe?): HouseholdAi.RecipeResult = try {
        val ctx = context()
        val reply = AnthropicClient.complete(prefs.apiKey, prefs.model, HouseholdAi.recipePrompt(ctx, request, base), maxTokens = 4000)
        HouseholdAi.parseRecipe(reply, ctx)
    } catch (e: Exception) {
        HouseholdAi.RecipeResult(null, listOf("Échec de l'IA : ${e.message ?: e.javaClass.simpleName}"))
    }

    // --- Stock et promos ---

    fun setStock(text: String) = store.update { it.copy(stock = text) }

    /** Ajoute les produits relevés sur le drive ; un relevé de plus d'une semaine est d'abord effacé. */
    fun addPromos(labels: List<String>) = store.update { s ->
        val today = LocalDate.now().toEpochDay()
        val old = if (today - s.promosDay > 6) emptyList() else s.promos
        s.copy(promos = (old + labels).distinct().takeLast(150), promosDay = today)
    }

    fun clearPromos() = store.update { it.copy(promos = emptyList(), promosDay = 0) }

    suspend fun aiPantryRecipes(useStock: Boolean, usePromos: Boolean): HouseholdAi.RecipesResult = try {
        val ctx = context()
        val s = state.value
        val prompt = HouseholdAi.pantryPrompt(
            ctx,
            if (useStock) s.stock else "",
            if (usePromos) s.promos else emptyList(),
            LocalDate.now().monthValue,
        )
        HouseholdAi.parseRecipes(AnthropicClient.complete(prefs.apiKey, prefs.model, prompt, maxTokens = 8000), ctx)
    } catch (e: Exception) {
        HouseholdAi.RecipesResult(emptyList(), listOf("Échec de l'IA : ${e.message ?: e.javaClass.simpleName}"))
    }

    /** Recettes intégrées (assets). */
    val builtIn: RecipeBook = RecipeCatalog.parse(app.assets.open("recipes.json").bufferedReader().use { it.readText() })

    fun book(s: HouseholdState = state.value): RecipeBook = RecipeCatalog.merge(builtIn, s.customRecipes)

    private val _monday = MutableStateFlow(thisMonday())
    /** Lundi de la semaine affichée (epochDay). */
    val monday: StateFlow<Long> = _monday

    fun thisMonday(): Long = MealPlan.weekStart(LocalDate.now().toEpochDay())

    fun shiftWeek(delta: Int) {
        _monday.value += 7L * delta
    }

    fun context(s: HouseholdState = state.value, seed: Long = 0): PlanContext {
        val recent = s.weeks.filter { it.monday < _monday.value }.take(2)
            .flatMap { w -> w.meals.mapNotNull { it.recipeId } }.toSet()
        return PlanContext(s.members, book(s), s.settings, recent, seed)
    }

    fun week(s: HouseholdState = state.value, monday: Long = _monday.value): WeekPlan =
        s.weeks.firstOrNull { it.monday == monday } ?: WeekPlan(monday)

    // --- Semaine ---

    fun generateWeek() {
        val w = week()
        store.putWeek(WeekPlanner.plan(context(seed = System.nanoTime()), w))
    }

    fun clearWeek() {
        val w = week()
        store.putWeek(w.copy(meals = w.meals.filter { it.locked }, batch = null, batchDone = emptyList()))
    }

    fun alternatives(slot: Int): List<Candidate> = WeekPlanner.alternatives(context(), week(), slot, 8)

    fun replaceMeal(slot: Int, recipeId: String?) {
        store.putWeek(WeekPlanner.replace(context(), week(), slot, recipeId))
    }

    fun toggleLock(slot: Int) {
        val w = week()
        store.putWeek(w.copy(meals = w.meals.map { if (it.slot == slot) it.copy(locked = !it.locked) else it }))
    }

    /** Présence d'un membre à un repas de la semaine affichée. */
    fun setPresent(memberId: String, slot: Int, present: Boolean) {
        val m = state.value.members.firstOrNull { it.id == memberId } ?: return
        val key = "$memberId:$slot"
        val w = week()
        val byDefault = m.presence.getOrElse(slot) { true }
        val next = w.copy(
            absences = if (!present && byDefault) (w.absences + key).distinct() else w.absences - key,
            extras = if (present && !byDefault) (w.extras + key).distinct() else w.extras - key,
        )
        store.putWeek(WeekPlanner.refreshAttendees(context(), next))
    }

    fun toggleChecked(foodId: String) {
        val w = week()
        store.putWeek(w.copy(checked = if (foodId in w.checked) w.checked - foodId else w.checked + foodId))
    }

    fun toggleBatchDone(baseId: String) {
        val w = week()
        store.putWeek(w.copy(batchDone = if (baseId in w.batchDone) w.batchDone - baseId else w.batchDone + baseId))
    }

    // --- Foyer ---

    fun newMemberId(): String = UUID.randomUUID().toString().take(8)

    fun saveMember(m: Member) = store.update { s ->
        val exists = s.members.any { it.id == m.id }
        s.copy(members = if (exists) s.members.map { if (it.id == m.id) m else it } else s.members + m)
    }

    fun deleteMember(id: String) = store.update { s ->
        s.copy(
            members = s.members.filter { it.id != id },
            weeks = s.weeks.map { w ->
                w.copy(meals = w.meals.map { it.copy(attendees = it.attendees - id, leftoverFor = it.leftoverFor - id) })
            },
        )
    }

    fun toggleFavorite(memberId: String, recipeId: String) = store.update { s ->
        s.copy(members = s.members.map { m ->
            if (m.id != memberId) m
            else m.copy(favoriteRecipes = if (recipeId in m.favoriteRecipes) m.favoriteRecipes - recipeId else m.favoriteRecipes + recipeId)
        })
    }

    fun updateSettings(transform: (HouseholdSettings) -> HouseholdSettings) = store.update { it.copy(settings = transform(it.settings)) }

    fun saveRecipe(r: Recipe) = store.update { s ->
        val mine = r.copy(custom = true)
        s.copy(customRecipes = s.customRecipes.filter { it.id != mine.id } + mine)
    }

    fun deleteRecipe(id: String) = store.update { s -> s.copy(customRecipes = s.customRecipes.filter { it.id != id }) }

    // --- Leclerc Drive ---

    fun saveDriveStore(base: String) = store.update { it.copy(driveStore = base) }

    fun saveDriveProduct(foodId: String, p: com.mathieu.madcuisine.data.DriveProduct) =
        store.update { it.copy(driveProducts = it.driveProducts + (foodId to p)) }

    fun forgetDriveProduct(foodId: String) = store.update { it.copy(driveProducts = it.driveProducts - foodId) }

    // --- Mise à jour ---

    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update

    fun checkForUpdate() {
        if (_update.value is UpdateState.Checking || _update.value is UpdateState.Downloading) return
        _update.value = UpdateState.Checking
        viewModelScope.launch {
            _update.value = runCatching { Updater.check() }.fold(
                onSuccess = { info -> if (info != null) UpdateState.Available(info) else UpdateState.UpToDate },
                onFailure = { UpdateState.Error(it.message ?: "Vérification impossible") },
            )
        }
    }

    fun downloadAndInstall() {
        val app = getApplication<Application>()
        val info = when (val st = _update.value) {
            is UpdateState.Available -> st.info
            is UpdateState.ReadyToInstall -> {
                installUpdate(st.file)
                return
            }
            else -> return
        }
        _update.value = UpdateState.Downloading(info, 0f)
        viewModelScope.launch {
            runCatching {
                Updater.download(app, info) { p -> _update.value = UpdateState.Downloading(info, p) }
            }.onSuccess { file ->
                _update.value = UpdateState.ReadyToInstall(info, file)
                installUpdate(file)
            }.onFailure {
                _update.value = UpdateState.Error(it.message ?: "Téléchargement impossible")
            }
        }
    }

    private fun installUpdate(file: java.io.File) {
        val app = getApplication<Application>()
        if (!Updater.canInstall(app)) Updater.openInstallPermissionSettings(app) else Updater.install(app, file)
    }
}
