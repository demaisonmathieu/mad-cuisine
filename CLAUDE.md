# MAD Cuisine — contexte pour Claude Code

App Android perso (Kotlin + Jetpack Compose) de Mathieu : planification des repas du **foyer** (régimes, allergies, goûts et présences de chacun) en limitant le temps de préparation. Dépôt `demaisonmathieu/mad-cuisine` (push en SSH). Package `com.mathieu.madcuisine`. Réponds en français.

## Build et livraison
- Même pile que MAD Personal Trainer : Kotlin 2.0.21, Compose BOM 2024.12.01, Material3, AGP 8.7.3, Gradle 8.11.1, minSdk 26, target/compileSdk 35, kotlinx.serialization 1.7.3.
- CI GitHub Actions (`.github/workflows/build.yml`) : `testDebugUnitTest` + `assembleRelease`, release `v1.0.<run_number>` avec `MADCuisine.apk` ; updater intégré (`update/Updater.kt`).
- Signature : `app/release.p12` (PKCS12), mot de passe `madcuisine`, alias `mad`.
- Pas de SDK Android en local : pousser et vérifier l'onglet Actions.

## Recettes
- `app/src/main/assets/recipes.json` est **généré** par `python3 tools/build_recipes.py` (recettes + bases de batch, vérification des ids d'aliments). Modifier le script, pas le JSON.
- Quantités pour UNE portion adulte de référence, en grammes tels que mangés (féculents cuits). Composants : protéine, féculent, légumes, sauce, garniture. `optional` (retirable) et `substitute` (remplacement) servent à décliner l'assiette.

## Architecture (`app/src/main/java/com/mathieu/madcuisine/`)
- `data/` : `MealPlan` (repris de MAD Trainer : aliments pour 100 g, Mifflin-St Jeor, liste de courses avec conversion cuit → sec/cru), `Ingredients` (ingrédients de cuisine en plus, `Trait` de chaque aliment : viande, porc, poisson, lait, gluten…, produits de placard hors courses), `Household` (Member, Recipe, BatchBase, PlannedMeal, WeekPlan, HouseholdSettings, HouseholdState), `RecipeCatalog`, `HouseholdStore` (`household.json`, toutes les écritures via `update`), `LocalPrefs` (clé IA, jamais partagée).
- `planner/` (Kotlin pur, testé) : `Compatibility` (régime + allergies → substitut, retrait si facultatif, sinon plat impossible ; aliments pas aimés pénalisés ; favoris, goûts), `PortionSplitter` (plat commun décliné : besoins du repas par personne — Mifflin pour un adulte mesuré, repères par âge sinon — coefficient protéine / reste du plat, somme des assiettes = quantités à cuisiner), `WeekPlanner` (glouton avec score : temps actif max du jour, dîners en double → restes le lendemain midi, bases de batch choisies puis utilisées, ingrédients réutilisés, protéines variées ; `alternatives`, `replace`, `refreshAttendees`), `BatchScheduler` (cuissons longues d'abord, four ×2, plaque ×4), `Shopping`.
- `ui/` : thème Night Track (`Theme.kt`, `NightKit.kt` repris de MAD Trainer), onglets Semaine (`WeekScreen`, `MealSheet`), Cuisine (`CookScreen` : repas du jour ou séance de batch), Courses (`ShoppingScreen`), Foyer (`HouseholdScreen`, `MemberEditor`), plus `RecipesScreen`.
- `ai/` : `AnthropicClient`, `JsonRepair` (repris de MAD Trainer, pour la génération IA à venir).

## Pièges connus (Compose / Kotlin, comme MAD Trainer)
- Plusieurs enfants dans un `item {}` de LazyColumn se superposent → les envelopper dans une Column.
- Éviter les retours étiquetés dans les lambdas composables : utiliser if/else.
- kotlinx : `String.serializer()`, pas d'API expérimentales.

## Tests unitaires (app/src/test)
SeasonTest, PlannerTest (catalogue, compatibilité, assiettes, besoins enfants, semaine, absences, batch, ordonnancement, remplacement, courses, recettes perso), MealPlanTest (calculateur, écarts), FoodEstimatorTest, FoodPhotoTest, OpenFoodFactsTest, JsonRepairTest, AnthropicClientTest. Les tests lisent `src/main/assets/recipes.json`.

## À venir
- Étape 3 : synchro du foyer avec Firebase Firestore (connexion anonyme, code d'invitation, règles `firestore.rules`) — nécessite `app/google-services.json`.
- Étape 4 : IA (génération de la semaine, adaptation de recettes).

## Journal alimentaire (onglet Journal, `ui/MealsScreen`) — repris de MAD Trainer
- Comptage des calories et macros de la personne qui tient le journal (premier adulte du foyer avec poids et taille ; calculateur modifiable dans Objectifs, `targetsEdited`). Données dans `meal_plan.json` (`data/MealPlanStore`, 60 jours, aliments perso, saisies rapides), indépendantes de `household.json`.
- Vues Jour (jauge, macros, anneau, saisie, repas, écarts, journées types) / Semaine (bilan, copie d'un jour, journée type) / Objectifs. Pas de liste de courses ici : l'onglet Courses du foyer s'en charge.
- Saisie : choix dans le catalogue (`MealPlan`), saisie rapide (`FoodEstimator`, IA facultative), repas en photo (`FoodPhoto`, `AnthropicClient.completeWithImage`), repas dicté (`rememberDictation`, repli hors ligne `FoodPhoto.parseDictation`), code-barres (`play-services-code-scanner`, `OpenFoodFacts`, produit gardé sous `off_<code>`).
- Écarts (`data/MealBalance`) : sans plan d'entraînement, tous les jours comptent comme « faciles » (`DayLoad.EASY`). L'hydratation de MAD Trainer n'a pas été reprise.
- Clé d'API partagée avec le reste de l'appli (`AppViewModel.aiKey`, Foyer › IA).

## Saisons (`data/Season`)
- Mois de la semaine = celui de son jeudi. Tomate et concombre frais hors saison : recette écartée du planning (gardée en dernier recours si rien d'autre ne convient). Les autres légumes restent permis toute l'année et deviennent « surgelés » ou « en conserve » dans les courses hors saison (id `<aliment>@conserve`, produit drive à part). Bonus de score pour les produits de saison ; mois indiqué à l'IA.

## Stock et promos
- Recettes › « Stock et promos » : texte libre du stock (`HouseholdState.stock`) et produits relevés sur le drive (`promos`, `promosDay`, effacés au relevé suivant après 6 jours) → `HouseholdAi.pantryPrompt` / `parseRecipes`, 3 recettes à enregistrer une à une.
- Relevé : bouton « Relever les promos de cette page » dans l'onglet Site du Drive ; l'utilisateur affiche lui-même la page des promos (l'adresse de cette page n'est pas connue de l'appli).

- Courses › « Promos Leclerc » (ou Drive › « Voir les promos ») : liste avec recherche, relevé automatique une fois par jour depuis `promotions.aspx` (`Leclerc.promosUrl`, `promoProducts`).
- `data/Promos` rapproche les noms de produits des aliments (le nom doit commencer par l'aliment) : « En promo » dans la liste des recettes (et filtre) et sous chaque ingrédient ; relevé valable 7 jours.

## Équipement du foyer
- `Appliance` (four, micro-ondes, air fryer, mixeur, autocuiseur, robot cuiseur, vapeur, cuiseur à riz, mijoteuse) dans `HouseholdSettings.appliances`, plus `burners` (feux) et `ovenDishes` (plats ensemble au four).
- `Recipe.needs` / `BatchBase.needs` : groupes « l'un de ces appareils » (ex. four ou air fryer), `canMake` ; `Recipe.faster` : minutes actives gagnées avec un appareil. Renseignés dans `tools/build_recipes.py` (`NEEDS`, `FASTER`, `BASE_NEEDS`).
- Le planificateur ignore les recettes et bases infaisables ; `BatchScheduler` prend la capacité du four et des feux dans les réglages. Carte « Équipement » dans Foyer.

## Leclerc Drive (`drive/`, `ui/DriveScreen`)
- Pas d'API officielle : le site est ouvert dans une WebView de l'appli, l'utilisateur choisit son magasin et se connecte lui-même ; l'appli ne valide jamais la commande.
- `Leclerc` (pur, testé) : magasin lu dans l'adresse (accueil `fdN-courses.leclercdrive.fr/magasin-XXXXXX-XXXXXX-ville.aspx` ou pages `…/magasin-XXXXXX-XXXXXX-Ville/…`), libellés à entités HTML décodées, prix promo « 0,00 € » ignoré, contenance `kg`/`l`/`p`, recherche `recherche.aspx?TexteRecherche=`, produits lus dans les widgets `…_pnlElementProduit` (hors `ZeroResultat`), panier `lstProduitsLight`, ajout `POST panier.aspx?op=1` avec `d=<json>` (`iQuantite` = quantité totale visée), quantité d'articles d'après la contenance.
- `DriveBridge` : `fetch` exécuté dans la page (cookies et protection anti-robot du site), réponse par l'interface JS `MadDrive`. Requêtes espacées de 1,2 s ; un 403 = vérification du site → recharger la page puis relancer.
- Aliment → produit choisi une fois, gardé dans `HouseholdState.driveProducts` ; magasin dans `driveStore`. Bouton « Remplir mon panier Leclerc Drive » dans Courses.
- Format repris du projet communautaire `lborruto/mcp-leclerc-drive` (docs/api-capture.md) : peut casser si le site change.

## IA (`ai/HouseholdAi`, clé dans Foyer › IA, gardée sur le téléphone)
- Semaine par l'IA (bouton dans Semaine, envie facultative) : l'IA choisit une recette par case (`meals` slot → id) et propose au plus 3 nouvelles recettes ; `parseWeek` vérifie tout, les nouvelles recettes utilisées sont enregistrées en recettes perso (tag `ia`), puis `WeekPlanner.plan(ctx, week, picks)` suit les choix compatibles (convives, équipement) et calcule restes, batch et portions ; bilan dans `AppViewModel.aiReport`.
- Recette créée (« avec ce qu'il y a dans le frigo… ») ou adaptée (« Adapter avec l'IA » dans la fiche) : aperçu vérifié, puis Enregistrer ou Retoucher dans l'éditeur.
- `recipeFrom` : aliments du catalogue seulement (sinon rapprochés par leur nom, sinon retirés), grammes 1–600 par portion adulte, temps bornés, appareils connus, id `ia_<nom>` unique, bases de batch déduites des aliments ; réponse coupée réparée par `JsonRepair`. Tests : `HouseholdAiTest`.
