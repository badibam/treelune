# Les icônes en couleurs (Coloured icons)

Conception commencée le 2026-12-14, dans le même chantier que le fond d'une tuile (`docs/design/tile-background.md`), pour que les deux restent cohérents. Rien n'est codé. Partie de deux patchs d'un utilisateur pour la 0.9.14 (un PNG comme icône, dans ses propres couleurs), lus et pas lancés.

## Décidé

- **Une icône en couleurs est une image fixe**, un PNG d'un paquet importé, montré sans la teinte du thème. Au plus une version sombre, que l'app choisit elle-même. Ni animation, ni valeur réglée par une Tâche : ce qui bouge ou suit les données est le travail de la scène. Elle reste un nom du vocabulaire, choisie et cherchée comme les autres.
- **La couleur réglée pour la zone ou l'outil** se montre là où le thème la dessine déjà autour de l'icône (la pastille du thème par défaut, le carré de la liseuse).
- **Une partie colorable, facultative** : un second PNG du paquet, en gris, qui ne contient que cette partie (le toit de la cabane). L'app le pose sur l'image dans la couleur réglée, telle que le thème en cours la rend, en gardant les ombres du dessin. Sans couleur réglée, on voit l'image d'origine. Écarté : décaler les teintes de toute l'image, au résultat vite étrange.
- **Sur un fond de tuile**, le thème met l'icône en valeur à sa façon. Un réglage de la tuile coupe cette mise en valeur ; l'absence de couleur ne la coupe jamais. Il ne coupe que ce que le thème ajoute à cause du fond : ce qu'il dessine toujours, une pastille par exemple, reste.

## Proposé, pas tranché

- La mise en valeur ne prend pas la couleur réglée : elle sert à lire l'icône sur un paysage que le thème ne connaît pas, et une couleur choisie n'y garantit rien (du vert sur une forêt). Elle prend la couleur de surface du thème.
- Le réglage, activé par défaut, ne se montre que si la tuile a un fond et si le thème en cours ajoute quelque chose, comme la bande de teinte ne se montre pas pour un thème sans teinte (`hueShifts`). Les textes gardent leur plaque.
- Dans un thème qui dessine l'icône nue, un PNG sans partie colorable ne montre pas la couleur réglée.
- Avec une partie colorable, la pastille reste neutre, pour ne pas montrer deux fois la même couleur.
- De vrais fichiers image dans les paquets et les sauvegardes, qui ne gardent aujourd'hui que du texte ; les patchs cachent le PNG dans un SVG. Les scènes en ont besoin aussi.
- Une image illisible refusée en le disant ; les patchs en font un pixel transparent.

## Ouvert

- Les thèmes qui refusent les couleurs : la liseuse, en noir et blanc ; le rétro et sa palette.
- La silhouette d'une seule encre, pour la barre de notifications : calculée depuis le PNG, ou fournie par l'auteur. Les widgets, les textures et les icônes des dessins (Graphique, Schéma) : en couleurs ou en silhouette.
- La taille maximum d'une icône, et le poids en mémoire : `IconRenders` garde 1024 rendus sans compter leur poids, et les patchs acceptent 1024 pixels de côté, 4 Mo une fois lus.
- La forme du paquet : comment un PNG dit sa version sombre et sa partie colorable.
