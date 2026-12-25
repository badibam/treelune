# Les décors de la démo — conception

La démo refaite est construite (`assets/demo/`, `DemoData`, tenue par `DemoContentTest`, `DemoDataTest`, `DemoStoryTest`) : six zones de la vie de Camille, la visite du Guide s'y passe (`docs/GUIDE.md`). Restent ses décors, des images en pixels, les mêmes dans tous les thèmes, rares, chacun variant pour une seule raison qu'on comprend en le regardant. Maquette : `docs/design/demo-mockup.html`.

## Règles de dessin

- **Belle sans image.** Chaque zone tient par sa couleur, sa texture et ses tailles. Le décor s'ajoute.
- **Les couleurs d'état ont un sens fixe** : vert, c'est tenu ; orange, il reste à faire ; violet, en pause. Aucune zone ne prend l'une de ces trois couleurs, et rien n'est rouge pour juger.
- **Un bouton est à côté du chiffre qu'il change.**
- **Dans une page**, l'ordre est : ce que je fais, ce que je regarde, la note. Un groupe a une couleur et une texture, que prennent toutes ses tuiles ; une zone d'un seul groupe donne les siennes.
- **Chaque page a une disposition à elle**, pour montrer aussi ce qu'on peut faire des tuiles.
- **Un Parcours ou un Schéma n'a ni titre ni icône** : son dessin prend toute la tuile et sert d'enseigne.
- **Une tuile perd son titre quand on sait, en voyant son contenu, ce que c'est** : une liste à cocher, un programme daté. Un graphique garde le sien, qui dit ce qu'il compte ; un chronomètre, un repas ou un rythme aussi. Une liste sans titre prend toute la largeur, un élément par ligne (`item_width` `full`) : ses lignes coupées, on ne sait plus ce que c'est.
- **Une même icône pour un même rôle dans les coulisses** : `sigma` pour un calcul, `list-ordered` pour une Tâche qui range, `bell-ring` pour une Tâche qui prévient, `sun-moon` pour une Tâche qui change un décor.
- **Tout marche sans IA**, sauf Giulia, dont on voit le travail déjà fait.

## Les décors

| Décor | Varie avec | Comment |
|---|---|---|
| Les toits (scène du Balcon, tuile et page) | l'heure | Une dimension `heure` : jour, crépuscule, nuit. Sur la page, deux rangées libres en haut, et la rambarde, un objet posé en bas, passe devant le contenu. Une Tâche lance le passage, en 40 minutes. La nuit, des fenêtres s'allument. |
| La valise (objet de la tuile Rome) | les données | Une dimension `valise` : ouverte, fermée. Une Tâche écoute la liste et compte ce qui reste à cocher. |
| Le chat (objet de la tuile Moi) | le hasard | Un programme en boucle : attendre entre 20 secondes et 3 minutes, traverser, recommencer. |

Rien d'autre ne bouge dans la démo.

## Ce qui reste, dans l'ordre

1. Le chat, premier objet : sa fiche (dimensions, palette, étapes de la marche, texte pour le générateur d'images), l'app de génération restant à choisir, puis l'essai dans les 9 thèmes.
2. L'installeur importe les images livrées et les pose (`BackgroundLibrary.import`, `backgrounds.set`), et la suppression de la démo les retire si rien d'autre ne s'en sert.
3. Les deux Tâches qui changent un décor : « Fermer la valise » (écoute la Valise, compte ce qui reste à cocher) et « La lumière » (l'heure du Balcon). La tuile du Balcon passe de 4×3 à plus haut si les toits et le dessin des plants se gênent.

À vérifier en construisant : la lumière du Balcon juste dès l'installation, même faite la nuit ; la rambarde devant le contenu, sans rien d'utile dessous au bas de la page ; les objets en pixels dans les 9 thèmes.
