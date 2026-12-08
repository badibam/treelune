# Ce qu'une tuile montre

Conception du 2026-12-07, codée le 2026-12-08 (la doc durable : `docs/TOOLS.md`, « Tiles »), à voir sur le téléphone avant d'être élaguée avec `icon-tiles.md` et `tile-sizes.md`. Aujourd'hui la taille d'une tuile décide seule de ce qu'elle montre (`TileSize`, `docs/TOOLS.md`, « Tile sizes ») : une icône ne peut être que 1×1, un Graphique ne peut pas montrer son corps sans son en-tête, un repère ne montre que son cœur sur sa tuile, une pièce de zone ne montre jamais de corps. Les retours (le TODO, « Les modes d'affichage d'une tuile ») demandaient tous de choisir *quoi montrer* sans passer par la taille.

Trois sortes de tuiles :
- **la tuile d'une chose** : un outil, une variable, un repère, une routine ou une Tâche, sur la grille de la page de sa zone ;
- **la tuile d'une zone** : la zone sur la grille de l'accueil ou d'un groupe ;
- **une pièce** : ce qu'on pose dans la tuile d'une zone, sur les cases de cette tuile.

## Le principe

Une tuile est un cadre de cases où l'on pose des parties à la main. La tuile d'une chose et celle d'une zone se règlent de la même façon, dans une section « Tuile » de leur config : une taille, puis les parties cochées, chacune avec sa taille, placées dans le cadre.

La tuile d'une chose montre ses propres parties. La tuile d'une zone montre les siennes, et emprunte des parties de ses choses : ce sont ses pièces. Une zone ne montre jamais la tuile d'une chose, seulement quelques-unes de ses parties, sans la disposition de sa tuile.

## Les parties

Chaque partie est un bloc entier, qu'on ne coupe pas :
- **l'icône**, centrée sur ses cases, à la même taille sur toutes les tuiles comme aujourd'hui (`UI.tileIconSize`), quelle que soit la place qu'on lui donne ; *dessous* : rien · le nom · la valeur (en petit, coupée par « … », comme les apps du lanceur) ; *geste* : aucun · sur l'icône (elle joue le geste et porte la marque d'action), proposé si la chose a un geste ;
- **la paire** : l'icône et son geste, dans son propre cadre, sur deux cases en rangée ou en colonne ; proposée si la chose a un geste ;
- **l'en-tête** : la petite icône et le nom côte à côte, sur une bande ; l'icône et le nom ne se séparent pas en deux parties, l'icône prendrait sinon une case entière ;
- **le nom** seul ;
- **le résumé** : celui d'un outil, la valeur d'une variable, le cœur d'un repère ; pour une zone, ce qu'elle montre aujourd'hui où son en-tête laisse de la place, les cœurs de ses repères ou sa description ; un repère dont la tuile n'a ni en-tête ni nom montre sa phrase entière au lieu de son cœur, elle dit déjà de quoi elle parle ;
- **le corps**, pour les types qui en ont un (Graphique, Schéma, Parcours, Liste…).

Une zone a l'icône, l'en-tête et le nom (sa tuile ne montrait aucun résumé). Ses propres parties se dessinent à la taille pleine, celles empruntées à ses choses aux deux tiers, comme l'icône d'une pièce aujourd'hui : on distingue la zone de ce qu'elle contient. Une pièce est une partie d'une de ses choses : dans la config de la zone, « Ajouter » demande la chose, puis ses parties à cocher, le même geste que sur la tuile de la chose.

Des dispositions toutes faites remplissent le cadre d'une chose en un toucher, puis se modifient : l'icône seule, la paire, l'en-tête et le résumé (le corps dessous s'il reste de la hauteur), le corps seul.

## Les tailles

- Tuile d'une chose et tuile d'une zone : de 1 à 4 cases de large, de 1 à 10 de haut, plus « 4 de large, à la hauteur du contenu ».
- Une partie : la même liste, sans « à la hauteur du contenu » sauf pour le corps d'une tuile qui suit son contenu, réduite à ce où elle tient : l'icône à toutes ; la paire à 2×1 et 1×2 ; l'en-tête, le nom et le résumé à 2 de large au moins ; le corps à tout sauf 1×1. La config ne propose que celles-là : il n'y a rien à dire d'une partie qui ne tient pas.

## Le cadre dans la config

La config montre une grille de 4 colonnes, sans fin vers le bas, où le cadre de la tuile est mis en évidence en haut à gauche. On y déplace les parties comme en mode Organiser (toucher, flèches de la barre) ; la taille d'une partie se règle sur sa ligne, dans la liste des parties, jamais dans la grille.

- Une partie est entièrement dans le cadre ou entièrement dehors. Enregistrer refuse une partie à cheval sur le bord, en la nommant.
- Une partie hors du cadre n'est montrée nulle part, sans « +N » : la tuile montre exactement le cadre. Le dehors sert de réserve, pour essayer plusieurs dispositions.
- Réduire la tuile est toujours permis : les parties gardent leur taille et leur place, et celles qui passent à cheval sont à déplacer avant d'enregistrer. L'app ne réduit ni ne déplace jamais une partie d'elle-même.
- L'IA et le connecteur suivent la même règle : un changement de taille ou de place qui laisse une partie à cheval est refusé, la raison dite.

Dans la grille, le corps est un faux bloc : on dispose les parties, on ne les lit pas. Un corps à la hauteur du contenu y a une hauteur fixe et la marque « s'allonge » ; il se pose où l'on veut. Sur la vraie tuile, il s'allonge, et tout ce qui est posé plus bas que lui descend d'autant ; une partie à côté de lui reste en place, un vide s'ouvrant sous elle.

Une tuile d'une zone à la hauteur du contenu descend jusqu'à sa partie la plus basse : une pièce ne s'allonge jamais.

« Une colonne » (Réglages › Interface) range les parties d'une tuile comme il range les tuiles d'une page (`Grid.oneColumn`) : dans leur ordre de lecture, une partie de 2 de large ou plus sur toute la largeur, une de 1 sur la moitié, empilées. Une partie qui enjambe le milieu ne pose pas de problème ; la tuile montre alors les parties de sa config dans leur ordre, plus sa disposition.

## Toucher

- Appui long n'importe où sur une tuile : la config de cette tuile, celle de la zone pour une tuile de zone. La config d'une pièce s'atteint en ouvrant sa chose.
- Toucher : chaque partie fait ce qu'elle fait. L'icône, l'en-tête, le nom et le résumé ouvrent leur chose, la zone pour les parties de la zone ; la paire ouvre par son icône et joue le geste par sa seconde case ; un corps à boutons (Liste, Suivi) agit, un corps sans boutons (Graphique, Schéma) ouvre.
- Une tuile dont aucune partie n'ouvre sa chose est permise : la config reste au bout de l'appui long.

## Ce que ça touche

- Les données : `tile_size` reste la taille de la tuile, dans sa nouvelle liste ; les parties de chaque tuile, une liste nouvelle (la partie, sa chose pour une pièce, ses options, sa taille, sa place) ; `tile_pieces` et `tile_pieces_icons` d'une zone y passent par la migration.
- Chaque type d'outil, qui dit ce qu'il sait montrer : un geste, un résumé, une valeur courte, un corps.
- Le dessin des tuiles (`UI.LookCard`, `UI.ZoneCard`, `TilePieces`, `ZoneTileBody`, `IconTiles`), qui dessine des parties posées au lieu de déduire la disposition de la taille ; chaque partie se dessine seule dans ses cases, à essayer d'abord sur le Graphique et le Suivi.
- L'éditeur des pièces (`TilePiecesEditor`), remplacé par l'éditeur du cadre, le même pour une chose et pour une zone ; les widgets, qui reprennent les pièces.
- Tout endroit où la taille d'une zone se change, à relever au code (le mode Organiser de l'accueil ?), qui refuse comme la config.
- Les commandes de l'IA et du connecteur (`tile_size`, ARRANGE_PAGE, `tile_pieces`) et leur doc.

## Les défauts

- Une tuile neuve d'une chose : la taille d'aujourd'hui (celle de son type pour un outil, 4×1 sinon), avec l'en-tête et le résumé posés comme aujourd'hui ; ce qu'on voit aujourd'hui.
- Une tuile neuve d'une zone : 4×1, l'en-tête.
- Une pièce ajoutée à une zone : l'icône, 1×1, rien dessous, sans geste, à la première place libre du cadre, sinon sous le cadre.
- Le geste, quand on l'active : le geste par défaut du type, comme aujourd'hui.

Le geste d'un Suivi se choisit : la saisie libre, un raccourci donné, ou « Choisir », qui ouvre une fenêtre listant ses raccourcis, chacun avec ses boutons (son « + », son crayon pour la saisie préremplie, les réponses d'un choix). Le bouton reste un « + » dans les trois cas, son sens dit par la config. Une tuile n'a qu'un bouton de geste : plusieurs « + » côte à côte ne se distingueraient pas.

## Les noms

Les parties : Icône (`icon`), Paire (`pair`), En-tête (`header`), Nom (`name`), Résumé (`summary`), Corps (`body`). Les options de l'icône : « Dessous » (`below` : `none`, `name`, `value`), « Geste » (`gesture`, le nom du geste joué, absent pour aucun ; celui d'une paire, absent pour le premier de sa chose).

Les dispositions toutes faites, des boutons de la config de la tuile d'une chose, jamais stockées : « Icône », « Paire », « En-tête et résumé », « Corps seul ».

Stocké : la taille toujours en largeur×hauteur (`1x1` … `4x10`, `4xcontent`), le préfixe `icons_` disparu ; les parties dans `tile_parts`, chacune son nom (`part`), sa place et sa taille (`x`, `y`, `width`, `height`), ses options, et pour une pièce la chose dont elle vient (`thing`, son identifiant). `tile_pieces` et `tile_pieces_icons` d'une zone y passent, puis disparaissent.

## La migration

Rien ne change à l'écran, sauf la tuile d'une zone en texte avec des pièces, dont les bandes égales deviennent des cases entières (une pièce qui ne tient plus passe hors du cadre ; ajusté à la main, sans avertissement).

| Aujourd'hui | Demain |
|---|---|
| `icon` | 1×1, l'icône seule |
| `icons_2x1`, `icons_1x2` d'une chose | même taille, la paire ; pour un type sans geste, ce que la seconde case montre aujourd'hui, à relever au code |
| `2x1` … `4x10`, `4xcontent` d'une chose | même taille, l'en-tête sur la première rangée, le résumé à côté (4 de large) ou dessous (2 de large), le corps sur les rangées restantes ; à la hauteur du contenu pour `4xcontent` |
| Zone en icônes (`icons_1x3`, `icons_4x1`…) | même taille, l'icône de la zone sur la première case, les pièces à la suite dans leur ordre : `icon` l'icône, `pair` la paire, `acts` l'icône avec le geste sur l'icône |
| Zone en texte | même taille, l'en-tête de la zone sur la première rangée, son résumé comme aujourd'hui ; chaque pièce sur sa rangée dans leur ordre, en-tête et résumé côte à côte (2×1 chacun) pour une pièce de 4 de large, l'un sous l'autre pour une pièce de 2 |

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

Une variable à plusieurs valeurs : « la valeur » sous son icône demande laquelle (`value`, sa clé), la première par défaut ; l'IA la choisit, l'éditeur ne la propose pas encore.

Codé pour le Suivi, la Liste, le Questionnaire, les Flashcards et les Messages ; l'Agenda, la Séance et le Parcours n'en déclarent pas encore.

## Ouvert

- Le Graphique en petit (2×2 dans une zone) : ce qu'il garde à cette taille (une ligne sans axes ?) ; et le coût de plusieurs graphiques à l'accueil, un seul mesuré à 0,75 à 1,2 s en debug (2026-10-01), plusieurs jamais.
