# Le flux du Parcours

Conçu avec l'utilisateur le 2026-11-30, depuis ses dix retours sur l'écran du Parcours (`docs/design/phone-inbox-2026-11-30.md`, point 11) ; codé le même jour, rien vu sur le téléphone. Les numéros entre parenthèses sont ceux de la discussion. Le moteur (états, règles, effets, rejeu) reste celui de `docs/design/progression.md`, dont ce document renverse ce qui est dit à « Ce qui est renversé ».

## Les mots

- « Brique » à l'écran, « brick » en anglais (décidé le 2026-11-30), à la place d'« étape », qui sous-entend le temps ; `stage` reste dans le code.
- « L'ensemble » pour la racine dans ce document. Sa sorte a un nom que l'utilisateur choisit (« Cycle »), proposé « Passage » dans un outil neuf (10), qui sert dans « + Cycle » : jamais d'article à accorder.
- Les textes suivent `docs/WRITING.md` : une chose n'agit jamais à la place de quelqu'un.

## Les passages

- Un Parcours contient des passages, chacun avec son nom, son plan et son statut : en préparation, en cours, à valider, terminé. Le premier se crée comme les autres.
- Un passage se crée par la fenêtre « + Cycle » : son nom, son plan de départ, vide ou copie d'un autre passage, quel que soit son statut (16). Les mouvements et les champs « à remplir » ne se copient jamais.
- Un seul passage en cours ; plusieurs en préparation, ordonnés par l'utilisateur (la position de leur racine). Un passage à valider ne bloque rien (7, décidé le 2026-11-25) : plusieurs peuvent attendre, le suivant s'ouvre à son heure.
- `start` refuse tant qu'un passage est en cours, pour l'écran, l'IA et les Tâches ; à l'écran, « Démarrer » est grisé et un texte visible dit « Termine d'abord : Les bases ». Aujourd'hui `start` ferme le dernier passage ouvert, même à valider : un défaut.
- Opérations : `prepare` (un nom, un passage à copier ou aucun) rend le passage, `start` (ce passage) le lance.
- Ouverture automatique (9) : « Le suivant est » une copie du précédent, vide, ou le prochain préparé ; dans ce dernier cas, sans passage préparé, rien ne s'ouvre et l'utilisateur en est prévenu.
- « Arrêter » ferme, la confirmation disant ce qui est figé (14) : « Terminer “Les bases” ? État actuel : Réussie ». La validation sert quand la fin arrive seule. Bandeau et notification (12) : « “Les bases” à valider. État actuel : Réussie », à la place de « pour le moment ».
- Le plan d'un passage en cours se modifie (6). Un passage préparé ou terminé se supprime, avec confirmation (8) ; un passage en cours s'arrête d'abord.
- Le statut est une colonne des vues `stages` et `moves`, à la place de `closed` (3), les sélections stockées qui lisent `closed` migrées. Une brique préparée a un statut et pas encore d'état (4). Les entrées brutes ne changent pas (5).

## Les écrans

- A. La page : l'en-tête de l'outil ; une boîte « Cycle - Les bases », dessinée par le moteur du schéma, hors du schéma, absente de la tuile (2, 13), son statut puis son état s'il y en a un sur sa seconde ligne (12), touchable comme une brique ; à côté, un bouton de liste (11) ; le schéma ; les boutons selon le statut : Plan et Démarrer, Plan et Arrêter, Plan et Valider, aucun une fois terminé ; « + Cycle » sans passage.
- B. La fenêtre des passages (1) : En cours, À valider, En préparation (à glisser), Terminés, « + Cycle ». Une corbeille sur chaque ligne préparée ou terminée (15).
- C. La fenêtre « + Cycle », qui se ferme sur D.
- D. Le mode Plan, la page A avec une liste à la place du schéma : « Modifier : Les bases » (le nom, les champs de l'ensemble), les briques à replier et à glisser, « + Mois » dans chaque groupe, « Terminé » qui ramène à A. Comme le mode Ranger de l'accueil ; pas d'onglets.
- E. La fenêtre d'une brique, en touchant une boîte de A (maquette : `tmp/path-window-mockup.html`, hors de git) : nom, champs du plan et champs déjà remplis en lecture, les vides absents ; les états ; « Compléter », qui change les champs « à remplir » en saisie, absent sans eux ; « Détails », un accordéon : l'historique et les liens.
- F. L'édition d'une brique, en touchant une ligne de D : nom, champs du plan, liens, déplacer, supprimer. « + Lien » (31) : le type, le sens (depuis, vers), la brique, celles qui boucleraient grisées avec leur raison. Lus dans les deux sens, en F et dans « Détails » (32) : « Requis, depuis : Étincelle », « Requis, vers : Pluie de feu », touchables. Un lien reste stocké où il arrive ; enregistrer écrit les deux briques en une étape de l'historique (33).
- G. La config, en pages (34) : L'ensemble, Sortes de briques, Types de lien, Passages. L'ensemble reste stocké comme une sorte. Une sorte (35) : nom, icône, « contient », états, champs ; sous « Avancé », marques, effets, repère, disposition. Un état (36) : nom, couleur, « se note à la main » ou sa règle ; sous « Avancé », « s'inscrit une fois », « peut se noter si », ferme le passage, prévenir, émettre. Pas d'icône par état (37). Un outil neuf (38) : l'ensemble « Passage », sans état, contient une sorte « Brique », un état « Fait » à noter.
- H. La tuile : le titre de l'outil et le schéma. En 4×1, le schéma à droite du titre, comme l'outil Schéma ; en largeur 4 plus haute, « Les bases · En cours » à droite du titre, le schéma dessous ; en largeur 2, rien de plus que le titre (39). Sans passage en cours : le prochain préparé, sinon le dernier terminé (40).

## Les états d'une brique

- Une seule liste, dans l'ordre de la config, qui est la priorité. Deux signes qui ne se mélangent pas : le rond est ce qu'on note (présent si l'état se note, rempli s'il est noté, en pointillé s'il est refusé, absent s'il se calcule) ; le cadre et « actuel » sont l'état où est la brique. L'étiquette de chaque état garde toujours sa couleur, pleine ou en contour. Rien ne dépend de la couleur seule.
- Un rond rempli au plus, le dernier mouvement seul comptant ; un état noté peut ne pas être l'actuel, un état placé avant passant devant. Rien n'est grisé pour cela : interdire est le choix de chaque parcours, par « Peut se noter si ».
- Toucher un rond vide note. Un rond rempli propose « Annuler », qui dit à quel état on revient, ou « Noter à nouveau » (un vaccin renouvelé). Noté par un effet : « auto », sans annulation là.
- « Revenir à » et `back_label` disparaissent.
- Une sorte peut n'avoir aucun état : sa brique range les autres et ne montre rien.

### Séparer l'état et la note (décidé le 2026-11-30, à coder)

Renverse « une seule liste, deux signes » ci-dessus, le rond compris : la liste montrait deux lignes marquées, donc deux états à la fois.

- Un seul état noté par brique, le dernier : ce qui peut être vrai en même temps est un champ oui/non, pas un second état.
- La note est un fait daté, l'état est ce que l'app en conclut. La fenêtre les sépare : en haut l'état, seul, dit noté ou calculé ; la dernière note sur sa propre ligne quand elle n'est pas l'état ; puis « Noter », un bouton par état qui se note, dans l'ordre de l'échelle, grisé avec sa raison quand il est refusé, « Fait à nouveau » pour celui déjà noté.
- On agit sur la note même quand elle n'est pas l'état actuel (un vaccin expiré se renote), par « Retirer… » à côté d'elle. Les états calculés qui ne sont pas l'actuel quittent la fenêtre, au plus dans « Détails ».
- Ouvert : ce que « Retirer… » propose (effacer une erreur, ou dé-noter, qui n'existe pas dans le moteur), et ses textes.

## Les clés

- « Contient » et l'état d'un effet se choisissent dans des listes à jour pendant la saisie.
- La clé d'une sorte, d'un état ou d'un type de lien se fixe dès qu'il est choisi quelque part, et plus seulement à l'enregistrement : aujourd'hui une règle qui choisit « Fait », renommé « Fini » avant d'enregistrer, cite une clé disparue.
- Une règle peut lire « Les briques de ce parcours » à l'écran : `self` n'apparaît aujourd'hui dans aucun sélecteur (lu, non essayé).
- Preuve : un test qui refuse tout champ texte de la config attendant une clé, et un Parcours monté à la main sur le téléphone.

## Changer la config

- Renommer et ajouter ne cassent rien. Supprimer une sorte, un état ou un type de lien utilisé (17, 24) : refusé si un passage en préparation, en cours ou à valider l'emploie, l'endroit dit ; confirmé si seuls des passages terminés l'emploient, « 5 passages terminés ne pourront plus être copiés ». Un état est utilisé s'il est dans l'historique d'une brique ; seulement calculé, il se supprime. Réduire « contient » : la même règle (25).
- Un passage qui se termine garde une copie de la config, avec laquelle il s'affiche toujours, comme une tentative d'Objectif close garde sa définition (`keepsItsPast`). Pas de statut « archivé » (23) : il se copie si sa copie tient dans la config d'aujourd'hui, ce qui se calcule ; sinon il est grisé dans « + Cycle » avec la raison. Les passages déjà terminés reçoivent la config actuelle par une migration (28).
- Supprimer un champ d'une sorte (26) : ses valeurs retirées des passages non terminés après la confirmation ordinaire de l'app, les terminés gardant les leurs ; ni brique ni passage ne part.
- Changer une règle pendant un passage (27) : l'effet est calculé avant d'enregistrer, et confirmé s'il y en a un. L'IA suit les mêmes refus et confirmations (29).
- Le poids des copies (30) : non mesuré sur un vrai parcours. Une copie par passage (décidé le 2026-11-30, faute de téléphone pour mesurer avant) ; le temps de lecture de 365 passages se mesure sur le téléphone avant la 0.9.14, la copie partagée entre passages si c'est trop lourd.

## Codé, ce qui s'écrit autrement ou reste à juger

- Où c'est : `PathService` (`prepare`, `start`, `delete_stage` d'une racine, `links_to`), `PathFit` (ce qui tient dans une config), `PathChange` (ce qu'un changement de config refuse et demande), `PathRunsAtV130` (la migration 130), `tools/path/ui` ; les garanties dans `PathRunsTest`, `PathConfigTest`, `PathReplayTest`, `PathRunsAtV130Test`.
- La colonne de statut s'appelle `run_status` : `status` est un nom de champ courant, qu'une sorte peut déjà porter.
- `start` sans passage lance le prochain préparé. Une étape de Tâche écrite avant, avec `name` ou `plan`, ne dit plus rien de cela : elle lance le prochain préparé, ou échoue en le disant. Non migrée.
- Passage montré par défaut : en cours, sinon à valider, sinon le prochain préparé, sinon le dernier terminé ; « à valider » y est ajouté à (40).
- Supprimer un état noté seulement dans des passages terminés ne demande pas de confirmation : l'historique n'est pas copié, la copie reste possible. (17) et (24) le confirmaient.
- Un champ du plan supprimé ne rend pas un passage terminé incopiable, sa valeur est laissée de côté ; un champ qui a changé de type, si.
- Un départ du planning qui n'ouvre rien (aucun passage préparé, ou plan du précédent incopiable) se dit une fois ; avant tout premier passage, il n'ouvre ni ne dit rien. Un passage préparé après un départ ne s'ouvre pas pour lui.
- Les copies de l'historique des écritures d'une brique ne sont pas migrées : annuler un « Arrêter » d'avant la migration rend le passage tel qu'alors ; rétablir le remet terminé sans sa config gardée, montré avec celle du Parcours.
- Les boutons du passage sont sous le schéma, comme l'écran A le dit : sur un long schéma, il faut défiler pour les voir. À juger.
- Le rond est une icône (`circle`, `circle-dot`, `circle-dashed`) que chaque thème redessine ; l'étiquette d'un état est une boîte du schéma (`DiagramBox`), pleine ou en contour.

## Ouvert

- Les textes de la config, écrits et jugés sur les écrans codés.

## Ce qui est renversé

Dans `docs/design/progression.md` : une seule fiche pour lire une brique ; l'échelle des états et « Revenir à » ; le plan sur sa propre page ; « étape » à l'écran ; un passage toujours ouvert ou fermé ; le plan recopié d'office à l'ouverture ; `start` qui ferme le passage courant.
