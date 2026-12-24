#!/usr/bin/env python3
"""Génère app/src/main/assets/recipes.json (recettes intégrées + bases de batch cooking).

Quantités pour UNE portion adulte de référence, en grammes tels que mangés (féculents cuits, comme le
catalogue). Chaque foodId est vérifié contre le catalogue Kotlin (MealPlan.kt + Ingredients.kt).

Composants : P protéine, S féculent, V légumes, A sauce, T garniture.
Usage : python3 tools/build_recipes.py
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java/com/mathieu/madcuisine/data"
OUT = ROOT / "app/src/main/assets/recipes.json"

COMP = {"P": "PROTEIN", "S": "STARCH", "V": "VEGETABLE", "A": "SAUCE", "T": "TOPPING"}


def I(food, grams, comp, opt=False, sub=None):
    d = {"foodId": food, "grams": float(grams), "component": COMP[comp]}
    if opt:
        d["optional"] = True
    if sub:
        d["substitute"] = sub
    return d


APPLIANCES = {"OVEN", "MICROWAVE", "AIRFRYER", "BLENDER", "PRESSURE_COOKER", "FOOD_PROCESSOR", "STEAMER",
              "RICE_COOKER", "SLOW_COOKER"}

# Appareils nécessaires (chaque groupe : l'un de ces appareils) et minutes actives gagnées avec un appareil.
OVEN = ["OVEN"]
ROAST = ["OVEN", "AIRFRYER"]
MIX = ["BLENDER", "FOOD_PROCESSOR"]
NEEDS = {
    "quiche_poireaux": [OVEN], "gratin_pates": [OVEN], "pizza_maison": [OVEN], "hachis_parmentier": [OVEN],
    "lasagnes": [OVEN], "gratin_courgettes": [OVEN], "moussaka_express": [OVEN], "gratin_chou_fleur": [OVEN],
    "steak_frites": [ROAST], "burgers": [ROAST], "poulet_roti_legumes": [ROAST], "chou_fleur_roti": [ROAST],
    "buddha_bowl": [ROAST], "saumon_papillote": [["OVEN", "MICROWAVE", "STEAMER"]],
    "oeufs_cocotte": [["OVEN", "MICROWAVE"]],
    "endives_jambon": [OVEN], "tartiflette": [OVEN], "soupe_poireaux_pdt": [MIX],
    "soupe_lentilles_corail": [MIX], "veloute_butternut": [MIX], "soupe_tartines": [MIX],
}
FASTER = {
    "risotto_champignons": {"FOOD_PROCESSOR": 18, "PRESSURE_COOKER": 15},
    "soupe_lentilles_corail": {"FOOD_PROCESSOR": 4},
    "veloute_butternut": {"FOOD_PROCESSOR": 6, "PRESSURE_COOKER": 3},
    "soupe_tartines": {"FOOD_PROCESSOR": 4, "PRESSURE_COOKER": 3},
    "saucisses_lentilles": {"PRESSURE_COOKER": 3},
    "poulet_basquaise": {"PRESSURE_COOKER": 5, "SLOW_COOKER": 5},
    "chili": {"PRESSURE_COOKER": 5, "SLOW_COOKER": 5},
    "couscous_express": {"PRESSURE_COOKER": 6},
    "hachis_parmentier": {"STEAMER": 3, "FOOD_PROCESSOR": 5},
    "cabillaud_puree": {"STEAMER": 3, "FOOD_PROCESSOR": 5},
    "riz_cantonais": {"RICE_COOKER": 2},
    "steak_frites": {"AIRFRYER": 2},
    "burgers": {"AIRFRYER": 2},
}
BASE_NEEDS = {"b_sweet_potato": [ROAST], "b_roast_veg": [ROAST]}


def R(id, name, active, total, ings, steps, keep=0, freeze=False, tags=(), bases=None):
    d = {"id": id, "name": name, "activeMin": active, "totalMin": total, "ingredients": ings, "steps": steps,
         "keepsDays": keep, "freezes": freeze, "tags": list(tags)}
    if bases:
        d["bases"] = bases
    if id in NEEDS:
        d["needs"] = NEEDS[id]
    if id in FASTER:
        d["faster"] = FASTER[id]
    return d


def B(id, name, active, total, equipment, keep, foods, steps, freeze=False):
    d = {"id": id, "name": name, "activeMin": active, "totalMin": total, "equipment": equipment,
         "keepsDays": keep, "foodIds": foods, "steps": steps, "freezes": freeze}
    if id in BASE_NEEDS:
        d["needs"] = BASE_NEEDS[id]
    return d


BASES = [
    B("b_rice", "Riz cuit", 3, 20, "STOVE", 4, ["rice", "brown_rice"],
      ["Cuire le riz à l'eau salée, égoutter.", "Laisser refroidir, répartir en boîtes au frigo."], freeze=True),
    B("b_quinoa", "Quinoa cuit", 3, 15, "STOVE", 4, ["quinoa"],
      ["Rincer le quinoa, cuire 12 min dans 2 volumes d'eau.", "Égrainer à la fourchette, refroidir, mettre en boîte."]),
    B("b_lentils", "Lentilles cuites", 3, 25, "STOVE", 4, ["lentils"],
      ["Cuire les lentilles 20 min à l'eau non salée avec une feuille de laurier.", "Saler en fin de cuisson, égoutter, refroidir."],
      freeze=True),
    B("b_potato", "Pommes de terre cuites", 5, 25, "STOVE", 3, ["potato"],
      ["Laver les pommes de terre, cuire 20 min à l'eau ou à la vapeur.", "Refroidir et garder avec la peau."]),
    B("b_sweet_potato", "Patates douces rôties", 10, 35, "OVEN", 4, ["sweet_potato"],
      ["Couper les patates douces en cubes, huile, sel, paprika.", "Four 200 °C, 30 min, en remuant à mi-cuisson."]),
    B("b_roast_veg", "Légumes rôtis", 15, 40, "OVEN", 4, ["zucchini", "pepper", "eggplant", "onion"],
      ["Tailler courgettes, poivrons, aubergines et oignons en morceaux.", "Huile d'olive, sel, herbes ; four 200 °C, 35 min."],
      freeze=True),
    B("b_chicken", "Poulet cuit", 10, 30, "OVEN", 3, ["chicken"],
      ["Assaisonner les blancs de poulet (huile, sel, paprika).", "Four 190 °C, 22 min ; laisser reposer puis trancher ou effilocher."],
      freeze=True),
    B("b_beef_mince", "Viande hachée aux oignons", 10, 15, "STOVE", 3, ["beef5"],
      ["Faire revenir les oignons émincés, ajouter la viande hachée.", "Cuire 8 min en émiettant, saler, poivrer, refroidir."],
      freeze=True),
    B("b_bolognese", "Sauce bolognaise", 15, 45, "STOVE", 3, ["beef5", "tomato_crushed", "carrot"],
      ["Revenir oignon et carotte hachés, ajouter la viande et la colorer.",
       "Ajouter les tomates concassées, mijoter 30 min à couvert.", "Répartir en boîtes (se congèle très bien)."],
      freeze=True),
    B("b_tomato_sauce", "Sauce tomate maison", 10, 30, "STOVE", 5, ["tomato_sauce"],
      ["Revenir un oignon et une gousse d'ail dans l'huile d'olive.", "Ajouter coulis ou tomates concassées, herbes ; mijoter 20 min."],
      freeze=True),
    B("b_veg_prep", "Légumes lavés et taillés", 20, 20, "NONE", 3,
      ["carrot", "pepper", "cucumber", "salad", "broccoli", "leek", "mushrooms", "cauliflower"],
      ["Laver et essorer la salade, la garder dans un torchon dans une boîte.",
       "Éplucher et tailler carottes, poivrons, concombre, brocoli, champignons, poireaux.",
       "Ranger par légume dans des boîtes hermétiques."]),
    B("b_eggs", "Œufs durs", 2, 12, "STOVE", 4, ["egg"],
      ["Plonger les œufs 10 min dans l'eau bouillante.", "Refroidir à l'eau froide, garder avec la coquille."]),
]

RECIPES = [
    R("bowl_poulet_riz", "Bowl poulet, riz et crudités", 20, 30,
      [I("chicken", 130, "P", sub="tofu"), I("rice", 200, "S"), I("carrot", 60, "V"), I("cucumber", 60, "V"),
       I("avocado", 50, "T", opt=True), I("soy_sauce", 10, "A")],
      ["Cuire le riz.", "Saisir le poulet en lamelles à la poêle 6 à 8 min.", "Râper la carotte, tailler le concombre et l'avocat.",
       "Dresser en bols, arroser de sauce soja."],
      keep=1, tags=["rapide", "boîte à lunch"], bases={"b_rice": 5, "b_chicken": 8, "b_veg_prep": 5}),
    R("poulet_curry_coco", "Poulet curry coco, courgettes et riz", 15, 30,
      [I("chicken", 130, "P", sub="chickpeas"), I("coconut_milk", 50, "A"), I("onion", 40, "V"), I("zucchini", 100, "V"),
       I("rice", 180, "S"), I("spices", 3, "A")],
      ["Revenir l'oignon, ajouter le poulet en dés et le curry.", "Ajouter les courgettes en dés puis le lait de coco.",
       "Mijoter 15 min ; servir avec le riz."],
      keep=2, freeze=True, bases={"b_rice": 3}),
    R("pates_bolo", "Pâtes à la bolognaise", 15, 40,
      [I("beef5", 110, "P", sub="red_lentils"), I("tomato_crushed", 120, "A"), I("onion", 30, "V"), I("carrot", 40, "V"),
       I("pasta", 220, "S"), I("grated_cheese", 15, "T", opt=True)],
      ["Revenir oignon et carotte hachés, ajouter la viande.", "Ajouter les tomates, mijoter 25 min.",
       "Cuire les pâtes, servir avec la sauce et le fromage."],
      keep=3, freeze=True, tags=["enfants"], bases={"b_bolognese": 12}),
    R("chili", "Chili con carne et riz", 15, 40,
      [I("beef5", 110, "P", sub="tofu"), I("red_beans", 100, "S"), I("tomato_crushed", 120, "A"), I("onion", 30, "V"),
       I("pepper", 60, "V"), I("corn", 40, "V"), I("rice", 150, "S"), I("spices", 3, "A")],
      ["Revenir oignon et poivron, ajouter la viande et les épices.", "Ajouter tomates, haricots et maïs, mijoter 25 min.",
       "Servir avec le riz."],
      keep=3, freeze=True, bases={"b_beef_mince": 8, "b_rice": 3}),
    R("saumon_papillote", "Saumon en papillote, riz et haricots verts", 10, 25,
      [I("salmon", 125, "P", sub="tofu"), I("green_beans", 150, "V"), I("rice", 180, "S"), I("lemon", 20, "A"),
       I("olive_oil", 5, "A")],
      ["Poser le saumon sur du papier cuisson avec citron et huile, fermer.", "Four 200 °C, 15 min.",
       "Cuire les haricots verts à la vapeur et le riz."],
      bases={"b_rice": 3}),
    R("omelette_pdt", "Omelette aux pommes de terre et salade", 15, 25,
      [I("egg", 165, "P"), I("potato", 200, "S"), I("onion", 30, "V"), I("salad", 60, "V"), I("vinaigrette", 10, "A", opt=True),
       I("butter", 5, "A")],
      ["Couper les pommes de terre en rondelles, les dorer avec l'oignon.", "Verser les œufs battus, cuire à feu doux 8 min.",
       "Servir avec la salade."],
      keep=1, tags=["végétarien", "enfants"], bases={"b_potato": 8, "b_veg_prep": 2}),
    R("quiche_poireaux", "Quiche aux poireaux et salade", 15, 50,
      [I("shortcrust", 60, "S"), I("egg", 80, "P"), I("cream", 50, "A"), I("milk", 50, "A"), I("leek", 120, "V"),
       I("grated_cheese", 20, "T"), I("bacon", 30, "P", opt=True), I("salad", 60, "V")],
      ["Fondre les poireaux émincés 10 min à la poêle.", "Battre œufs, crème, lait ; ajouter poireaux, lardons et fromage.",
       "Verser sur la pâte, four 180 °C, 35 min."],
      keep=3, freeze=True, tags=["four"], bases={"b_veg_prep": 4}),
    R("gratin_pates", "Gratin de pâtes au jambon et brocoli", 15, 35,
      [I("pasta", 200, "S"), I("ham", 60, "P", opt=True), I("broccoli", 120, "V"), I("cream", 40, "A"),
       I("grated_cheese", 25, "T")],
      ["Cuire pâtes et brocoli ensemble (brocoli 5 min avant la fin).", "Mélanger avec la crème et le jambon en dés.",
       "Couvrir de fromage, gratiner 15 min à 210 °C."],
      keep=2, tags=["enfants", "four"], bases={"b_veg_prep": 3}),
    R("wraps_poulet", "Wraps au poulet et crudités", 10, 10,
      [I("tortilla", 120, "S"), I("chicken", 110, "P", sub="egg"), I("salad", 30, "V"), I("tomato", 60, "V"),
       I("carrot", 40, "V"), I("cream_cheese", 25, "A")],
      ["Tartiner les galettes de fromage frais.", "Garnir de poulet, salade, tomate et carotte râpée.", "Rouler serré, couper en deux."],
      tags=["rapide", "sans cuisson", "enfants"], bases={"b_chicken": 8, "b_veg_prep": 4}),
    R("salade_lentilles", "Salade de lentilles, œuf dur et crudités", 15, 35,
      [I("lentils", 200, "S"), I("egg", 110, "P"), I("carrot", 60, "V"), I("tomato", 80, "V"), I("vinaigrette", 15, "A"),
       I("herbs", 5, "T", opt=True)],
      ["Cuire les lentilles 20 min et les œufs 10 min.", "Couper carottes et tomates, écaler les œufs.",
       "Mélanger avec la vinaigrette et les herbes."],
      keep=2, tags=["végétarien", "boîte à lunch"], bases={"b_lentils": 5, "b_eggs": 3, "b_veg_prep": 3}),
    R("buddha_bowl", "Buddha bowl quinoa, patate douce et pois chiches", 15, 40,
      [I("quinoa", 150, "S"), I("sweet_potato", 150, "S"), I("chickpeas", 80, "P"), I("salad", 40, "V"),
       I("avocado", 50, "T", opt=True), I("hummus", 20, "A")],
      ["Rôtir la patate douce en cubes 30 min à 200 °C.", "Cuire le quinoa, rincer les pois chiches.",
       "Dresser en bols avec salade, avocat et houmous."],
      keep=2, tags=["végétarien", "boîte à lunch"], bases={"b_quinoa": 3, "b_sweet_potato": 10, "b_veg_prep": 2}),
    R("croque_monsieur", "Croque-monsieur et salade", 10, 20,
      [I("sandwich_bread", 112, "S"), I("ham", 60, "P", sub="tomato"), I("emmental", 30, "T"), I("butter", 8, "A"),
       I("salad", 80, "V"), I("vinaigrette", 10, "A", opt=True)],
      ["Beurrer le pain, garnir de jambon et d'emmental.", "Four 200 °C 10 min ou appareil à croque.", "Servir avec la salade."],
      tags=["rapide", "enfants"], bases={"b_veg_prep": 2}),
    R("pizza_maison", "Pizza maison jambon-champignons", 15, 30,
      [I("pizza_dough", 130, "S"), I("tomato_sauce", 60, "A"), I("mozzarella", 60, "T"), I("ham", 40, "P", opt=True),
       I("mushrooms", 50, "V"), I("salad", 60, "V")],
      ["Étaler la pâte, couvrir de coulis.", "Ajouter jambon, champignons émincés et mozzarella.", "Four 240 °C, 12 à 15 min."],
      keep=1, tags=["enfants", "four"], bases={"b_tomato_sauce": 3, "b_veg_prep": 3}),
    R("cabillaud_puree", "Cabillaud, purée et carottes", 15, 30,
      [I("cod", 140, "P", sub="egg"), I("potato", 250, "S"), I("milk", 40, "A"), I("butter", 8, "A"), I("carrot", 120, "V")],
      ["Cuire pommes de terre et carottes à la vapeur 20 min.", "Écraser les pommes de terre avec lait et beurre.",
       "Cuire le cabillaud 8 min à la poêle ou au four."],
      keep=1, tags=["enfants"], bases={"b_potato": 5, "b_veg_prep": 2}),
    R("poisson_pane", "Poisson pané, purée de patate douce et petits pois", 10, 25,
      [I("fish_fingers", 120, "P", sub="egg"), I("sweet_potato", 200, "S"), I("peas", 100, "V"), I("butter", 5, "A")],
      ["Cuire la patate douce 15 min à la vapeur, l'écraser avec le beurre.", "Cuire le poisson pané à la poêle.",
       "Réchauffer les petits pois."],
      tags=["rapide", "enfants"]),
    R("steak_frites", "Steak haché, frites au four et salade", 10, 30,
      [I("beef5", 125, "P", sub="egg"), I("fries", 200, "S"), I("salad", 80, "V"), I("vinaigrette", 10, "A", opt=True)],
      ["Enfourner les frites 25 min à 220 °C.", "Cuire les steaks 3 min par face.", "Servir avec la salade."],
      tags=["enfants"], bases={"b_veg_prep": 2}),
    R("riz_cantonais", "Riz cantonais", 15, 15,
      [I("rice", 220, "S"), I("egg", 55, "P"), I("ham", 40, "P", opt=True), I("peas", 60, "V"),
       I("shrimp", 40, "P", opt=True), I("soy_sauce", 10, "A"), I("rapeseed_oil", 8, "A")],
      ["Brouiller les œufs dans le wok, réserver.", "Sauter le riz froid avec petits pois, jambon et crevettes.",
       "Ajouter l'œuf et la sauce soja."],
      keep=2, tags=["rapide", "enfants", "restes"], bases={"b_rice": 5}),
    R("nouilles_poulet", "Nouilles sautées au poulet et légumes", 15, 15,
      [I("noodles", 200, "S"), I("chicken", 110, "P", sub="tofu"), I("wok_veg", 150, "V"), I("soy_sauce", 15, "A"),
       I("rapeseed_oil", 8, "A")],
      ["Cuire les nouilles.", "Saisir le poulet en lamelles au wok, ajouter les légumes 5 min.",
       "Ajouter nouilles et sauce soja, sauter 2 min."],
      keep=1, tags=["rapide"], bases={"b_chicken": 6}),
    R("soupe_lentilles_corail", "Soupe de lentilles corail coco et pain", 10, 30,
      [I("red_lentils", 200, "S"), I("coconut_milk", 40, "A"), I("carrot", 80, "V"), I("onion", 40, "V"),
       I("spices", 3, "A"), I("bread", 70, "S", opt=True)],
      ["Revenir oignon et carotte avec le curry.", "Ajouter les lentilles rincées et 3 fois leur volume d'eau, cuire 20 min.",
       "Ajouter le lait de coco, mixer, servir avec du pain."],
      keep=4, freeze=True, tags=["végétarien", "hiver"]),
    R("gnocchis_pesto", "Poêlée de gnocchis au pesto et légumes", 15, 15,
      [I("gnocchi", 220, "S"), I("pesto", 25, "A"), I("zucchini", 120, "V"), I("tomato", 80, "V"),
       I("parmesan", 10, "T", opt=True)],
      ["Dorer les gnocchis à la poêle 6 min.", "Ajouter les courgettes en dés 5 min puis les tomates.", "Hors du feu, ajouter le pesto."],
      keep=1, tags=["rapide", "végétarien"]),
    R("fajitas", "Fajitas au poulet", 15, 20,
      [I("tortilla", 120, "S"), I("chicken", 120, "P", sub="red_beans"), I("pepper", 100, "V"), I("onion", 50, "V"),
       I("cream", 30, "A", opt=True), I("spices", 3, "A")],
      ["Émincer poivrons et oignons, les saisir 6 min.", "Ajouter le poulet en lamelles et les épices, 6 min.",
       "Garnir les galettes chaudes, ajouter la crème."],
      tags=["rapide", "enfants"], bases={"b_chicken": 6, "b_veg_prep": 4}),
    R("hachis_parmentier", "Hachis parmentier et salade", 20, 50,
      [I("beef5", 120, "P", sub="red_lentils"), I("potato", 280, "S"), I("milk", 50, "A"), I("butter", 8, "A"),
       I("grated_cheese", 20, "T"), I("onion", 30, "V"), I("salad", 60, "V")],
      ["Cuire les pommes de terre, faire la purée.", "Revenir oignon et viande.",
       "Viande puis purée dans un plat, fromage, four 200 °C 20 min."],
      keep=3, freeze=True, tags=["enfants", "four"], bases={"b_beef_mince": 8, "b_potato": 8}),
    R("chakchouka", "Chakchouka (œufs aux poivrons et tomates)", 10, 25,
      [I("egg", 110, "P"), I("pepper", 150, "V"), I("tomato_crushed", 150, "A"), I("onion", 40, "V"), I("bread", 70, "S"),
       I("spices", 2, "A")],
      ["Fondre oignon et poivrons 8 min.", "Ajouter tomates et cumin, mijoter 8 min.",
       "Creuser des puits, casser les œufs, couvrir 6 min."],
      tags=["végétarien", "rapide"], bases={"b_roast_veg": 6}),
    R("curry_pois_chiches", "Curry de pois chiches aux épinards et riz", 10, 25,
      [I("chickpeas", 150, "P"), I("spinach", 120, "V"), I("coconut_milk", 40, "A"), I("tomato_crushed", 80, "A"),
       I("rice", 150, "S"), I("spices", 3, "A")],
      ["Revenir le curry dans un peu d'huile.", "Ajouter pois chiches, tomates et lait de coco, mijoter 10 min.",
       "Ajouter les épinards 3 min ; servir avec le riz."],
      keep=3, freeze=True, tags=["végétarien"], bases={"b_rice": 3}),
    R("salade_cesar", "Salade César au poulet", 10, 15,
      [I("chicken", 120, "P", sub="egg"), I("salad", 120, "V"), I("parmesan", 10, "T"), I("bread", 40, "S"),
       I("tomato", 60, "V"), I("greek_yogurt", 40, "A")],
      ["Griller le pain en croûtons.", "Mélanger yaourt, parmesan, citron pour la sauce.", "Dresser salade, poulet, tomates, croûtons."],
      tags=["rapide", "été"], bases={"b_chicken": 8, "b_veg_prep": 2}),
    R("taboule_poulet", "Taboulé au poulet", 15, 15,
      [I("semolina", 200, "S"), I("chicken", 100, "P", sub="chickpeas"), I("tomato", 80, "V"), I("cucumber", 80, "V"),
       I("herbs", 10, "T"), I("lemon", 20, "A"), I("olive_oil", 10, "A")],
      ["Gonfler la semoule à l'eau chaude 5 min.", "Couper tomates, concombre, herbes et poulet.",
       "Mélanger avec citron et huile d'olive."],
      keep=2, tags=["rapide", "été", "boîte à lunch"], bases={"b_chicken": 6, "b_veg_prep": 3}),
    R("filet_mignon_moutarde", "Filet mignon à la moutarde, haricots verts et pommes de terre", 15, 40,
      [I("pork_loin", 140, "P", sub="chicken"), I("mustard", 10, "A"), I("cream", 30, "A"), I("green_beans", 150, "V"),
       I("potato", 200, "S")],
      ["Dorer le filet mignon, finir 20 min au four à 180 °C.", "Cuire haricots et pommes de terre à la vapeur.",
       "Déglacer la poêle avec crème et moutarde."],
      keep=2, bases={"b_potato": 5}),
    R("saucisses_lentilles", "Saucisses aux lentilles", 10, 35,
      [I("sausage", 100, "P", sub="turkey"), I("lentils", 220, "S"), I("carrot", 80, "V"), I("onion", 30, "V")],
      ["Dorer les saucisses.", "Ajouter oignon, carottes en rondelles et lentilles, couvrir d'eau.", "Mijoter 25 min."],
      keep=3, freeze=True, tags=["hiver"], bases={"b_lentils": 5}),
    R("dinde_champignons", "Dinde à la crème et aux champignons, pâtes", 15, 20,
      [I("turkey", 130, "P", sub="tofu"), I("mushrooms", 100, "V"), I("cream", 40, "A"), I("pasta", 200, "S")],
      ["Cuire les pâtes.", "Dorer la dinde en lanières, ajouter les champignons 5 min.", "Ajouter la crème, laisser réduire 2 min."],
      keep=1, tags=["rapide", "enfants"], bases={"b_veg_prep": 3}),
    R("tofu_brocoli", "Tofu sauté au brocoli, riz", 15, 20,
      [I("tofu", 150, "P"), I("broccoli", 150, "V"), I("soy_sauce", 15, "A"), I("rice", 180, "S"), I("rapeseed_oil", 8, "A")],
      ["Dorer le tofu en cubes 8 min.", "Ajouter le brocoli en fleurettes, 5 min avec un fond d'eau.", "Sauce soja ; servir avec le riz."],
      keep=2, tags=["végétarien", "rapide"], bases={"b_rice": 3, "b_veg_prep": 3}),
    R("pates_thon_tomate", "Pâtes au thon et à la tomate", 10, 15,
      [I("pasta", 220, "S"), I("tuna", 100, "P", sub="chickpeas"), I("tomato_sauce", 100, "A"), I("olives", 15, "T", opt=True),
       I("parmesan", 8, "T", opt=True)],
      ["Cuire les pâtes.", "Chauffer la sauce tomate avec le thon émietté.", "Mélanger, ajouter olives et parmesan."],
      keep=1, tags=["rapide", "enfants"], bases={"b_tomato_sauce": 5}),
    R("lasagnes", "Lasagnes à la bolognaise", 25, 70,
      [I("pasta", 180, "S"), I("beef5", 100, "P", sub="red_lentils"), I("tomato_crushed", 120, "A"), I("milk", 80, "A"),
       I("flour", 8, "A"), I("butter", 8, "A"), I("grated_cheese", 25, "T")],
      ["Préparer la bolognaise.", "Béchamel : beurre, farine, lait, 5 min en fouettant.",
       "Alterner feuilles, bolognaise, béchamel ; fromage ; four 180 °C, 40 min."],
      keep=3, freeze=True, tags=["enfants", "four"], bases={"b_bolognese": 15}),
    R("soupe_tartines", "Soupe de légumes et tartines au comté", 10, 35,
      [I("veg_soup", 400, "V"), I("bread", 70, "S"), I("comte", 30, "P")],
      ["Cuire les légumes coupés 25 min dans l'eau avec un bouillon cube, mixer.", "Griller le pain avec le comté."],
      keep=4, freeze=True, tags=["végétarien", "hiver"]),
    R("risotto_champignons", "Risotto aux champignons", 25, 30,
      [I("rice", 230, "S"), I("mushrooms", 120, "V"), I("onion", 30, "V"), I("parmesan", 15, "T"), I("stock", 5, "A"),
       I("butter", 8, "A")],
      ["Revenir l'oignon, nacrer le riz.", "Ajouter le bouillon louche par louche 18 min en remuant.",
       "Ajouter les champignons poêlés, le parmesan et le beurre."],
      keep=1, tags=["végétarien"]),
    R("poulet_roti_legumes", "Cuisses de poulet rôties et légumes du soleil", 15, 50,
      [I("chicken_thigh", 150, "P", sub="chickpeas"), I("zucchini", 100, "V"), I("pepper", 80, "V"), I("eggplant", 80, "V"),
       I("onion", 30, "V"), I("potato", 180, "S"), I("olive_oil", 10, "A")],
      ["Couper légumes et pommes de terre, les étaler sur la plaque.", "Poser les cuisses de poulet, huile, herbes, sel.",
       "Four 200 °C, 45 min."],
      keep=3, tags=["four"], bases={"b_roast_veg": 12, "b_potato": 3}),
    R("boulettes_tomate", "Boulettes de bœuf à la tomate, semoule", 20, 30,
      [I("beef5", 120, "P", sub="chickpeas"), I("tomato_sauce", 120, "A"), I("semolina", 180, "S"), I("spices", 2, "A")],
      ["Former des boulettes avec la viande et les épices.", "Les dorer puis les mijoter 15 min dans la sauce tomate.",
       "Gonfler la semoule."],
      keep=3, freeze=True, tags=["enfants"], bases={"b_tomato_sauce": 8}),
    R("couscous_express", "Couscous express poulet et légumes", 20, 40,
      [I("semolina", 200, "S"), I("chicken_thigh", 120, "P", sub="chickpeas"), I("chickpeas", 50, "S"), I("carrot", 80, "V"),
       I("zucchini", 100, "V"), I("tomato_crushed", 80, "A"), I("spices", 3, "A")],
      ["Dorer le poulet avec les épices.", "Ajouter carottes, courgettes, tomates, pois chiches et un verre d'eau, mijoter 25 min.",
       "Gonfler la semoule."],
      keep=3, freeze=True, bases={"b_veg_prep": 5}),
    R("poke_saumon", "Poke bowl au saumon", 15, 15,
      [I("salmon", 110, "P", sub="tofu"), I("rice", 180, "S"), I("avocado", 50, "T"), I("cucumber", 60, "V"),
       I("carrot", 40, "V"), I("soy_sauce", 10, "A")],
      ["Couper le saumon très frais en dés, mariner 5 min dans la sauce soja.", "Tailler concombre, carotte, avocat.",
       "Dresser sur le riz tiède."],
      tags=["rapide", "été"], bases={"b_rice": 5, "b_veg_prep": 4}),
    R("quesadillas", "Quesadillas haricots rouges et fromage", 10, 15,
      [I("tortilla", 120, "S"), I("red_beans", 100, "P"), I("grated_cheese", 40, "T"), I("corn", 40, "V"),
       I("pepper", 50, "V"), I("salad", 50, "V")],
      ["Écraser grossièrement les haricots avec le maïs et le poivron.", "Garnir une galette, fromage, refermer.",
       "Dorer 3 min par face ; servir avec la salade."],
      tags=["rapide", "végétarien", "enfants"], bases={"b_veg_prep": 3}),
    R("carbonara", "Pâtes à la carbonara", 15, 15,
      [I("pasta", 220, "S"), I("bacon", 50, "P", sub="mushrooms"), I("egg", 55, "P"), I("parmesan", 15, "T"),
       I("cream", 20, "A", opt=True)],
      ["Cuire les pâtes.", "Dorer les lardons.", "Hors du feu, mélanger pâtes, lardons, œuf battu et parmesan."],
      tags=["rapide", "enfants"]),
    R("oeufs_cocotte", "Œufs cocotte aux épinards et mouillettes", 5, 15,
      [I("egg", 110, "P"), I("spinach", 120, "V"), I("cream", 20, "A"), I("bread", 70, "S")],
      ["Répartir épinards et crème dans des ramequins, casser les œufs.", "Four 180 °C au bain-marie, 10 min.",
       "Servir avec le pain grillé."],
      tags=["rapide", "végétarien"]),
    R("salade_nicoise", "Salade niçoise", 15, 15,
      [I("tuna", 80, "P", sub="chickpeas"), I("egg", 55, "P"), I("potato", 150, "S"), I("green_beans", 100, "V"),
       I("tomato", 100, "V"), I("olives", 15, "T", opt=True), I("vinaigrette", 15, "A")],
      ["Cuire pommes de terre, haricots et œufs (ou utiliser ceux du batch).", "Couper tomates et pommes de terre.",
       "Assembler avec thon, olives et vinaigrette."],
      keep=1, tags=["été", "boîte à lunch"], bases={"b_potato": 5, "b_eggs": 3}),
    R("poulet_basquaise", "Poulet basquaise et riz", 15, 40,
      [I("chicken_thigh", 130, "P", sub="chickpeas"), I("pepper", 120, "V"), I("tomato_crushed", 100, "A"), I("onion", 40, "V"),
       I("rice", 180, "S")],
      ["Dorer le poulet.", "Ajouter oignons et poivrons émincés, puis les tomates.", "Mijoter 25 min ; servir avec le riz."],
      keep=3, freeze=True, bases={"b_rice": 3, "b_veg_prep": 3}),
    R("veloute_butternut", "Velouté de butternut et tartines", 15, 35,
      [I("butternut", 300, "V"), I("cream", 20, "A"), I("onion", 30, "V"), I("bread", 60, "S"), I("bacon", 30, "P", opt=True),
       I("comte", 20, "T", opt=True)],
      ["Éplucher et couper la courge, la cuire 20 min avec l'oignon.", "Mixer avec la crème.",
       "Servir avec tartines grillées et lardons dorés."],
      keep=4, freeze=True, tags=["hiver"]),
    R("burgers", "Burgers maison et frites au four", 15, 30,
      [I("burger_bun", 80, "S"), I("beef5", 125, "P", sub="egg"), I("emmental", 20, "T", opt=True), I("tomato", 40, "V"),
       I("salad", 20, "V"), I("fries", 180, "S")],
      ["Enfourner les frites 25 min à 220 °C.", "Cuire les steaks, fondre le fromage dessus.", "Monter les burgers."],
      tags=["enfants"], bases={"b_veg_prep": 2}),
    R("gratin_courgettes", "Gratin de courgettes et riz", 10, 40,
      [I("zucchini", 250, "V"), I("egg", 55, "P"), I("cream", 40, "A"), I("grated_cheese", 30, "T"), I("rice", 150, "S")],
      ["Précuire les courgettes en rondelles 5 min.", "Mélanger œuf, crème, fromage ; verser sur les courgettes.",
       "Four 200 °C, 25 min ; servir avec le riz."],
      keep=2, tags=["végétarien", "four"], bases={"b_rice": 3}),
    R("saumon_quinoa", "Pavé de saumon, quinoa et brocoli", 10, 20,
      [I("salmon", 125, "P", sub="egg"), I("quinoa", 170, "S"), I("broccoli", 150, "V"), I("lemon", 15, "A")],
      ["Cuire le quinoa et le brocoli.", "Cuire le saumon côté peau 6 min puis 2 min de l'autre côté.", "Arroser de citron."],
      keep=1, tags=["rapide"], bases={"b_quinoa": 3, "b_veg_prep": 3}),
    R("pates_pesto_mozza", "Pâtes au pesto, tomates et mozzarella", 10, 15,
      [I("pasta", 220, "S"), I("pesto", 25, "A"), I("tomato", 100, "V"), I("mozzarella", 60, "P")],
      ["Cuire les pâtes.", "Mélanger avec le pesto.", "Ajouter tomates et mozzarella en dés (se mange aussi froid)."],
      keep=1, tags=["rapide", "végétarien", "enfants", "boîte à lunch"]),
    R("chou_fleur_roti", "Chou-fleur rôti, pois chiches et semoule", 10, 35,
      [I("cauliflower", 200, "V"), I("chickpeas", 120, "P"), I("semolina", 150, "S"), I("spices", 3, "A"),
       I("olive_oil", 10, "A"), I("greek_yogurt", 40, "A", opt=True)],
      ["Fleurettes de chou-fleur et pois chiches, huile et épices.", "Four 210 °C, 25 min.",
       "Servir sur la semoule avec le yaourt."],
      keep=2, tags=["végétarien", "four"], bases={"b_veg_prep": 3}),
    R("tartines_avocat_oeuf", "Tartines avocat et œuf", 10, 15,
      [I("bread", 100, "S"), I("avocado", 75, "T"), I("egg", 110, "P"), I("tomato", 60, "V")],
      ["Cuire les œufs mollets 6 min.", "Écraser l'avocat sur le pain grillé.", "Ajouter tomate et œuf."],
      tags=["rapide", "végétarien"], bases={"b_eggs": 5}),
    R("boeuf_poivrons_nouilles", "Bœuf sauté aux poivrons et nouilles", 15, 15,
      [I("rumsteak", 130, "P", sub="tofu"), I("pepper", 120, "V"), I("onion", 30, "V"), I("noodles", 200, "S"),
       I("soy_sauce", 15, "A")],
      ["Cuire les nouilles.", "Saisir le bœuf en lamelles 2 min, réserver.", "Sauter poivrons et oignon, ajouter bœuf, nouilles et soja."],
      keep=1, tags=["rapide"], bases={"b_veg_prep": 4}),
    R("crevettes_ail", "Crevettes à l'ail, courgettes et riz", 15, 20,
      [I("shrimp", 130, "P", sub="chicken"), I("garlic", 5, "A"), I("zucchini", 150, "V"), I("rice", 180, "S"),
       I("olive_oil", 10, "A")],
      ["Sauter les courgettes en dés 6 min.", "Ajouter crevettes et ail, 3 min.", "Servir avec le riz."],
      keep=1, tags=["rapide"], bases={"b_rice": 3}),
    R("moussaka_express", "Moussaka express", 20, 50,
      [I("eggplant", 200, "V"), I("beef5", 100, "P", sub="red_lentils"), I("tomato_crushed", 100, "A"),
       I("greek_yogurt", 50, "A"), I("grated_cheese", 20, "T"), I("onion", 30, "V")],
      ["Rôtir les aubergines en tranches 20 min.", "Viande aux oignons et tomates, 10 min.",
       "Alterner dans un plat, napper de yaourt et fromage, four 200 °C 20 min."],
      keep=3, freeze=True, tags=["four"], bases={"b_beef_mince": 8, "b_roast_veg": 10}),
    R("salade_pates_poulet", "Salade de pâtes poulet-pesto", 10, 15,
      [I("pasta", 200, "S"), I("chicken", 100, "P", sub="mozzarella"), I("pesto", 20, "A"), I("tomato", 80, "V")],
      ["Cuire les pâtes, les rafraîchir.", "Mélanger avec pesto, tomates et poulet en dés."],
      keep=2, tags=["rapide", "boîte à lunch", "été"], bases={"b_chicken": 6}),
    R("gratin_chou_fleur", "Gratin de chou-fleur au jambon", 15, 40,
      [I("cauliflower", 250, "V"), I("ham", 60, "P", opt=True), I("milk", 100, "A"), I("flour", 10, "A"), I("butter", 8, "A"),
       I("grated_cheese", 30, "T"), I("potato", 150, "S")],
      ["Cuire chou-fleur et pommes de terre 12 min à la vapeur.", "Béchamel : beurre, farine, lait.",
       "Mélanger avec le jambon, fromage dessus, four 200 °C 20 min."],
      keep=2, tags=["four", "hiver"], bases={"b_veg_prep": 3, "b_potato": 4}),
    R("poulet_teriyaki", "Poulet teriyaki, brocoli et riz", 15, 20,
      [I("chicken", 130, "P", sub="tofu"), I("soy_sauce", 15, "A"), I("honey", 8, "A"), I("broccoli", 150, "V"), I("rice", 180, "S")],
      ["Saisir le poulet en morceaux.", "Ajouter soja et miel, laisser caraméliser 3 min.", "Servir avec brocoli vapeur et riz."],
      keep=2, tags=["rapide", "enfants"], bases={"b_rice": 3, "b_veg_prep": 3}),
    R("wok_tofu_cacahuete", "Wok de tofu, légumes et nouilles de riz", 15, 15,
      [I("rice_noodles", 200, "S"), I("tofu", 130, "P"), I("wok_veg", 150, "V"), I("soy_sauce", 15, "A"),
       I("peanut_butter", 15, "A", opt=True)],
      ["Tremper les nouilles de riz dans l'eau bouillante 5 min.", "Dorer le tofu, ajouter les légumes 5 min.",
       "Ajouter nouilles, soja et beurre de cacahuète détendu à l'eau."],
      keep=1, tags=["rapide", "végétarien"]),
    R("pdt_sautees_oeufs", "Pommes de terre sautées, œufs au plat et haricots verts", 15, 20,
      [I("potato", 220, "S"), I("egg", 110, "P"), I("green_beans", 150, "V"), I("butter", 8, "A")],
      ["Couper les pommes de terre cuites, les dorer 10 min.", "Cuire les haricots verts.", "Cuire les œufs au plat."],
      tags=["rapide", "végétarien", "enfants"], bases={"b_potato": 8}),
    R("poelee_chorizo", "Poêlée de légumes, chorizo et riz", 10, 15,
      [I("frozen_veg", 200, "V"), I("chorizo", 40, "P", sub="chickpeas"), I("rice", 180, "S")],
      ["Dorer le chorizo en rondelles.", "Ajouter la poêlée surgelée, 10 min.", "Servir avec le riz."],
      keep=2, tags=["rapide"], bases={"b_rice": 3}),
    R("potee_saucisses", "Potée au chou et saucisses", 15, 50,
      [I("sausage", 100, "P", sub="chickpeas"), I("cabbage", 200, "V"), I("carrot", 80, "V"), I("potato", 200, "S"), I("onion", 30, "V"), I("stock", 5, "A")],
      ["Couper le chou, les carottes, les pommes de terre et l'oignon.", "Couvrir d'eau avec le bouillon cube, cuire 25 min.", "Ajouter les saucisses dorées, mijoter 15 min."],
      keep=3, freeze=True, tags=["hiver"]),
    R("endives_jambon", "Endives au jambon gratinées", 20, 55,
      [I("endive", 250, "V"), I("ham", 80, "P", sub="egg"), I("milk", 150, "A"), I("flour", 12, "A"), I("butter", 10, "A"), I("grated_cheese", 30, "T"), I("potato", 150, "S")],
      ["Cuire les endives 20 min à la vapeur, bien les égoutter.", "Béchamel : beurre, farine, lait, 5 min en fouettant.", "Rouler les endives dans le jambon, napper, fromage, four 200 °C 20 min."],
      keep=2, tags=["hiver", "four"]),
    R("soupe_poireaux_pdt", "Soupe poireaux-pommes de terre et tartines", 10, 35,
      [I("leek", 150, "V"), I("potato", 200, "S"), I("cream", 30, "A"), I("stock", 5, "A"), I("bread", 70, "S"), I("comte", 20, "P")],
      ["Émincer les poireaux, couper les pommes de terre.", "Cuire 25 min dans l'eau avec le bouillon cube.", "Mixer avec la crème ; servir avec les tartines au comté."],
      keep=4, freeze=True, tags=["hiver", "végétarien"]),
    R("blanquette_dinde", "Blanquette de dinde express et riz", 20, 45,
      [I("turkey", 130, "P", sub="tofu"), I("carrot", 80, "V"), I("leek", 60, "V"), I("mushrooms", 60, "V"), I("cream", 50, "A"), I("stock", 5, "A"), I("rice", 180, "S")],
      ["Couper la dinde et les légumes.", "Couvrir d'eau avec le bouillon cube, mijoter 25 min.", "Ajouter les champignons et la crème, 5 min ; servir avec le riz."],
      keep=3, freeze=True, tags=["hiver", "enfants"], bases={"b_rice": 3}),
    R("salade_endives_noix", "Salade d'endives, pomme, noix et comté", 15, 15,
      [I("endive", 150, "V"), I("apple", 80, "V"), I("walnuts", 20, "T", opt=True), I("comte", 30, "P"), I("ham", 60, "P", opt=True), I("vinaigrette", 15, "A"), I("bread", 60, "S")],
      ["Émincer les endives, couper la pomme et le comté en dés.", "Ajouter les noix et le jambon.", "Assaisonner et servir avec le pain."],
      keep=1, tags=["hiver", "rapide", "sans cuisson"]),
    R("tartiflette", "Tartiflette au camembert", 20, 55,
      [I("potato", 300, "S"), I("bacon", 50, "P", sub="mushrooms"), I("onion", 50, "V"), I("camembert", 60, "T"), I("cream", 30, "A"), I("salad", 60, "V")],
      ["Cuire les pommes de terre 15 min, les couper en rondelles.", "Revenir oignon et lardons.", "Alterner dans un plat, crème, camembert, four 200 °C 20 min ; servir avec la salade."],
      keep=3, freeze=True, tags=["hiver", "four", "enfants"], bases={"b_potato": 8}),
    R("risotto_butternut", "Risotto à la courge butternut", 25, 35,
      [I("rice", 220, "S"), I("butternut", 150, "V"), I("onion", 30, "V"), I("parmesan", 15, "T"), I("stock", 5, "A"), I("butter", 8, "A")],
      ["Revenir l'oignon et la courge en petits dés.", "Ajouter le riz puis le bouillon louche par louche, 18 min.", "Ajouter parmesan et beurre."],
      keep=1, tags=["hiver", "végétarien"]),
    R("navarin_dinde", "Navarin de dinde aux navets", 20, 50,
      [I("turkey", 130, "P", sub="chickpeas"), I("turnip", 100, "V"), I("carrot", 100, "V"), I("potato", 180, "S"), I("onion", 30, "V"), I("tomato_sauce", 40, "A")],
      ["Dorer la dinde en morceaux avec l'oignon.", "Ajouter les légumes en morceaux, le coulis et un verre d'eau.", "Mijoter 30 min à couvert."],
      keep=3, freeze=True, tags=["hiver"]),
]


def catalog_ids():
    ids = set()
    for name in ("MealPlan.kt", "Ingredients.kt"):
        ids |= set(re.findall(r'\bf\("([a-z0-9_]+)"', (SRC / name).read_text(encoding="utf-8")))
    return ids


def main():
    ids = catalog_ids()
    errors = []
    base_ids = {b["id"] for b in BASES}
    seen = set()
    for r in RECIPES:
        if r["id"] in seen:
            errors.append(f"{r['id']} : id en double")
        seen.add(r["id"])
        if r["activeMin"] > r["totalMin"]:
            errors.append(f"{r['id']} : temps actif > temps total")
        for i in r["ingredients"]:
            for fid in filter(None, (i["foodId"], i.get("substitute"))):
                if fid not in ids:
                    errors.append(f"{r['id']} : aliment inconnu {fid}")
        for group in r.get("needs", []):
            for a in group:
                if a not in APPLIANCES:
                    errors.append(f"{r['id']} : appareil inconnu {a}")
        for a, saved in r.get("faster", {}).items():
            if a not in APPLIANCES or saved >= r["activeMin"]:
                errors.append(f"{r['id']} : gain {a} incorrect")
        for b in r.get("bases", {}):
            if b not in base_ids:
                errors.append(f"{r['id']} : base inconnue {b}")
    for b in BASES:
        for fid in b["foodIds"]:
            if fid not in ids:
                errors.append(f"{b['id']} : aliment inconnu {fid}")
    for k in list(NEEDS) + list(FASTER):
        if k not in seen:
            errors.append(f"{k} : recette inconnue (appareils)")
    if errors:
        print("\n".join(errors))
        sys.exit(1)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({"recipes": RECIPES, "bases": BASES}, ensure_ascii=False, indent=1), encoding="utf-8")
    print(f"{len(RECIPES)} recettes, {len(BASES)} bases → {OUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
