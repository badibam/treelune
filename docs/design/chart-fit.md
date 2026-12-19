# La ligne d'ajustement du Graphique

Conception du 2026-12-19, rien n'est codé. Une droite ou une courbe calculée sur les points d'un graphique et dessinée par-dessus. Elle n'est que du dessin : la règle « le Graphique ne calcule rien » garde les totaux dans une variable, que d'autres peuvent lire, et ne vise pas cette ligne.

## Décidé

- **Une couche à part, écrite comme dans Vega-Lite** : la source et les filtres des points, une transformation `regression` (ou `loess`) avec `on`, `groupby` et `method`, une marque `line`. Son apparence est celle de toute ligne (couleur, pointillés, épaisseur, opacité), partie prolongée comprise : rien d'imposé.
- **Un bouton « Ajouter une ligne » sur la couche de points** crée cette couche déjà remplie : source, filtres, x, y, couleur. La config avertit quand la ligne et les points n'ont plus les mêmes filtres.
- **Les sept méthodes, dans l'ordre d'utilité** : la droite (`linear`, par défaut), la courbe souple (`loess`), puis `quad`, `poly` (son degré), `log`, `exp`, `pow`, chacune avec une phrase sur la forme qu'elle dessine. `log` et `pow` sont refusées quand x est une date, avec la raison : leur résultat dépendrait du jour pris comme départ.
- **« Une ligne par »** (`groupby`) : le bouton y met la catégorie qui colore les points, chaque ligne de la couleur de ses points ; vidé, une seule ligne sur tous les points.
- **« Prolonger jusqu'à »** (`extent`), absent par défaut, la ligne allant alors du premier au dernier point. Quand x est une date, la brique Instant, fixe ou relative (« 3 mois après »), avec la référence de la période du graphique (le moment où il s'affiche) : un écart avec Vega-Lite, qui n'attend que des valeurs fixes. Quand x est un nombre, un nombre. L'axe s'agrandit d'autant. Pas pour la courbe souple, qui n'a pas de formule au-delà des points.
- **Au toucher** : la valeur de la ligne à cet endroit, et pour une droite sa pente (« −0,3 kg par semaine »).
- **Trop peu de points** : la ligne attend un point de plus que ce qui la détermine (3 pour une droite, 4 pour une parabole), une droite passant toujours par deux points. D'ici là, les points seuls, et sous le graphique : « Ligne : tracée quand il y aura au moins 3 points ». Avec une ligne par catégorie, seules les catégories assez fournies ont la leur, les autres nommées.
- **Le calcul vit une seule fois dans le cœur**, partagé avec le nuage d'un Lien de l'outil Statistiques (`statistics.md`).

## Ouvert

- L'unité de la pente quand x est une date (par jour, semaine, mois), choisie selon la durée affichée ou réglée.
- Le minimum de points de la courbe souple, et son réglage de souplesse (`bandwidth`) : montré ou non.
- Les points que `log`, `exp` et `pow` ne savent pas lire (une valeur nulle ou négative) : la ligne refusée, ou ces points laissés de côté et comptés.

## Écarté

- Une moyenne glissante : une variable lue pas à pas la calcule déjà.
- Un réglage « Ajustement » dans la couche de points : une clé hors de Vega-Lite, des réglages de style en double.
- Le R² au toucher : l'outil Statistiques dira mieux si un lien est net.
