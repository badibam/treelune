# Les icônes en couleurs (Coloured icons)

Conception du 2026-12-14, dans le même chantier que le fond d'une tuile (`docs/design/tile-background.md`). Codée le même jour, sauf la mise en valeur sur un fond, qui vient avec le fond de tuile ; jamais vue sur un téléphone. Le format d'un paquet est dans `docs/ICON_PACK.md`, le code dans `docs/reference.md` (« Icons »). Partie de deux patchs d'un utilisateur pour la 0.9.14, lus et pas repris tels quels.

## Décidé

- **Une icône en couleurs est une image fixe**, un PNG d'un paquet importé, montré sans la teinte du thème. Au plus une version sombre, que l'app choisit elle-même. Ni animation, ni valeur réglée par une Tâche : ce qui bouge ou suit les données est le travail de la scène. Elle reste un nom du vocabulaire, choisie et cherchée comme les autres.
- **La couleur réglée pour la zone ou l'outil** se montre là où le thème la dessine déjà autour de l'icône (la pastille du thème par défaut, le carré de la liseuse).
- **Une partie colorable, facultative** : un second PNG du paquet, en gris, qui ne contient que cette partie (le toit de la cabane). L'app le pose sur l'image dans la couleur réglée, telle que le thème en cours la rend, en gardant les ombres du dessin. Sans couleur réglée, on voit l'image d'origine. Écarté : décaler les teintes de toute l'image, au résultat vite étrange.
- **Le nom des fichiers dit tout** : `cabane.png` l'image, `cabane.dark.png` sa version sombre, `cabane.tint.png` sa partie colorable, `cabane.mono.png` sa silhouette, les trois dernières facultatives, rien à écrire dans `pack.json`. Une seule icône, `cabane`, dans la recherche et le sélecteur. Toutes ont les mêmes dimensions, sinon l'import refuse l'icône en disant pourquoi. Une seule partie colorable pour les deux modes : les formes restent les mêmes de jour et de nuit.
- **La partie colorable se pose sur l'image**, pixel sur pixel. Son gris dit la nuance : gris moyen, la couleur exacte ; plus clair, elle va vers le blanc ; plus sombre, vers le noir. Sa transparence dit la force : opaque, elle remplace l'image ; à moitié transparente, elle la teinte et laisse voir le dessin dessous. Ce sont deux opérations standard : la nuance est le mode de fusion « lumière crue » (`hard-light` en CSS) du gris sur la couleur, la pose est la transparence ordinaire (`normal`). Une page web montre donc le résultat exact à qui dessine.
- **En couleurs partout où l'icône désigne la chose** (tuiles, en-têtes, listes, sélecteurs, widgets) ; **en silhouette d'une seule encre** dans la barre de notifications, dont Android ne garde que la forme, dans une texture faite de l'icône, d'un seul ton, et dans un Graphique ou un Schéma, où la couleur porte une information. La silhouette est `cabane.mono.png`, dont seule la transparence compte ; sans ce fichier, l'app la calcule depuis l'image, les zones claires bien visibles, les sombres plus effacées.
- **512 pixels de côté au plus.** À l'import, une image lissée plus grande est réduite ; un dessin en pixels agrandi est ramené à sa vraie grille, et refusé en le disant si elle dépasse 512. Les fichiers d'une même icône passent par le même traitement. Les rendus gardés en mémoire sont limités par leur poids total, `IconRenders` n'en comptant aujourd'hui que le nombre (1024).
- **Sur un fond de tuile**, le thème met l'icône en valeur à sa façon, et un réglage de la tuile en dit la couleur : aucune mise en valeur, neutre (par défaut, la couleur de surface du thème), ou dans la couleur réglée. Pris à la lettre : « dans la couleur réglée » sans couleur réglée n'ajoute rien. Le réglage ne touche que ce que le thème ajoute à cause du fond : ce qu'il dessine toujours, une pastille par exemple, reste.
- **Toute icône en couleurs va à tous les thèmes, le rétro compris**, par le réglage qu'un paquet a déjà, « Chaque thème le redessine » (`restyle`). Coché, le rétro ramène l'image sur sa grille de pixels, en couleurs. Décoché, elle est montrée telle quelle : c'est le choix d'un paquet dessiné en pixels dès le départ.
- « Telle quelle » vaut pour le dessin, pas pour les couleurs : la liseuse convertit toujours en noir et blanc, les nuances rendues par des points.

## Validé le 2026-12-14

- Ce réglage vient du paquet lui-même (`restyle` dans son `pack.json`), comme aujourd'hui. Quand le paquet ne dit rien, l'app le déduit : des PNG reconnus comme dessinés en pixels arrivent décochés, tout autre PNG coché. Le rétro et la liseuse redessinent ; les autres thèmes montrent l'image comme elle est.
- Le réglage de la mise en valeur ne se montre que si la tuile a un fond et si le thème en cours ajoute quelque chose, comme la bande de teinte ne se montre pas pour un thème sans teinte (`hueShifts`). Les textes gardent leur plaque.
- Le rétro et le blueprint ne montrent la couleur réglée que dans l'encre de l'icône : un PNG sans partie colorable n'y montre donc pas cette couleur. Les autres thèmes ont une pastille, un carré ou une tache.
- La pastille garde la couleur réglée, même quand l'icône a une partie colorable : pas de cas particulier, et la maquette reste lisible ainsi.
- La couleur posée sur la partie colorable est celle que le thème donne à ses graphiques : celle de ses étiquettes, très pâle en mode clair dans le thème par défaut, distingue mal les icônes entre elles.
- De vrais fichiers image dans les paquets et les sauvegardes, qui ne gardent aujourd'hui que du texte ; les patchs cachent le PNG dans un SVG. Les scènes en ont besoin aussi.
- Une image illisible refusée en le disant ; les patchs en font un pixel transparent.

## Vu dans la maquette

`docs/design/coloured-icons-mockup/` : `make_icons.py` dessine trois icônes, lit les couleurs des thèmes dans le code et écrit la page, d'un seul fichier, dans `tmp/coloured-icons/`. Vu dans un navigateur, sur trois icônes et deux paysages, pas sur le téléphone.

- **Le rétro** : ramenées à 22 pixels, les deux images lissées restent reconnaissables, sans teinte sale sauf là où un trait fin se mêle à son voisin (le mât du voilier). Réduire ensuite à 12 couleurs change peu, à 6 abîme la cabane. La cabane de 44 pixels perd ses tuiles et sa fenêtre à 22.
- **La liseuse** : les formes se lisent sur fond uni ; sur un paysage lui aussi en points, l'arbre se perd presque sans contour.
- **La mise en valeur** : le contour neutre détache bien en clair. En sombre, sur un paysage de nuit, il est sombre sur sombre et se voit peu ; le contour dans la couleur réglée y ressort mieux, mais se fond en clair quand la couleur est proche du paysage (bleu sur la mer).
- **La silhouette calculée** garde le dessin, en gris, et pâlit là où l'image est foncée ; celle dessinée exprès est plus nette à 72 pixels.

## Ouvert

- **Un dessin en pixels à une petite taille** : posé à un nombre entier de pixels, un dessin de 44 n'occupe que 44 pixels d'une place de 72 (une icône de 24 dp sur un écran de densité 3), et paraît petit à côté des autres icônes. Le lisser le remplirait en le rendant un peu flou.
- Le temps de calcul sur le téléphone : une image de 512 pixels, teintée puis réduite, prend 17 ms sur l'ordinateur, une fois par icône et par taille, pendant le dessin de l'écran.
