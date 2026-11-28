# Les points arrivés du téléphone (2026-11-28)

Les items de la section « En provenance du tel » de `TODO.md` au 2026-11-28, discutés un à un, plus une demande de l'utilisateur sur la tuile d'une zone, rattachée au point 2.2. Chaque point dit où il en est : décidé, ou pas encore discuté. Le tri précédent, du 2026-11-26, est `docs/design/phone-inbox.md`.

## L'implémentation

Décidée le 2026-11-28, à mener en autonomie :

- Tout sur `develop`, un commit par intention, chaque commit compilant (`./run compile`). La suite complète (`./run test`) une seule fois, à la toute fin de l'ensemble ; le seul échec admis, la démo sans Parcours (2.5).
- L'ordre : 1. `self`, genre de Terme (2.7) ; 2. les icônes (4) : Lucide en pack intégré, le rendu par thème et le cache, puis l'import des packs, leur recherche, leur export ; 3. la brique Chose étendue et l'éditeur des pièces par `ThingBrowser` (3) ; 4. le Geste et les formes de pièce (2.2, avec 2.4 et le retrait d'`identity_id`) ; 5. les widgets (2.3).
- Dans le même commit que le code : la doc durable, les textes dans les deux langues, ceux de l'IA. Un point codé est élagué d'ici, ses garanties devenues tests. Ce qui ne se voit que sur le téléphone va dans « À passer sur le téléphone » de `TODO.md`.
- Un choix que cette conception n'a pas prévu se note ici, non tranché, et le chantier suivant avance s'il n'en dépend pas.

## Les points

1. Une Séance en attente qui bloque celles des autres outils — décidé, rien ne change.
2. Le retour d'un utilisateur sur la 0.9.12, ce qui restait après la réponse à son premier retour (`write_plan`, `record` sur un plan vide, `AVERAGE`, `app_context`, identifiants courts étant réglés ou expliqués) :
   1. Le « + » d'un Suivi à un seul raccourci qui note ce raccourci — absorbé par 2.2.
   2. Une action par défaut, une case unique qui agit sur la tuile d'une zone — décidé.
   3. Des widgets Android — décidé pour la v1.
   4. `UPDATE_ZONE` qui refuse `tile_pieces` et `tile_pieces_icons` — décidé, avec 2.2.
   5. `DemoContentTest` « every tool type » qui échoue sur la 0.9.12 — décidé, rien ne change.
   6. L'ordre des tuiles d'un groupe par le connecteur — fait.
   7. Une lecture de Parcours qui affiche un champ du plan — décidé.
   8. `zone_contents` sans zone, trop long — fait.
   9. Une liste d'accès vide sur une routine — vérifié, déjà écrit partout.
   10. Robolectric en local sur macOS — fait.

## 1. Une Séance en attente qui bloque les autres

La demande : une Séance finie qui attend « Terminer la séance » (l'état `to_finish`) empêche une Séance d'un autre outil de démarrer.

C'est voulu : `SequenceService.start` refuse toute Séance de l'app tant qu'une autre tourne ou attend d'être terminée (`unfinished()`), et `docs/TOOLS.md` l'écrit. Décidé : on n'y touche pas. Noté dans `TODO.md`, « Écarté ».

## 2.1 et 2.2. L'action d'une pièce de la tuile de zone

Deux demandes réunies : celle de cet utilisateur (2.1, un compteur noté en un toucher : dans `TrackingTile.kt`, la seconde case d'un Suivi ouvre toujours la saisie libre ; 2.2, une action par défaut et une case unique qui agit) ; celle de l'utilisateur, qui trouve le « + » d'une pièce peu joli sur la tuile (une Note par exemple), et propose un cadre accordé à la couleur de l'icône de l'outil, ou l'icône de l'outil qui fait l'action elle-même, dans un cadre de bouton qui la distingue d'une icône qui ouvre.

### Ce qui existe

Sur la tuile d'une zone en icônes (`docs/design/icon-tiles.md`, `ZoneTilePieces.kt`), chaque pièce, c'est-à-dire un outil, une Tâche, une routine, un repère ou une variable de la zone, prend :

- une case, l'icône seule, qui ouvre la chose ;
- ou deux cases si elle est cochée « avec son résumé » : l'icône, plus la seconde case que son type déclare (`ToolTypeContract.tileSecond`, `IconSecond` : `GESTURE` pour un geste, `STATE` pour un état, `WAITING` pour le compte de ce qui attend).

Un repère et une variable avec leur résumé gardent une seule case, leur valeur sous l'icône (`stacked`). Le geste de la seconde case est un bouton d'action standard du thème (`IconGesture`, `UI.ActionButton` en petite taille), qui ignore la couleur de l'outil. Un appui long sur une pièce ouvre la config de l'outil (`ZoneTilePieces.kt`, `Place.ToolConfig`), comme partout dans l'app. Le stockage d'une pièce est `TilePieces.Piece(id, summary)`.

### Ses points

1. Une troisième forme de pièce : l'icône qui porte l'action, sur une seule case.
2. L'action d'une pièce : une seule par pièce, la même que la pièce la montre sur sa seconde case ou sur son icône.
3. L'action du Suivi, le seul outil où elle se choisit, et son sélecteur.
4. Le Suivi oui/non : ses boutons Oui et Non, qu'on écarte.
5. L'apparence : le cadre de l'icône qui agit, la couleur du geste de la seconde case.
6. Le stockage de la forme et de l'action d'une pièce, son schéma, et le connecteur (l'IA et les clients MCP).

Voisin : le refus des pièces par `UPDATE_ZONE` (2.4), qui se corrige avec le point 6.

### Décisions actées

#### Les formes d'une pièce

- Trois formes : l'icône seule, qui ouvre la chose ; l'icône et sa seconde case ; l'icône qui porte l'action.
- Quand l'icône porte l'action, la seconde case disparaît : la pièce tient sur une case.
- Une pièce n'a qu'une action. Qu'elle soit sur la seconde case ou sur l'icône, c'est la même.
- L'appui long reste la config de l'outil, sur les trois formes : c'est le geste de toute l'app. Une pièce qui agit n'ouvre donc plus l'outil depuis la tuile ; il s'ouvre depuis la page de la zone.

#### L'action de chaque outil

Une action fixe, sans réglage :

| Pièce | Action |
|---|---|
| Note, Journal, Fiche, Agenda, Liste | une nouvelle entrée (le « + ») |
| Questionnaire | « Remplir » : le remplissage le plus ancien qui attend, sinon un nouveau |
| Séance | « Démarrer », avec sa fenêtre de lancement (`LaunchDialog`) comme le bouton de l'outil : programme, durée ou vidéo demandés selon sa sorte |
| Tâche | la lancer |
| Routine | la lancer, ou ouvrir sa conversation, selon son usage (comme sa seconde case aujourd'hui) |

Pas d'action : Flashcards, Messages, Objectif, Graphique, Schéma, Parcours, repère, variable. Leur pièce reste l'icône seule, ou l'icône et son état ou son compte.

#### L'action du Suivi

Le Suivi est le seul outil où l'action se règle, dans la config de la pièce :

- a. la saisie libre (le « + » d'aujourd'hui) ;
- b. le « + » du premier raccourci ;
- c. le crayon du premier raccourci.

Le premier raccourci, plutôt qu'un raccourci désigné par son nom : un nom change, l'ordre se voit dans la config du Suivi. Réordonner les raccourcis change donc l'action de la pièce.

Le choix par défaut est b s'il y a un raccourci, a sinon. Il est écrit au moment où la pièce reçoit une action, et le sélecteur le montre comme un choix fait : jamais une valeur vide qui voudrait dire « le défaut, calculé à l'affichage ». Ajouter ou retirer un raccourci ensuite ne change pas l'action.

Le sélecteur ne propose que les choix qui font quelque chose de différent. Ce que fait chaque bouton d'un raccourci aujourd'hui (`ShortcutButtons`) :

| Sorte de Suivi | b, le « + » du raccourci | c, son crayon |
|---|---|---|
| Nombre avec une valeur fixée | note tout de suite | la saisie préremplie |
| Nombre sans valeur, échelle, choix, texte | ouvre la saisie | comme b, donc pas proposé |
| Occurrence | note tout de suite | la saisie (l'heure) |
| Chronomètre | démarre ou arrête | sans objet, donc pas proposé |
| Oui/non | pas de « + » : ses deux boutons, Oui et Non, non proposés | la saisie préremplie |

#### Le Suivi oui/non

Deux choix : la saisie libre, le crayon du premier raccourci, qui ouvrent tous deux la saisie. Les boutons Oui et Non d'un raccourci ne sont pas proposés : un toucher qui note Non d'office, sous une marque mal lue sur une petite case, risque trop pour ce qu'il fait gagner. À rouvrir sur un cas réel.

#### L'apparence

- L'icône qui agit reste l'icône de l'outil, sa couleur comprise, et porte dans un coin une marque d'action : l'icône de son `ButtonAction` (plus, crayon, lecture…). Elle dit ce que fait le toucher, pas seulement qu'il agit : un Suivi dont le « + » note tout de suite et le même dont le crayon ouvre la saisie auraient le même cadre. Pas de cadre de bouton.
- La marque et le geste de la seconde case prennent la couleur de l'outil (`icon_color`), dans les tons de son icône inversés : dans le thème par défaut, un disque à l'encre de la pastille, le symbole dans sa couleur de fond, un liseré de la surface autour de la marque ; dans le retro, qui n'a pas de pastille, le carré du bouton rempli de la couleur des pixels de l'icône au lieu de l'encre moyenne, le symbole dans la crème du fond. Un outil sans couleur garde l'apparence standard du bouton du thème. Sur la page de l'outil, le bouton reste standard : tout y appartient à l'outil.
- Chaque thème dessine la marque, une pièce de plus de `ThemeContract` à côté de `ItemIcon`. En retro, un « + » lisible prend 5 pixels sur 5 dans une icône de 22, sur un coin du dessin : à essayer sur la planche (`pixelize_icons.py --plank`), aux petits crans surtout, avant de la fixer.

#### Le Geste, une brique

Rien dans l'app ne nommait l'action d'une pièce : les opérations du dispatcher n'en couvrent que la moitié (la saisie libre, la fenêtre de lancement d'une Séance, le remplissage d'un Questionnaire, la conversation d'une routine ouvrent quelque chose), et une fenêtre n'est pas un lieu (`Place`). Le Geste devient une brique avant son premier usage (`docs/BRICKS.md`), servie par la tuile d'une zone, l'éditeur des pièces, l'IA et le connecteur, puis le toucher d'un widget (2.3).

- Son modèle : chaque type déclare sa liste fermée de gestes, chacun un nom en snake_case, son `ButtonAction`, son intitulé, et s'il ouvre quelque chose (un widget, qui agit hors de l'app, ne jouera que ceux qui n'ouvrent rien). Le Suivi déclare selon sa sorte `free_entry`, `shortcut_add`, `shortcut_edit` (la table ci-dessus) ; une Note, `add`.
- Sa forme stockée : son nom seul sur la pièce (`"gesture": "shortcut_add"`), relu contre la liste du type, refusé hors d'elle.
- Son sélecteur : la liste du type et ses intitulés, dans la config de la pièce ; absent quand le type n'a qu'un geste, c'est-à-dire partout sauf trois sortes de Suivi (un nombre à valeur fixée, une occurrence, un oui/non).
- Il se règle sur la pièce, non sur l'outil : la forme de la pièce s'y choisit déjà, et un widget, autre place de la même chose, gardera le sien.

#### Le type fournit le geste, le cœur le dessine

`ToolTile` rend, pour un geste demandé, la paire de son `ButtonAction` et de ce que fait le toucher ; le cœur en dessine la seconde case ou la marque de l'icône, dans la couleur de l'outil, selon la forme de la pièce. Une fenêtre qu'ouvre le geste (la fenêtre de lancement d'une Séance) reste dans la composition de la tuile du type. Une seule action par pièce, la même aux deux endroits, tient ainsi par construction, et la couleur et la marque s'écrivent une fois. Les `Second()` à geste (Note, Journal, Fiche, Agenda, Liste, Questionnaire, Séance, Suivi) se réécrivent ; `IconSecond.GESTURE` dit qu'un type a des gestes. La Tâche et la routine, qui ne sont pas des outils, fournissent le leur dans leur propre code de pièce, dessiné de même.

#### Le stockage

Une pièce de `tile_pieces` : `{"id", "form", "gesture"?}`.

- `form` remplace le booléen `summary` : `icon`, `pair` ou `acts`, les mots que le code donne déjà à l'icône et à la paire d'une pièce (`LookSpec.sizes`). Une clé pour trois formes exclusives, plutôt que deux booléens dont une combinaison n'aurait pas de sens.
- `gesture` est écrit dès que la pièce montre un geste : en `acts`, et en `pair` d'un type à gestes (`IconSecond.GESTURE`), même quand le type n'en a qu'un ; absent en `icon` et en `pair` d'un état ou d'un compte.
- Refusés à l'écriture : `acts` sur un type sans geste, un geste hors de la liste du type, un `gesture` en `icon`.
- La migration : `summary` vrai devient `pair`, faux `icon` ; une paire d'un type à gestes reçoit son geste par défaut (`shortcut_add` pour un Suivi qui a un raccourci, le seul de sa liste ailleurs) : ce que fait chaque pièce ne change pas.
- La forme vaut pour les icônes : sur une tuile en texte (`tile_pieces_icons` faux), une pièce `acts` se montre comme la `pair` de son geste. Basculer la tuile en texte et revenir ne perd rien.
- La marque montre l'icône du geste telle quelle : la saisie libre d'un Suivi et le « + » de son raccourci, qui note tout de suite, portent tous deux un « + » ; l'utilisateur choisit son réglage.

Ce que le stockage entraîne, à coder avec lui : le schéma `zone_config`, ce qu'en lisent et écrivent l'IA et le connecteur (`UPDATE_ZONE`, `ARRANGE_PAGE`, avec le refus de 2.4), l'éditeur des pièces (`TilePiecesEditor`), le compte des cases (`stripCells`).

## 2.3. Des widgets Android

La demande : un widget compteur, l'icône d'un Suivi et son compte du jour, qu'un toucher note sans ouvrir l'app ; puis un widget général, chaque instance montrant une pièce. Un prototype en a tourné dans un fork de test, jeté : la conception repart de zéro ici.

### Décisions actées

- Un widget est une tuile de pièces : une rangée ou une colonne de pièces, chacune dans sa forme (`icon`, `pair`, `acts`) et avec son geste (2.2), une case du lanceur par icône. Une seule pièce est le widget d'une case, pas un type à part. Agrandi, il montre une pièce de plus ; réduit, les premières seulement.
- Pas de widget qui montre le résumé ou le corps d'un outil (un Graphique, une liste) en v1 : un widget est dessiné par le lanceur, d'une description limitée (`RemoteViews`, ou Jetpack Glance qui l'écrit), et chaque type d'outil y serait redessiné hors des thèmes, pour ce qu'un toucher qui ouvre l'app donne déjà.
- Un widget a sa propre liste de pièces, choisies n'importe où dans l'app, à la pose puis dans ses réglages, avec l'éditeur des pièces d'une tuile (`TilePiecesEditor`) ; l'app la garde sous le numéro que le système donne au widget. Pas le reflet de la tuile d'une zone : ce qu'on veut sous le pouce mêle plusieurs zones, et un widget est une place à part, qui garde son geste (2.2).
- Les noms : un réglage du widget, « Noms sous les icônes », oui par défaut, le nom de chaque pièce en petit sous son icône, sur une ligne coupée par « … », comme les icônes d'apps du lanceur ; une icône sans nom se distingue mal de ses voisines qui en ont toutes un. Une paire de repère ou de variable garde sa valeur sous l'icône, dans sa couleur d'état, sans nom. Ni titre du widget (une rangée du lanceur pour un mot), ni pièces en texte (une seconde mise en page, large) en v1.
- Le toucher : un geste qui n'ouvre rien (le « + » d'un raccourci qui note sur-le-champ, lancer une Tâche) se joue sans ouvrir l'app, par le dispatcher ; un geste qui ouvre quelque chose ouvre l'app sur la page de l'outil, sa fenêtre ouverte (un `EXTRA_GESTURE` à côté de `EXTRA_TOOL_INSTANCE_ID` et `EXTRA_PLACE`, `MainActivity`), le retour ramenant à l'écran du téléphone ; l'icône seule, ou celle d'une paire, ouvre l'app sur la chose, comme une notification. Le drapeau « ouvre quelque chose » de la brique Geste fait la coupure.
- Rien ne marque qu'un toucher ouvrira l'app, le cas attendu d'un widget. Un toucher qui agit sans rien ouvrir se dit après coup : le compte ou la valeur rafraîchis, sinon un toast (« Expresso noté », « Tâche lancée ») ; un échec aussi, par un toast, jamais un toucher sans effet visible.
- L'apparence : un seul dessin, quel que soit le thème de l'app, celui du thème par défaut (la pastille dans la couleur de l'outil, son icône Lucide), en clair ou en sombre selon le téléphone ; la marque d'action et le geste de la seconde case en tons de la pastille inversés (2.2). Un widget ne reprend ni les composants d'un thème, ni sa police, ni ses textures : un dessin par thème n'en rendrait qu'une ombre, pour neuf dessins à écrire. Si l'écart gêne, l'étape suivante : les couleurs de la palette du thème choisi, une fonction par thème, aucun dessin.
- Le rafraîchissement : à chaque écriture, par les événements de `DataChangeNotifier` (tout s'écrit dans le processus de l'app, planificateur compris), chaque widget recalculé, sans trier par ce que lisent ses pièces tant que ça ne pèse pas ; au début du jour de l'app (`TimeResolver`), par une alarme. Pas de rafraîchissement périodique : une pièce qui lit une période plus fine que le jour (« les 2 dernières heures ») retarde jusqu'à la prochaine écriture. Si ça gêne, toutes les 30 minutes, le plancher du système, pour un widget qui porte une telle pièce seulement.
- Où il vit : le lanceur tient le widget (sa place, sa taille, le numéro qu'Android lui donne, `appWidgetId`) ; Treelune tient ce qu'il montre, une ligne de sa table `widgets` (ce numéro, ses pièces sous la forme de `tile_pieces`, le réglage des noms), ajoutée par une migration. En base plutôt qu'en DataStore : une liste de pièces relue contre les choses de l'app va avec elles.
- Sa création : un appui long sur l'écran d'accueil, « Widgets », Treelune, le widget glissé à sa place ; Android ouvre alors l'écran de réglage du widget dans l'app (déclaré dans le manifeste), qui écrit la ligne à la validation, Android retirant le widget sur une annulation ; un appui long sur le widget, « Réglages », le rouvre (Android 12 et au-delà). Étape suivante, hors v1 : un bouton « Sur l'écran du téléphone » sur la page d'un outil, qui demande au lanceur un widget déjà réglé (`requestPinAppWidget`), un confort que certains lanceurs ne prennent pas.
- Une pièce dont la chose est supprimée ne se dessine plus, la liste n'étant pas nettoyée, pour qu'annuler la suppression la ramène, comme sur la tuile d'une zone (`TilePieces`) ; un widget dont toutes les pièces ont disparu dit « Plus rien à montrer », et un toucher ouvre ses réglages. Un widget retiré de l'écran efface sa ligne (le système prévient l'app).
- Hors des sauvegardes et des parties : un numéro de widget n'a de sens que pour le lanceur de ce téléphone, que quitte toute réinstallation ; une sauvegarde restaurée sur le même téléphone laisse la table telle quelle, les identifiants des choses gardés, ses widgets continuant. L'IA et le connecteur ne voient pas les widgets, que seul un geste sur le lanceur pose.
- La disposition suit la forme que l'utilisateur donne au widget, sans réglage : plus large que haut, une rangée ; plus haut que large, une colonne ; un carré de plus d'une case, une grille ligne par ligne, comme une tuile de zone repliée en rangées de deux (`folds`). Une paire prend deux cases dans ce sens ; ce qui ne tient pas n'est pas montré, les premières pièces d'abord. Bornes déclarées : de 1×1 à la largeur de l'écran.

### À vérifier en codant

- Qu'une routine se lance par le dispatcher sans écran.
- Qu'une restauration (`BackupService`) ne vide que les tables qu'elle liste ; sinon, la table `widgets` exclue nommément.

## 2.4. `UPDATE_ZONE` refuse les pièces de la tuile

La demande : la commande refuse `tile_pieces` et `tile_pieces_icons`, alors que le schéma `zone_config` les décrit ; les pièces d'une tuile de zone ne se règlent que dans l'app.

Le service les écrit (`ZoneService`, `zones.update`), mais la commande de l'IA ne les déclare pas (`AICommands`, `UPDATE_ZONE`) ; seul `ARRANGE_PAGE` les prend, par `zone_tile` et les repères du plan. Décidé, dans le chantier 2.2 : `UPDATE_ZONE` déclare `tile_pieces` (par id, la forme `{"id", "form", "gesture"?}`) et `tile_pieces_icons` ; `ARRANGE_PAGE` prend la même forme, un repère à la place de l'id ; une seule vérification au service. Dans la même passe, la dette de `TODO.md` : `identity_id`, que `ZoneService` ne lit plus, retiré de `CREATE_ZONE` et `UPDATE_ZONE` (`AICommands`, `ai_prompt_chunks.xml`).

## 2.5. `DemoContentTest` « every tool type »

La demande : le test échoue déjà sur la 0.9.12, vu en compilant un fork sans y toucher.

Il échoue aussi sur `develop` (2026-11-28) : la démo n'a aucun Parcours (`path`), 13 types d'outils sur 14. Décidé : rien ne change, une dette assumée jusqu'à la démo refaite (`TODO.md`, « À concevoir »), plutôt qu'un Parcours provisoire dans la démo ; d'ici là, ce test rouge en cache un autre du même test.

## 2.6. L'ordre des tuiles d'un groupe par le connecteur

La demande : un nouvel outil arrive en bas de son groupe. `arrange_page` le fait peut-être déjà, comme il cache une tuile ; si oui, il suffirait que la doc de l'apparence et celle de `create_tool` y renvoient.

`ARRANGE_PAGE` règle bien l'ordre des tuiles de chaque section, et `ai_chunk_environment` le disait, loin de la commande qui crée. Fait : `CREATE_TOOL`, `CREATE_VARIABLE`, `CREATE_READOUT`, `CREATE_TASK` et `CREATE_ROUTINE` disent que leur tuile arrive en bas de son groupe, et renvoient à `PAGE_PLAN` puis `ARRANGE_PAGE`.

## 2.7. Une lecture de Parcours qui affiche un champ du plan

La demande : une valeur de lecture qui lit un champ du plan (« {c} / {plafond} choisies », une jauge c / plafond) ; peut-on lire `self` pour un champ du plan ? Sinon, ce serait utile.

### Ce qui existe

Une sorte d'étape porte un repère calculé sur chacune de ses étapes (`readout` d'une sorte, `PathRead.readouts`). Le moteur saurait lire une valeur `{"self": "plafond"}` (`PathRules.read`), mais la config la refuse : la valeur est un `SettingNode.Term` des genres constante, variable et lecture (`Term.Kind`), et `self` n'est pas un genre de Terme, seulement un côté de comparaison ou un mot remplacé dans les filtres d'une lecture et un décalage de date (`PathSelf`). Vu le 2026-11-28 par un test (`PathServiceTest`, le repère d'une sorte, une valeur `{"self": "cap"}` ajoutée : refusée à l'écriture, « self: is not defined in the schema »), gardé hors commit pour ce chantier.

### Décisions actées

- `self` est l'élément pour lequel le contexte calcule (l'étape qu'une règle juge, celle dont la sorte affiche le repère) : un quatrième genre de Terme, offert là seulement où le contexte en fournit un. Pas une exception du Parcours : le prochain contexte qui en aura besoin le prend tel quel.
- Le contexte déclare ce que `self` atteint : ses clés, chacune avec son type de champ, et comment en lire la valeur ; `PathSelf` devient le premier fournisseur de cette déclaration du cœur. Le schéma que lit l'IA, la vérification de la config (une clé inconnue refusée) et le sélecteur à l'écran passent par elle seule.
- Une seule règle : partout où un Terme se tient, `self` est offert si le contexte en fournit un — un côté de comparaison, la valeur d'un repère ; dans une lecture (la valeur d'un filtre) et dans une date relative (son départ, son décalage), le remplacement de `PathSelf.substituted` passe au cœur : avant toute lecture, chaque `self`, à toute profondeur, mis à sa place en valeur écrite, lue une fois sur l'élément jugé, comme `FilterTerms` y met une variable. Le Parcours ne garde que sa déclaration et sa lecture des valeurs ; deux mécanismes pour la même notion forceraient le prochain contexte à réécrire le remplacement.
- À l'écran, le contexte nomme son élément, déclaré avec ses clés : « Cette étape » pour le Parcours, plus tard « L'entrée reçue » pour une Tâche ; ses clés suivent avec leurs intitulés (« Cette étape › Plafond »). Comme la référence, que nomme son contexte (« Relative to: the instant read »). L'IA lit `self` dans le schéma, décrit là où il se tient.
- `docs/BRICKS.md`, « What the context supplies », gagne l'élément jugé, à côté de la référence et de l'entrée jugée.
- À coder : `Term.Kind.SELF` et sa déclaration par le contexte (ses clés, leurs types, la lecture d'une valeur, le nom de l'élément) ; `SettingNode.Term` et `SettingNode.Condition` qui la reçoivent ; le schéma (`SettingsSchemaGenerator`), la vérification de la config, le remplacement au cœur, le sélecteur (`TermPicker`) ; `PathSelf` réduit à sa déclaration ; `docs/BRICKS.md` ; le test du repère d'une sorte qui lit `{"self": "cap"}` (gardé hors commit), puis une phrase et un exemple pour l'IA, au repère d'une sorte.
- Candidats suivants, pour éprouver la notion, non codés : l'entrée reçue par une Tâche lancée par une écriture (`TODO.md`, la suppression d'une copie). Distinct du côté `{"field"}` d'un filtre, lu ligne à ligne en SQL, que `self` ne fusionne pas : `self` se lit une fois, sur un élément en main.

## 2.8. `zone_contents` sans zone, trop long

La demande : environ 96 000 caractères, comme l'ancien `app_context` ; la même lecture par tranches.

Toute lecture du connecteur sauf celle de plusieurs entrées va déjà par tranches au-delà du seuil (`McpReads`, `text_from`), mais le seuil valait 200 000 par défaut, au-dessus des 98 000 où le client de l'utilisateur coupe. Fait : 90 000 par défaut, migration 126 (`ExternalAccessDataAtV126`) qui y passe un réglage resté à 200 000, une autre valeur étant celle de l'utilisateur. Une lecture de plusieurs entrées entre 90 000 et 200 000 est désormais refusée par l'app avec la façon de demander moins, au lieu de partir et d'être coupée par le client.

## 2.9. Une liste d'accès vide sur une routine

La demande : confirmer qu'une liste vide veut dire « aucune restriction », et l'écrire dans la doc.

Vérifié le 2026-11-28 : une liste vide veut dire tout atteindre, et c'est le défaut (`AccessMask.open`). C'est déjà écrit dans le code, dans `docs/AI.md` (« empty by default: everything is reached »), dans `CREATE_ROUTINE` (« Empty or left out, everything ») et sur l'écran (« Empty: it may do anything »). Rien à faire ; la réponse est à donner à l'utilisateur.

## 2.10. Robolectric en local sur macOS

La demande : `libsqliteJni.so` est compilé pour Linux, d'où une `UnsatisfiedLinkError` ; ça ne gêne que pour lancer les tests sur un Mac.

Le build prenait en dur la version Linux x64 du SQLite des tests, que le paquet `sqlite-bundled-jvm` fournit pour chaque plateforme (Linux et macOS en x64 et arm64, Windows x64). Fait : `app/build.gradle.kts` la choisit selon le système et le processeur de l'ordinateur, une plateforme absente faisant échouer le build en la nommant. Vu tourner sur Linux x64 seulement ; macOS reste à essayer par qui l'a signalé.

## 3. Le sélecteur des pièces

Demande de l'utilisateur (2026-11-28) : le sélecteur des pièces d'une tuile devrait montrer le type de chaque élément et son icône, et réutiliser le sélecteur d'éléments existant.

### Ce qui existe

L'éditeur des pièces (`TilePiecesEditor`) liste les pièces choisies avec leur icône et leur nom, sans leur type ; il en ajoute une par une liste de noms seuls (`UI.FormSelection`), sans icône ni type. Le navigateur des choses (`ThingBrowser`, la brique Chose) montre chaque ligne avec son icône, son nom et un détail, zone par zone et groupe par groupe ; mais ses sortes (`ReferenceKind` : l'app, une zone, un outil, une entrée, une variable, un événement) n'ont ni la Tâche, ni la routine, ni le repère.

### Décisions actées

- La brique Chose gagne trois sortes, la Tâche, la routine et le repère : `ReferenceKind`, la liste du navigateur (`references.choices`), le nom d'une chose supprimée (`references.names`). Chaque usage déclarant ses sortes (`ReferenceTarget.kinds`), un champ Référence ou un pointeur ne les voit pas tant qu'on ne le décide pas.
- L'éditeur des pièces choisit par `ThingBrowser`, borné aux sortes d'une pièce, et à sa zone pour la tuile d'une zone, à toute l'app pour un widget (2.3) : une ligne montre l'icône, le nom et le type.
- À vérifier en codant : que le détail d'une ligne du navigateur dise déjà le type (« Suivi », « Note ») ; sinon il l'ajoute.

## 4. Des packs d'icônes importables

Demande de l'utilisateur (2026-11-28) : de nouveaux packs d'icônes, importés, et partagés par l'export.

### Ce qui existe

Le vocabulaire est Lucide entier, compilé dans l'app : chaque icône un drawable généré d'avance (`scripts/generate_icons.py`), désignée par son nom ; tout l'affichage manie un numéro de ressource (`Icons.drawable` rend un `Int`, `ThemeContract.ItemIcon(resourceId: Int…)` dans chaque thème). Une icône importée n'en a pas : elle se dessine depuis un fichier lu au lancement.

### Décisions actées

- Un pack ajoute des icônes que Lucide n'a pas, de nouveaux noms du vocabulaire, qu'une zone ou un outil choisit. Pas un autre dessin des icônes existantes, travail de thème.
- Une icône importée est un SVG monochrome : au trait ou en formes pleines, sur n'importe quelle grille, ramenée à la case de l'icône et centrée ; une seule encre, quelle qu'elle soit (`currentColor`, `#000`…), lue comme l'encre du thème, qui la teinte comme les autres (`icon_color`, palette, e-ink) ; l'invisible (`stroke="none"` sans remplissage) ignoré. Le tracé lu par le `PathParser` de Compose, les formes de base de ces jeux (ligne, cercle, rectangle, polyligne, polygone, ellipse) par l'app, sans dépendance nouvelle.
- Un SVG refusé à l'import dit pourquoi (une seconde couleur, une image intégrée, une forme non lue) ; jamais une icône à moitié lue sans un mot.
- Passent ainsi tels quels, de mémoire et non vérifié sur leurs fichiers : Feather, Tabler, Heroicons, Phosphor, Material Icons et Symbols, Bootstrap Icons, Font Awesome Free. Pas les icônes en couleur, ni les polices d'icônes (leur version SVG, oui). L'épaisseur du trait et le plein contre le trait diffèrent d'un jeu à l'autre : le choix de l'utilisateur.
- Rien sur les licences : une partie exportée porte déjà des images, des sons, des textes sans que l'app en juge ; l'utilisateur en répond.
- Le duotone (une seconde couche de la même encre, transparente) accepté : son opacité gardée, tramée par les thèmes sans demi-teinte (l'e-ink, le retro, qui trame déjà ses opacités en points dans un graphique).
- Pas de conversion des couleurs dans l'app : aplatie, une icône en couleur perd les détails que portait le contraste. Hors de l'app, avec des outils libres : un SVG en couleur refait à la main (Inkscape), une police d'icônes découpée en SVG (FontForge), un PNG vectorisé (potrace, pour une silhouette), un SVG presque conforme nettoyé (SVGO, l'encre normalisée).
- Un pack, un `.zip` : ses SVG et un `pack.json`, au format de l'index que l'app lit pour Lucide (`assets/icons/index.json`) — l'identifiant du pack, son nom, son crédit ou sa licence en texte (montrés dans Réglages › Interface › Icônes, comme les crédits des polices), et pour chaque icône ses mots-clés et ses catégories. Un `.zip` de SVG seuls passe aussi, ses icônes trouvées par les mots de leur nom. La plupart des grands jeux publient leurs mots-clés (Lucide, Tabler, Phosphor, Material Symbols, Font Awesome, Bootstrap Icons ; pas Heroicons), de mémoire : un script du dépôt (`scripts/icon_pack.py`) convertit un jeu en pack, un adaptateur par jeu libre connu, et sert à l'utilisateur pour le sien. Plus tard, le site treelune.app propose en téléchargement les packs des jeux dont la licence le permet (MIT, Apache 2.0, CC BY), leur crédit dans `pack.json`.
- Un pack a un nom, donné à l'import d'un `.zip` ou de SVG choisis ensemble ; on y ajoute, en retire une icône, on le renomme, on le supprime, dans Réglages › Interface › Icônes. Le nom d'une icône vient de son fichier, nettoyé comme ceux de Lucide (`barbell.svg`, `barbell`) ; le nom stocké (`icon_name`) est `pack/nom` (`tabler/barbell`), le préfixe l'identifiant du pack fixé à sa création, non son nom affiché ; Lucide sans préfixe. Ni collision à trancher avec Lucide ou entre packs, ni nom qu'une mise à jour de Lucide viendrait prendre. Une icône ou un pack supprimé alors qu'une chose l'emploie : la suppression prévient d'abord en nommant ce qui l'emploie, comme pour un événement ; passée, la chose montre ses deux premières lettres (`Icons.drawable`).
- La recherche : un seul index, Lucide et les packs, une seule recherche pour l'écran et l'IA, comme aujourd'hui (`IconSelector`, `ICONS`). Sur tout par défaut ; à l'écran, les résultats groupés par source sous leur compte (« Lucide (12) », « Tabler (30) »), Lucide d'abord, et une rangée de choix au-dessus, « Toutes · Lucide · Tabler… », un seul à la fois, présente dès qu'un pack existe ; les catégories d'un pack sous son nom, à côté de celles de Lucide. `ICONS` gagne `pack` (un identifiant, ou `lucide`), liste les packs sans paramètre (`id`, `name`, `count`), rend le nom stocké de chaque icône et un `count_by_pack` ; les catégories d'un pack préfixées comme ses icônes (`tabler/sport`). La recherche de l'IA est en anglais : un pack aux mots-clés d'une autre langue se trouve mal par elle.
- Les catégories : chaque pack garde les siennes, à part. Sans recherche, le sélecteur montre celles de Lucide, puis une ligne par pack, qui ouvre ses catégories, ou sa grille s'il n'en a pas : chaque grille d'un seul style. Ce qui traverse les packs, c'est la recherche. Ni fusion avec les catégories de Lucide, ni correspondance à écrire dans le script.
- L'export d'une partie : les packs listés à son premier niveau, à côté des API et des identités, un pack coché partant entier (ses SVG, son `pack.json`, son crédit), un pack seul possible ; aucun coché par défaut. Une chose dont l'icône vient d'un pack non coché fait un lien qui avertit seulement (`PartLinks`), dit sous elle (« Utilise 3 icônes de Tabler »), le fichier partant quand même. À l'import sans le pack, ses icônes se montrent en deux lettres, le bilan nomme le pack qui manque ; le pack arrivé plus tard, elles s'affichent, le nom stocké étant déjà le bon. Un pack reçu que l'app a déjà (même identifiant) est gardé, ou remplacé au choix, offert seulement quand les deux diffèrent, comme une API ou une identité. Une sauvegarde emporte tous les packs.
- L'identifiant d'un pack : celui de son `pack.json`, sinon un tiré au sort pour un pack de SVG seuls ; deux utilisateurs qui importent le même `pack.json` ont le même pack.
- Chaque thème rend une icône à sa façon, d'où qu'elle vienne (Lucide ou un pack) ; plus de jeu d'icônes propre à un thème. `IconSource.OWN`, les icônes retro générées d'avance (`themes/retro/icons/`, 1 854), la pixelisation de `pixelize_icons.py` et ses deux retouches (`icon-retouches.txt`) s'en vont : le retro pixelise au vol, comme le faisait le script (l'icône rendue 8 fois plus grande dans sa boîte de 22, un pixel plein à 45 % de couverture), par le `Canvas` d'Android. Mesuré le 2026-11-28 sous Robolectric (graphisme natif) contre le jeu commité, retouches à part : 1 678 icônes identiques, 174 différentes (121 d'un pixel, 47 de deux, 6 de trois à six) ; vues sur une planche, des pixels de bord, sans perte de lecture, et les deux retouches recalculées se lisent : jugé équivalent, à l'œil.
- Le cœur garde en mémoire le rendu d'un thème qui transforme une icône (la forme, par thème, icône et taille), la couleur posée au dessin : aucun cache propre à un thème. Le même rendu en image sert la barre d'état et le widget.
- Lucide devient le pack intégré, mêmes mécanismes que les autres (ses SVG et son index dans `assets/` au format d'un pack, le même lecteur, le même rendu) ; deux privilèges, tirés de ce que l'interface de l'app dessine ses boutons et ses notifications avec lui : toujours là, insupprimable ; ses noms sans préfixe. Les drawables générés disparaissent ; `generate_icons.py` ne fait plus que préparer le pack Lucide depuis `third_party/lucide/`. À vérifier en codant : la petite icône d'une notification posée en image (`IconCompat.createWithBitmap`, `minSdk` 26), aussi nette dans la barre d'état ; le coût de lire un SVG au premier affichage, non mesuré.
- Aucune grille imposée : 24 sur 24 est celle de Lucide ; chaque icône ramenée à la case du thème. En retro, l'épaisseur du trait ramené à 22 pixels décide de la lecture (2 sur 24 donne environ 1,8 pixel ; un trait de 1,5 environ 1,4, qui risque de se trouer) : à voir sur une planche au premier pack essayé, une règle de pixelisation générale ajustée au besoin, jamais un réglage par pack.
