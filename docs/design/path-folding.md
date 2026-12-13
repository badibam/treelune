# Le repli et la place d'un Parcours

Conçu avec l'utilisateur le 2026-12-05, depuis ses Parcours réels (des cycles qui s'enchaînent, des attributs par groupe) vus sur le téléphone. À élaguer une fois codé. Les mots et le dessin partagé sont ceux de `docs/design/progression.md` et `docs/design/path-flow.md`.

## Ce qui est renversé

- `progression.md`, « Les écrans » : « Tout est déplié […]. Écarté : […] un repli automatique du passé ». Ce choix opposait une vue d'ensemble à une vue niveau par niveau, sans Parcours réel. Le problème d'aujourd'hui est autre : un Parcours par phases s'allonge, le passé prend la place de la phase en cours sur la tuile, oblige à défiler sur la page, et brouille ce qui reste à faire.
- `progression.md`, les niveaux de détail d'une tuile : « (1) le texte, les groupes repliés au besoin comme sur la page ». Un Parcours ne se replie plus jamais pour tenir.
- `progression.md`, l'icône « à côté quand il va de gauche à droite (la hauteur l'est) » : la taille d'icône d'une sorte est respectée partout.

## Le repli

- Une case « Replie la brique » sur un état, dans la config d'une sorte qui contient : une brique dans cet état est repliée, sur la tuile et à l'ouverture de la page. Rien n'est stocké de plus que l'état, dont le repli se déduit. Une phase à « Fait » se replie ; une case sur « À faire » replie ce qui n'a pas commencé.
- Écartés : un statut replié ou déplié posé par un effet, second état qui peut contredire le premier ; un repli choisi à la main et gardé, que la tuile ne verrait qu'après un passage sur la page.
- À la main, pour le temps de la visite seulement : « Déplier » dans la fenêtre d'une brique repliée, « Replier » dans celle d'une brique ouverte qui en contient d'autres. Toucher une boîte ou la bande de titre d'un cadre ouvre toujours la fenêtre. Écartés : un chevron dans la bande de titre, à dessiner par chaque thème et sans place dans une petite boîte repliée ; un appui long, que personne ne devine.

## Jamais de repli pour tenir

- Un Parcours ne se replie que par l'état et par le geste de la visite. Ses boîtes ne sont jamais repliées par l'app (`DiagramFold.OPEN`).
- Sur la page, chaque niveau garde sa rangée : trop large, le dessin se resserre, se réduit jusqu'à 75 % (pas dans un thème en pixels entiers), puis défile de côté. Si le résultat ne plaît pas, l'auteur change la disposition (en parties, un autre plan) : l'app ne réarrange jamais d'elle-même. Écartés : passer une rangée à la ligne, ou l'empiler en colonne, qui posent une brique sous une autre du même niveau et cassent le repère « une rangée, un niveau » ; le niveau compact sur la page.
- Sur la tuile, qui ne défile pas, la tuile descend de niveau de détail, jusqu'aux icônes seules, tout montré.
- Le Schéma garde son repli automatique : un choix d'affichage, que l'auteur règle par boîte (`fold`).

## La tuile toujours en graphe

- Sur une tuile, un Parcours se dessine en graphe à tous les niveaux, ses réglages « en parties » ignorés : pas de renvoi à lettre, les flèches vont de boîte en boîte. Vu sur le téléphone le 2026-12-05 : un Parcours de deux parties et une flèche qui en sautait une, en graphe sans renvoi et lisibles, en parties en escalier avec deux renvois ; un autre, trois branches sans flèche entre elles, en graphe aussi bien que la grille.
- Le sens suit les cases (de haut en bas, de gauche à droite sur une tuile plus large que haute) ; s'il ne tient à aucun niveau, l'autre sens est essayé avant de laisser la place au repère seul. Vu le 2026-12-13 : une tuile de 2 de large, haute, un Parcours de beaucoup de briques sans flèche entre elles, toutes sur une rangée, ne montrait que sa jauge ; de gauche à droite, cette rangée est une colonne, et les icônes tiennent.
- Réserve : à rouvrir au premier cas réel où des flèches nombreuses entre parties rendraient mal en graphe sur une tuile.
- Le Schéma sur une tuile garde ses parties, aucun cas n'ayant été regardé : la grille des parties (`LayoutOptions.stackAspect`, `gridParts`) et les deux sens essayés pour un niveau du haut en parties ne servent plus qu'à lui.

## La largeur d'une pile

- Dans une pile (un contenu en parties, une colonne), chaque partie prend la largeur de la plus large : une phase repliée, une brique simple entre deux phases, un cadre plus étroit. Une pile se lit comme une suite de bandes égales. Pour le Parcours et le Schéma.
- Seuls s'étirent le rectangle, le rectangle arrondi et la pilule ; un losange ou un cercle reste à sa taille, centré.
- Limite acceptée, à juger sur un vrai Parcours : une seule partie très large étire toutes les autres en bandes presque vides.
- Ce qu'une bande repliée montre de plus (le nom à gauche, la valeur du repère à droite, la jauge) : l'item « pile en liste » de `TODO.md`.

## La taille d'icône

- La taille d'icône d'une sorte (`icon_size`) est respectée quels que soient le sens du dessin et le niveau de détail : l'icône au-dessus du texte, à sa taille ; au niveau icône seule, une grande icône reste plus grande que les autres, seul moyen sans texte de dire que la brique compte plus. Un dessin devenu trop haut pour une tuile descend de niveau de détail.

## L'ordre du code

1. Jamais de repli pour tenir, et la tuile du Parcours en graphe.
2. La taille d'icône.
3. La largeur d'une pile.
4. Le repli par l'état, puis le repli de la visite.
