# Le Graphique en petit — conception

Un graphique sur une tuile garde aujourd'hui tous ses points, de la même taille qu'en plein écran : à 2×2, ils se recouvrent en taches. Décidé le 2026-12-28 : en petit, le même graphique en plus simple, sur toute sa période, sans rien souligner (ni dernière valeur, ni maximum) et sans regrouper de valeurs.

## Trois paliers

Selon les cases que la tuile laisse au dessin, l'en-tête ôté. Une tuile 4×4 avec son titre et une 4×3 sans titre donnent toutes deux 4×3 au dessin.

| Palier | Place du dessin | Habillage |
|---|---|---|
| Petit | moins de 4 cases de large, ou une seule rangée | les lignes des axes, sans chiffres |
| Moyen | 4×2 | les deux axes avec quelques chiffres, ni titres ni légende |
| Complet | à partir de 4×3, et la hauteur « Selon le contenu » | tout, comme à l'ouverture |

L'échelle est toujours celle du graphique ouvert.

## Les dessins, aux paliers petit et moyen

- **Courbe, aire** : sans points, sauf une valeur isolée entre deux trous, qu'aucun trait ne montrerait. Lissée seulement quand ses valeurs sont trop serrées pour la place (une distance minimale, à fixer à l'écran), et juste assez. Jamais lissée en escalier, ni quand l'abscisse est une catégorie.
- **Barres** : toutes, aussi fines qu'il faut, sans espace entre elles. Un jour vide reste vide.
- **Nuage de points** : tous, plus petits et pâles, plus foncés là où ils se superposent. Une droite de tendance réglée dans le graphique reste ; l'app n'en ajoute pas.
- **Cases colorées** : toutes, sans textes ni espace entre elles.
- **Camembert, anneau** : toutes les parts, sans textes.
- **Plusieurs vues** : dans l'ordre du graphique, autant qu'il en tient à une hauteur minimale, puis « +2 » pour celles qui manquent. Aujourd'hui, la première seule.
- **Bandes de fond, ligne d'objectif** : telles quelles pour le moment ; à revoir une fois les points partis.

## À faire avec

- Mesurer ce que coûtent plusieurs graphiques à l'accueil : un seul s'y calcule en 0,75 à 1,2 s en debug (2026-10-01).
