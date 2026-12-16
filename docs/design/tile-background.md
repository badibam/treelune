# Le fond d'une tuile (Tile background)

Exploration du 2026-12-14, en brainstorming : rien n'est décidé, rien n'est à coder. Partie d'une note (un fond choisi pour une tuile, avec les options de CSS) et de l'essai d'un utilisateur sur une copie de l'app : un thème en pixels dont les tuiles de zone montrent un paysage, de jour ou de nuit, avec de petits dessins animés sur les bords.

## Ce qu'on cherche

Une tuile sert à entrer, reconnaître, savoir, agir, et à se sentir chez soi. Les tailles, les résumés et les gestes servent surtout à savoir et à agir. Le fond servirait à reconnaître et à se sentir chez soi : d'abord un décor, et, pour qui le veut, une allure qui change avec ses données.

Les icônes, les repères et les résumés restent ce qu'ils sont ; au plus, un contour ou une plaque les fait ressortir du fond.

## La limite

La tuile montre ce qu'on lui a dit de montrer, et rien d'autre.

- **L'app ne fournit aucun fond.** C'est une possibilité que l'IA connaît et que chacun monte avec la sienne.
- **L'app ne dessine pas** : elle pose des images terminées, faites ailleurs. Ni éditeur, ni format de dessin.
- **Le fond ne lit aucune donnée** : ni condition, ni calcul, seulement des réglages nommés, que les Tâches écrivent. Un second endroit qui lit les données et décide ferait chercher en deux lieux pourquoi une tuile a telle allure. Le hasard, lui, est permis dans un programme : il ne lit rien.
- **Un modèle simple et net** : peu de choses à régler et à expliquer à l'IA, et aucun cas où l'on ne sait pas ce qui se passe.
- **Le décor ne gêne pas l'usage** : un toucher le traverse, même là où il passe devant le contenu ; il ne porte ni texte, ni chiffre. Retiré, aucune information n'est perdue.
- **Peu de réglages par couche.** Le reste n'est pas compté : ni les couches, ni les dimensions, ni le poids des images ; c'est le choix de qui compose, et on voit à l'usage si ça pèse. Le guide que lit l'IA conseille.

Devant une envie nouvelle, se demander si une image de plus ferait l'affaire. Sinon, on touche à la limite et on en discute : une jauge dessinée dans le paysage est le travail d'un repère.

## Les couches

La scène apporte à la composition de la tuile un bloc de couches, dans l'ordre où elles s'empilent. Chaque couche a un nom, ses images, une vitesse si elles sont animées. Une couche (la montagne, la cabane, sa fenêtre allumée) suit le cadrage commun, sans réglage de pose à elle : la fenêtre reste sur la cabane à tous les formats. Plus petite que la scène, elle y a un rectangle, en pixels de la scène (`"place": [x, y, largeur, hauteur]`), que toutes ses images et toutes les étapes de ses planches ont pour taille : une barque de 30×12 ne coûte pas un paysage. L'import refuse une image d'une autre taille, en disant laquelle. Une image qui déborde plus que les autres (un toit enneigé l'hiver) fait une couche à part, ou agrandit le rectangle, du transparent autour. Sans rectangle, la couche couvre toute la scène.

**La composition.** Une tuile, avec sa page, a une composition : une seule liste ordonnée, du fond vers l'avant, où se rangent les couches de sa scène, les pièces de décor et le contenu de la tuile (icônes, plaques, textes, boutons). Ce qui est au-dessus du contenu passe devant lui. La scène arrive en bloc : toutes ses couches, dans son ordre, avec la place qu'elle prévoit pour le contenu. Les pièces de décor s'ajoutent, se retirent et se glissent où on veut, y compris entre deux couches de la scène ; une scène peut en ajouter par défaut, des pièces ordinaires. Quand on change de scène, le nouveau bloc remplace l'ancien, les pièces posées se regroupent en fin de liste, dans leur ordre, et celles de la nouvelle scène s'y ajoutent ; on fait le ménage soi-même. Une plaque ne protège pas un texte de ce qui passe devant : c'est l'affaire de qui compose, avec un conseil dans le guide que lit l'IA.

**Les dimensions.** La scène déclare ce qui peut changer en elle : des dimensions, chacune une liste fermée de valeurs nommées. On règle une dimension, jamais une couche. Chaque image dit les valeurs où elle se montre, et ne cite que les dimensions qui la concernent :

```
heure :    jour · nuit                 paysage-1   heure: jour, saison: été
saison :   été · hiver                 paysage-4   heure: nuit, saison: hiver
lucioles : aucune · beaucoup           barque-2    heure: nuit
```

- L'heure et la saison se règlent chacune de leur côté, par deux Tâches qui ne se connaissent pas ; la barque suit l'heure sans rien savoir de la saison. Préféré à une ambiance unique pour la scène, qui demande de nommer chaque combinaison (`nuit-été`, `nuit-hiver`) : c'est le même modèle limité à une seule dimension, avec les mêmes images.
- Une valeur sans image ne montre rien (`aucune`). Un nom absent des listes est refusé.
- **Les noms sont libres.** Un vocabulaire commun (`heure : jour, crépuscule, nuit`) est proposé à l'IA comme un choix : utile à qui veut partager sa scène ou l'accorder avec d'autres, jamais une règle qui borde l'invention. La formulation vient plus tard.
- Un passage plus fin demande une valeur de plus et ses images (`fin d'après-midi`), et de la viser : de `jour` droit à `nuit`, seules ces deux images se mélangent.
- **Trois dimensions par couche au plus**, un conseil du guide que lit l'IA, que l'app ne vérifie pas : les images d'une couche sont le produit de leurs valeurs (trois heures et deux saisons en font six). Une dimension suivie par une seule couche (`lucioles`) ne coûte que ses propres images.

**Le mélange.** Une dimension se règle par un poids sur chacune de ses valeurs : `heure : jour 30, nuit 70`. Les poids sont relatifs : l'app prend la part de chacun dans leur total, `jour 1, nuit 3` vaut `jour 25, nuit 75` ; un total plus petit n'estompe rien, une couche s'estompant par `aucune` et tout le fond par la force. N'en montrer qu'une, c'est lui donner tout le poids. N'importe quel nombre peut piloter les poids : l'heure, l'avancement d'un projet, une température. Une image qui cite plusieurs dimensions se montre au produit de ses poids. Mélangée à `aucune`, une couche est plus ou moins présente : sa force n'est pas un réglage à part.
- Un mélange superpose des images, il n'en invente pas une intermédiaire. Juste entre deux images du même dessin en d'autres couleurs (la nuit qui tombe), il montre deux dessins différents l'un à travers l'autre : entre `quelques-unes` et `beaucoup`, des lucioles à moitié effacées, jamais « un peu plus de lucioles ».
- Une durée, facultative, adoucit le passage d'un mélange au suivant (« vers la nuit, en 40 minutes ») : une étape d'un programme (« Qui règle les dimensions »), sans laquelle une Tâche devrait repasser sans cesse. Une nouvelle demande part de ce qui est affiché, sans saut ni file d'attente.

**Les fichiers compagnons**, une règle commune à toutes les images de l'app, icônes, couches de scène et pièces de décor : à côté de `X.png`, un `X.dark.png` facultatif pour le mode sombre, un `X.tint.png` facultatif, sa partie colorable, et un `X.dark.tint.png` facultatif, celle de `X.dark.png`, qui prend sinon `X.tint.png` : une version sombre peut changer de forme (une fenêtre allumée de plus). Le fichier de description d'une scène ou d'un lot ne nomme que les images principales.

**La couleur de la zone ou de l'outil.** Une image peut avoir une partie colorable, comme une icône en couleurs (`docs/design/coloured-icons.md`) : un PNG en gris de même taille, nommé comme elle suivi de `.tint` (`paysage-1.tint.png`), posé de la même façon, la nuance par la lumière crue, la force par la transparence, dans la couleur réglée de la zone ou de l'outil telle que le thème la rend pour ses dessins. Sans couleur réglée, l'image telle que dessinée. Une partie par image, pas par couche : d'une combinaison à l'autre la forme change (le toit enneigé l'hiver). Une scène partagée ne porte ainsi aucune couleur choisie, et la même cabane a sur deux zones deux toits différents.

**Le mouvement** est une planche : une image PNG où les étapes du mouvement sont côte à côte, montrées l'une après l'autre. Préférée au GIF, dont un pixel est opaque ou transparent, sans halo possible ; la vitesse est alors un simple nombre. L'IA produit la planche ou convertit un GIF. Aujourd'hui l'app ne garde que la première image d'un fichier animé.

**Les décors** ornent le cadre de la tuile, pas le monde du paysage : une toile dans un coin, une frise, une lanterne. Ils ne sont pas dans la scène.

- Un décor est une chose à part entière. Les décors viennent par lots (« Halloween ») : un lot propose des pièces, qu'on pose une à une, et se décrit par un fichier (chaque pièce, sa sorte, ses images par position, ses dimensions, sa vitesse ; la référence de taille du lot). Une scène peut fournir un lot.
- Cinq sortes de pièces, chacune avec ce qu'on choisit en la posant :

  | Sorte | Ce qu'on choisit | Dessins |
  |---|---|---|
  | Coin | lequel | un par coin prévu |
  | Bord | lequel, et la place le long du bord | un par bord prévu |
  | Tuile | la place en x et en y | un seul |
  | Frise | le bord | un par bord prévu |
  | Ambiance | rien | un motif répété sur toute la surface |

- L'orientation d'une pièce selon sa position est l'affaire du dessin : l'app ne retourne ni ne tourne rien. Une autre variante est une autre pièce (`toile-1`, `toile-2`).
- Une frise répète son milieu tout le long du bord, avec des extrémités facultatives ; la dernière répétition déborde, coupée par le bord, sans ajustement.
- Une pièce bouge sur place, par sa planche : la neige qui tombe (un motif qui boucle en hauteur), un fantôme qui flotte.
- Une pièce a la taille que lui donne la référence de son lot, la même sur toutes les tuiles, et un zoom par pièce posée.
- **La place d'une pièce** est le point de la tuile où tombe son milieu, en pourcentage de la tuile : 50 % au milieu, 0 % le milieu sur le bord gauche, la pièce à moitié dehors ; une valeur hors de 0 à 100 % est permise. Le même nombre vaut à toutes les tailles, même quand la pièce est plus large qu'une tuile minuscule, et un passage d'une place à une autre va à vitesse régulière ; arrêté en route, il laisse la pièce à un pourcentage ordinaire. C'est le modèle des moteurs d'interface (le point du parent où se pose un point de l'enfant), réduit au milieu de la pièce. Quatre raccourcis par axe, à l'écran et dans les commandes, donnent ce qui dépend de la taille de la pièce et de la tuile : `dehors à gauche` (tout juste sortie), `collé à gauche` (son bord contre celui de la tuile), `collé à droite`, `dehors à droite`, et de même en haut et en bas ; la place le long d'un bord a les quatre de son axe. Un raccourci reste un nom tant que la pièce y est au repos, l'app le traduisant à chaque affichage, sur la tuile comme sur la page : le fantôme rangé dehors y reste quoi qu'on fasse à la tuile. Un passage traduit son départ et son arrivée en pourcentages pour la tuile où il se joue. Une place est donc un nombre ou un de ces noms : une brique. Écartés : la règle de `background-position` (0 % collé à gauche, 100 % collé à droite), qui ne bouge plus une pièce aussi large que la tuile et fait reculer une plus large ; une échelle où 0 et 100 % veulent dire dehors, qui tient à toutes les tailles mais n'est ni intuitive ni standard.
- Une pièce nomme les dimensions qu'elle suit et suit le réglage de la tuile, comme toute couche ; `aucune` la cache. Un vocabulaire partagé dans une installation (`saison : été · hiver`) permet à une scène et à un décor venus de sources différentes de suivre le même réglage.
- Écarté pour l'instant : le cadre, une pièce qui ferait tout le tour, le bord de la tuile étant dessiné par le thème.

**La texture** (`Texture`) reste ce qu'elle est, tout en dessous : la matière de la tuile, un nom que chaque thème dessine à sa façon et qui survit à un changement de thème. La pile d'images se pose dessus ; un paysage plein la cache, une liane la laisse voir autour. La texture est le fond facile, la scène le fond sur mesure.

## La bibliothèque

Une scène vit dans une bibliothèque de l'app, comme les paquets d'icônes importés : un dossier, ses images et un fichier qui décrit ses dimensions, ses couches, importé d'un `.zip`. L'IA le fabrique hors de l'app, et il s'échange entre utilisateurs sans aucune donnée. Une tuile nomme sa scène et garde son cadrage et ses poids : deux tuiles montrent la même cabane, l'une avec des lucioles, l'autre sans.

## Le poids des images

Un seul fichier par combinaison de valeurs (« nuit, été »), pour toutes les tailles de tuile et pour la page. Raisonné sur le fonctionnement habituel d'Android, pas mesuré :

- Dessiner coûte selon la surface couverte à l'écran, pas selon la taille de l'image : montrer un coin d'une grande scène ne coûte pas plus qu'une petite image découpée exprès.
- Une image tient en mémoire une fois, partagée par toutes les tuiles et la page : des versions par taille en prendraient plus, sans rien accélérer. Un paysage de 288×640 prend 0,7 Mo. Seules les images montrées sont chargées, deux pendant un passage.
- Aucune image n'est bornée ni réduite à l'import : la réduction des photos des messages (`Images.LONG_SIDE`, 1568 pixels) rendrait floue une page en photo, et fausserait le rectangle d'une couche.
- **Une tuile ne lit que le morceau d'une image fixe qu'elle montre** (`BitmapRegionDecoder`) : elle coûte sa surface, quelle que soit la scène ; une photo de deux écrans de haut en pèserait 35 sur ce téléphone, entière. La page lit l'image entière, qu'elle parcourt ; une planche se lit entière, petite par son rectangle.
- **Une réserve des images du fond**, scènes et décors, pour toute l'app, à part de celle des icônes, la moins récemment vue jetée d'abord : sa taille est une part de ce qu'Android accorde à l'app (`memoryClass`), pas un chiffre fixe (un repère de la puissance du téléphone plutôt qu'une limite : les images vivent dans la mémoire native, que ce chiffre ne compte pas), puisqu'elle ne refuse rien, elle garde plus ou moins ; elle se vide quand Android demande de la mémoire (`onTrimMemory`, à quoi rien ne réagit aujourd'hui dans l'app). Une page rouverte n'a pas à relire son image.
- **Une image que le téléphone n'a pas la mémoire de charger** laisse sa couche ou sa pièce vide, et l'app le dit sur la tuile et dans la config de la zone : le téléphone a manqué de mémoire pour cette couche, une image moins grande en demandera moins. Jamais l'image dite trop lourde, ni sa place en mémoire donnée pour sa taille : le manque dépend de tout ce qui est chargé à ce moment.
- Une planche se dessine au plus près de ce qui bouge : les lucioles de la maquette (200×120, 12 étapes) prennent 1,1 Mo, plus que le paysage.
- Le risque est la page animée : environ dix fois la surface d'une tuile 2×2, par couche et par étape.
- Mesuré le 2026-12-15 (`adb shell dumpsys meminfo`, un Galaxy S10+ sous Android 16, écran 1440×3040, 8 Go, thème rétro) : l'app pèse 173 Mo sur l'accueil après un démarrage, 189 à 244 Mo dans une grosse zone, 217 Mo sur un graphique, 109 Mo en arrière-plan. Toutes ses images ensemble (100 à 266) font 0,3 à 2,9 Mo. Pas mesuré : un téléphone modeste, ni l'app après une longue journée d'usage.

## Les deux modes

Un fond se définit en mode clair et en mode sombre, comme un thème a ses deux palettes. Il suit le mode actif de l'app, par le fichier compagnon `.dark` de chaque image : sans lui, l'image vaut pour les deux modes. Le mode n'est pas une dimension : personne ne le règle, et l'image change d'un coup avec l'app, sans fondu. Qu'un paysage de jour aille bien en mode sombre est l'affaire de qui dessine les images.

La nuit dehors est autre chose : une heure, qu'une Tâche planifiée suit en réglant une dimension.

## La lisibilité

Le bloc titre de la tuile d'une zone gagne une présentation, « vide » : il reste dans le cadre et ouvre la zone, comme la règle actuelle le veut (`TileLayouts.check`), sans rien dessiner. La zone se reconnaît à son paysage, que l'icône cachait en 1×1.

L'app dit au thème qu'une icône ou un texte est posé sur un décor, et le thème le détache à sa façon : une pièce de plus au contrat des thèmes (`ThemeContract`). Il le fait avec sa couleur de surface, où ses icônes et ses textes se lisent déjà, sans analyser l'image. Pas de voile réglable : baisser la force du décor l'estompe déjà.

- **Les textes et les corps** : une plaque dessous.
- **Les icônes**, selon ce que le thème en fait aujourd'hui (`ItemIcon`) : le thème par défaut, cosy et papier les posent sur une pastille pleine, qui suffit ; métro remplit l'anneau d'une icône sans couleur ; rétro, suisse, e-ink, blueprint et encre les dessinent nues et ont à les détacher, par un contour ou autrement (une tache claire pour l'encre, une étiquette pour le blueprint, par exemple).
- **Le rétro** ajoute un pixel de contour autour des 22 × 22 pixels de l'icône (`RetroIcons`), sur la même grille, gardé en mémoire comme elle.
- **Un réglage de la tuile** dit la couleur de ce que le thème ajoute autour de l'icône à cause du fond : rien, neutre (par défaut) ou dans la couleur réglée ; il ne touche jamais ce que le thème dessine toujours (une pastille) : `docs/design/coloured-icons.md`.

## Le cadrage

Trois nombres sur la tuile, rien sur la scène :

- **le zoom** : 1, le grain de la scène, le même sur toutes les tuiles ; plus grand, on s'approche. Jamais en dessous de ce qui couvre la tuile : aucun vide.
- **x et y**, de 0 à 100 %, comme `background-position` en CSS : 0 % colle le bord gauche (ou haut) de la scène contre celui de la tuile, 100 % le bord droit (ou bas), 50 % le milieu, au milieu par défaut.

Un format qui change garde les pourcentages : à 0 % on voit toujours le bord gauche, à 50 % le milieu ; seul un sujet entre les deux glisse un peu. Une même scène sert ainsi à plusieurs tuiles, cadrée autrement, et le guide que lit l'IA conseille de dessiner le sujet au milieu.

La scène porte son rendu (pixels nets ou image lissée), et combien de ses pixels font une case, ce qui donne le même grain à toutes les tuiles.

Écartés : un point important déclaré par la scène, où la tuile disait où il tombe (les pourcentages, comptés sur la tuile, n'atteignaient pas les bords d'une scène plus large qu'elle), ou sur lequel elle se centrait (une zone morte près des bords) ; trois tailles au choix (`fenêtre`, `remplir`, `entier`) : remplir est le zoom au plus bas, et du vide autour d'un décor ne sert à rien.

Essayé sur trois scènes carrées de 56 pixels, en six formats : en 4×1, on ne voit qu'un quart de la hauteur, et couvrir la tuile en agrandissant la scène rend les pixels du dessin quatre fois plus gros qu'en 1×1. D'où un grain fixe, sur une scène dessinée plus large que la tuile.

Essayé dans une maquette (navigateur, pas le téléphone ; `docs/design/tile-background-mockup/`, dont `make_scenes.py` dessine les scènes et écrit la page, d'un seul fichier, dans `tmp/tile-background/`) : deux scènes de 288×640 pixels, à 56 pixels la case (chiffres choisis pour le téléphone de la maquette, 4 colonnes de cases de 110 pixels d'écran, pas pour un vrai), suffisent de 1×1 à 4×3 et pour une page entière, au même grain partout. Une scène se dessine donc en hauteur, pour la page. Refaite le 2026-12-15 sur le modèle d'aujourd'hui : la composition, deux lots de décors (« nature », « halloween »), le cadrage en trois nombres, les compagnons `.dark` ; pas de partie colorable.

## Les tuiles d'outil

Aucun cas particulier : l'apparence est commune à toutes les tuiles, leur fond aussi. Sans fond par défaut, l'outil garde sa carte pleine ; pour un fond plus neutre, sa force générale baissée. Qu'une liane convienne mieux qu'un paysage derrière une liste est un conseil du guide que lit l'IA, pas une règle.

## La page (piste)

La page d'une zone ou d'un outil partage le fond de sa tuile, réglé au même endroit, la config de la zone, et s'active à part :

- **commun** : la composition, donc la scène et les réglages de ses dimensions, qu'une Tâche règle une fois ; chaque couche et chaque pièce se montre sur la tuile, la page ou les deux (les deux par défaut). Sur la page, un coin, un bord ou une frise est celui de l'écran : il reste en place pendant que le contenu défile. Écartée : une composition propre à la page, deux listes presque pareilles au même endroit, et une Tâche qui réglerait deux fois.
- **propre à la tuile et à la page** : activé ou non, le cadrage (zoom, x et y ; la page n'a que x, sa hauteur suivant le défilement), une force générale, un seul nombre qui estompe tout le fond, scène et pièces de décor, jamais le contenu (une tuile vive, une page estompée), et sa luminosité et sa saturation, qui touchent les mêmes, qui accordent une scène reçue à son thème sans refaire ses images ; pas de teinte tournée, vite étrange dans la maquette, ni de réglage de couleur par couche, une autre ambiance étant d'autres images ;

Une page peut garder des **lignes vides en haut ou en bas**, un réglage de la page, pour laisser voir le paysage que ses tuiles couvrent. La grille ne change pas : elle referme toujours une ligne vide entre deux tuiles (`Grid`).

L'accueil a lui aussi une scène, avec les réglages d'une page de zone.

**La scène parcourt sa hauteur pendant le défilement de la page** : en haut de la page, le haut de la scène ; en bas, le bas ; entre les deux, elle glisse plus lentement que le contenu, d'autant plus que la page est longue, sans jamais arriver au bout avant elle. Une page qui tient dans l'écran ne bouge pas. Qui dessine choisit seulement la hauteur : un écran pour une scène presque fixe, deux pour une vraie descente, du ciel au sol ; le zoom de la page l'allonge d'autant. Les pièces de décor de la page, accrochées à l'écran, restent fixes devant elle. Écartés : la scène fixe, derrière une vitre (une scène d'un écran de haut y revient), et la scène qui défile au rythme du contenu, qui devrait être aussi haute qu'une page qui s'allonge à chaque tuile. Les cartes des thèmes sont déjà pleines, sans motif dessous (proposé, pas discuté).

## Qui règle les dimensions

N'importe qui : l'utilisateur à la main, l'IA, une routine, une Tâche. La tuile n'en sait rien, et le dernier qui règle l'emporte.

Une allure qui suit les données passe par une Tâche. Pour des lucioles selon les séances de la semaine : elle se déclenche quand une entrée de l'outil est créée, modifiée ou supprimée, et chaque matin ; elle compte (une Lecture), compare (une Condition), et règle la dimension. Un état nommé de toute la scène vit dans une brique existante (l'état d'une étape de Parcours, la dernière valeur d'un Suivi), et un événement se branche par la Tâche qui l'écoute.

- Une Tâche vise une tuile, ou toutes celles qui ont la dimension.
- **Les nombres du cadrage et de l'apparence se règlent comme les dimensions** : le zoom, x, y, la force, la luminosité, la saturation, de la tuile ou de la page, et le zoom et la place de chaque pièce de décor. La composition dit ce qui est là (la scène, les pièces, leur ordre, le coin ou le bord de chacune, où chacune se montre), les nombres où et comment. Ce n'est pas une jauge de plus qu'un poids piloté par l'avancement d'un projet : sans texte ni chiffre, retiré sans rien perdre.
- **Les valeurs de base**, l'état durable de la tuile : chaque nombre et chaque dimension a la sienne, que la config montre toujours, prise à la pose dans le lot pour une pièce, sinon dans l'app (zoom 1, place 50 %), et pour une dimension dans sa scène. Toi, l'IA ou une Tâche la **réglez**, avec une durée facultative pour le passage (« heure vers nuit, en 40 minutes »), et elle dure : l'heure, la saison, les lucioles selon les séances de la semaine. Un nombre qu'aucun programme ne tient est à sa valeur de base, et y revient en douceur quand le programme qui le tenait s'arrête ou finit. Les programmes sont les mouvements qui passent par-dessus. Écartés, pour qu'un réglage dure : un programme sans boucle qui garderait ses valeurs à sa fin (`fill-mode: forwards`), une option de plus et des programmes en cours immobiles ; un programme fini qui garderait toujours ses nombres, la pile ne rendant plus rien.
- **Un programme** fait bouger des nombres et des poids : des valeurs de départ à lui s'il veut, puis des étapes jouées l'une après l'autre, qui bouclent ou non. Deux sortes d'étapes : **aller à**, qui donne une valeur à un ou plusieurs nombres et poids à la fois, avec une durée facultative (sans elle, ils y sautent) ; **attendre**, une durée. Un passage qui doit durer (« x vers 100 % en une heure », un lent panoramique) règle une valeur de base, pas un programme, qui à sa fin la rendrait. Un fantôme qui traverse de temps en temps : sauter `dehors à gauche`, aller `dehors à droite` en 20 s, attendre entre 10 et 30 minutes, en boucle ; une lanterne qui vacille : les poids d'une dimension qui vont et viennent, des attentes au hasard entre deux. Un programme règle les nombres d'une tuile, ou de toutes celles qui ont la dimension. Ce qui est gardé, c'est le programme, l'heure où il est parti et ses tirages ; la valeur du moment s'en calcule. Un programme sans fin survit au redémarrage de l'app.
- **Un programme réserve les nombres qu'il déclare**, tous ensemble : un fantôme qui monte en traversant et apparaît en fondu est un seul programme, qui tient sa place en x et en y et une dimension, avec une seule attente pour tout. Deux programmes qui ne tiennent pas les mêmes nombres (l'heure, la saison) tournent ensemble sans se connaître. Écartés : un programme par nombre, dont les attentes au hasard se désaccordent au premier tour ; un par pièce, qu'un fondu, porté par une dimension de la tuile, déborde.
- **Les programmes sont nommés et rangés dans la config de la tuile**, comme les pièces (« Traversée », « Coucou ») ; créé, un programme n'est pas lancé. Il est **arrêté**, **en cours**, ou **en attente** : lancé, mais un autre lui a pris un de ses nombres. Le dernier lancé prend les nombres qu'il déclare ; celui qui les tenait passe en attente, en entier, et reprend dès que tous ses nombres sont libres, jamais à moitié ; plusieurs en attente font une pile, le dernier mis en attente reprenant le premier, si bien qu'un programme passager laisse tout comme avant lui : la Traversée attend que Coucou, qui amène le fantôme au milieu cinq secondes, ait fini, puis reprend, au début de sa boucle, rejoignant en douceur la valeur de départ de sa première étape, quelle qu'ait été la durée de l'attente. Ainsi un événement ponctuel ne supprime jamais une boucle décorative ; c'est le focus audio d'Android, où la musique se tait pendant une notification puis reprend. Toi, une Tâche ou l'IA lancez ou arrêtez un programme par son nom ; une Tâche ou l'IA peut aussi lancer un programme écrit sur le moment, qui disparaît quand il finit ou qu'on l'arrête, ou le ranger sous un nom pour le réutiliser. Un programme appartient à la tuile, pas à une pièce : il orchestre si on veut plusieurs pièces, des dimensions et le cadrage (« Minuit » : le fantôme traverse, puis la chauve-souris passe, la lanterne vacille, avec une seule attente). Une ligne « aller à » choisit en deux temps ce qu'elle règle : l'élément, dans l'ordre de la composition (la tuile, la page, chaque pièce, les dimensions), puis son nombre ; une dimension prend la ligne de boutons et de curseurs. Une pièce posée a un nom donné par l'app, son nom dans le lot, numéroté en cas de doublon (« fantôme », « fantôme 2 »), qu'on ne renomme pas ; un programme la garde par un identifiant stable, et la ligne qui vise une pièce retirée le dit (« supprimé »). Un lot ne déclare aucun programme : une pièce arrive immobile, sauf ce que bouge sa planche sur place, et tout programme s'écrit dans la tuile. Une seule forme de programme pour la config et une Tâche, une brique, un seul éditeur d'étapes. Repartir où il en était, ou là où il en serait sans l'attente, est écarté : une traversée reprise une heure après, que personne n'a vue partir, ou un fantôme posé n'importe où. Écartés aussi : des programmes déclarés par un lot, pour une pièce (une moitié du mouvement dans le lot, l'autre dans la tuile) ou pour plusieurs (un programme dont une pièce manque) ; le premier lancé reprenant d'abord, un événement de cinq secondes annulant le choix d'une Tâche ; un programme arrêté par celui qui lui prend un nombre, perdu (une boucle décorative supprimée par un événement d'un instant) ; une valeur de repos propre à la config, qu'une Tâche survolerait, la question de quand y revenir étant sans réponse simple.
- **Le hasard** est une brique de l'app, pas du seul fond : une sorte de Terme de plus, « entre 20 et 80 % » ou « un parmi ces trois », que chaque endroit qui le veut accepte, comme il déclare déjà les sortes de Terme qu'il prend. Il tire dans le type de ce qui le reçoit, comme une constante de Terme prend celui de ce à quoi on la compare : deux bornes et un pas facultatif (« entre 1 et 6, au pas de 1 », un dé ; « entre 10 et 30 min, au pas de 5 min »), les bornes comprises ; sans pas, la précision du receveur (les décimales d'un Nombre, le pas d'une Échelle, le jour d'une date) ; une option d'un Choix, ou une parmi celles cochées. Un pas plus fin que ce que le receveur accepte est refusé à l'écriture, jamais arrondi ; ce qui ne se tire pas (un texte) refuse le hasard. Dans un programme, toute valeur d'une étape peut être tirée : la place, une durée, un poids, l'attente ; le fantôme passe chaque fois à une autre hauteur. **Un tirage est un fait** : fait une fois, au moment que fixe l'endroit, jamais un réglage (une étape de programme tire quand elle commence, donc à chaque tour ; l'entrée d'une étape de Tâche à chaque exécution, que son résultat garde), et l'écran le dit sous le sélecteur (« tiré à chaque tour »). Ce qui relit une valeur pour juger relit le tirage gardé, jamais un nouveau : un Parcours, qui rejuge son histoire, pourra l'accepter à cette condition, son moment et l'endroit où il le garde conçus avec le besoin. Écarté : un réglage « tirer une fois / à chaque fois » sur chaque valeur, un choix de plus partout, « une fois » dans une boucle redonnant un nombre écrit.
- **Changer la scène d'une tuile** : une dimension présente des deux côtés avec les mêmes valeurs garde son réglage ; une nouvelle prend la valeur que la scène déclare ; une disparue, qu'aucune pièce de décor ne nomme plus, n'est plus réglée. La Tâche qui la réglait échoue en le disant si elle vise cette tuile, et passe simplement à côté si elle vise toutes celles qui ont la dimension. L'app le dit au moment du changement (« la Tâche Séances règle `lucioles`, que cette scène n'a pas »), sans l'empêcher.
- Il manque pour ça deux étapes de Tâche, l'une qui règle une valeur de base, l'autre qui lance ou arrête un programme, par son nom ou écrit sur le moment : d'après la doc, aucune des sept sortes ne touche à l'apparence.
- Ce qui change rarement, la composition et les programmes rangés, entre dans l'historique des écritures ; ce qui peut changer dix fois par jour, les valeurs de base, quels programmes tournent ou attendent, depuis quand, leurs tirages, se garde à part : l'historique s'encombrerait sinon.
- Accepté en échange : l'allure date du dernier passage de la Tâche, et une Tâche mal écrite montre du faux. La config pourrait dire qui a réglé chaque dimension, et quand.

Écarté pour l'instant : des conditions dans le fond ou dans la config de la tuile, qui liraient les données à l'affichage ; l'apparence dépendrait des données, quand les Tâches savent déjà le faire. Et toute allure que l'app déciderait d'elle-même (« une zone délaissée s'endort »).

## L'écran de réglage

Une page « Fond » de la config de la zone ou de l'outil, à côté de l'icône, de la couleur et de la texture (`lookEditors`) : le fond se règle avec le reste de l'allure. De haut en bas :

- **un aperçu** de la tuile ou de la page, choisi par une bascule, fixé en haut pendant que les réglages défilent dessous, réduit pour tenir dans une hauteur maximale (une page entière y tient donc, en petit) ; sans lui, ni un cadrage ni `dehors à gauche` ne se règlent. On le regarde seulement : chaque nombre se règle au curseur, l'aperçu suivant en direct, avec un champ pour la valeur exacte, et les raccourcis d'une place sont des boutons. Agir dans l'aperçu (glisser le cadrage, pincer le zoom, déplacer une pièce) viendra peut-être plus tard, sans rien changer au modèle ;
- **ce qui est propre à la tuile ou à la page**, suivant la bascule : activé, cadrage, force, luminosité, saturation ;
- **les dimensions** et leurs poids, communes aux deux, comme dans la maquette : une ligne par valeur, son nom en bouton qui lui donne tout le poids, les autres à 0, et son curseur de 0 à 100 à côté, qui bouge seul, les poids étant relatifs. Écartés : des boutons seuls avec un interrupteur « Mélanger » qui ferait paraître les curseurs, et un curseur unique d'une valeur à l'autre pour une dimension de deux, un second dessin pour la même chose ;
- **la composition**, au centre : la liste ordonnée, du fond vers l'avant, le bloc de la scène, les pièces, le contenu de la tuile ; toucher la scène la change ou montre ses couches, toucher un élément le sélectionne, l'entoure dans l'aperçu et montre ses réglages juste sous l'aperçu (une pièce : sa place, son zoom, où elle se montre), sans ouvrir d'autre écran qui cacherait l'aperçu ; « Ajouter une pièce » en fin de liste. Chaque couche de la scène y a sa ligne, regroupées sous son nom, repliables, sans poignée : leur ordre est celui de la scène. Les pièces et le contenu de la tuile se glissent par leur poignée, comme dans toute liste de l'app (`UI.ReorderableColumn`), où l'on veut, entre deux couches comprises. Chaque couche et chaque pièce dit où elle se montre : la tuile, la page ou les deux.

La config montre ce qui est actif en tant que config, pas l'instant : les valeurs de base, puis les programmes, dans une section de la page au niveau de la tuile (les réglages d'une pièce disent « x et y tenus par Traversée », le nom ouvrant le programme), chacun avec son état, les nombres qu'il tient et qui l'a lancé ; la valeur du moment entre parenthèses à côté d'une valeur, quand elle en diffère. Ajouter à un programme un nombre qu'un autre tient le dit avant (« x est tenu par Traversée, qui attendra »). La config dit aussi qui d'autre lance des programmes sur ces nombres (« la Tâche Nuit lance Nuit chaque jour à 20 h »), ce que l'app sait des Tâches comme elle sait déjà qui écoute un événement (`EventUses`). Écarté : un formulaire qui montre la valeur de chaque nombre à l'instant, un champ et une suite pour le même x, deux notions pour une seule. Écartés : un écran à part, ouvert depuis la tuile ; des sections par sortes de réglages (scène, décors, cadrage, apparence), où l'ordre d'empilement ne se verrait nulle part.

## Ouvert

- Le coût d'un accueil plein de tuiles animées, à mesurer à l'usage.
- L'unité de la référence de taille d'une scène ou d'un lot (la case, une densité) et son arrondi à un facteur entier pour des pixels nets, qu'applique le thème rétro (`RetroGrid`) : deux tailles de pixels côte à côte, une scène et un lot de finesses différentes, l'affaire de qui compose.
- Une scène faite d'une grille de carrés, comme un vieux RPG : une manière de fabriquer les images hors de l'app, que le guide lu par l'IA peut conseiller, l'app n'en sachant rien. Dans l'app, seulement si une page animée pèse trop à la mesure, et pour les seuls carrés animés (l'eau d'une rivière : un carré en quelques étapes au lieu d'une planche de toute la largeur). Écartée : une Tâche qui change une case à la fois, une jauge dessinée.
- Les détails de la bibliothèque, remis à plus tard : supprimer une scène utilisée, en remplacer une dont une valeur montrée a disparu, ce qu'en font les sauvegardes et l'export d'une partie.
