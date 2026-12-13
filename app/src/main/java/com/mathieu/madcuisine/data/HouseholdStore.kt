package com.mathieu.madcuisine.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Données du foyer sur le téléphone (`household.json`), sauvegardées à chaque modification.
 * Toutes les écritures passent par [update] : la synchro du foyer viendra s'y brancher.
 */
class HouseholdStore(context: Context) {

    private val file = File(context.filesDir, "household.json")
    private val _state = MutableStateFlow(load())
    val state: StateFlow<HouseholdState> = _state

    private fun load(): HouseholdState = runCatching {
        if (file.exists()) RecipeCatalog.json.decodeFromString(HouseholdState.serializer(), file.readText()) else HouseholdState()
    }.getOrDefault(HouseholdState())

    @Synchronized
    fun update(transform: (HouseholdState) -> HouseholdState) {
        val next = transform(_state.value)
        if (next == _state.value) return
        _state.value = next
        val tmp = File(file.parentFile, "household.json.tmp")
        tmp.writeText(RecipeCatalog.json.encodeToString(HouseholdState.serializer(), next))
        tmp.renameTo(file)
    }

    /** Semaine du lundi [monday] (vide si pas encore planifiée). */
    fun week(monday: Long): WeekPlan = _state.value.weeks.firstOrNull { it.monday == monday } ?: WeekPlan(monday)

    /** Remplace la semaine ; on garde 12 semaines d'historique. */
    fun putWeek(week: WeekPlan) = update { s ->
        val others = s.weeks.filter { it.monday != week.monday }
        s.copy(weeks = (others + week).sortedByDescending { it.monday }.take(12))
    }
}

/** Réglages propres à ce téléphone (jamais partagés) : clé et modèle de l'IA. */
class LocalPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("local", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString("anthropic_key", "") ?: ""
        set(v) = prefs.edit().putString("anthropic_key", v.trim()).apply()

    var model: String
        get() = prefs.getString("anthropic_model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) = prefs.edit().putString("anthropic_model", v.trim().ifEmpty { DEFAULT_MODEL }).apply()

    companion object {
        const val DEFAULT_MODEL = "claude-sonnet-5-5"
    }
}
