package com.mathieu.madcuisine.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Planificateur de repas : état en mémoire, sauvegardé automatiquement à chaque modification. */
object MealPlanStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val io = Executors.newSingleThreadExecutor()
    private var file: File? = null
    private val _state = MutableStateFlow(MealPlanState())
    val state: StateFlow<MealPlanState> get() = _state

    /** Jours conservés dans l'historique des repas. */
    private const val KEEP_DAYS = 60

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "meal_plan.json")
        file = f
        _state.value = runCatching { json.decodeFromString(MealPlanState.serializer(), f.readText()) }.getOrDefault(MealPlanState())
    }

    @Synchronized
    private fun update(change: (MealPlanState) -> MealPlanState) {
        val today = LocalDate.now().toEpochDay()
        val next = change(_state.value).let { s ->
            val days = s.days.filter { it.epochDay > today - KEEP_DAYS }
            val used = days.flatMapTo(HashSet<String>()) { d -> d.entries.map { it.foodId } }
            s.copy(
                days = days,
                smoothings = s.smoothings.filter { it.sourceDay > today - KEEP_DAYS },
                // Les saisies rapides n'existent que par leur entrée : on les oublie quand elle disparaît.
                customFoods = s.customFoods.filter { !it.quick || it.id in used },
            )
        }
        _state.value = next
        val f = file ?: return
        val text = json.encodeToString(MealPlanState.serializer(), next)
        io.execute { runCatching { f.writeText(text) } }
    }

    /** Valeurs du calculateur : celles saisies, sinon celles du membre du foyer qui tient le journal (le premier adulte renseigné). */
    fun targetsFor(s: MealPlanState, member: Member?): NutritionTargets {
        if (s.targetsEdited || member == null) return s.targets
        return s.targets.copy(
            sex = member.sex,
            age = member.age,
            weightKg = member.weightKg ?: s.targets.weightKg,
            heightCm = member.heightCm ?: s.targets.heightCm,
            activity = member.activity,
            goal = member.goal,
            customKcal = member.customKcal,
            proteinPct = member.proteinPct,
            carbsPct = member.carbsPct,
            fatPct = member.fatPct,
        )
    }

    fun setTargets(t: NutritionTargets) = update { it.copy(targets = t, targetsEdited = true) }

    fun entries(s: MealPlanState, day: Long): List<FoodEntry> = s.days.firstOrNull { it.epochDay == day }?.entries.orEmpty()

    private fun nextId(s: MealPlanState): Long = (s.days.flatMap { it.entries }.maxOfOrNull { it.id } ?: 0L) + 1

    private fun editDay(day: Long, change: (List<FoodEntry>) -> List<FoodEntry>) = update { s ->
        val current = entries(s, day)
        s.copy(days = s.days.filter { it.epochDay != day } + MealDay(day, change(current)))
    }

    fun add(day: Long, food: Food, slot: MealSlot) {
        val id = nextId(_state.value)
        editDay(day) { it + MealPlan.defaultEntry(id, food, slot) }
    }

    /** Crée un aliment (perso ou saisie rapide) et l'ajoute aussitôt au repas [slot] du jour [day]. */
    fun addNewFood(day: Long, food: Food, slot: MealSlot) = update { s ->
        val entry = MealPlan.defaultEntry(nextId(s), food, slot)
        s.copy(
            customFoods = s.customFoods.filter { it.id != food.id } + food,
            days = s.days.filter { it.epochDay != day } + MealDay(day, entries(s, day) + entry),
        )
    }

    /** Produit scanné (code-barres) : gardé dans les aliments perso et ajouté en grammes au repas [slot] du jour [day]. */
    fun addScanned(day: Long, food: Food, slot: MealSlot, grams: Double) = update { s ->
        val entry = FoodEntry(nextId(s), food.id, slot, grams.roundToInt().toDouble().coerceAtLeast(1.0))
        s.copy(
            customFoods = s.customFoods.filter { it.id != food.id } + food,
            days = s.days.filter { it.epochDay != day } + MealDay(day, entries(s, day) + entry),
        )
    }

    /**
     * Aliments reconnus sur une photo : ceux du catalogue sont ajoutés en grammes, les autres comme saisie rapide
     * (valeurs de la portion, nom suivi du poids).
     */
    fun addPhotoItems(day: Long, slot: MealSlot, items: List<FoodPhoto.Item>) = update { s ->
        var id = nextId(s)
        val stamp = System.currentTimeMillis()
        val newFoods = mutableListOf<Food>()
        val newEntries = items.mapIndexed { i, item ->
            val grams = item.grams.roundToInt().toDouble()
            if (item.catalogId != null) {
                FoodEntry(id++, item.catalogId, item.slot ?: slot, grams)
            } else {
                val n = item.nutrients(grams)
                val food = MealPlan.quickFood(
                    "custom_${stamp}_$i", "${item.name} (${grams.roundToInt()} g)", n.kcal, n.protein, n.carbs, n.fat, keep = false,
                )
                newFoods += food
                MealPlan.defaultEntry(id++, food, item.slot ?: slot)
            }
        }
        s.copy(
            customFoods = s.customFoods + newFoods,
            days = s.days.filter { it.epochDay != day } + MealDay(day, entries(s, day) + newEntries),
        )
    }

    /** Repas pris dehors : une fraction de repas ([MealPlan.outingSizes]). */
    fun addOuting(day: Long, food: Food, slot: MealSlot, size: Double) {
        val id = nextId(_state.value)
        editDay(day) { it + FoodEntry(id, food.id, slot, size, inUnits = true) }
    }

    /** Enregistre la compensation (ou l'abandon) de l'écart du jour [Smoothing.sourceDay]. */
    fun addSmoothing(s: Smoothing) = update { it.copy(smoothings = it.smoothings + s) }

    /** Annule toutes les compensations liées à l'écart du jour [sourceDay]. */
    fun removeSmoothings(sourceDay: Long) = update { s -> s.copy(smoothings = s.smoothings.filter { it.sourceDay != sourceDay }) }

    fun replace(day: Long, entry: FoodEntry) = editDay(day) { list -> list.map { if (it.id == entry.id) entry else it } }

    fun remove(day: Long, entryId: Long) = editDay(day) { list -> list.filter { it.id != entryId } }

    fun clear(day: Long) = editDay(day) { emptyList() }

    fun applyTemplate(day: Long, tpl: MealPlan.Template, targetKcal: Int) {
        val s = _state.value
        val entries = MealPlan.applyTemplate(tpl, targetKcal, MealPlan.foodsById(s.customFoods), nextId(s), variant = day)
        editDay(day) { entries }
    }

    /** Entrées des jours [from] à [to] inclus. */
    fun entriesBetween(s: MealPlanState, from: Long, to: Long): List<FoodEntry> =
        s.days.filter { it.epochDay in from..to }.flatMap { it.entries }

    /** Copie les repas du jour [from] sur chacun des jours [targets] (remplace leur contenu). */
    fun copyDay(from: Long, targets: List<Long>) = update { s ->
        val source = entries(s, from)
        var id = nextId(s)
        val copies = targets.filter { it != from }.map { d -> MealDay(d, source.map { it.copy(id = id++) }) }
        s.copy(days = s.days.filter { it.epochDay !in targets || it.epochDay == from } + copies)
    }

    /** Applique une journée type à plusieurs jours ; [onlyEmpty] laisse intacts les jours déjà remplis. */
    fun applyTemplateToDays(targets: List<Long>, tpl: MealPlan.Template, targetKcal: Int, onlyEmpty: Boolean) = update { s ->
        val foods = MealPlan.foodsById(s.customFoods)
        var id = nextId(s)
        val chosen = targets.filter { !onlyEmpty || entries(s, it).isEmpty() }
        val filled = chosen.map { d ->
            val list = MealPlan.applyTemplate(tpl, targetKcal, foods, id, variant = d)
            id += list.size
            MealDay(d, list)
        }
        s.copy(days = s.days.filter { it.epochDay !in chosen } + filled)
    }

    fun clearDays(targets: List<Long>) = update { s -> s.copy(days = s.days.filter { it.epochDay !in targets }) }

    /** Coche / décoche un aliment de la liste de courses de la semaine [weekStart] ; garde 8 semaines. */
    fun toggleShopping(weekStart: Long, foodId: String) = update { s ->
        val current = s.shoppingChecked[weekStart].orEmpty()
        val next = if (foodId in current) current - foodId else current + foodId
        s.copy(shoppingChecked = (s.shoppingChecked + (weekStart to next)).filterKeys { it > weekStart - 56 })
    }

    fun resetShopping(weekStart: Long) = update { s -> s.copy(shoppingChecked = s.shoppingChecked - weekStart) }

    fun addCustomFood(food: Food) = update { s -> s.copy(customFoods = s.customFoods.filter { it.id != food.id } + food) }

    /** Supprime un aliment perso et ses occurrences dans les repas. */
    fun removeCustomFood(id: String) = update { s ->
        s.copy(
            customFoods = s.customFoods.filter { it.id != id },
            days = s.days.map { d -> d.copy(entries = d.entries.filter { it.foodId != id }) },
        )
    }
}
