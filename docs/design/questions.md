# Des questions à réviser

Conçu le 2026-12-18, le modèle revu le 2026-12-19, codé le même jour (`docs/TOOLS.md`, « Study »), jamais vu sur un téléphone ; ce document s'élague une fois l'outil vu. Ce que le code fait autrement : le verso d'une question sans rien à remplir est sous `back`, pas sous `answer`, qui reste une valeur du champ ; l'état garde aussi `last_rating` et `reported`, tirés du journal à chaque écriture, un filtre ou un déclencheur ne sachant pas lire une liste ; une étape de Tâche donne le nom d'un raccourci (`shortcut`), pas une sélection de tuiles. Des questions corrigées par l'app (QRM, réponse courte, image à trous…) et des recto-verso, révisés par un seul type d'outil, le Flashcards élargi. Le cas de départ : un étudiant en médecine, ses QRM, ses schémas d'anatomie, ses textes à trous ; l'outil sert à tout sujet (droit, langue, vin, échecs).

## Ce qui existe

- Le Flashcards (`docs/TOOLS.md`, « Flashcards ») : une source, sélection des lignes d'un autre outil ; des sens (`FlashcardsDeck.Direction`), chacun un recto et un verso qui sont des listes de champs de la source ; `group_by`, une ligne par valeur d'un champ ; FSRS (`Fsrs`) ; quatre notes données par l'utilisateur ; la vue `cards`.
- Les définitions de champs (`extra_fields`, `FieldType`), que les modules de communication de la conversation réutilisent déjà (`docs/AI.md`, « Communication modules ») : l'IA y déclare des champs à remplir.
- Les briques Filtre et Tri (`docs/BRICKS.md`).
- Le Parcours : chaque étape est une entrée qui garde dans son `state` le journal de ses mouvements, et la vue `moves`, calculée à la lecture, en donne une ligne par mouvement (`PathStages`, `PathViews`).

## Décidé

### Un seul type d'outil, une seule sorte d'entrée

- **Le Flashcards s'élargit, il n'y a pas de second outil de révision.** Une entrée est une chose à réviser, avec dans son `state` le journal de ses réponses et son calendrier FSRS. Aujourd'hui une entrée est une révision : la migration regroupe les révisions d'une carte en une entrée.
- **Il s'appelle « Révision », « Study » en anglais**, son identifiant dans le code renommé de même (`flashcards` → `study`) par la migration ; « flashcards » reste dans sa phrase de présentation, pour qui cherche ce mot. Écartés : Flashcards, qui ne dit pas les QRM ; Quiz, qui ne dit pas le vocabulaire et se confond avec Questionnaire.
- **D'où vient le contenu se choisit pour l'instance, à sa création** ; en changer vide l'outil de ses cartes.
  - **Questions écrites ici** : l'entrée porte la question dans `data`, une structure que l'outil déclare, sans nouveau type de champ pour elle ; les champs de l'utilisateur (une discipline, un rang) sont dans `extra`, son nom est le titre de la question. Un recto-verso écrit ici est une question sans rien à remplir.
  - **Lignes d'un autre outil** : le Flashcards d'aujourd'hui, une source et ses sens. L'entrée ne garde que la référence à la ligne, le sens, le journal et le calendrier ; le contenu se lit dans la source, où il se corrige. L'app crée l'entrée à la première réponse (ou au premier « Signaler ») ; avant, la vue `cards` montre la ligne comme nouvelle.
- **Le journal garde trois choses par réponse** : la date, ce qui a été répondu s'il y avait quelque chose à remplir, la note. Le score d'une séance s'affiche à sa fin et n'est pas gardé ; une question laissée sans réponse n'écrit rien, son calendrier ne bouge pas.
- Les deux cas partagent la séance, les notes, les tuiles de filtre et les vues.
- **Les vues**, calculées depuis les journaux : `cards` (une ligne par chose qui revient en révision, celles jamais vues comprises) et une vue des réponses, une ligne par réponse.
- La source d'une question écrite ici (la note de cours d'où l'IA l'a tirée) est un champ Référence de l'utilisateur, s'il le veut ; une routine retrouve par lui les questions d'une note pour les mettre à jour.

### Qui les écrit

- L'IA, dans la conversation ou par une routine, ou l'utilisateur dans l'interface : tout ce que l'une écrit, l'autre l'écrit aussi. **L'IA n'intervient jamais dans un outil** : pas de jugement d'une réponse par l'IA pendant une séance.
- Une question est jouable dès qu'elle est écrite, personne ne relisant 2 000 questions. « Signaler », pendant la séance, avec une note facultative : la question sort de la révision jusqu'à sa correction, la réponse donnée ne compte pas ; une ligne « Signalées » sur la page de l'outil, leur compte sur la tuile ; corrigée à la main ou par l'IA, qui lit la note.

### Une entrée écrite ici

Trois types, choisis pour chaque entrée, en tête de son formulaire ; jamais mêlés dans une entrée.

- **Questions** : un contexte facultatif (un texte, des médias) et des questions écrites, `+ question` pour en ajouter.
- **Texte à trous** : une liste de segments, certains des trous. Un trou porte sa réponse, un texte court et ses autres réponses acceptées. À l'écran, on sélectionne un mot et on touche « Cacher ». Écartés : des crochets dans le texte (une structure lue dans du texte, un « [sic] » devenant un trou), un passage désigné par son contenu (deux endroits pour une réponse).
- **Image à trous** : une image et ses zones cachées, un rectangle ou une ellipse en coordonnées relatives à l'image, chacune portant sa réponse en texte court ; dessinées au doigt, ou écrites par l'IA qui lit l'image. L'entrée ne dit pas quelle zone est demandée : l'app tire une carte par zone, et la carte la nomme. Ainsi, une page de livre ou une diapositive devient des questions sans retouche, ce que des lettres posées à la main sur l'image ne permettent pas.

**Les autres trous** (`others`, pour l'image comme pour le texte) : cachés ou montrés pendant qu'on en demande un, un seul réglage par entrée ; par défaut cachés pour une image (lire « ventricule droit » donne presque « ventricule gauche »), montrés pour un texte. Une légende qui ne trahit rien n'est pas déclarée comme zone et reste visible. Écartés : une liste de zones à cacher sur chaque zone (15 légendes, 15 listes), des cartes écrites par l'auteur (deux listes à tenir d'accord), une entrée par question (l'image et les zones recopiées).

Chaque question, trou ou zone revient seul en révision, avec son contexte, sans les autres questions de l'entrée : chacun a un identifiant fixe, posé par l'app à sa création, que nomme chaque réponse du journal, et son propre calendrier. Pas d'étapes : voir « Écarté ».

### Une question écrite

- Un énoncé, des médias (image, son, vidéo) joints à tout texte, une explication générale, une explication par proposition, facultative.
- **Ce qu'on remplit est un champ de l'app** : sa définition (un Choix et ses options, un Nombre et sa précision) et la bonne réponse, une valeur de ce champ. Les formes : rien (on répond dans sa tête), texte libre, texte court, nombre, un choix, plusieurs choix, échelle, ordre, associations, zone d'image. Les noms d'examens n'en sont que des réglages : QRM et son barème (tout ou rien, ou selon le nombre d'erreurs : 1 ; 0,5 ; 0,2 ; 0), KFP (exactement N à cocher), menu long (une recherche au-delà de 15 propositions).
- **Ordre** est le Choix ordonné qui existe (`ordered`), pas un nouveau type : la bonne réponse est la liste des options dans le bon ordre. Révision donne au composant de saisie une copie des options mélangée, jamais déjà dans le bon ordre (le champ n'enregistre une valeur qu'au premier déplacement) ; le composant affiche la liste qu'il reçoit, son code ne change pas.
- **Associations** est une forme de question de Révision, pas un type de champ : l'entrée écrit les paires (`pairs`) et les éléments en trop à droite (`extra_right`, pour ne pas trouver le dernier par élimination) ; l'écran montre un Choix ordinaire par élément de gauche, tous avec les mêmes options mélangées. Hors de Révision, plusieurs champs Choix font la même chose.
- **Zone d'image** est le seul nouveau type de champ de toute l'app (Questionnaire, modules de la conversation, entrées) : voir « Des zones sur une image ».

### Des zones sur une image

- **Un composant du core**, « image à zones » : il reçoit l'image, les zones et l'aspect de chacune (invisible, contour, cache, en valeur, juste, faux), pose les zones sur l'image avec `UI.Drawing` et dit laquelle est touchée. Il ne sait rien des questions. Dessiner les zones au doigt passe par lui aussi.
- **Révision ne décide que de l'aspect**, calculé à l'affichage, jamais enregistré : la zone demandée en valeur, les autres selon `others` ; à la correction, la zone demandée découverte, en vert ou en rouge.
- **Le champ Zone d'image** : sa config porte l'image, les zones nommées et `show_zones` ; sa valeur est la zone touchée, qui se filtre et se compte comme une option de Choix. Le composant de saisie ne dépend pas de l'écran où il est : `show_zones` vrai (« où as-tu mal ? »), un contour, et toucher à côté ne fait rien ; faux (« touche le ventricule gauche »), rien n'est dessiné, et toucher à côté vaut « hors zone ». La correction, en vert et rouge, est dessinée par Révision. Écarté : le point touché comme valeur, deux touchers au genou donnant deux valeurs.

### La notation

- Selon la forme, c'est l'utilisateur ou l'app qui juge. Rien et texte libre : l'utilisateur, avec À revoir, Difficile, Moyen, Facile. Les autres : l'app ; faux ou juste en partie, À revoir ; juste, l'utilisateur choisit Difficile, Moyen ou Facile.
- « J'avais juste » après la correction d'un texte court ou d'un nombre (une faute de frappe, une marge dépassée de peu) ; pour un texte court, la réponse donnée peut s'ajouter aux réponses acceptées. Distinct de « Signaler », qui dit la question fausse.
- La correction montre chaque proposition (cochée juste, cochée fausse, oubliée) et son explication si elle en a une.

### Le Flashcards

- **Les sens** d'une instance qui lit un autre outil s'appellent Recto-verso, un recto et un verso qui sont des listes de champs, inchangés ; « Un sens après l'autre » reste pour eux. Sur la page, les sens forment une série de tuiles comme les autres, dès qu'il y en a deux, qu'un raccourci garde aussi (`directions`) ; la fenêtre qui demandait le sens au lancement disparaît. Les questions écrites ici n'ont pas de sens : un recto-verso voulu dans les deux s'écrit en deux questions de la même entrée.
- **Les tuiles de filtre** : la config porte une liste de champs (`filter_fields`), ceux de l'utilisateur ou de la source, à la place de `group_by`. La page montre une série de tuiles par champ, une par valeur présente, chacune avec son compte ; une valeur nouvelle apparaît seule. Dans une série, les choix s'ajoutent (Cardio ou Neuro) ; entre les séries, ils se croisent (et rang A). Rien de choisi, tout est pris ; la page s'ouvre toujours ainsi. Le nombre d'une tuile dit ce que la toucher donnerait (`+5`, ou le total qui resterait), calculé sur la sélection entière, le plafond de nouvelles par jour valant pour tout l'outil. « Réviser N cartes » lance la séance.
- **Les champs qui s'y prêtent** : Choix, Oui/non, Échelle, Texte court ; une date ou un nombre libre donnerait une tuile par valeur.
- **Les raccourcis** : une sélection de tuiles gardée sous un nom (`shortcuts`, dans la config, que l'IA écrit aussi : `{ "name": "Partiel de janvier", "values": { "extra.matiere": ["cardio", "neuro"], "extra.rang": ["A"] } }`), en haut de la page avec son compte. « Garder comme raccourci » le crée, un appui long le supprime, le toucher lance la séance tout de suite. Il garde la sélection, pas les questions : une question ajoutée y entre d'elle-même.
- **L'ordre des nouvelles** : la brique Tri, sur un ou plusieurs champs de l'utilisateur ou de la source, un seul ordre pour tout le Flashcards ; sans lui, l'ordre d'ajout. Les plafonds par jour restent ceux du Flashcards entier.
- **La séance** : un périmètre (les tuiles choisies, ou un raccourci), une règle (à revoir, toutes, N au hasard), un chronomètre ou non, la correction après chaque question ou à la fin. Un raccourci lance « à revoir » sur sa sélection. Toute réponse compte pour la révision espacée, celle d'un examen blanc aussi : une question ratée samedi ne doit pas attendre trois semaines.
- Les notes deviennent Difficile, Moyen, Facile (« Bien » renommé), pour les Recto-verso aussi.
- **Les statistiques** passent par les vues, que lisent les lectures et les Graphiques. Pas d'écran de statistiques dans l'outil.

## La structure enregistrée

La config de l'instance porte `content` : `written` (questions écrites ici) ou `lines` (lignes d'un autre outil). Toutes les entrées ont le même `state`.

### Les questions écrites

`data.type` est le type de l'entrée ; chaque question, trou ou zone a un `id`.

```json
{
  "type": "questions",
  "context": { "text": "Homme de 68 ans, essoufflé à l'effort…", "media": ["<fichier>"] },
  "questions": [
    {
      "id": "q1",
      "text": "Quels signes évoquent une insuffisance cardiaque droite ?",
      "media": [],
      "field": { "type": "CHOICE", "config": { "multiple": true, "options": [
        { "value": "a", "label": "Œdèmes des chevilles" }, { "value": "b", "label": "Orthopnée" },
        { "value": "c", "label": "Crépitants" }, { "value": "d", "label": "Turgescence jugulaire" } ] } },
      "answer": ["a", "d"],
      "scoring": "by_errors",
      "option_notes": [ { "option": "c", "explanation": "Un signe gauche.", "media": [] } ],
      "explanation": { "text": "Le sang s'accumule en amont du cœur droit.", "media": [] }
    }
  ]
}
```

La forme d'une question se lit dans ce qu'elle porte :

| Forme | Ce qui est écrit |
|---|---|
| Rien (le recto-verso écrit ici) | pas de `field` ; `answer` : un texte et des médias, montrés au verso |
| Texte libre | `field` TEXT sans limite ; `answer` : la réponse modèle, l'utilisateur juge |
| Texte court | `field` TEXT SHORT ; `answer`, et `accepted`, les autres réponses acceptées |
| Nombre | `field` NUMERIC ; `answer`, et `tolerance`, l'écart accepté |
| Échelle | `field` SCALE ; `answer` |
| Un ou plusieurs choix | `field` CHOICE ; `answer` ; `scoring` (`all_or_nothing` ou `by_errors`) ; `pick`, le nombre exact à cocher (KFP) |
| Ordre | `field` CHOICE `ordered` ; `answer`, toutes les options dans le bon ordre |
| Associations | pas de `field` ; `pairs` et `extra_right` |
| Zone d'image | `field` IMAGE_ZONE ; `answer`, une zone |

```json
{
  "type": "text_holes",
  "segments": [ { "text": "Le " }, { "id": "h1", "answer": "ventricule gauche", "accepted": ["VG"] }, { "text": " pompe le sang vers l'" }, { "id": "h2", "answer": "aorte" } ],
  "others": "shown"
}
```

```json
{
  "type": "image_holes",
  "image": ["<fichier>"],
  "zones": [ { "id": "z1", "shape": "rectangle", "x": 0.12, "y": 0.30, "width": 0.20, "height": 0.05, "answer": "ventricule gauche", "accepted": ["VG"] } ],
  "others": "hidden"
}
```

### Les lignes d'un autre outil

`data` garde les deux clés d'aujourd'hui, une entrée par ligne et par sens :

```json
{ "source_entry": { "kind": "ENTRY", "id": "<ligne>" }, "direction": "d_it" }
```

### Le journal

```json
{
  "reviews": [
    { "item": "q1", "at": 1797588720000, "answer": ["a", "c"], "rating": "AGAIN", "stability": 1.2, "difficulty": 6.4, "due": 1797675120000, "fsrs_version": "fsrs-6" }
  ],
  "reports": [ { "item": "q1", "at": 1797588800000, "note": "La proposition b est discutable." } ]
}
```

- `item` nomme la question, le trou ou la zone ; absent pour une ligne d'un autre outil, dont l'entrée n'a qu'une carte. `answer` est absent quand il n'y avait rien à remplir.
- **Le calendrier d'une carte est l'état FSRS de sa dernière réponse**, écrit avec elle, comme il l'est aujourd'hui sur chaque révision : aucun calendrier ni compte à part, qui pourrait s'écarter du journal. Annuler la dernière réponse la retire, et le calendrier d'avant revient.
- Une question retirée d'une entrée emporte ses réponses ; un texte corrigé les garde, l'`id` ne changeant pas.
- Vue `reviews` : une ligne par réponse, `timestamp` son instant, et sous `data` l'entrée, `source_entry`, `direction`, `item`, `answer`, `rating`, `stability`, `difficulty`, `due`.

## La migration

### La même carte, avant et après

Le mot « cane », de l'italien vers le français, révisé deux fois. Avant, deux entrées :

```json
{ "id": "r1", "timestamp": 1797000000000, "data": { "source_entry": { "kind": "ENTRY", "id": "cane" }, "direction": "d_it", "rating": "AGAIN" }, "state": { "stability": 0.21, "difficulty": 6.41, "due": 1797086400000, "fsrs_version": "fsrs-6" } }
{ "id": "r2", "timestamp": 1797090000000, "data": { "source_entry": { "kind": "ENTRY", "id": "cane" }, "direction": "d_it", "rating": "GOOD" }, "state": { "stability": 0.9, "difficulty": 6.4, "due": 1797176400000, "fsrs_version": "fsrs-6" } }
```

Après, une seule, qui garde l'identifiant de la première :

```json
{
  "id": "r1",
  "timestamp": null,
  "data": { "source_entry": { "kind": "ENTRY", "id": "cane" }, "direction": "d_it" },
  "state": { "reviews": [
    { "at": 1797000000000, "rating": "AGAIN", "stability": 0.21, "difficulty": 6.41, "due": 1797086400000, "fsrs_version": "fsrs-6" },
    { "at": 1797090000000, "rating": "GOOD", "stability": 0.9, "difficulty": 6.4, "due": 1797176400000, "fsrs_version": "fsrs-6" }
  ] }
}
```

Les valeurs sont recopiées, jamais recalculées par FSRS. Les nombres de l'exemple sont inventés.

### Ce qu'elle fait

1. **Les entrées** : regroupées par `source_entry` et `direction`, dans l'ordre de l'instant puis de la création, l'ordre d'aujourd'hui (`FlashcardsJournal.ends`). Les cartes dont la ligne a disparu de la source sont gardées.
2. **Le type** : `flashcards` devient `study` dans `tool_instances` et `tool_data` ; la config reçoit `content: "lines"`.
3. **`group_by: X` devient `filter_fields: [X]`**, rien n'est perdu.
4. **Ce qui lit les révisions ailleurs** (graphiques, variables, conditions, repères) : une sélection des entrées du Flashcards reçoit `"view": "reviews"`, ses champs `state.*` devenant `data.*` ; la vue `cards` garde `data.groups`, les valeurs des champs de filtre en un texte.
5. **Les déclencheurs** « une révision est créée » : une réponse modifie désormais une entrée existante, sauf la première. Le déclencheur écoute les créations et les modifications, `only_entering` faux ; ses filtres sur la note lisent la dernière réponse.
6. **L'historique des écritures** : ses copies sont prises ligne par ligne, et ne peuvent pas être regroupées. Les étapes qui touchent une révision sont supprimées : elles ne s'annulent plus après la mise à jour. Les copies des configs sont réécrites.

La même transformation sert à la base, à l'import d'une sauvegarde et à celui d'une partie.

### Ce qui la garde

- Avant d'écrire, elle compare pour chaque outil : autant de réponses dans les journaux que d'entrées avant, et pour chaque carte la même première date, la même dernière note et la même échéance. Un écart arrête la migration, et la base reste comme elle était. Une révision illisible l'arrête aussi ; un Flashcards qui en contient une ne s'ouvre déjà pas aujourd'hui (`FlashcardsJournal` la refuse).
- Un test sur la démo d'une ancienne sauvegarde (`demo_v82.json`), et un passage sur une copie d'une vraie sauvegarde avant la version publiée.

## Écarté

- **Les paquets**, des filtres nommés écrits dans la config (2026-12-19) : 30 matières demandaient 30 paquets, et une matière nouvelle n'apparaissait pas seule.
- **Construire en deux temps**, l'image à trous, l'ordre, les associations et la zone d'image après le reste (2026-12-19) : tout se fait dès le départ.
- **Garder les points et la séance de chaque réponse**, avec une vue `sessions` (2026-12-19) : trop compliqué pour la seule liste des examens passés et de leurs scores. Ajoutable ensuite, sans les examens d'avant.
- **Un type de champ `Questions` dans une Fiche**, que le Flashcards lirait (2026-12-19) : deux outils à créer et à relier pour des questions qui n'existent que pour être révisées, et un type de champ de toute l'app pour un seul usage.
- **Un outil Quiz à côté du Flashcards** : deux séances et deux révisions espacées à maintenir.
- **Questions écrites ici et lignes d'un autre outil dans une même instance**, ou plusieurs sources : les tuiles de filtre et l'ordre des nouvelles porteraient sur des champs différents selon l'endroit. Ce qu'on perd : une séance, un plafond par jour et un score communs. Ajoutable ensuite, les entrées ayant la même forme.
- **Les questions dans la config** (2 000 questions, une config de mégaoctets, filtres et lectures à refaire) ou dans un fichier JSON (hors des services, de l'historique, des filtres ; bon pour importer).
- **Les dossiers à étapes** (un cas clinique révélé étape par étape, sans retour en arrière) : propres à l'examen de médecine, que les plateformes payantes couvrent ; ils demandaient en révision le contexte des étapes passées, un dossier rejoué quand plusieurs de ses questions tombent le même jour, une question en montrant une autre d'un jour à l'autre. Contournement : une entrée par étape, le contexte recopié, ou le cas entier en une question « rien ».
- **Le TCS** (une hypothèse plus ou moins probable sur −2 … +2, notée selon la répartition des réponses d'experts) : sans usage hors de la médecine, et sans vrais experts l'IA inventerait la répartition.

## Plus tard

- Le calcul aux valeurs tirées au hasard (des variables dans l'énoncé, la bonne réponse en formule) : `FieldDraw` et les formules des champs calculés existent.
- L'import d'un paquet Anki (notes simples en Recto-verso, notes à trous, images masquées, médias, historique FSRS ; le HTML de ses champs) ; un CSV passe déjà par l'IA.
- Un ordre des nouvelles par raccourci.
- Un échiquier dessiné depuis sa notation, que l'IA sait écrire quand elle ne sait pas fournir l'image.

## À régler dans le code

- Les médias d'une question : `OwnedFiles.entrySlots` ne cherche les fichiers d'une entrée que dans ses champs Fichier, il doit descendre dans la structure des questions, comme `configSlots` le fait dans une config.
- L'historique des écritures copie la ligne entière avant et après chaque réponse : environ 18 Mo sur 30 jours à 100 réponses par jour et 3 Ko par entrée (calculé, pas mesuré), le plafond étant de 500 Mo.
- Annuler la correction d'une question serait refusé si elle a reçu une réponse depuis, sa ligne ayant changé : le journal et le calendrier sont à tenir hors de cette vérification.
- Le temps de lecture des vues, qui ouvrent le journal de chaque entrée, à mesurer sur 2 000 questions.
- Un cache vraiment opaque dans chaque thème, et `UI.Drawing` posé par-dessus une image, qu'il ne sait pas dessiner lui-même.
- Un champ fixe de `data` n'a aujourd'hui que les types de champs pour se décrire ; seul un champ de `state` peut porter un schéma à lui (`StateField.schema`). La question est à déclarer avec les nœuds de réglages des configs (`SettingNode`), qui donnent le formulaire, le schéma que lit l'IA et la vérification.
- `takesUserFields()` ne reçoit pas la config : les champs de l'utilisateur dépendent ici de `content`.
- L'opération `due` prend une sélection de tuiles (`values`) à la place de `group` : les étapes de Tâche qui donnent un groupe sont à convertir.
