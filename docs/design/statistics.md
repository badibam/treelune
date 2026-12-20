# L'outil Statistiques

Conception commencée le 2026-12-18, codée le 2026-12-20 (`docs/TOOLS.md`, « Statistics ») ; à élaguer après un passage sur le téléphone. Un nouveau type d'outil, une instance par sujet (« Humeur », « Courses ») : il lit ce que les autres outils gardent, apprend ce qui va avec quoi, et le vérifie par des expériences.

## Ce qui existe déjà

- Une variable calcule une valeur par des Lectures (une sélection d'entrées, un champ, une réduction, un regroupement par date ou par champ), une formule, et garde sa série jour par jour (la vue `series`).
- Un Graphique dessine des entrées et des variables sans rien calculer ; un Repère montre une valeur et sa couleur.
- Ce qu'aucune pièce ne sait faire : relier deux données, comparer deux groupes de jours avec la part du hasard, tirer au sort pour vérifier un effet. La médiane manque aussi aux réductions.

## Le but

Une boucle : découvrir ce qui va avec ce qui compte pour l'utilisateur, puis le vérifier par une expérience, un lien observé n'étant pas une cause.

## Décidé

- L'outil ne connaît aucun autre type d'outil : il lit par les briques du cœur (sélection d'entrées, champ, Lecture, série d'une variable, champ Référence suivi jusqu'aux champs de sa cible). Rien n'est deviné d'après le type de l'outil lu.
- L'IA n'intervient pas dans l'outil : une discussion ou une routine lit ce que l'outil montre (le nombre de valeurs d'une donnée, sa variation, sa tendance, sa fréquence) et conçoit les questions et les expériences.

### Les données suivies (la config)

Ajoutées à la main, comme les champs d'un outil ; une instance n'en suit que quelques-unes. Chacune :

- sa source : un champ d'un outil, ou une variable ;
- pour un pas de temps, sa réduction sur un pas (celles de la Lecture : somme, moyenne, la dernière…) ;
- pour un pas de temps, ce que vaut un pas sans valeur : zéro (rien n'a eu lieu), inconnu (pas noté), inchangé (la dernière valeur vaut encore, peut-être jusqu'à une limite), ou une valeur normale (seuls les écarts sont notés).

### La table

Recalculée à chaque lecture, jamais stockée. Une colonne par donnée ; une ligne, au choix de chaque question, parmi ce que ses données permettent :

- un pas de temps : jour (celui de l'app), semaine, mois ;
- une fenêtre ouverte par un moment, une entrée d'une donnée ou un tirage par occasion (chaque café, et ce qui suit), ses valeurs lues dans la fenêtre ; sa fin une durée (« 4 h après ») ou la fin d'un jour de l'app (la nuit qui suit un café de l'après-midi), deux Instants relatifs au moment. Relier un tirage par occasion à son résultat, c'est lire sa fenêtre : la condition de suivi y lit le champ de l'outil mesuré quand il l'a. La fenêtre peut aussi finir au moment au lieu d'y commencer : « avec ou sans café » se lit d'une ligne par note d'énergie, un café ou non dans les 4 h d'avant, les deux groupes venant de vraies notes. L'heure peut fausser la comparaison (une note de 9:00 est presque toujours sans café) : on ne garde alors que les notes d'une tranche d'heures. Écarté : des fenêtres témoins, inventées les jours sans café aux heures habituelles, souvent vides et demandant une règle à expliquer ;
- une entrée d'un outil, quand toutes les données sont ses champs ou ceux qu'atteignent ses Références ;
- une entrée visée par un champ Référence (une ligne par personne, par aliment, par paire de chaussures), ses valeurs résumant les entrées qui la visent et ses propres champs en plus. Chaque visée y compte une fois, quel que soit le nombre d'entrées qui la visent : l'écran le dit.

Elle est offerte aux autres pièces comme une vue de l'outil, que lisent un Graphique et l'IA.

Relevé dans le code le 2026-12-19 : `ReadingService` lit déjà un champ à plusieurs instants (`at`), sa période relative à chacun (« de 4 h avant à l'instant »), les entrées lues une seule fois quand aucun filtre ne tient de date relative ; l'assemblage en table reste à coder.

### Les entrées : les questions

Une entrée est une question posée à la table, d'une de trois sortes, selon le nombre de données qu'elle regarde :

- **Décrire**, une donnée : un résumé, sans part du hasard, rien n'étant comparé. Un nombre, une échelle, une durée : le nombre de valeurs et de lignes sans valeur, la moyenne, la médiane, la moitié centrale (entre quel et quel), le plus petit et le plus grand, un histogramme. Un oui/non, un choix : la part de chaque réponse.
- **Lien**, deux données : A ce qui varie, B ce qu'on regarde. Si A fait des groupes (oui/non, choix, un nombre coupé à un seuil, une période, un tirage), le résultat est la moyenne de B par groupe, l'écart, le nombre de lignes de chaque groupe ; si A et B sont des nombres, un nuage de points et une pente. Puis la part du hasard et la preuve. Sur des pas de temps, un décalage (A la veille). Comparer deux périodes est un Lien dont A est « avant / après une date » ; le profil (« le lundi est-il mon pire jour ? ») un Lien dont A est le jour de la semaine ; la tendance un Lien dont A est la date. Le jour de la semaine, le mois et la date sont proposés comme A sans être des données suivies (la brique Champ lit déjà la partie d'une date).
- **Découvrir**, une cible et les autres données de l'instance, jamais celles du reste de l'app : un Lien par donnée, au même pas et à la veille, en une ligne chacun, classés. Classés par leur force : chaque lien ramené à la variation habituelle de la cible (« cet écart vaut 0,7 fois sa variation »), dite en mots (forte, moyenne, faible), un écart de groupes et une pente devenant comparables. À côté, net ou pas net, la part du hasard corrigée pour le nombre de liens essayés. Classer par le hasard mettrait un lien faible sur beaucoup de jours devant un lien fort sur peu, quand « fort, pas net » est justement ce qui mérite une expérience. Une ligne s'ouvre en Lien, qu'on garde.

Une question est ouverte (recalculée à chaque ouverture, avec les nouveaux jours) ou figée à une date : son résultat est gardé tel quel, une donnée corrigée plus tard ne le change pas.

La page de l'instance, de haut en bas : l'expérience en cours et son tirage du jour (« Aujourd'hui : sport · tirage 12 sur 30 ») ; les questions gardées, chacune avec sa réponse en une ligne ; les données suivies, chacune avec son nom et sa moyenne (la part de chaque réponse pour un oui/non ou un choix), à toucher pour créer une question. Le premier jour, les données sont donc en haut. La tuile montre le tirage du jour s'il y a une expérience, sinon la réponse d'une question choisie.

Sur l'écran, une question se crée en partant d'une donnée : la toucher montre son résumé (Décrire) ; « avec… » et une autre donnée, le Lien ; « ce qui va avec », Découvrir ; depuis un Lien, « Vérifier par une expérience ». Chaque pas montre déjà un résultat. Le formulaire complet (sorte, données, unité de ligne, décalage) sert à modifier une question gardée, et c'est la forme que l'IA écrit.

L'écran d'un Lien, le même pour tous, fait de textes fixes et des noms et valeurs des données, sans phrase construite pour un cas. De haut en bas :

- le titre, « Humeur selon Sport » ;
- pour des groupes, un tableau, une ligne par groupe sous le nom de sa valeur (Oui, Non), sa moyenne et son nombre de lignes ; pour deux nombres, la pente ;
- « Écart : 0,8 » et un mot, « net » ou « pas net », au seuil de 5 % comme le verdict d'une expérience ; dessous, la part du hasard (« Un écart au moins aussi grand sort 2 fois sur 100 par hasard. ») ;
- l'écart est celui de la plus haute moyenne à la plus basse, pour deux groupes comme pour dix, le hasard calculé sur ce même écart ; le tableau dit entre quels groupes ;
- quand un contexte est choisi, son nom, l'écart à contexte égal et son propre mot ;
- le dessin, un point par ligne, en colonnes ou en nuage ;
- la preuve (observé, avant / après, tiré au sort), un texte fixe pour chacune, et « Vérifier par une expérience ».

Les listes (la page de l'instance, Découvrir) montrent le titre, l'écart et le mot. Écartés : « p = 0,02 », souvent lu de travers ; le mot seul, qui cache que 4,9 % et 5,1 % sont presque pareils.

**Dans Découvrir, « net » est plus exigeant** : à chaque décalage de la cible, l'app garde le plus fort de tous les liens essayés, et un lien n'est net que s'il bat ces plus forts-là. Le hasard a autant d'occasions que de liens. Un lien ouvert ou gardé depuis la liste garde ce mot et porte le texte fixe « Trouvé parmi 18 liens ». Simulé avec dix données (18 liens, le même jour et la veille) : sans aucun vrai lien, au moins un faux « net » dans 50 % des listes au seuil d'un lien seul, 4 % ainsi (98 jours) ; un vrai effet de 0,8 net dans 62 % des cas sur 98 jours (92 % au seuil d'un lien seul), un effet de 0,5 dans 86 % sur un an. Un vrai lien raté reste visible, la liste étant classée par force.

**Face au calendrier, l'app montre sans juger** : quand A est le jour de la semaine, le mois ou la date, le tableau (ou la pente) et le dessin, ni écart ni mot. Le décalage n'y convient pas (après 7 jours, les lundis retombent sur les lundis) ; un calcul propre à chacun serait autant de cas particuliers, ajoutables plus tard.

Le nuage d'un Lien porte sa droite, dont le calcul vit une seule fois dans le cœur, déjà codé (`core/fitting/Fit`), partagé avec la ligne d'ajustement du Graphique.

La preuve d'un Lien : observé, avant / après, ou tiré au sort.

La part du hasard d'une observation, quand les lignes se suivent dans le temps : l'app décale une série contre l'autre, de tous les décalages possibles, et compte combien donnent un écart au moins aussi grand ; chaque série garde ainsi ses propres rythmes, sans longueur écrite en dur. Sans ordre dans le temps (une ligne par personne), elle mélange les lignes.

**À contexte égal** : un Lien peut recevoir un contexte, un seul, n'importe quelle donnée qui fait des groupes (le jour de la semaine, les vacances, une semaine sur deux). L'app compare alors les samedis avec sport aux samedis sans, les mardis aux mardis : elle retire à chaque ligne la moyenne de son groupe, pour A et pour B, puis décale. Elle ne tient compte que de ce qui est noté ; pour le reste, une expérience.

Simulé sur 98 jours inventés, « net » affiché au seuil de 5 %, sans contexte puis avec le bon : le week-end seul joue, 21 % puis 4 % ; une semaine sur deux, 19 % puis 4 % ; les vacances, 32 % puis 4 % ; un vrai effet de 0,8 fois la variation, 95 % puis 93 % (à jour de semaine égal). Écartés : mélanger les jours un par un (66 % pour le week-end seul) ; des blocs d'une longueur déduite des données (Politis et White, 66 % aussi) ; des semaines entières (7 %, mais 66 % pour une semaine sur deux, et un rythme présumé en dur).

### L'expérience

Un Lien dont A est un tirage fait par l'app.

- Deux étiquettes écrites par l'utilisateur (« sport », « repos »), chacune avec une condition posée sur la ligne (la brique Condition, comme sur les valeurs d'un Repère) qui dit si le tirage a été suivi (« sport > 0 »).
- Une longueur en nombre de tirages, écrite à la création, pas en jours. L'app mélange alors une liste moitié-moitié (15 « sport », 15 « repos »), la garde, et en dévoile la ligne suivante à chaque fois qu'il en faut une : par jour, à l'heure choisie ; par occasion, au toucher de la tuile, juste avant ; par élément (la moitié des mots d'un lexique), toute la liste d'un coup au début. Écarté : un tirage à pile ou face chaque matin, qui donne environ une fois sur dix un groupe de 10 jours ou moins sur 30.
- Téléphone éteint à l'heure dite : la ligne est dévoilée au réveil, le même jour de l'app ; éteint tout le jour, rien n'est dévoilé, le jour ne compte pas et le lendemain prend la ligne suivante. La date de fin n'est donc pas fixe ; une expérience abandonnée se ferme sans verdict.
- Les tirages à venir sont cachés partout, à l'IA aussi (l'entrée lue, la vue « tirages »).
- Pendant l'expérience, l'écran montre l'avancement (le numéro du tirage, le tirage suivi), jamais un résultat.
- Un verdict, une seule fois, à la fin, au seuil de 5 % : l'app rejoue le tirage des milliers de fois sur les vraies valeurs et compte combien donnent un écart au moins aussi grand. Pas assez net : une nouvelle expérience, qui repart de zéro ; pas de prolongation.
- Chaque ligne compte dans le groupe tiré, même quand le tirage n'a pas été suivi ; le taux de suivi est montré, et l'app dit qu'il est bas.
- Les tirages sont gardés dans l'entrée de l'expérience, un fait fait une fois et relu tel quel ; une vue « tirages » de l'outil les donne à une variable.
- Le tirage prévient comme les autres outils : une notification (`notify`) et, en option, un événement (`emit_event`), qui porte l'entrée de l'expérience, l'étiquette tirée (texte) et le numéro du tirage (nombre). Une Tâche qui l'écoute agit selon l'étiquette par les conditions `when` de ses étapes.

### Dans le cœur : des valeurs aux événements émis par un outil

Aujourd'hui, un événement émis là où un outil prévient (`EventPoints`) porte au plus l'entrée concernée, quand un événement déclaré sait porter plusieurs valeurs nommées et typées (`EventValues`). Chaque endroit où un outil prévient déclare les valeurs qu'il fournit en plus de l'entrée ; l'événement choisi les déclare, du même type, vérifié à l'écriture de la config. Règle générale, dont d'autres outils peuvent se servir (l'heure prévue d'une invitation de Questionnaire).

### Les noms à l'écran

- L'outil : « Statistiques ».
- Les questions : « Résumé » (Décrire), « Lien », « Ce qui va avec » (Découvrir, qui promettrait une trouvaille), « Expérience ».
- L'unité de ligne : « Une ligne par : Jour, Semaine, Mois, Courses, Chaussures », un outil lu ou visé par une Référence portant son propre nom, sans mot général. Sous un outil visé : « Chaque entrée de « Chaussures » compte une fois, quel que soit le nombre d'entrées qui la désignent. »

## Hors de portée

- Plusieurs causes à la fois (régression multiple).
- Un verdict en cours d'expérience (les plans séquentiels).
- Une valeur de l'outil lue par une variable ou un Repère (un écart surveillé pousse à conclure trop tôt) ; la vue des lignes suffit.
