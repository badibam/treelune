# Ce qu'une tuile montre

Conception du 2026-12-07, à coder. Aujourd'hui la taille d'une tuile décide seule de ce qu'elle montre (`TileSize`, `docs/TOOLS.md`, « Tile sizes ») : une icône ne peut être que 1×1, un Graphique ne peut pas montrer son corps sans son en-tête, un repère ne montre que son cœur sur sa tuile, une pièce de zone ne montre jamais de corps. Les retours (le TODO, « Les modes d'affichage d'une tuile ») demandaient tous de choisir *quoi montrer* sans passer par la taille.

## Le principe

Une tuile a deux réglages, dans une même section « Tuile » de la config d'une zone, d'un outil, d'une variable, d'une routine, d'une Tâche et d'un repère :

1. **Taille** : les cases prises, la même liste pour tous.
2. **Affichage** : ce qu'elle montre dans ces cases, un parmi trois, avec ses options.

Une pièce de la tuile d'une zone est une petite tuile : les mêmes réglages.

## Les trois affichages

**Icône**, à n'importe quelle taille :
- *Sous l'icône* : rien · le nom · la valeur (le cœur d'un repère, la valeur d'une variable, le résumé d'un outil quand il tient en un mot), en petit, coupé par « … », comme les apps du lanceur ;
- *Geste* : aucun · sur l'icône (elle joue le geste et porte la marque d'action ; le reste de la tuile ouvre la chose) · sur la case d'à côté (la paire d'aujourd'hui). Proposé seulement si la chose a un geste.

**Ligne**, les tuiles en texte d'aujourd'hui :
- *Icône* et *Nom*, à cocher, au moins l'un des deux ;
- puis le contenu, à droite ou dessous selon la taille : le résumé d'un outil, la valeur d'une variable, le cœur d'un repère ; le corps quand la hauteur le permet, aux règles d'aujourd'hui (le corps prend les cases que l'en-tête et le résumé lui laissent) ;
- un repère sans nom montre sa phrase entière au lieu de son cœur : elle dit déjà de quoi elle parle.

**Corps seul**, pour les types qui en ont un (Graphique, Schéma, Parcours, Liste…) : le corps sur toute la tuile, sans en-tête. En pièce de zone aussi : un Graphique réduit dans la tuile d'une zone, à l'accueil.

Un seul geste par tuile : deux « + » côte à côte ne se distinguent pas, et un raccourci de Suivi n'a pas d'icône à lui (le TODO, « Idée sans besoin »).

## La tuile d'une zone

Sa section « Tuile » :
- la taille de la tuile ;
- la liste de son contenu, l'en-tête puis chaque pièce : une ligne chacune, son nom, sa taille et son affichage dits en mots (« Icône · valeur dessous »), qui ouvre une fenêtre de ses réglages avec un aperçu de la pièce ; « Appliquer à toutes les pièces » étend l'affichage d'une pièce aux autres ;
- un aperçu de la tuile à sa taille réelle, où l'on déplace seulement, comme en mode Organiser (toucher, flèches de la barre) : la taille et l'affichage se règlent sur la ligne, jamais dans l'aperçu.

Les places sont posées à la main et gardées ; l'app ne les recalcule plus (les bandes égales d'aujourd'hui, `ZoneTileBody`). Une pièce nouvelle prend la première place libre. Ce qui ne tient pas, la tuile réduite ou une pièce agrandie : « +N » dans la dernière case de la vraie tuile, une réserve sous l'aperçu, d'où on la ramène en libérant de la place.

La place de l'en-tête, des paires en colonne, le nom sous les icônes ne sont plus des réglages à part : des places et des affichages.

## Ce que ça touche

- Les données : `tile_size` de chaque chose qui a une tuile, coupé en taille et affichage par une migration, rien ne changeant à l'écran le jour de la mise à jour ; les pièces d'une zone (`tile_pieces`, leur forme), gagnant leur taille, leur affichage et leur place.
- Chaque type d'outil, qui dit ce qu'il sait montrer : un geste, un résumé, une valeur en un mot, un corps.
- Le dessin des tuiles (`UI.LookCard`, `TilePieces`, `ZoneTileBody`), qui part de l'affichage au lieu de la taille.
- L'éditeur des pièces (`PiecesEditor`) et les widgets, qui reprennent les pièces.
- Les commandes de l'IA et du connecteur (`tile_size`, ARRANGE_PAGE, `tile_pieces`) et leur doc.

## Les défauts

- Une tuile neuve (outil, variable, repère, routine, Tâche, zone) : la taille d'aujourd'hui (celle de son type pour un outil, 4×1 sinon), en Ligne, icône et nom cochés ; ce qu'on voit aujourd'hui.
- Une pièce ajoutée à une zone : Icône, 1×1, rien dessous, sans geste, à la première place libre, sinon dans la réserve ; la plus petite, pour qu'elle ne déborde jamais d'elle-même.
- Le geste, quand on l'active : le geste par défaut du type, comme aujourd'hui.

## La migration

Rien ne change à l'écran, sauf la tuile d'une zone en texte avec des pièces, dont les bandes égales deviennent des cases entières (« +N » quand elles ne tiennent plus ; ajusté à la main, sans avertissement).

| Aujourd'hui | Demain |
|---|---|
| `icon` | 1×1, Icône, rien dessous, sans geste |
| `icons_2x1`, `icons_1x2` d'un outil | 2×1 ou 1×2, Icône, geste à côté ; un type sans geste, sans geste |
| `2x1` … `4x10`, `4xcontent` | même taille, Ligne, icône et nom |
| Pièce `icon` | 1×1, Icône |
| Pièce `pair` | 2×1, Icône, geste à côté |
| Pièce `acts` | 1×1, Icône, geste sur l'icône |
| Zone en icônes (`icons_1x3`, `icons_4x1`…) | même taille, l'en-tête Icône sur la première case, les pièces à la suite dans leur ordre |
| Zone en texte avec pièces | même taille, l'en-tête sur la première rangée, chaque pièce sur sa rangée en Ligne (4×1, ou 2×1 condensée), dans leur ordre |

## La valeur sous l'icône d'un outil

Chaque type déclare sa valeur courte, ou n'en a pas, et « la valeur » n'est alors pas proposée sous son icône. Quand elle manque à un moment (rien à remplir), la case reste vide, jamais le nom à sa place : la tuile ne change pas de forme. Point de départ, ajusté type par type au code, sur les vraies tuiles :

| Type | Sous l'icône |
|---|---|
| Suivi | la dernière valeur (« 72,4 kg ») |
| Liste | les éléments restants |
| Questionnaire | le nombre à remplir |
| Flashcards | les cartes à revoir aujourd'hui |
| Messages | les non lus |
| Agenda | l'heure du prochain événement aujourd'hui |
| Séance | la durée en cours pendant une séance |
| Parcours | l'état de la course, peut-être mieux |
| Notes, Journal, Fiches, Graphique, Schéma | aucune |

## Ouvert

- Les noms exacts des réglages et des affichages, à l'écran et dans la forme stockée.
- Une variable à plusieurs valeurs sous son icône : la première seule, ou rien.
- Le Graphique en petit (2×2 dans une zone) : ce qu'il garde à cette taille (une ligne sans axes ?) ; et le coût de plusieurs graphiques à l'accueil, un seul mesuré à 0,75 à 1,2 s en debug (2026-10-01), plusieurs jamais.
- « Une colonne » (Réglages › Interface, `TileSize.inOneColumn`) : ce que devient chaque affichage.
- Ce que la config dit quand un affichage ne tient pas dans la taille choisie (le corps en 1×1).
