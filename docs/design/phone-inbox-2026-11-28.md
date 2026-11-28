# Les points arrivés du téléphone (2026-11-28)

Les items de la section « En provenance du tel » de `TODO.md` au 2026-11-28, discutés un à un, plus une demande de l'utilisateur sur la tuile d'une zone, rattachée au point 2.2. Chaque point dit où il en est : décidé, ou pas encore discuté. Le tri précédent, du 2026-11-26, est `docs/design/phone-inbox.md`.

## L'implémentation

Décidée le 2026-11-28, à mener en autonomie :

- Tout sur `develop`, un commit par intention, chaque commit compilant (`./run compile`). La suite complète (`./run test`) une seule fois, à la toute fin de l'ensemble ; le seul échec admis, la démo sans Parcours (2.5).
- L'ordre : 1. `self`, genre de Terme (2.7), fait ; 2. les icônes (4), fait ; 3. la brique Chose étendue et l'éditeur des pièces par `ThingBrowser` (3), fait ; 4. le Geste et les formes de pièce (2.2, avec 2.4 et le retrait d'`identity_id`), fait ; 5. les widgets (2.3), fait.
- Écarts relevés en codant l'étape 4, non tranchés : le sélecteur du geste paraît pour plus de trois sortes de Suivi, d'après le tableau (un nombre sans valeur, une échelle, un choix, un texte et un chronomètre ont aussi la saisie libre et le « + » du raccourci, qui diffèrent) ; la migration qui donne `shortcut_add` à un Suivi qui a un raccourci change ce que fait sa pièce, qui ouvrait la saisie libre ; la tuile d'un outil dans une section, sans pièce, montre le premier geste de son type (la saisie libre d'un Suivi, comme avant) et le dessine dans la couleur de l'outil, là où le bouton était standard ; les thèmes autres que le défaut et le retro dessinent la marque par leur `ItemIcon` du symbole et le geste coloré par leur bouton standard.
- Dans le même commit que le code : la doc durable, les textes dans les deux langues, ceux de l'IA. Un point codé est élagué d'ici, ses garanties devenues tests. Ce qui ne se voit que sur le téléphone va dans « À passer sur le téléphone » de `TODO.md`.
- Un choix que cette conception n'a pas prévu se note ici, non tranché, et le chantier suivant avance s'il n'en dépend pas.

## Les points

1. Une Séance en attente qui bloque celles des autres outils — décidé, rien ne change.
2. Le retour d'un utilisateur sur la 0.9.12, ce qui restait après la réponse à son premier retour (`write_plan`, `record` sur un plan vide, `AVERAGE`, `app_context`, identifiants courts étant réglés ou expliqués) :
   1. Le « + » d'un Suivi à un seul raccourci qui note ce raccourci — fait, par 2.2.
   2. Une action par défaut, une case unique qui agit sur la tuile d'une zone — fait.
   3. Des widgets Android — fait.
   4. `UPDATE_ZONE` qui refuse `tile_pieces` et `tile_pieces_icons` — fait, avec 2.2.
   5. `DemoContentTest` « every tool type » qui échoue sur la 0.9.12 — décidé, rien ne change.
   6. L'ordre des tuiles d'un groupe par le connecteur — fait.
   7. Une lecture de Parcours qui affiche un champ du plan — fait.
   8. `zone_contents` sans zone, trop long — fait.
   9. Une liste d'accès vide sur une routine — vérifié, déjà écrit partout.
   10. Robolectric en local sur macOS — fait.

## 1. Une Séance en attente qui bloque les autres

La demande : une Séance finie qui attend « Terminer la séance » (l'état `to_finish`) empêche une Séance d'un autre outil de démarrer.

C'est voulu : `SequenceService.start` refuse toute Séance de l'app tant qu'une autre tourne ou attend d'être terminée (`unfinished()`), et `docs/TOOLS.md` l'écrit. Décidé : on n'y touche pas. Noté dans `TODO.md`, « Écarté ».

## 2.1 et 2.2. L'action d'une pièce de la tuile de zone

Fait le 2026-11-28 (`docs/BRICKS.md`, « Gesture » ; `docs/UI.md`, « UI.ZoneCard ») : trois formes de pièce (`icon`, `pair`, `acts`), un seul geste par pièce, la brique Geste, la marque de l'icône qui agit et le geste dans la couleur de l'outil, la migration 127. Un geste stocké que la config n'offre plus (le raccourci d'un Suivi retiré) reste accepté s'il est de la sorte du Suivi, et le dit au toucher.

Écartés : un cadre de bouton autour de l'icône qui agit, la marque disant aussi ce que fait le toucher ; un raccourci désigné par son nom, qui change ; les boutons Oui et Non d'un Suivi oui/non, un Non noté d'office sous une marque mal lue risquant trop, à rouvrir sur un cas réel.

## 2.3. Des widgets Android

Fait le 2026-11-29 (`docs/UI.md`, « Widgets ») : un widget est une tuile de pièces, ses pièces à lui choisies dans toute l'app par l'éditeur de la tuile d'une zone, la table `widgets` (migration 128), un dessin unique en clair et en sombre, un geste qui n'ouvre rien joué sans ouvrir l'app, un geste qui ouvre joué sur la page de l'outil, le retour qui ramène à l'écran du téléphone. Les deux vérifications prévues : une routine se lance hors écran une fois l'orchestrateur mis en place, comme le fait l'alarme du planificateur ; une restauration vide toutes les tables (`clearAllTables`), la table `widgets` est donc relue avant et remise après.

Écarts relevés en codant, non tranchés :

- `RemoteViews` plutôt que Jetpack Glance : aucune dépendance de plus, chaque case étant une image dessinée par l'app.
- Le verdict d'un Objectif en paire n'est pas dessiné, son état ne se calculant que dans sa tuile : l'icône seule. L'outil est appelé à disparaître.
- Une Tâche lancée depuis le widget tourne sans service au premier plan, comme celle du planificateur (`TODO.md`, « À surveiller »).
- Le nombre de cases du lanceur est estimé à 73 dp la case, la règle d'Android ; un lanceur aux cases plus larges peut montrer une pièce de moins.
- Une remise à zéro des données garde les lignes des widgets, qui disent alors « Plus rien à montrer ».
- Les réglages du widget sont une seconde activité, Android ouvrant celle que le widget déclare : la règle du manifeste « une seule activité » vise les lieux, que celle-ci ne dessine pas.
- Restent, hors v1 : un bouton « Sur l'écran du téléphone » sur la page d'un outil (`requestPinAppWidget`) ; les couleurs de la palette du thème choisi, si l'écart avec l'app gêne ; un rafraîchissement toutes les 30 minutes pour une pièce qui lit une période plus fine que le jour, si le retard gêne.

## 2.4. `UPDATE_ZONE` refuse les pièces de la tuile

Fait le 2026-11-28 : `UPDATE_ZONE` prend `tile_pieces` et `tile_pieces_icons`, `ARRANGE_PAGE` la même forme avec un repère à la place de l'id, une seule vérification (`PieceCheck`) ; `identity_id` retiré de `CREATE_ZONE` et `UPDATE_ZONE`.

## 2.5. `DemoContentTest` « every tool type »

La demande : le test échoue déjà sur la 0.9.12, vu en compilant un fork sans y toucher.

Il échoue aussi sur `develop` (2026-11-28) : la démo n'a aucun Parcours (`path`), 13 types d'outils sur 14. Décidé : rien ne change, une dette assumée jusqu'à la démo refaite (`TODO.md`, « À concevoir »), plutôt qu'un Parcours provisoire dans la démo ; d'ici là, ce test rouge en cache un autre du même test.

## 2.6. L'ordre des tuiles d'un groupe par le connecteur

La demande : un nouvel outil arrive en bas de son groupe. `arrange_page` le fait peut-être déjà, comme il cache une tuile ; si oui, il suffirait que la doc de l'apparence et celle de `create_tool` y renvoient.

`ARRANGE_PAGE` règle bien l'ordre des tuiles de chaque section, et `ai_chunk_environment` le disait, loin de la commande qui crée. Fait : `CREATE_TOOL`, `CREATE_VARIABLE`, `CREATE_READOUT`, `CREATE_TASK` et `CREATE_ROUTINE` disent que leur tuile arrive en bas de son groupe, et renvoient à `PAGE_PLAN` puis `ARRANGE_PAGE`.

## 2.7. Une lecture de Parcours qui affiche un champ du plan

La demande : une valeur de lecture qui lit un champ du plan (« {c} / {plafond} choisies », une jauge c / plafond).

Fait : `self` est un quatrième genre de Terme, offert là où le contexte déclare un élément (`docs/BRICKS.md`, « What the context supplies »), la valeur d'un repère d'une sorte comprise ; le remplacement dans les lectures et les dates passé au cœur (`SelfTerms`). Candidat suivant, non codé : l'entrée reçue par une Tâche lancée par une écriture.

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

Fait le 2026-11-28 (`docs/BRICKS.md`, « Thing ») : la brique Chose gagne la Tâche, la routine et le repère, offerts là seulement où un usage les déclare ; l'éditeur des pièces choisit par `ThingBrowser`, borné à la zone et aux sortes d'une pièce (`PieceChoice`, prêt pour toute l'app, le widget de 2.3), chaque ligne son icône, son nom et son type. Le détail d'une ligne du navigateur disait déjà le type d'un outil (« Suivi ») ; il dit désormais celui de la variable, de la Tâche, de la routine et du repère.

## 4. Des packs d'icônes importables

Demande de l'utilisateur (2026-11-28) : de nouveaux packs d'icônes, importés, et partagés par l'export.

Fait le 2026-11-28 (`docs/reference.md`, « Icons » ; `docs/DATA.md`, « A part of the app ») : Lucide en pack intégré lu depuis ses SVG, chaque thème rendant toute icône à sa façon, le retro pixelisant au vol, les rendus gardés par le cœur ; l'import d'un `.zip` ou de SVG choisis ensemble (`IconPacks`), chaque fichier refusé dit ; « Chaque thème le redessine » et la grille pixel, d'un pack (décidés sur une question de l'utilisateur : un pack au trait seul redessiné par défaut, tout autre posé tel qu'il est dessiné) ; Réglages › Interface › Icônes ; la recherche sur tous les packs, groupée par pack, et `ICONS` avec `pack` et `count_by_pack` ; une sauvegarde qui emporte tous les packs ; une partie qui les liste à côté des zones. `scripts/icon_pack.py` fait un pack d'un dossier de SVG.

Écarts, non tranchés :

- Le lien d'une chose vers un pack laissé de côté dit « emploie des icônes de Tabler », sans leur nombre (« Utilise 3 icônes de Tabler ») : le lien d'une partie relie deux éléments, pas un compte.
- `scripts/icon_pack.py` ne lit que la forme de Lucide (`<nom>.json` à côté du SVG), un fichier de mots, ou les mots du nom : les adaptateurs de Tabler, Phosphor, Material Symbols, Bootstrap Icons et Font Awesome attendent qu'on ait leurs fichiers sous les yeux, aucun n'étant écrit de mémoire.
- La tuile des réglages rapides de l'accès externe, que le manifeste ne peut plus nommer par une icône du vocabulaire, montre la silhouette de l'app dans le sélecteur de tuiles et dessine sa tour radio quand elle s'affiche.
- La planche de `pixelize_icons.py --plank`, qui devait juger la marque d'action en retro (2.2), est partie avec le script : la marque se jugera sur le téléphone, ou sur une planche à refaire.

Restent, hors de ce chantier : le site treelune.app qui propose les packs des jeux dont la licence le permet ; l'épaisseur du trait en retro au premier pack essayé (un trait de 1,5 sur 24 risque de se trouer), une règle de pixelisation générale ajustée au besoin, jamais un réglage par pack.

