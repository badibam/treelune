# Les choix d'une tuile

Conception du 2026-12-24, rien n'est codé. Elle porte sur la tuile d'une chose (outil, variable, routine, Tâche, repère) et sur la pièce d'une tuile de zone, qui se règlent pareil. Le code lu : `core/look/TileShow.kt`, `core/look/ui/TileEditors.kt`, `UI.LookCard`, les `*Tile.kt`. Rien n'a été essayé sur le téléphone.

## Le besoin

L'utilisateur choisit ce que la tuile montre, l'app choisit où. Aujourd'hui les listes (« Icône », « En plus de l'icône », « Contenu ») mélangent les deux :

- des combinaisons sont impossibles : icône + nom + bouton, nom + valeur, bouton sans icône ;
- des choix enregistrés disparaissent à l'écran sans un mot : le nom sous l'icône dès qu'un bouton est choisi, le résumé à côté d'une icône en 2×1, tous les choix sur une tuile d'une case de large ;
- un bouton a deux dessins : `GestureButton`, dans la couleur de l'outil, et ceux que chaque type pose dans son résumé, dans la couleur du thème.

## Le modèle

`tile_show` garde ce qui est coché, dans une forme neuve :

```json
{"show": ["icon", "name", "summary", "body"], "buttons": ["add"], "arrange": "beside", "value": "week"}
```

- `show` : parmi `icon`, `name`, `value`, `summary`, `body`, ceux que le type a. L'ordre ne compte pas.
- `buttons` : les gestes montrés (brique Gesture), dans l'ordre où le type les déclare. Vide : aucun bouton.
- `arrange` : `beside` ou `under`, le nom ou la valeur à côté de l'icône ou dessous.
- `value` : quelle valeur d'une variable qui en a plusieurs, la première sans ce choix. L'éditeur la propose.

Rien de coché est refusé à l'enregistrement. L'« état » de la seconde case disparaît, avec `IconSecond` et `ToolTile.Second` : les quatre choses qui en ont un (Messages, Révision, variable, repère) ont aussi une valeur courte, et l'éditeur ne le proposait déjà plus. Quand la valeur est le compte de ce qui attend (Messages, Révision), l'icône perd sa marque d'attente.

## La pose

Ce que chaque chose prend :

- l'icône, une case ;
- le nom, la valeur, ou les deux l'un sur l'autre, une case ;
- chaque bouton, une case ;
- le résumé, une case au moins, son texte sur autant de lignes que la case en tient ;
- le contenu, deux cases de large au moins, une rangée au moins.

Les règles, dans l'ordre :

1. **Sur une rangée**, de gauche à droite : icône, nom et valeur, résumé, boutons. Les cases libres vont au résumé, sinon au nom. Une icône et des boutons seuls sont centrés.
2. **Quand il manque une case**, le nom (sans lui, la valeur) passe en petit sous l'icône, même avec `beside`.
3. **Avec une rangée libre dessous**, le résumé y descend avant que le nom ne rapetisse, et les boutons l'accompagnent, à sa droite.
4. **Le contenu** prend toute la largeur sous le reste. Sur une seule rangée, il prend la place du résumé.
5. **`under`** : sur une rangée, le nom en petit sous l'icône. Sur deux rangées ou plus, l'icône et le nom l'un sur l'autre dans une colonne d'une case, le reste à droite ; en 2 de large, le contenu passe sous la colonne. Sans nom ni valeur, le premier bouton se met sous l'icône.
6. **Une case de large** : tout s'empile, une case chacun, le nom en petit sous l'icône s'il le faut. Ni résumé ni contenu.

**Ce qui ne tient pas** reste enregistré et n'est pas dessiné. On garde dans cet ordre : icône, nom, premier bouton, résumé, contenu, valeur, autres boutons ; le Graphique et le Parcours gardent leur contenu avant leur résumé. Changer la taille ne perd donc aucun choix. Ce qui manque se dit partout où l'on règle la tuile :

- dans l'éditeur, une case cochée qui ne tient pas dit pourquoi (« Le résumé demande une tuile plus grande ») ; une case non cochée qui ne tiendrait pas est grisée, avec la même raison ;
- à l'IA, le résultat d'une écriture et le plan d'une page nomment ce qui n'est pas montré (`not_shown`).

`TileShow.lay` rend donc les parties posées et la liste de ce qui n'est pas tenu.

## Les exemples qui décident

| Tuile | Coché | Ce qu'on voit |
|---|---|---|
| Séance 2×1 | icône, nom, « lancer » | icône et son nom dessous ; bouton |
| Séance 2×1 | résumé, « lancer » | résumé ; bouton |
| Liste 4×1 | icône, nom, résumé, « ajouter » | une case chacun, comme aujourd'hui |
| Suivi 4×1 | icône, nom, résumé, « refaire », « modifier » | icône et son nom dessous ; résumé ; deux boutons |
| Notes 2×2 | icône, nom, résumé, « ajouter » | icône et nom ; dessous, résumé et bouton |
| Suivi 1×2 | icône, valeur, « ajouter » | icône et sa valeur dessous ; bouton |
| Fiches 2×1 | icône, nom, contenu | icône et nom ; le contenu dit qu'il demande une tuile plus grande |

## Les boutons

- **Un seul dessin** : `UI.GestureButton`, l'icône du geste sans texte. « Nouvelle note », « Écrire » et « Nouvelle fiche » deviennent un « + ».
- **Une seule couleur** : celle de l'outil, dans la tuile entière, les boutons du contenu compris (les raccourcis d'un Suivi) ; celle du thème sans couleur choisie. « Annuler » garde sa couleur d'alerte. Les cases à cocher d'une Liste ne changent pas.
- **Le résumé n'est plus que du texte.** `Summary` et `Glance` ne posent ni bouton ni interrupteur.

Par type :

| Type | Gestes | Ce qui change |
|---|---|---|
| Séance | lancer | sort du résumé ; « voir » pendant une séance, comme aujourd'hui |
| Liste, Notes, Journal, Fiches | ajouter | sort du résumé |
| Agenda, Questionnaire, Statistiques | les leurs | rien |
| Suivi | saisie libre, choisir, « + » et crayon du premier raccourci ; neufs : `repeat_last`, `edit_last` | `repeat_last` devient « arrêter » quand un chronomètre tourne, « ajouter » quand rien n'est noté ; `edit_last` est grisé quand rien n'est noté |
| Routine | `start` (si elle tourne seule), `chat` (si elle s'ouvre en conversation) | deux gestes au lieu d'un ; `start` devient « annuler » quand son exécution attend |
| Tâche | `start` | « voir » disparaît : toucher la tuile ouvre sa page |

**L'interrupteur** d'une Tâche et d'une routine est la première ligne de leur contenu, à la place des boutons, puis viennent les dernières exécutions quand il y a la place. Leur page ne change pas.

## L'éditeur

Des cases à cocher (icône, nom, valeur, résumé, contenu), puis une par bouton sous le titre « Boutons », puis « À côté » ou « Dessous », montré seulement avec une icône et un nom ou une valeur. Une case que le type n'a pas n'est pas montrée.

Au-dessus, **un dessin de la tuile** : ses cases à la taille choisie, chaque partie nommée là où `lay` la pose. Il n'y en a pas aujourd'hui dans la config d'une chose, et sans lui on ne voit pas que cocher un bouton rapetisse le nom.

## La migration

Schéma 139 → 140, un `TileShowAtV140` avec sa copie de l'ancienne pose, sur le modèle de `TileShowAtV136`. Elle passe sur les outils, variables, routines, Tâches et repères, les pièces de `tile_parts`, les copies de l'historique, les sauvegardes et les parties importées.

- **On coche ce que la tuile montrait à sa taille**, pas ce qui était enregistré : une Fiche 2×1 enregistrée « résumé et contenu » n'affichait que son icône et son nom ; tout garder ferait apparaître un résumé et rapetisser le nom.
- **On coche les boutons que le résumé montrait** : `start` pour une Séance et une Tâche, `add` pour une Liste, des Notes, un Journal, des Fiches, `repeat_last` pour un Suivi, avec `edit_last` si le nom ne rapetisse pas. Une routine reçoit `start` et `chat` selon son usage, sous la même condition pour le second. Pour une Tâche et une routine, les boutons du contenu comptent aussi.
- **Le geste `start` d'une routine qui invite** devient `chat`, dans ses pièces et dans celles des widgets Android. C'est le seul changement des widgets.

## Ce qui suit

- Le schéma et les textes de l'IA (`ai_prompt_chunks.xml` : `tile_show`, `look`, le plan d'une page, le guide de conception), les chaînes dans les deux langues, l'aide, la démo.
- `docs/TOOLS.md` (« Tiles »), `docs/BRICKS.md` (Gesture, Look), `docs/UI.md`.
- `TileForm` (le cadre « en icônes ») recalculé sur les parties posées : icônes et boutons seuls.

## Les tests

- Chaque combinaison à chaque taille, pour les offres réelles des types : aucune partie hors du cadre ni sur une autre, et tout ce qui est coché est posé ou nommé comme non tenu.
- Les exemples du tableau.
- La migration : chaque ancien choix à chaque taille, l'ancienne et la nouvelle pose montrant les mêmes choses, sauf les écarts nommés ici.
- Une sauvegarde d'avant se restaure ; une pièce de widget « discuter » joue toujours.

## L'ordre du travail

1. Le modèle, la pose et leurs tests.
2. La migration et ses tests.
3. Les boutons : les gestes neufs, les résumés en texte, la couleur, l'interrupteur.
4. L'éditeur et son dessin.
5. L'IA, les textes, la démo, les docs ; puis cette conception est élaguée.

## Non vérifié

- Si un résumé reste lisible sur une case dans chaque thème.
- Si une routine qui attend se voit assez vite sur le bouton « annuler ».
