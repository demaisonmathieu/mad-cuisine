package com.mathieu.madcuisine

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mathieu.madcuisine.data.HouseholdSettings
import com.mathieu.madcuisine.data.HouseholdState
import com.mathieu.madcuisine.data.HouseholdStore
import com.mathieu.madcuisine.data.LocalPrefs
import com.mathieu.madcuisine.data.MealPlan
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
    }

    /** Petit appel pour vérifier la clé et le modèle : null si tout va bien, sinon le message d'erreur. */
    suspend fun testAi(key: String, model: String): String? = runCatching {
        com.mathieu.madcuisine.ai.AnthropicClient.complete(key, model.trim().ifEmpty { LocalPrefs.DEFAULT_MODEL }, "Réponds juste OK.", maxTokens = 16)
    }.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }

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
