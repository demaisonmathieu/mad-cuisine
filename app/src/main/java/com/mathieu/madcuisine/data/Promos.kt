package com.mathieu.madcuisine.data

import java.text.Normalizer

/**
 * Rapproche les produits en promotion (« nom · prix · offre ») des aliments des recettes. Le nom du produit doit
 * commencer par l'aliment (une découpe comme « filet de » est admise) : « Sauce aux poireaux » n'est pas du poireau.
 */
object Promos {

    private val keywords: Map<String, List<String>> = mapOf(
        "chicken" to listOf("poulet"),
        "chicken_slice" to listOf("poulet"),
        "chicken_thigh" to listOf("poulet", "cuisse de poulet"),
        "turkey" to listOf("dinde"),
        "beef5" to listOf("steak hache", "steaks haches", "viande hachee"),
        "beef15" to listOf("steak hache", "steaks haches", "viande hachee"),
        "rumsteak" to listOf("rumsteck", "rumsteak"),
        "pork_loin" to listOf("filet mignon"),
        "sausage" to listOf("saucisse"),
        "ham" to listOf("jambon"),
        "bacon" to listOf("lardon"),
        "chorizo" to listOf("chorizo"),
        "salmon" to listOf("saumon"),
        "tuna" to listOf("thon"),
        "cod" to listOf("cabillaud"),
        "white_fish" to listOf("colin", "lieu"),
        "shrimp" to listOf("crevette"),
        "egg" to listOf("oeuf"),
        "tofu" to listOf("tofu"),
        "rice" to listOf("riz"),
        "brown_rice" to listOf("riz complet"),
        "pasta" to listOf("=pates", "spaghetti", "penne", "coquillette", "tagliatelle"),
        "wholewheat_pasta" to listOf("=pates completes"),
        "gnocchi" to listOf("gnocchi"),
        "noodles" to listOf("nouille"),
        "semolina" to listOf("semoule"),
        "quinoa" to listOf("quinoa"),
        "lentils" to listOf("lentille"),
        "red_lentils" to listOf("lentille corail"),
        "chickpeas" to listOf("pois chiche"),
        "red_beans" to listOf("haricot rouge"),
        "potato" to listOf("pomme de terre", "pommes de terre"),
        "bread" to listOf("pain complet"),
        "sandwich_bread" to listOf("pain de mie"),
        "tortilla" to listOf("tortilla", "wrap"),
        "shortcrust" to listOf("pate brisee"),
        "pizza_dough" to listOf("pate a pizza"),
        "cream" to listOf("creme fraiche", "creme legere"),
        "milk" to listOf("=lait"),
        "coconut_milk" to listOf("lait de coco"),
        "greek_yogurt" to listOf("yaourt grec", "yaourt a la grecque"),
        "yogurt" to listOf("yaourt nature"),
        "grated_cheese" to listOf("fromage rape", "emmental rape"),
        "emmental" to listOf("emmental"),
        "comte" to listOf("comte"),
        "mozzarella" to listOf("mozzarella"),
        "camembert" to listOf("camembert"),
        "feta" to listOf("feta"),
        "parmesan" to listOf("parmesan", "parmigiano"),
        "butter" to listOf("beurre"),
        "carrot" to listOf("carotte"),
        "zucchini" to listOf("courgette"),
        "leek" to listOf("poireau"),
        "broccoli" to listOf("brocoli"),
        "cauliflower" to listOf("chou fleur"),
        "cabbage" to listOf("chou vert", "chou frise"),
        "spinach" to listOf("epinard"),
        "mushrooms" to listOf("champignon"),
        "onion" to listOf("oignon"),
        "garlic" to listOf("=ail"),
        "pepper" to listOf("poivron"),
        "eggplant" to listOf("aubergine"),
        "butternut" to listOf("butternut", "courge butternut"),
        "endive" to listOf("endive"),
        "turnip" to listOf("navet"),
        "tomato" to listOf("tomate"),
        "tomato_crushed" to listOf("tomate concassee"),
        "tomato_sauce" to listOf("coulis de tomate", "sauce tomate"),
        "green_beans" to listOf("haricot vert"),
        "peas" to listOf("petit pois", "petits pois"),
        "corn" to listOf("=mais"),
        "salad" to listOf("salade verte", "laitue", "mache", "batavia"),
        "avocado" to listOf("avocat"),
        "lemon" to listOf("citron"),
        "apple" to listOf("=pomme", "=pommes"),
        "walnuts" to listOf("cerneaux de noix"),
        "pesto" to listOf("pesto"),
        "hummus" to listOf("houmous"),
        "olives" to listOf("olive"),
    )

    /** Découpes et précisions placées devant le nom de l'aliment. */
    private val prefixes = setOf("filet", "filets", "escalope", "escalopes", "pave", "paves", "dos", "aiguillettes", "blanc", "blancs", "roti", "de", "d", "des", "du")

    private fun words(text: String): List<String> =
        Normalizer.normalize(text.lowercase().replace("œ", "oe"), Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            .map { if (it.isLetter()) it else ' ' }.joinToString("")
            .split(' ').filter { it.isNotEmpty() }

    private fun starts(label: List<String>, keyword: String): Boolean {
        val exact = keyword.startsWith("=")
        val kw = keyword.removePrefix("=").split(' ')
        if (label.size < kw.size) return false
        return kw.indices.all { i -> label[i] == kw[i] || (!exact && (label[i] == kw[i] + "s" || label[i] == kw[i] + "x")) }
    }

    /** Aliments désignés par ce nom de produit : ceux du mot-clé le plus précis (« lait de coco » avant « lait »). */
    fun foodsOf(label: String): Set<String> {
        val all = words(label)
        // Le nom tel quel, puis sans chaque découpe de tête
        val heads = generateSequence(all) { w -> w.drop(1).takeIf { w.firstOrNull() in prefixes } }.toList()
        var best = 0
        val found = mutableSetOf<String>()
        for ((food, list) in keywords) {
            for (keyword in list) {
                val size = keyword.length
                if (size >= best && heads.any { starts(it, keyword) }) {
                    if (size > best) found.clear()
                    best = size
                    found += food
                }
            }
        }
        return found
    }

    /** Aliment → produits en promotion (« nom · prix · offre »). */
    fun byFood(promos: List<String>): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        for (p in promos) for (food in foodsOf(p.substringBefore(" · "))) out.getOrPut(food) { mutableListOf() }.add(p)
        return out
    }

    /** Un relevé vaut une semaine. */
    fun current(promos: List<String>, day: Long, today: Long): List<String> = if (today - day > 6) emptyList() else promos
}
