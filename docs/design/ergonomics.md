# Rendre l'app digeste pour une personne nouvelle

Brainstorming ouvert le 2026-12-30, en cours. Rien n'est codé. Chaque point dit où il en est : **accordé** (l'auteur a dit oui au principe, les détails restent à voir le moment venu), **proposé** (pas encore répondu), **ouvert** (une question sans réponse).

## Comment reprendre

- Une idée à la fois, du général au particulier, avec un avis à chaque fois. Ne pas dérouler une conception entière en réponse à une question générale.
- Pour chaque texte montré dans un exemple d'écran, dire d'où il vient : écrit en dur, tapé par l'utilisateur, ou calculé par l'app, et à partir de quoi. L'app n'est pas une IA : un texte dont on ne sait pas dire l'origine ne se montre pas. Exemple de la faute : « Avec ces pesées, tu peux… », l'app ne connaissant pas le mot « pesées ».
- L'app ne dit jamais « je » ni « moi ». À ajouter à `docs/WRITING.md` si le chantier aboutit.
- Des phrases entières dans les exemples d'écran, jamais une formule elliptique.
- La question qui attend une réponse est à la fin de « La page de config ».

## Le sujet (accordé)

- Le but : l'app digeste pour une personne nouvelle. D'abord celle qui installe l'app seule, en commençant par ce qui sert aussi à celle qui reçoit une app déjà montée.
- Ce qui la rend indigeste, dans l'ordre : (1) **étranger**, qu'est-ce qu'on peut faire et où, et que veut dire chaque chose ; (2) **trop** à la fois ; (3) **incertain**, on ne sait pas ce qui va se passer ou ce qui vient de se passer. Les trois sont à traiter.
- Où est la marche : le Guide accueille bien et donne envie (la visite chez Camille, puis les onze pages « Ce que tu peux faire »), mais la personne se retrouve seule au moment de passer **de chez Camille à chez elle**. Une page d'envie est un texte à lire, sans bandeau, à refaire de mémoire, et une de ses étapes demande d'écrire un texte à trous avec des accolades. C'est une lecture des textes, pas une observation de quelqu'un.
- Le cœur du chantier : **abaisser la marche**, c'est-à-dire rendre les écrans plus clairs, avant d'accompagner davantage ou de donner des outils tout faits, qui contournent l'écran difficile sans le changer.

## Ajouter un outil : un lieu, plus une liste (accordé)

Aujourd'hui, le « + » d'une zone déplie dans la page 18 noms rangés par verbes (Noter, Planifier, Pratiquer, Visualiser, Relier et automatiser), puis trois copies, sans une phrase pour les expliquer. Les phrases existent pourtant pour chaque type d'outil : `tagline`, et le passage « Quand choisir autre chose » de `guide_text`. Elles manquent pour la variable, la routine, la Tâche et le repère, à vérifier.

- Là où on choisit, un nom n'est jamais seul : une vraie phrase l'accompagne. Seulement là où on choisit, pas là où on utilise.
- Un ensemble d'écrans accueillants, où l'on choisit avec soin, sans rien créer avant la dernière étape.
- Une page d'accueil présente deux chemins, avec une case « Afficher cet écran à chaque fois », cochée par défaut : **pas à pas** (une ou deux questions mènent à un outil, les réponses et l'outil au bout étant écrits en dur ; l'outil proposé se présente avec sa phrase et son « Quand choisir autre chose ») et **la liste** (tout se voit, avec une phrase par chose, plus court mais plus accueillant qu'aujourd'hui).
- Un chemin choisi, on est dans le vrai écran, l'autre chemin étant un second onglet. Quand un outil est créé et que la case est décochée, l'app s'ouvre la fois suivante sur l'onglet qui a servi à le créer.
- L'outil choisi, les deux chemins se rejoignent sur le même écran de création, à condition qu'il soit devenu clair.
- Proposé : tant qu'aucun outil n'a été créé, l'onglet qui s'ouvre est celui touché sur la page d'accueil ; un « ? » dans l'en-tête rouvre cette page et sa case ; l'outil créé, l'app ouvre sa page et propose d'y noter une première chose.
- Les noms des deux chemins restent à trouver, sans accord qui suppose un genre (« Être guidé »).

## La page de config

### Ce qui a été vu

Sur le téléphone le 2026-12-30, la création d'un Suivi (captures `tmp/phone_ui/erg_c1.png` à `erg_c5.png`, jetables) : cinq hauteurs d'écran, dans l'ordre Nom et apparence, Tuile, Ce que tu notes, Tes champs, Champs calculés, L'IA et cet outil, puis « Créer ».

- « Ce que tu notes » n'arrive qu'à la troisième hauteur, avec le seul choix définitif (« Ce que contient une entrée »).
- L'écran s'ouvre sur « La tuile est trop petite pour l'afficher », à cause des valeurs par défaut.
- Des réglages n'ont encore rien à régler : la largeur des raccourcis sans raccourci, le nom des champs sans champ.
- L'astérisque marque aussi des sélecteurs toujours remplis (largeur, hauteur, « Où écrire le nom »), ce que `docs/UI.md` exclut ; le nom, seul champ à remplir, s'y perd.
- « Créer » n'est visible que tout en bas.
- Un champ vide répète son étiquette (« Nom » dans « Nom »).
- Une liste vide prend un sixième d'écran, « Champs calculés » étant un cadre dans un cadre du même nom.
- Oui ou non se dit tantôt par deux boutons, tantôt par une case à cocher.

Le Graphique est quasi impossible à régler à la main, d'après l'auteur, et le Parcours pareil. Pour le Graphique, lu dans `ChartToolType.kt` : le formulaire montre la façon dont l'app range un graphique (un tableau à fabriquer, des colonnes à nommer puis à placer sur des axes), pas la façon dont on le veut. Certains mots y sont restés bruts : « Fold », « As », « Flatten », « bandPosition ». Le Parcours reste à regarder.

Les outils, les Tâches et les routines passent par le même formulaire (`SettingsForm`) : ce qui s'y améliore profite à tous. L'écran des variables est écrit à part.

### Deux modes, simple et complet (accordé)

- Pour tous les outils, au même endroit partout. Pas un réglage général de l'app : un choix toujours visible sur la page de config.
- Simple se fait de deux façons. Pour un Suivi : le même formulaire avec moins de réglages. Pour un Graphique, et sans doute un Parcours : d'autres questions, que l'app traduit en config (« Qu'est-ce que tu veux voir ? Quoi, dans ces entrées ? Regroupé comment ? Sous quelle forme ? Depuis quand ? »).
- Le mode simple n'efface rien et dit ce qu'il ne montre pas, par une ligne commune à toutes les pages, avec toujours la même petite icône : « [icône] En plus, en mode complet : … ». Proposé : si l'outil utilise déjà une de ces choses, une seconde phrase le dit (« Cet outil a déjà 2 champs calculés. », le nombre compté dans la config) ; toucher la ligne passe en mode complet.
- Proposé : un graphique que les questions ne savent pas décrire s'ouvre en complet, l'app disant pourquoi, jamais simplifié d'office.
- Proposé : l'app s'ouvre dans le dernier mode utilisé, retenu pour toute l'app et non outil par outil.

### Une structure commune de la page principale (principe accordé, le tableau est proposé)

| Ordre | Partie | Simple | Complet |
|---|---|---|---|
| 1 | Nom et icône | oui | oui |
| 2 | Ce que l'outil contient, propre à chaque type | l'essentiel | tout |
| 3 | Apparence : description, couleur, motif, groupe, tuile | non | oui |
| 4 | Tes champs, champs calculés | non | oui |
| 5 | L'IA et cet outil | non | oui |

En passant au complet, rien ne change de place : le reste s'ajoute dessous.

**Ouvert, la question à reprendre** : « Tes champs », en simple ou seulement en complet ? Avis donné : en complet, sauf pour les outils dont c'est le cœur, comme les Fiches.

### Trois profondeurs, dans cet ordre (accordé)

1. Le rang : l'essentiel d'abord. Avec lui, dans le formulaire commun, un réglage qui n'apparaît que quand la chose dont il parle existe, l'astérisque là où il manque vraiment quelque chose, « Créer » toujours visible, une liste vide sur une ligne.
2. Le contenu de chaque partie, type par type : fusionner, renommer, mieux préremplir, supprimer ; des exemples dans les champs vides ; une seule forme par sorte de réponse, où Material peut servir de référence.
3. Voir le résultat pendant qu'on règle (accordé a priori, à discuter le moment venu), là où un réglage calcule quelque chose : la variable (« Maintenant » montre aujourd'hui la valeur enregistrée, pas celle des réglages en cours), le Graphique, le repère. Limites connues : sans données, rien à voir, or c'est le cas d'une personne nouvelle ; un graphique se calcule en 0,75 à 1,2 s en debug ; une Tâche agit et ne se montre pas ainsi.

## La disponibilité des gestes (le point de départ, à reprendre)

Venu d'une note du téléphone : des boutons qui semblent actifs alors que le toucher ne fait rien ; et, un bouton au travail (« Sauvegarder »), les autres devraient être inactifs eux aussi. C'est la gêne « incertain ».

- Déjà fait le 2026-12-29 (`docs/UI.md`, « What a touch sets going ») : le bouton touché montre son attente au-delà de 200 ms et ignore un second toucher.
- Trouvé dans `core/ui/Work.kt` : `launchAlone` refuse sans rien dire un geste lancé pendant qu'un autre tourne. Le bouton a l'air actif et ne fait rien. Un geste qui ne passe pas par `launchAlone` part, lui, en même temps que le premier. Non vérifié : que ce soit ce qui a été vu sur le téléphone.
- Écarté : griser tous les autres boutons dès qu'un seul travaille. L'écran clignoterait sur une sauvegarde de 100 ms, et « Retour » ou « Arrêter » seraient bloqués pendant une réponse d'IA de 30 s.

## Laissé de côté

- Des modèles d'outils, un par besoin, ou un vrai système de modèles (une note du téléphone en décrit les besoins : dater les données du moment de l'installation, remettre à zéro ou retirer les données, retirer les descriptions). C'est une partie d'app préparée pour être copiée, l'export et l'import de parties faisant déjà le plus gros. Après avoir abaissé la marche.
- Une liste « ce que tu peux faire de cet outil » sur sa page : elle arrive trop tard pour une personne nouvelle, et elle ajoute.
- Séparer l'écran de création de l'écran de config : la marche reculerait d'un jour sans baisser.
