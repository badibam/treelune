# Le réglage d'une tuile

Conception du 2026-12-08, sur les retours du téléphone après la refonte du même jour (`tile-display.md`, codé). Elle remplace, pour la tuile d'une chose, le cadre de parties posées à la main par quatre réglages que l'app dispose elle-même ; la tuile d'une zone garde sa grille, élaguée. Une fois codée et vue sur le téléphone, `tile-display.md`, `icon-tiles.md` et `tile-sizes.md` sont élagués avec ce document.

Une chose : un outil, une variable, un repère, une routine ou une Tâche, sur la page de sa zone. Une pièce : une chose montrée sur la tuile de sa zone.

## La tuile d'une chose

Un seul réglage, sans grille ni mode :
- **la taille** : la largeur, pleine (4), demie (2) ou quart (1), puis la hauteur, de 1 à 10, ou « à la hauteur du contenu » à pleine largeur ; à la largeur quart, 1 ou 2 seulement ;
- **« Icône »** : aucune, l'icône seule, l'icône avec son nom dessous, l'icône avec sa valeur dessous (pour une chose qui a une valeur courte) ;
- **« En plus de l'icône »**, la seconde place : rien, son nom, sa valeur (pour une chose qui a une valeur courte), sa seconde case — « Son bouton » pour une chose qui a un geste, « Son état » pour un outil dont la seconde case est un état qui n'est pas sa valeur courte — ; « À côté » ou « Dessous » ; sans icône, rien, son nom ou sa valeur, posé seul en haut ;
- **« Contenu »** : rien, le résumé, le corps, le résumé et le corps, selon ce que la chose a.

Le nom ou la valeur avec l'icône se colle à elle en une bande, le texte prenant toute la place à sa droite (ou dessous) ; le bouton reste une case à part. Ce qui est dessous l'icône (« Icône ») n'est dessiné que quand rien ne l'accompagne.

À la largeur quart, le réglage est ignoré : 1×1 montre l'icône seule, 1×2 l'icône et son bouton (sa valeur pour une chose sans geste) l'un sous l'autre, l'icône seule pour une chose qui n'a ni l'un ni l'autre.

Une icône ne joue plus de geste : le bouton est le seul geste d'une tuile.

## La règle de placement

La même pour la tuile d'une chose et pour une pièce (une pièce applique la règle à toute taille, la largeur quart comprise) :
- l'icône et ce qui l'accompagne se posent en haut à gauche, en rangée (à côté) ou en colonne (dessous) ; une colonne demande 2 rangées, sinon elle se pose à côté ;
- en colonne, s'il reste au moins 2 colonnes à droite, le contenu prend toute la zone à droite, sur toute la hauteur : le résumé sur sa première rangée, le corps dessous ; la case sous la colonne reste vide ;
- sinon, le résumé se met à côté s'il reste au moins 2 cases sur la rangée, et dessous sinon ; le corps se met dessous ;
- quand la place manque pour les deux, le Graphique, le Parcours et le Schéma gardent leur corps, les autres leur résumé ;
- ce qui reste vide se centre : un élément seul sur sa rangée en prend toute la largeur (une colonne en 2 de large aussi), le dernier élément sans corps sous lui s'étire sur les rangées qui restent.

## La tuile d'une zone

Sa grille reste. Elle porte :
- **son titre**, un seul bloc, toujours là, avec sa taille et sa disposition : « L'icône », « L'icône et le nom à côté », « L'icône et le nom dessous », « Le nom » ; l'icône et le nom restent collés et se centrent ensemble dans le bloc, sans cadre autour, les pièces seules encadrées ; sans icône, le nom seul ; la description n'est pas montrée, pour l'instant ;
- **une pièce par chose**, un bloc à la taille choisie, réglé comme la tuile d'une chose (« Icône », « En plus de l'icône », « Contenu »), dessiné aux deux tiers.

L'enregistrement refuse une tuile sans son titre dans son cadre, ou avec deux titres, en le disant ; l'éditeur laisse tout faire en attendant.

L'éditeur :
- un cadre « Ce que montre la tuile » : une ligne par bloc, ceux de la zone puis les pièces, chacune sa lettre (A, B, C… dans l'ordre de la liste, celle que la grille montre sur le bloc), son nom, le type de sa chose sur une seconde ligne pour une pièce (« Repère », « Liste »…), et ses cases ; un toucher la déplie sur place pour la régler (sa disposition et ses cases pour le titre ; ses cases, son réglage et la corbeille pour une pièce), un autre la replie ; en bas, « Ajouter une pièce », qui demande la chose et pose aussitôt sa pièce (l'icône seule, 1×1, à la première place libre), sans fenêtre de confirmation ;
- puis la grille, le vrai fond de la tuile de zone (celui de l'accueil) derrière les cases de la tuile, la réserve autour en grille nue ; chaque bloc dessiné dans le cadre d'une tuile de page, qui remplit exactement ses cases, sa lettre puis son titre coupé ; dessous, « Touche un bloc pour le déplacer ; un bloc posé hors de la tuile n'y apparaît pas. » ;
- un toucher sur un bloc fait apparaître sa télécommande, juste sous la grille : le nom du bloc sur une ligne, puis les flèches (gauche, haut sur bas, droite) et « Terminer » ; quand cette place est plus bas que le bas de l'écran et que la grille est encore visible, la télécommande se pose au bas de l'écran, et reprend sa place quand on y descend ; elle part quand on retouche le bloc, qu'on change un autre réglage ou qu'on touche « Terminer » ;
- un bloc ne se pose jamais sur un autre ni hors des quatre colonnes : agrandi, il pousse vers le bas ceux qu'il recouvre, des rangées s'ouvrant pour eux ;
- les flèches : verticalement, un bloc passe par-dessus les autres, descend dans les rangées vides, et des rangées s'ouvrent pour lui en montant ; horizontalement, il saute à la prochaine colonne libre de sa rangée. Les rangées vides ne se referment pas ; une rangée ouverte peut pousser des blocs hors de la tuile, où ils se voient. Pas d'échange de blocs.

## Les titres des configs

Trois niveaux, un seul style chacun dans toute l'app :
- une section : un cadre, son titre en grand (`SUBTITLE`), qu'elle vienne du formulaire de config ou d'un écran écrit à la main ; jamais un `LABEL` au-dessus d'un groupe de réglages ;
- un réglage : son nom au style d'un nom de champ, un réglage qui ouvre une page compris (« Couleur de l'icône », « Texture ») ;
- une aide : le texte en petit sous un réglage.

## Le repère

Son résumé est son cœur, la forme courte ; son corps, sa phrase entière. La migration 137 passe sur le corps la tuile d'un repère (ou sa pièce) qui montrait son résumé sans son nom en vue : elle montrait alors sa phrase entière.

## Corrections

- Dans la grille de la config, chaque bloc tombe exactement sur ses cases.
- Un résumé montre autant de lignes que sa case en contient, la dernière coupée par « … » : la phrase d'un repère n'est plus limitée à 2 lignes.

## Stocké

- Une chose : `tile_show`, un objet, à la place de `tile_parts` (colonne des variables, routines, Tâches et repères, clé de la config d'un outil) : `icon` (`none`, `alone`, `name_under`, `value_under`), `with` (`none`, `name`, `value`, `action`), `with_place` (`beside`, `under`), `content` (`none`, `summary`, `body`, `summary_body`), et au besoin `gesture` (le geste du bouton, le premier de la chose sans lui) et `value` (la valeur d'une variable à plusieurs valeurs, la première sans lui). Absent : le défaut.
- Une zone : `tile_parts` reste, une liste de blocs `{"part", "x", "y", "width", "height"}`, `part` `title` (avec `layout` : `icon`, `icon_name_beside`, `icon_name_under`, `name`) ou `piece` ; une pièce porte aussi `thing` et `show`, son réglage, de la forme de `tile_show`.
- `tile_size` garde sa liste ; une chose n'en prend que 1×1, 1×2, 2×1 … 2×10, 4×1 … 4×10, `4xcontent`.

Les défauts : une chose neuve, sa taille d'aujourd'hui, l'icône seule, son nom à côté, le résumé et le corps, ceux qu'elle a (un repère, sans corps, son résumé seul) ; une zone neuve, 4×1, son titre sur toute la tuile, l'icône et le nom à côté ; une pièce ajoutée, l'icône seule, 1×1.

## La migration 136

| Aujourd'hui | Demain |
|---|---|
| une chose 3 de large | 2 de large, même hauteur |
| une chose 1 de large, 3 de haut ou plus | 1×2 |
| ses parties dans le cadre | `tile_show` lu de ce qu'elles montrent : la paire, l'icône avec son bouton (à côté en rangée, dessous en colonne) ; l'en-tête, l'icône avec son nom (dessous s'il est empilé) ; l'icône, avec ce qu'elle avait dessous ; le nom seul, sans icône avec le nom ; le résumé et le corps, le contenu |
| l'en-tête, l'icône et le nom d'une zone | son titre, sur le rectangle qui les contenait : l'icône et le nom dessous pour un en-tête empilé ou un nom posé sous l'icône, à côté sinon ; l'icône seule ou le nom seul quand elle ne montrait que lui |
| les parties d'une même chose dans une zone | une pièce, le rectangle qui les contient toutes, réglée comme ci-dessus ; posée sous la tuile si elle en chevauche une autre |
| le geste joué par une icône | perdu, l'icône ouvrant sa chose |

## Repris de `tile-display.md`

La valeur sous l'icône : chaque type déclare sa valeur courte, ou n'en a pas ; quand elle manque à un moment, la case reste vide. Codée pour le Suivi, la Liste, le Questionnaire, les Flashcards et les Messages ; restent l'Agenda (l'heure du prochain événement aujourd'hui), la Séance (la durée en cours pendant une séance) et le Parcours (l'état de la course, peut-être mieux).

Ouvert : le Graphique en petit (2×2 dans une zone), ce qu'il garde à cette taille ; le coût de plusieurs graphiques à l'accueil, un seul mesuré à 0,75 à 1,2 s en debug (2026-10-01).
