# Des questions à réviser

Conçu le 2026-12-18, le modèle revu le 2026-12-19, rien n'est codé. Des questions corrigées par l'app (QRM, réponse courte, image à trous…) et des recto-verso, révisés par un seul type d'outil, le Flashcards élargi. Le cas de départ : un étudiant en médecine, ses QRM, ses schémas d'anatomie, ses textes à trous ; l'outil sert à tout sujet (droit, langue, vin, échecs).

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
- Les deux cas partagent la séance, les notes, les paquets et les vues.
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

- **Les sens** d'une instance qui lit un autre outil s'appellent Recto-verso, un recto et un verso qui sont des listes de champs, inchangés ; « Un sens après l'autre » reste pour eux.
- **Les paquets** : des filtres nommés sur les champs de l'utilisateur, ou sur ceux de la source (« Cardio et Neuro, niveau A »), des lignes sous « Tout » avec leurs comptes. Un paquet ne contient rien, c'est un filtre ; une question dans deux paquets a un seul calendrier. Ils remplacent `group_by` : la migration donne un paquet par valeur du champ.
- **L'ordre des nouvelles** : la brique Tri, sur un ou plusieurs de ces mêmes champs, un seul ordre pour tout le Flashcards ; sans lui, l'ordre d'ajout. Les plafonds par jour restent ceux du Flashcards entier.
- **La séance** : un périmètre (Tout ou un paquet, « + Nouveau paquet » en créant un), une règle (à revoir, toutes, N au hasard), un chronomètre ou non, la correction après chaque question ou à la fin. Toucher un paquet sur la page lance « à revoir » dessus. Toute réponse compte pour la révision espacée, celle d'un examen blanc aussi : une question ratée samedi ne doit pas attendre trois semaines.
- Les notes deviennent Difficile, Moyen, Facile (« Bien » renommé), pour les Recto-verso aussi.
- **Les statistiques** passent par les vues, que lisent les lectures et les Graphiques. Pas d'écran de statistiques dans l'outil.

## Écarté

- **Construire en deux temps**, l'image à trous, l'ordre, les associations et la zone d'image après le reste (2026-12-19) : tout se fait dès le départ.
- **Garder les points et la séance de chaque réponse**, avec une vue `sessions` (2026-12-19) : trop compliqué pour la seule liste des examens passés et de leurs scores. Ajoutable ensuite, sans les examens d'avant.
- **Un type de champ `Questions` dans une Fiche**, que le Flashcards lirait (2026-12-19) : deux outils à créer et à relier pour des questions qui n'existent que pour être révisées, et un type de champ de toute l'app pour un seul usage.
- **Un outil Quiz à côté du Flashcards** : deux séances et deux révisions espacées à maintenir.
- **Questions écrites ici et lignes d'un autre outil dans une même instance**, ou plusieurs sources : un paquet et l'ordre des nouvelles porteraient sur des champs différents selon l'endroit. Ce qu'on perd : une séance, un plafond par jour et un score communs. Ajoutable ensuite, les entrées ayant la même forme.
- **Les questions dans la config** (2 000 questions, une config de mégaoctets, filtres et lectures à refaire) ou dans un fichier JSON (hors des services, de l'historique, des filtres ; bon pour importer).
- **Les dossiers à étapes** (un cas clinique révélé étape par étape, sans retour en arrière) : propres à l'examen de médecine, que les plateformes payantes couvrent ; ils demandaient en révision le contexte des étapes passées, un dossier rejoué quand plusieurs de ses questions tombent le même jour, une question en montrant une autre d'un jour à l'autre. Contournement : une entrée par étape, le contexte recopié, ou le cas entier en une question « rien ».
- **Le TCS** (une hypothèse plus ou moins probable sur −2 … +2, notée selon la répartition des réponses d'experts) : sans usage hors de la médecine, et sans vrais experts l'IA inventerait la répartition.

## Plus tard

- Le calcul aux valeurs tirées au hasard (des variables dans l'énoncé, la bonne réponse en formule) : `FieldDraw` et les formules des champs calculés existent.
- L'import d'un paquet Anki (notes simples en Recto-verso, notes à trous, images masquées, médias, historique FSRS ; le HTML de ses champs) ; un CSV passe déjà par l'IA.
- Un ordre des nouvelles par paquet.
- Un échiquier dessiné depuis sa notation, que l'IA sait écrire quand elle ne sait pas fournir l'image.

## À régler dans le code

- Les médias d'une question : `OwnedFiles.entrySlots` ne cherche les fichiers d'une entrée que dans ses champs Fichier, il doit descendre dans la structure des questions, comme `configSlots` le fait dans une config.
- L'historique des écritures copie la ligne entière avant et après chaque réponse : environ 18 Mo sur 30 jours à 100 réponses par jour et 3 Ko par entrée (calculé, pas mesuré), le plafond étant de 500 Mo.
- Annuler la correction d'une question serait refusé si elle a reçu une réponse depuis, sa ligne ayant changé : le journal et le calendrier sont à tenir hors de cette vérification.
- Le temps de lecture des vues, qui ouvrent le journal de chaque entrée, à mesurer sur 2 000 questions.
- Un cache vraiment opaque dans chaque thème, et `UI.Drawing` posé par-dessus une image, qu'il ne sait pas dessiner lui-même.
