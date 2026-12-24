# Refonte de la démo — conception

Conçue le 2026-12-24. Maquette : `docs/design/demo-mockup.html`. Le Guide se conçoit ensuite, à partir d'elle ; le site attend.

## Ce qui est décidé

- La démo est une vitrine, belle et claire dès l'ouverture. On accepte qu'elle vieillisse : ses dates sont calculées à l'installation.
- Une seule personne, Camille, et un projet qui traverse sa vie : dans un peu plus de cinq semaines, courir un semi-marathon à Rome.
- Six zones. Une seule mécanique à comprendre par zone, c'est leur réunion qui montre l'étendue.
- Des tuiles inégales sur l'accueil, une information chacune, un geste sur deux d'entre elles.
- Les coulisses (Tâches, variables, Repères) sont dans la partie cachée de la page. Une note « Comment c'est fait » dit l'envie, puis les pièces.
- Giulia se voit à l'œuvre sans IA : la démo installe une leçon déjà faite, qu'on ouvre et qu'on lit comme une vraie exécution de routine.
- Des décors en pixels, les mêmes dans tous les thèmes, rares, chacun variant pour une seule raison qu'on comprend en le regardant.

## Règles de dessin

- **Belle sans image.** Chaque zone tient par sa couleur, sa texture et ses tailles. Le décor s'ajoute.
- **Les couleurs d'état ont un sens fixe** : vert, c'est tenu ; orange, il reste à faire ; violet, en pause. Aucune zone ne prend l'une de ces trois couleurs, et rien n'est rouge pour juger.
- **Un bouton est à côté du chiffre qu'il change.**
- **Dans une page**, l'ordre est : ce que je fais, ce que je regarde, la note. Un groupe a une couleur et une texture, que prennent toutes ses tuiles ; une zone d'un seul groupe donne les siennes.
- **Chaque page a une disposition à elle**, pour montrer aussi ce qu'on peut faire des tuiles.
- **Un Parcours ou un Schéma n'a ni titre ni icône** : son dessin prend toute la tuile et sert d'enseigne.
- **Une même icône pour un même rôle dans les coulisses** : `sigma` pour un calcul, `list-ordered` pour une Tâche qui range, `bell-ring` pour une Tâche qui prévient, `sun-moon` pour une Tâche qui change un décor.
- **Tout marche sans IA**, sauf Giulia, dont on voit le travail déjà fait.

## L'accueil

| Zone | Taille | Couleur, texture | Icône | Ce qu'elle dit | Décor ou geste |
|---|---|---|---|---|---|
| Rome | 4×2 | rouge, sans | `luggage` | dans 38 jours | la valise |
| Course | 2×2 | bleu ciel, diagonales | `footprints` | 18 km sur 25 en 7 jours, orange | bouton + sortie |
| Cuisine | 2×2 | jaune, damier | `chef-hat` | les kcal du jour sur 2 000 | bouton + repas |
| Balcon | 4×3 | turquoise, sans | `sprout` | l'état des six plants, deux estompés | les toits, sur les deux rangées du bas |
| Atelier | 4×1 | bleu, lignes | `pencil-ruler` | 43 h sur 45 en 7 jours | aucun |
| Moi | 4×1 | rose, sans (étoiles sur sa page) | `moon-star` | le soir à remplir | le chat |

Le Balcon est la seule zone à montrer plusieurs états : le Parcours des plants, son dessin seul, posé à côté du titre. Il annonce ses plants plutôt que la température : la météo est éteinte à l'installation, le chiffre serait faux dès le lendemain. Un plant à revoir, lui, devient plus vrai avec le temps.

## Les décors

| Décor | Varie avec | Comment |
|---|---|---|
| Les toits (scène du Balcon, tuile et page) | l'heure | Une dimension `heure` : jour, crépuscule, nuit. Sur la page, deux rangées libres en haut, et la rambarde, un objet posé en bas, passe devant le contenu. Une Tâche lance le passage, en 40 minutes. La nuit, des fenêtres s'allument. |
| La valise (objet de la tuile Rome) | les données | Une dimension `valise` : ouverte, fermée. Une Tâche écoute la liste et compte ce qui reste à cocher. |
| Le chat (objet de la tuile Moi) | le hasard | Un programme en boucle : attendre entre 20 secondes et 3 minutes, traverser, recommencer. |

Rien d'autre ne bouge dans la démo.

## Les zones

### Course — la sève, l'attendu et la pause

| Tuile | Type | Taille | Ce que montre la tuile, et les réglages qui comptent |
|---|---|---|---|
| Vers Rome | Parcours | 2×4, à gauche | Le dessin seul. Douze semaines, chacune avec sa date, ses km et ses km allégés. États, dans l'ordre : en pause (violet, une pause notée cette semaine-là), tenue (vert, finie et tous les km prévus courus, ceux du rythme allégé si Allégé y a été noté), pas tenue (contour orange, finie en dessous), en cours (pleine, bleu ciel), à venir (estompée). Aucun n'est noté à la main. |
| Rythme | Suivi, nombre en % | 2×2, à droite | Trois raccourcis d'un seul toucher : Plein 100, Allégé 60, Pause 0. La valeur est la part du plan à courir. |
| Ces 7 jours | Repère | 2×2, sous Rythme | Le chiffre et sa jauge, dans la couleur de l'état. Le même qu'à l'accueil. |
| Sorties | Suivi, km | 4×2 | La dernière sortie et trois boutons. Raccourcis sur la page : Footing 6, Sortie longue 12, Fractionné 5. Champ Ressenti, de 1 à 5. |
| Km par semaine | Graphique | 4×2 | Les barres, la ligne du plan par-dessus. |
| Fractionné | Séance | 2×1 | L'existante. |
| Comment c'est fait | Notes | 2×1 | |

Coulisses : `km_7j` (somme des 7 derniers jours), `attendu_7j` (les km de la semaine du plan × la part du dernier Rythme), la Tâche « Retour au plein rythme » (le lundi, si le dernier Rythme est Allégé). Le carnet d'entraînement sort : Leçons, dans Rome, montre déjà le Journal.

La couleur de l'accueil lit les 7 derniers jours et non la semaine depuis lundi : Camille ne se réveille pas à 0 sur 25 chaque lundi.

> Je veux savoir si je tiens mon plan, sans me sentir en faute quand la vie s'en mêle. Je compte mes kilomètres des 7 derniers jours et je les compare à ce que j'attends de moi. Quand j'étais malade, j'ai touché Pause : la semaine est violette, elle ne compte pas contre moi. Les calculs sont cachés, le bouton en haut de la page les montre.

### Atelier — la réaction en chaîne

| Tuile | Type | Taille | Ce que montre la tuile, et les réglages qui comptent |
|---|---|---|---|
| Heures | Suivi, chronomètre | 4×2 | Un raccourci par client, dont l'entrée prend le nom. |
| À faire | Liste | 2×3, à gauche | Échéances ; deux livraisons à boucler avant Rome. |
| Par client | Graphique | 2×3, à droite | Barres empilées, 8 semaines, un trait à 45 h. |
| La chaîne | Schéma | 4×1 | Le dessin seul : Heures → plus de 45 h → Allégé → Course. Chaque boîte ouvre la pièce qu'elle nomme, « plus de 45 h » la variable `heures_7j`, une boîte ne prenant pas de Tâche. |
| Comment c'est fait | Notes | 4×1 | |

Coulisses : `heures_7j`, `limite_heures` (45 h, que lisent la Tâche, le graphique et le Repère), la Tâche « Lever le pied » (quand `heures_7j` dépasse 45 h, elle note Allégé dans Rythme et prévient), le Repère.

**Le moment à vivre** : à l'installation, Camille en est à 43 h. Le visiteur en note 3. Une notification arrive, l'attendu de Course passe de 25 à 15 km, et sa tuile devient verte. Aucune IA n'intervient.

> Quand je travaille trop, je cours mal et je m'en veux. Au-delà de 45 heures en 7 jours, l'app note Allégé dans le Rythme de Course, et me prévient. Je peux toujours changer d'avis d'un toucher. Le schéma au-dessus montre le chemin.

### Cuisine — le calcul

| Tuile | Type | Taille | Ce que montre la tuile, et les réglages qui comptent |
|---|---|---|---|
| Mangé aujourd'hui | Repère | 4×1, en tête | Les kcal du jour et l'objectif, avec sa jauge : c'est ce qu'on voit bouger. |
| Repas | Suivi, en grammes | 4×2 | Les quatre raccourcis (Pain 90 g, Banane, Pâtes, Yaourt) : un toucher note l'aliment, son poids et ses kcal, calculées à travers sa fiche. La tuile d'un Suivi ne montre que ses raccourcis, et un choix (déjeuner, dîner) y mettrait des boutons qui noteraient un repas sans aliment. |
| 14 jours | Graphique | 4×2 | Les kcal de chaque jour et le trait de l'objectif. |
| Aliments | Fiches | 1×1 | L'icône, et le nom dessous. 30 fiches, kcal pour 100 g. |
| Courses | Liste | 1×1 | L'icône, et ce qui reste dessous. |
| Comment c'est fait | Notes | 2×1 | |

Coulisses : `objectif_kcal`, `kcal_jour`. L'eau, le menu de la semaine et les recettes sortent.

> Je ne voulais rien calculer. Je note ce que je mange et combien, l'app va chercher les calories dans la fiche de l'aliment. Le total du jour est une addition, et le graphique lit les mêmes repas.

### Balcon — le constat qui s'estompe

| Tuile | Type | Taille | Ce que montre la tuile, et les réglages qui comptent |
|---|---|---|---|
| L'état des plants | Parcours | 4×2 | Le dessin seul. Six plants. Trois états notés à la main : en forme (vert), à surveiller (orange), au repos (violet). Un constat de plus de 5 jours s'estompe : une marque « à revoir ». |
| Plantes | Fiches | 2×2, à gauche | Une photo, l'exposition, l'arrosage. |
| Récoltes | Suivi, g | 2×1, à droite | Chaque récolte désigne sa plante. |
| Météo | Suivi, °C | 2×1, sous Récoltes | Éteinte à l'installation : elle envoie un lieu à Open-Meteo. |
| Arrosage | Messages | 2×1 | Le rappel, que la canicule fait partir plus tôt. |
| Notes | Notes | 2×1 | « Pour Inès, qui arrose pendant mon absence », puis « Comment c'est fait ». |

Coulisses : les Tâches Météo du matin, Canicule et La lumière (le décor), l'API. À l'installation, quatre plants ont un constat récent et deux un constat trop vieux.

> Je ne sais jamais quand j'ai regardé mes plants pour la dernière fois. Je dis comment va chacun, et ce que j'ai dit pâlit au bout de 5 jours. Un plant pâle n'est pas un plant malade, c'est un plant que je dois aller voir.

### Rome — l'IA qui se souvient

Deux groupes : La langue (brun, points) et Le voyage (rouge, diagonales).

| Tuile | Type | Taille | Ce que montre la tuile, et les réglages qui comptent |
|---|---|---|---|
| Giulia | routine en conversation | 4×1 | Un bouton « Parler ». Elle relit le carnet des leçons avant de répondre. Demande une IA. |
| Leçons | Journal | 4×2 | Ce que Giulia a écrit après chaque leçon : ce qui passe, ce qui coince, la suite. La dernière page vient de la leçon déjà faite. |
| Lessico | Fiches | 2×1, à gauche | L'icône et le nom. 24 mots. |
| Ripasso | Révision | 2×1, à droite | Le résumé seul, sans icône ni nom : avec Lessico, les deux se lisent comme une seule tuile, les mots puis leur révision. |
| Programme | Agenda | 4×contenu | Sur deux colonnes : le train, la chambre, le retrait du dossard, la course, la trattoria. |
| Valise | Liste | 2×2 | 12 choses, 7 cochées. |
| Comment c'est fait | Notes | 2×2 | Le début du texte se lit sur la tuile. |

Coulisses : l'identité Giulia, la routine « Préparer la leçon » (éteinte, avec une exécution passée : Giulia relit Leçons, propose trois mots, écrit la page suivante), la Tâche « Fermer la valise », `jours_avant_rome`, le Repère (« Camille est à Rome » une fois la date atteinte).

> Une IA oublie tout d'une conversation à l'autre. Après chaque leçon, Giulia écrit donc dans Leçons où j'en suis, et elle le relit avant la suivante. Les mots qu'elle me donne vont dans Lessico, et Ripasso me les redemande juste avant que je les oublie.

### Moi — la question posée aux données

| Tuile | Type | Taille | Ce que montre la tuile, et les réglages qui comptent |
|---|---|---|---|
| Humeur | Suivi, échelle | 1×2 | L'icône, et un bouton dessous : un seul geste. Remplie aussi par la Tâche. |
| Nuits | Suivi, échelle | 1×2 | De même. Champ « Dernier écran ». |
| Le soir | Questionnaire | 2×2 | 21 h. Quatre questions : la nuit dernière (1 à 5), l'heure du dernier écran hier, l'humeur du jour (1 à 5), une ligne si je veux. |
| Ce qui va ensemble | Statistiques | 4×3 | Données suivies : la nuit, le dernier écran, les km courus, les heures travaillées. |
| 12 semaines d'humeur | Graphique | 4×2 | Un calendrier de couleurs. |
| Comment c'est fait | Notes | 4×1 | |

Coulisses : la Tâche « Ranger le soir », qui date chaque réponse du jour prévu du questionnaire, et le Repère.

Trois questions sont gardées dans les Statistiques : l'écran et la nuit (un lien net, placé dans les données), la course et la nuit (un lien qui n'est pas net, et l'app le dit), et une expérience en cours, « sans écran après 22 h », tirée au sort un soir sur deux.

> Je croyais que je dormais mieux les jours où je cours. J'ai posé la question à mes données : ce n'est pas net. L'heure du dernier écran, elle, l'est. Un lien n'est pas une cause, alors j'essaie pour de vrai, un soir sur deux tiré au sort.

## Ce qui est coché sur chaque tuile

Avec le modèle du 2026-12-24 (`tile_show`, `docs/TOOLS.md`, « Tiles ») : on coche, `TileLay` place. Une valeur courte tient sous l'icône ou avec le nom ; une icône et chaque bouton prennent une case. Vérifié à la main contre la règle de `TileLay`, pas en le lançant : à confirmer par `not_shown`, qui doit être vide partout.

| Tuile | Coché | Boutons |
|---|---|---|
| Vers Rome, L'état des plants, La chaîne | le contenu seul | |
| Rythme | icône, nom, valeur, contenu (les trois raccourcis) | |
| Ces 7 jours, Restant | le résumé seul | |
| **Sorties** | icône, nom, résumé | saisie libre, refaire la dernière, changer la dernière |
| Fractionné | icône, nom | commencer |
| Heures | icône, nom, contenu (les clients) | |
| À faire | icône, nom, contenu | ajouter |
| **Repas** | icône, nom, contenu | choisir un raccourci, refaire la dernière |
| Aliments | icône, nom, dessous | |
| Courses | icône, valeur, dessous : ce qui reste | |
| Récoltes | icône, valeur, dessous : la dernière récolte | saisie libre |
| Météo | icône, nom, valeur | |
| Plantes, Leçons, Programme | icône, nom, puis résumé ou contenu | |
| Giulia | icône, nom | ouvrir la conversation |
| Lessico | icône, nom | |
| Ripasso | résumé | aucun : l'outil Révision n'offre pas de bouton, on touche la tuile |
| Valise | icône, nom, contenu | ajouter |
| **Humeur, Nuits** | icône, valeur, dessous | saisie libre |
| Le soir | icône, nom, résumé | remplir |
| Les graphiques, Ce qui va ensemble | icône, nom, contenu | |
| Comment c'est fait | icône, nom ; le résumé en 2×2 | |

Sorties montre à elle seule ce que permettent plusieurs boutons : courir le même parcours qu'hier se note d'un toucher. Sur l'accueil, la zone Course pose deux pièces, le Repère et Sorties réduite à son bouton ; Cuisine fait de même avec Repas.

## Ce que ça couvre

Les 14 types d'outils, dans 34 outils au lieu de 42, 7 tuiles visibles au plus par page. Avec : variable, Repère, Tâche (par horaire, par condition, par écriture), API, routine, identité, fonds, partie cachée. Restent hors de la démo, et donc à montrer par le Guide seul : l'événement, la photo dans un message, le widget, le connecteur.

## Où en est le code

Fait le 2026-12-24 :

- Cuisine construite : l'installeur écrit les fiches qu'un raccourci désigne avant de créer l'outil qui les cite (`DemoContent.namedEntries`).
- Course et Atelier construits, le moment fort tenu par un test (`DemoStoryTest`) : 3 h notées, Allégé inscrit, 18 km sur 15 en vert. Quel que soit le jour d'installation, 18 km et 43 h sur les 7 derniers jours (`DemoDataTest`).
- `make_site_data.py` ne lit plus la démo, qui peut changer sans le site.
- L'installeur (`DemoService`) place toute tuile, quelle que soit sa nature (`grid_x`, `grid_y`), et la range dans la partie cachée avec `hidden` ; il juge une première fois les conditions des Tâches à l'installation ; une routine peut venir avec une exécution passée (`past_run`, `DemoRun`).

Reste, dans l'ordre :

1. Balcon, Rome (avec le texte de la leçon passée), Moi. `DemoContentTest` attend jusque-là un Agenda (Rome) et des Statistiques (Moi).
2. Le moment fort et chaque page regardés sur le téléphone.
3. Les fonds : l'installeur importe les images livrées et les pose (`BackgroundLibrary.import`, `backgrounds.set`), et la suppression de la démo les retire si rien d'autre ne s'en sert. Attend la première image, le chat.

Les identifiants que le Guide et le banc d'essai citent se gardent quand la pièce reste (`demo-course`, `demo-work`, `demo-course-runs`, `demo-course-chart-km`, `demo-t-busy-week`, `demo-t-heat`, `demo-t-weather`).

## À vérifier en construisant

- Un Parcours livré rempli : ses cases sont des entrées dont l'état tient les mouvements (`PathStages`), qui devraient passer par l'écriture ordinaire des entrées de la démo, dates passées comprises. Fait et essayé pour le Parcours ; les Statistiques, pas encore.
- La lumière du Balcon doit être juste dès l'installation, même faite la nuit.
- Le lien entre l'écran et la nuit doit sortir net, et celui de la course ne pas l'être, quel que soit le jour d'installation.
- `jours_avant_rome` affiché en jours, et les règles du plan qui lisent Rythme entre deux dates de la semaine.
- Une tuile de zone qui porte à la fois un fond et le dessin d'un Parcours : lisible, et sans couvrir les toits ?
- La rambarde devant le contenu : rien d'utile ne doit rester dessous au bas de la page.
- Les objets en pixels dans les 9 thèmes : essayer le chat d'abord.
