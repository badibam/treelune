# Des questions à réviser

Conçu le 2026-12-18, rien n'est codé. Des questions corrigées par l'app (QRM, réponse courte, image à trous…), révisées par le Flashcards comme ses cartes. Le cas de départ : un étudiant en médecine, ses QRM, ses schémas d'anatomie, ses textes à trous ; l'outil sert à tout sujet (droit, langue, vin, échecs).

## Ce qui existe

- Le Flashcards (`docs/TOOLS.md`, « Flashcards ») : une source, sélection des lignes d'un autre outil ; des sens (`FlashcardsDeck.Direction`), chacun un recto et un verso qui sont des listes de champs de la source ; `group_by`, une ligne par valeur d'un champ ; FSRS (`Fsrs`) ; quatre notes données par l'utilisateur ; la vue `cards`.
- Les définitions de champs (`extra_fields`, `FieldType`), que les modules de communication de la conversation réutilisent déjà (`docs/AI.md`, « Communication modules ») : l'IA y déclare des champs à remplir.
- Les briques Filtre et Tri (`docs/BRICKS.md`).

## Décidé

### Où vivent les questions

- **Dans une Fiche, par un type de champ `Questions`**, à côté des champs de l'utilisateur (une discipline, un rang). Un type de champ, pas une brique : une question ne vit que dans des entrées ; elle deviendra une brique le jour où elle servira hors d'elles. Écartés : un outil Quiz qui garderait questions et réponses ensemble (deux sortes d'entrées dans un outil) ; un outil Banque (le sur-mesure sans gain sur une Fiche) ; la config (2 000 questions, une config de mégaoctets, filtres et lectures à refaire) ; un fichier JSON (hors des services, de l'historique, des filtres ; bon pour importer, pas pour une banque qui vit dans l'app) ; un champ Groupe générique (il faudrait des champs qui dépendent d'un autre).
- Le nom de la ligne reste obligatoire et unique : c'est le titre de la question.
- La source d'une question (la note de cours d'où l'IA l'a tirée) est un champ Référence de l'utilisateur, s'il le veut ; une routine retrouve par lui les questions d'une note pour les mettre à jour.

### Qui les écrit

- L'IA, dans la conversation ou par une routine, ou l'utilisateur dans l'interface : tout ce que l'une écrit, l'autre l'écrit aussi. **L'IA n'intervient jamais dans un outil** : pas de jugement d'une réponse par l'IA pendant une séance.
- Une question est jouable dès qu'elle est écrite, personne ne relisant 2 000 questions. « Signaler », pendant la séance, avec une note facultative : la question sort de la révision jusqu'à sa correction, la réponse donnée ne compte pas ; une ligne « Signalées » sur la page de l'outil, leur compte sur la tuile ; corrigée à la main ou par l'IA, qui lit la note.

### Une valeur `Questions`

Trois types, choisis pour chaque valeur, en tête de son formulaire ; jamais mêlés dans une valeur.

- **Questions** : un contexte facultatif (un texte, des médias) et des questions écrites, `+ question` pour en ajouter.
- **Texte à trous** : une liste de segments, certains des trous. Un trou porte sa réponse, un texte court et ses autres réponses acceptées. À l'écran, on sélectionne un mot et on touche « Cacher ». Écartés : des crochets dans le texte (une structure lue dans du texte, un « [sic] » devenant un trou), un passage désigné par son contenu (deux endroits pour une réponse).
- **Image à trous** : une image et ses zones cachées, un rectangle ou une ellipse en coordonnées relatives à l'image, chacune portant sa réponse en texte court ; dessinées au doigt, ou écrites par l'IA qui lit l'image. En séance, la zone demandée est mise en évidence, les autres restent cachées. Ainsi, une page de livre ou une diapositive devient des questions sans retouche, ce que des lettres posées à la main sur l'image ne permettent pas.

Chaque question, trou ou zone revient seul en révision, avec son contexte, sans les autres questions de la valeur. Pas d'étapes : voir « Écarté ».

### Une question écrite

- Un énoncé, des médias (image, son, vidéo) joints à tout texte, une explication générale, une explication par proposition, facultative.
- **Ce qu'on remplit est un champ de l'app** : sa définition (un Choix et ses options, un Nombre et sa précision) et la bonne réponse, une valeur de ce champ. Les formes : rien (on répond dans sa tête), texte libre, texte court, nombre, un choix, plusieurs choix, échelle, ordre, associations, zone d'image. Les noms d'examens n'en sont que des réglages : QRM et son barème (tout ou rien, ou selon le nombre d'erreurs : 1 ; 0,5 ; 0,2 ; 0), KFP (exactement N à cocher), menu long (une recherche au-delà de 15 propositions).
- **Ordre, Associations et Zone d'image** sont des types de champs de toute l'app (Questionnaire, modules de la conversation, entrées). Ordre : les éléments écrits dans l'ordre, mélangés en séance. Associations : des paires, la colonne de droite mélangée, des éléments en trop à droite pour ne pas trouver le dernier par élimination.

### La notation

- Selon la forme, c'est l'utilisateur ou l'app qui juge. Rien et texte libre : l'utilisateur, avec À revoir, Difficile, Moyen, Facile. Les autres : l'app ; faux ou juste en partie, À revoir ; juste, l'utilisateur choisit Difficile, Moyen ou Facile.
- « J'avais juste » après la correction d'un texte court ou d'un nombre (une faute de frappe, une marge dépassée de peu) ; pour un texte court, la réponse donnée peut s'ajouter aux réponses acceptées. Distinct de « Signaler », qui dit la question fausse.
- La correction montre chaque proposition (cochée juste, cochée fausse, oubliée) et son explication si elle en a une.

### Le Flashcards

- **Il lit soit des Recto-verso, soit un champ `Questions`**, d'une seule source. Recto-verso est le nouveau nom des sens, un recto et un verso qui sont des listes de champs, inchangés ; « Un sens après l'autre » reste pour eux. Écartés : deux outils de révision (deux séances, deux révisions espacées à maintenir) ; plusieurs sources dans un Flashcards (tout ce qui touche à la source deviendrait multiple), à rouvrir si deux révisions séparées gênent.
- **Les paquets** : des filtres nommés sur les champs de la source (« Cardio et Neuro, niveau A »), des lignes sous « Tout » avec leurs comptes. Un paquet ne contient rien, c'est un filtre sur la source ; une question dans deux paquets a un seul calendrier. Ils remplacent `group_by` : la migration donne un paquet par valeur du champ.
- **L'ordre des nouvelles** : la brique Tri, sur une ou plusieurs colonnes de la source, un seul ordre pour tout le Flashcards ; sans lui, l'ordre d'ajout. Les plafonds par jour restent ceux du Flashcards entier.
- **La séance** : un périmètre (Tout ou un paquet, « + Nouveau paquet » en créant un), une règle (à revoir, toutes, N au hasard), un chronomètre ou non, la correction après chaque question ou à la fin. Toucher un paquet sur la page lance « à revoir » dessus. Toute réponse compte pour la révision espacée, celle d'un examen blanc aussi : une question ratée samedi ne doit pas attendre trois semaines.
- Les notes deviennent Difficile, Moyen, Facile (« Bien » renommé), pour les Recto-verso aussi.
- **Les statistiques** passent par la vue `cards`, une ligne par question, trou ou zone, que lisent les lectures et les Graphiques. Pas d'écran de statistiques dans l'outil.

## Écarté

- **Les dossiers à étapes** (un cas clinique révélé étape par étape, sans retour en arrière) : propres à l'examen de médecine, que les plateformes payantes couvrent ; ils demandaient en révision le contexte des étapes passées, un dossier rejoué quand plusieurs de ses questions tombent le même jour, une question en montrant une autre d'un jour à l'autre. Contournement : une ligne par étape, le contexte recopié, ou le cas entier en une question « rien ».
- **Le TCS** (une hypothèse plus ou moins probable sur −2 … +2, notée selon la répartition des réponses d'experts) : sans usage hors de la médecine, et sans vrais experts l'IA inventerait la répartition.

## Plus tard

- Le calcul aux valeurs tirées au hasard (des variables dans l'énoncé, la bonne réponse en formule) : `FieldDraw` et les formules des champs calculés existent.
- L'import d'un paquet Anki (notes simples en Recto-verso, notes à trous, images masquées, médias, historique FSRS ; le HTML de ses champs) ; un CSV passe déjà par l'IA.
- Un ordre des nouvelles par paquet.
- Un échiquier dessiné depuis sa notation, que l'IA sait écrire quand elle ne sait pas fournir l'image.

## À vérifier dans le code

- Une sélection d'entrées, ses filtres et la vue `cards` devant un type de champ nouveau.
