# TODO

Travail ouvert, une ligne par item ; un item fait sort, le commit en est le registre. Les pistes brutes arrivent dans `NOTES.md` et se trient ici. Versionné, et le dépôt est public : aucune vraie donnée de l'app réelle n'y est nommée (une personne, un événement, une note, le nom d'une zone ou d'une routine), le cas se décrit sans elle. Rien de ce qui reste à voir ou à mesurer sur le téléphone n'y entre, dans aucune section : ce qui se voit cassé à l'usage se dira à l'usage, ce qui casserait sans se voir devient un test.

## Release F-Droid

- L'inclusion dans F-Droid, à soumettre à nouveau vers début ou mi-janvier 2027 (date estimée, à confirmer) : la merge request https://gitlab.com/fdroid/fdroiddata/-/merge_requests/53578 a été fermée sans fusion le 2026-10-25, F-Droid demandant une app maintenue depuis au moins 3 mois, compteur relancé par une longue pause du projet. La recette d'alors : `scripts/fdroid/app.treelune.yml` (avec le site en `WebSite`), recopié dans le clone `~/fdroid-test/fdroiddata-fork` (branche `app.treelune`, clé SSH réglée) et poussé, puis sa CI à regarder. Publiée, le README cesse de dire « It is not on F-Droid yet », et treelune.app s'annonce (r/fossdroid, Lemmy, forum F-Droid, Show HN, LinuxFr, Mastodon).
- Les captures du README et de la fiche F-Droid (`fastlane/metadata/android/en-US/images`), prises le 2026-10-21 sur l'ancienne démo : à reprendre sur la démo refaite, au plus tard avant de soumettre à nouveau.

## Prochaine version

- À mettre dans ses notes, rien ne le réparant tout seul (décidé le 2026-12-26) : “Since 0.9.17, a Task or a routine that read the answers of a former Flashcards tool over a period, in a repeated step, an object put together or a pointer in a message, fails or no longer receives them. The app does not repair these: open it, choose the tool again, then pick the answers given instead of its entries.” À retirer d'ici une fois la version publiée.

## Textes

- À relire par l'auteur, dans l'app : tous les textes réécrits le 2026-12-24 selon `docs/WRITING.md` (les textes partagés, ceux des 14 types d'outils, la démo, le Guide), appliqués sans avoir été montrés.

## Site treelune.app

Le site est obsolète, et c'est assumé : il se met à jour une fois pour toutes quand l'app sera mûre, ses captures reprises de la démo et du Guide refaits. D'ici là, rien n'y part. `make_site_data.py --check` échoue donc (des types d'outils et une police en retard), ce que `./run release-tag` affiche sans s'arrêter.

- Ses captures et ses vidéos, anglaises et françaises, reprises de la démo refaite (`./run site-shots`, `./run site-shots fr` avec ADBKeyBoard installé, puis `fr_media` retiré de `layout.json`) ; `site/private/generated.json` régénéré, ses cartes (Tâches, API et Événements, commitées, jamais déployées) revues avec ce que l'app sait alors ; puis `./run site-deploy`.
- La partie Italien détaillée, si la démo refaite garde une telle zone : des pas de défilement qui passent d'un outil au suivant, l'écran de la zone défilant en même temps pour montrer l'outil à sa place (la capture « haute »).
- `www.treelune.app` : son entrée du Multisite OVH (racine `treelune/public_html`), puis le certificat régénéré ; le 2026-10-22, le certificat ne couvre que `treelune.app` et `www` pointe sur la page de parking. Indépendant du reste, faisable avant.


(titre à laisser en place, même une fois la section vidée : `/inbox` y ajoute les notes prises sur le téléphone)
## En provenance du tel
- Un clic sur une ligne de resumé de lecture ou autre d'un message susteme dans une conversation : ouvre le détail ? — UI — Idée
- Pouvoir placer une marqie sir un outil (via commande/tâche) ? Cohérent avec système actuel ? — Outils — Idée
- Idée : délai de figeage des données dans un parcours ? Éviterait de tout rejouer depuis le début, garderait état passé figé jusqu'à une certaine durée (exemple : 30jours)... ?? — Core — Idée



## Décidé, à coder

- Un Parcours qui a des effets, ou une règle d'état qui lit l'état de sa propre brique, est encore rejugé en entier à chaque mouvement (`PathGrammar.followsHistory`) ; les autres ne le sont plus qu'une fois. À voir avec le délai de figeage d'un Parcours (« En provenance du tel »), et seulement si un vrai Parcours à effets est lent.

## À concevoir

- Le guide de conception de l'IA (`docs/AI.md`, « Design guide ») : remplacer les besoins de ses parties « Not tried yet » par leur montage, une fois vu tourner. Les montages sont écrits, en français, dans `tmp/moisson/chapitres.md`, chacun avec ce qu'il faut voir. À essayer aussi dans une vraie conversation : l'IA ouvre-t-elle le bon chapitre d'elle-même, et s'en sert-elle sans le réciter ?
- Les décors en pixels de la démo, le chat d'abord, prévus pour la version qui suit la 0.9.17 : `docs/design/demo.md`. L'app qui génère les images reste à choisir.
- Un pack de scènes et de décors d'exemple pour le fond des tuiles, à concevoir avec les décors de la démo : l'app n'en contient aucun, et qui ouvre la page « Fond » trouve une bibliothèque vide.
- L'export d'une partie, ses liens une toile inextricable : un bouton « Résoudre tous les liens », et forcer l'export malgré des liens cassés. Faits relevés le 2026-11-22 (`PartLinks`) : un lien est un identifiant trouvé comme mot entier dans le texte d'un élément (`IdWords`), toute façon de lier trouvée sans déclaration ; bloquent ceux qui partent d'un outil, de ses entrées, d'une variable, d'une Tâche ou d'un événement, l'import passant par les services, qui refuseraient l'élément sans sa cible (une config qui lit un outil absent, une étape qui nomme une API absente, un champ Référence vers une entrée absente, une Tâche qui envoie une identité absente) ; avertissent seulement ceux d'une routine (elle arrive éteinte, sans fournisseur, un pointeur ne menant à rien) et ceux d'une zone ou d'une routine vers son identité. Cocher ce que les éléments cochés désignent, de proche en proche, peut cocher toute l'app. Pistes : montrer ce que le bouton ajouterait avant de cocher, ou un niveau par toucher ; couper un lien plutôt que le suivre, l'élément arrivant à réparer, état que les services refusent aujourd'hui ; un lien de données (une référence d'entrée) vidé à l'arrivée et compté, avant les liens de config. Non vérifié : de faux liens, un identifiant cité dans un texte libre sans que rien n'en dépende.
- « Essayer » d'une API qui propose, dans l'éditeur d'étape, les chemins vus dans une réponse réelle de son `answer` : à l'enregistrement d'une Tâche, seul le premier morceau d'un chemin est vérifié, la suite échouant à l'exécution.
- Se déplacer dans le temps sur la page d'un Graphique, au-delà de la période de sa config (son plein écran agrandit et parcourt cette période, sans rien relire). Faits relevés le 2026-11-22 : la période est un réglage de la config, relatif au moment de l'affichage, que l'écran ne change pas (`ChartScreen`, « No period is set here », posé à la création de l'outil sans raison écrite) ; elle choisit les entrées lues par leur date, pas l'axe x, qui peut montrer un champ quelconque (une catégorie, un nombre). Options : (1) flèches qui décalent la période d'un pas, le pas choisi à l'écran (jour, semaine, mois, année), une ligne qui dit la période montrée et « maintenant », rien d'enregistré ; (2) le même, plus un glissement horizontal d'un pas par geste ; (3) un défilement continu qui suit le doigt, données lues d'avance au-delà de la période : la mise en page (échelles, graduations) se calcule aujourd'hui une fois pour toute la période, une échelle verticale recalculée pendant le geste fait sauter le graphique, figée elle laisse sortir une valeur du cadre, et l'arrêt peut tomber en plein jour ; (4) des pages calées sur le pas qui suivent le doigt, la page d'avant et celle d'après lues d'avance, l'échelle figée pendant le geste. Mesuré : un graphique de l'accueil se calcule en 0,75 à 1,2 s en debug (2026-10-01) ; non mesuré : le temps de lecture de plusieurs périodes, une grille de variables calculant chaque variable à chaque pas.
- Les repères en tête d'un groupe, d'une zone, d'un groupe de zones ou de l'accueil, choisis par la tête elle-même avec un sélecteur, comme la tuile d'une zone choisit ses pièces, plutôt que par des cases dans la config de chaque repère (`ReadoutSettings.Place`). À discuter. Une piste : une tuile en tête de page, qui contient ce qu'on veut, pas seulement des repères, réglée comme la tuile d'une zone, bloc par bloc (`docs/TOOLS.md`, « Tiles »).
- La valeur courte sous l'icône d'une tuile, pour les types qui n'en déclarent pas : l'Agenda (l'heure du prochain événement aujourd'hui), la Séance (la durée en cours pendant une séance), le Parcours (l'état de la course, peut-être mieux).
- Un Graphique en petit (2×2 dans la tuile d'une zone) : ce qu'il garde à cette taille, une ligne sans axes peut-être ; et le coût de plusieurs graphiques à l'accueil, jamais mesuré.
- Le titre « Étapes » de la config d'une Tâche (`TaskConfigScreen`), en `HEADING` et hors d'un cadre, là où la conception des tuiles voulait un seul style de titre de section dans toutes les configs (un cadre, son titre en `SUBTITLE`) : vu dans le code le 2026-12-14, peut-être voulu, les étapes étant des cadres elles-mêmes.
- La suppression d'une copie quand sa source est supprimée (une séance supprimée, la ligne qu'une Tâche en avait copiée dans un suivi qui reste), dans la même Tâche que la copie.
- Une Séance média lue piste par piste : dans la fenêtre d'avant le lancement, les réponses de fin des séances précédentes sur cette entrée (un récit, daté), choisies par un second sélecteur sur les champs de la Séance elle-même ; peut-être une vue de la Séance, la bibliothèque avec les écoutes et les retours de chaque entrée.
- Des manuels en PDF dans l'app : un type de fichier document, en mode lié, lu à l'écran.
- Un filtre « seulement ce qui est sur le téléphone » dans « Que jouer ? », pour une bibliothèque sans ordre de progression où les présents sont épars.
- Un Schéma en plein écran, agrandi avec les doigts et couché par un bouton, comme le Graphique (`ChartFullScreenDialog`, `docs/UI.md`).
- La carte de l'installation, seconde source de l'outil Schéma (`docs/TOOLS.md`, « Schema ») : un dessin calculé de ce que lit, émet ou écoute chaque chose d'une zone, d'un groupe ou de l'app.
- Les champs calculés, ce qu'ils ne savent pas encore : sur les tuiles, dans un filtre ou une condition, une formule qui lit un autre outil (le dernier contact d'une personne).
- Les Repères de l'accueil plus rapides (3,1 s le 12/12, avant qu'ils ne partagent leurs lectures, `ReadTogether`) : garder les jours passés d'une série tant qu'aucune entrée lue ne change ; montrer au démarrage la dernière valeur affichée, gardée sur le téléphone.
- La fabrique : une recette d'API sur GitHub qui rend un fichier que l'app installe (une scène de fond, un pack d'icônes, une identité), là où l'IA de l'app ne sait pas faire seule. Pas un nouveau type de recette : il manque une étape de Tâche « Proposer l'installation », qui prend un fichier rendu par une API et ouvre l'écran d'import, rien ne s'installant sans l'accord de l'utilisateur. Commencer par un seul format, le fond de tuile (`docs/BACKGROUND_PACK.md`). Après le partage des recettes.
- Changer la seule description d'un outil demande à l'IA de renvoyer toute sa configuration. (Relevé par le connecteur, 2026-12-25.)
- Retirer l'horaire d'une routine demande à l'IA de retirer aussi son rattrapage. (Relevé par le connecteur, 2026-12-25.)
- Choisir à l'écran une ligne d'une vue dans un champ Référence (un programme de Séance, un raccourci de Révision) : le champ l'accepte et la garde (`ROW`), mais le sélecteur (`ThingBrowser`, `ThingPath`) s'arrête à l'outil ou à ses entrées et ne se valide pas ; seule l'IA peut le remplir. À décider : quelles vues il montre, celle des cartes d'une Révision pouvant avoir des centaines de lignes.
- Quand le juge d'un Parcours écrit un état `record` (`PathReplay.computeAll`), trois points à trancher, lus dans le code le 2026-12-26, non reproduits : un état noté à la main est remplacé au passage suivant tant que la règle `record` reste vraie ; deux états `record` vrais ensemble sur une brique, sans garde sur `self.state`, peuvent s'écrire à tour de rôle ; `docs/TOOLS.md` dit « when the rule becomes true », le texte donné à l'IA « the first time its rule holds ».

## Dette de code

- Un champ Référence se filtre et se regroupe par le seul `id` de ce qu'il désigne (`EntryFilters`, `ConditionJudge`, `ReadingGroup`) : pour une ligne de vue (`ROW`), c'est l'id de son outil, donc deux raccourcis d'une même Révision comptent comme un seul. Vu dans le code le 2026-12-26, non essayé.
- Dans le thème Material, une tuile d'une ligne qui écrit son nom ou sa valeur sous l'icône (`arrange` `under`, une case) coupe ce texte : vu sur le téléphone le 2026-12-24, l'icône prenant toute la hauteur. La démo l'évite. L'icône ne rétrécit jamais (décidé le 2026-12-25) : il manque environ 4 dp de haut, calculés sur une case de 90 dp, même le texte collé à l'icône.
- Des flèches qui se gênent encore dans un Schéma ou un Parcours (`GraphLayout`) : mesuré le 2026-12-25 sur 400 dessins tirés au hasard, 68 où un trait en longe un autre de trop près ou passe dans une pointe (88 avant la correction du jour). Les causes de ces 68 ne sont pas cherchées.
- Le banc d'essai des modèles gratuits (`scripts/bench_checks.py`) interroge des pièces que la démo refaite n'a plus (poids, sommeil, carnet d'entraînement, objectif de distance, les champs des Sorties) : ses questions sont à réécrire sur les six zones de la démo.
- Des écrans encore ouverts à l'intérieur d'un lieu, hors de la pile (`Place`, `docs/UI.md`) : la config d'un fournisseur d'IA, les pages d'un formulaire de config, les écrans internes d'un outil (fiche, historique), l'historique des conversations — à passer en lieux (une page d'outil par `Place.ToolPart`, comme la fiche d'une étape du Parcours), au plus tard quand un tutoriel, une notification ou un pointeur doit les viser.

## Sagesse

Ce qui doit monter dans un module de sagesse (`/update push`).

- Rien de personnel dans un fichier commité : une passe sur le téléphone de l'utilisateur lit ses vraies données, et en recopier un nom (un événement, une personne, une note) dans la recette ou le TODO le publie au prochain push. On décrit le cas (« deux événements toute la journée ») sans le nommer ; vu le 2026-10-21, deux noms de l'Agenda retirés de 348 commits non poussés. L'historique compte autant que les fichiers : le 2026-12-14, des habitudes et des noms du montage retirés de commits non poussés, la ligne ayant déjà quitté le fichier ; depuis, `scripts/check_personal.py` les cherche avant chaque tag. Pour le module universel.
- Le pilotage du téléphone par adb pour la recette (`scripts/phone_ui.sh` : captures réduites, toucher par le texte de l'écran, frappe mot par mot), dans `android`.
- Publier un APK depuis une connexion lente (`scripts/publish_release.sh`) : un brouillon d'abord, l'APK envoyé seul et sans limite de temps, autant de fois qu'il faut, GitHub ne reprenant pas un envoi coupé ; publié seulement si le fichier reçu est celui construit (taille et SHA-256). Dans `android`.
- `runCatching` autour d'un appel qui suspend prend l'annulation de la coroutine pour une erreur ordinaire : un écran quitté pendant sa lecture reçoit un résultat vide et le garde, sans rien au journal (l'accueil vidé, 2026-12-14). `catching` (`core/utils/Catching.kt`) à la place, et `scripts/check_cancellation.py` qui le refuse quand c'est toute la réponse d'une fonction `suspend`. Dans `android`.

## Bloqué par autre chose

- Le correctif Tailscale de la route `cert/` (PR #21720) : fusionné, monter de version et retirer la correction de `scripts/vendor_go.py` ; refusé, noter pourquoi dans `docs/EXTERNAL_ACCESS.md`.
- L'import d'une incarnation depuis personae (la dernière section de la recette, une identité tirée d'une personne réelle) : quand personae exportera au format 2 du fichier d'identité (`docs/IDENTITY_FILE.md`), le format 1 n'étant plus lu.


## À surveiller

- Le fournisseur de repli (0.9.14, `docs/AI.md`, « Who calls what ») jamais essayé avec un vrai fournisseur : il ne part que sur un échec du premier choix (`REFUSED`, `CONFIG`, un second `EMPTY`), ce que l'usage ne montre pas.
- Le temps de lecture d'un Parcours de 365 passages, chacun gardant sa config, jamais mesuré ; trop lourd, une copie partagée.
- « Invalid content from server » sur une écriture du connecteur pourtant faite (une dizaine d'`update_tool` et de `create_tool` de Parcours de 40 à 70 Ko, le 2026-12-04 au matin, le téléphone saturé par les jugements des Parcours). Non reproduit le soir même : une config de Parcours réécrite en 3,6 et 3,7 s. Seule cause trouvée dans le code, non mesurée : le nœud coupe à 25 s et répond un 503 en texte brut (`replyTimeout`, `node.go`). Si l'erreur revient : `adb logcat -d | grep -E "no answer from the app|answer [0-9]+ (written|lost)"` ; la ligne « no answer from the app within 25s, 503 » la confirme, sinon c'est autre chose.
- Des lectures du connecteur lancées à plusieurs à la fois : trois fois le 2026-11-30, des erreurs 502 ou une connexion coupée, cause inconnue ; par 2 à 4, souvent ça passe.
- L'historique des écritures copie toute l'entrée de Révision avant et après chaque réponse : environ 18 Mo sur 30 jours à 100 réponses par jour et 3 Ko par entrée (calculé, pas mesuré), le plafond de l'historique étant 500 Mo.
- La réponse entière d'une API (`answer`) gardée sans limite de taille dans le résultat de chaque exécution de Tâche, la réponse brute (`raw`) coupée à 4 000 caractères : un historique d'exécutions qui grossit.
- Une Tâche qui tourne sans service au premier plan, Android pouvant arrêter le processus avant sa fin : celle du planificateur pendant le réveil de l'alarme (50 s au plus, une Tâche planifiée dont l'appel d'API dépasse dite interrompue au réveil suivant), et celle lancée depuis un widget, l'app fermée. Les routines, elles, en ont un.
- L'adresse Tailscale lente à revenir à l'ouverture de l'accès (5 min 14 s le 2026-10-25 au matin, après la nuit) : son nom public reste chez les serveurs DNS de `ts.net` après la fermeture, au moins 10 h 31 mesurées ce jour-là (nœud hors ligne de 06:59 à 17:30, réouverture instantanée après 8 min comme après 10 h 31), puis Tailscale le retire et le republie en minutes à l'ouverture suivante. Le seuil exact n'est pas mesuré. Piste si ça gêne : réveiller brièvement le nœud, accès fermé, avant ce seuil (WorkManager, 15 min au plus souvent) — à condition qu'une connexion brève remette le compteur à zéro chez Tailscale, non vérifié. Écartés : le relais et le PC en porte d'entrée (trop compliqués pour l'utilisateur), l'accès ouvert en permanence. Tailscale perd parfois le nom d'un nœud en ligne de lui-même (tickets #21746, #21852) : hors de notre main.
- Un événement toute la journée de l'Agenda qui se montre sur le mauvais jour : il est un instant, le début du jour de l'app à sa date (migration 85), qu'un changement de l'heure où commence le jour ou du fuseau (un voyage, le fuseau suivant le téléphone) fait glisser d'un jour, rien ne le replaçant ; le replacer à chaque changement du calendrier, ou stocker une date.

## Idée sans besoin immédiat

- Le passage par « sauvegarder / annuler » dans les écrans de config, peu intuitif d'après un utilisateur : à revoir si une idée vient.
- Une valeur de variable déclinée sur une liste de nombres (la lecture et la formule écrites une fois avec un `n`, puis `7, 14, 28, 60, 90`), ou une variable qui reçoit un nombre de qui la lit (`nom(60)`). Lu le 2026-12-05 sur le montage réel : chaque fenêtre est déjà une valeur d'une même variable, la répétition est dans l'écriture seule (jusqu'à 27 valeurs, une lecture et une formule par fenêtre, qui ne diffèrent que par un nombre) ; rien ne changerait au calcul ni à l'écran. À rouvrir si une valeur recopiée de travers fait une vraie erreur.
- Le rendu Lisible des pointeurs d'une routine (celui de l'étape « Assembler », `StepObject`), pour le coût : un pointeur choisit Lisible ou Technique dans un message aussi ; le gain mesuré d'abord sur une routine réelle qui en joint des dizaines.
- Un sens « avant » pour une date relative dont le décalage est lu sur la brique (`"offset": {"self": …}`, `SelfTerms.substituted`) : le signe d'un nombre lu vient de la donnée, la date ne sait pas dire « avant » elle-même ; une clé de la date relative (`"before": true`), jamais un calcul sur le terme. Le cas relevé le 8/12 (une personne verte s'il y a un contact depuis maintenant moins sa fréquence) se règle par un champ négatif nommé pour ce qu'il est (« Recul, en jours »), accepté à l'enregistrement depuis le 9/12.
- Un mode sans IA, qui masque tout ce qui concerne l'IA ?
- Corriger un passage fermé du Parcours, en lecture seule (`docs/TOOLS.md`, « Path ») : préférence a priori, ne garder à la fermeture que le résultat (l'état final de chaque étape, la date où elle l'a atteint, ses champs, ses mouvements effacés), qui se modifie alors sans rien contredire, la vue `moves` et l'historique de la fiche ne couvrant plus que les passages ouverts ; sinon une archive modifiable sans cohérence promise, ou corriger le journal puis rejuger à la date de fermeture, qui lit les données externes d'aujourd'hui.
- Un OU dans les filtres d'une sélection (deux champs différents, « type = A ou durée > 1 h ») : les filtres restent une liste toute vraie, le OU d'un seul champ s'écrivant `in` ; il demande le SQL des filtres (`EntryFilters`, des `OR` entre parenthèses), leur parcours (`ConfigConditions`) et l'écran des filtres.
- Une Condition imbriquée à l'écran (un OU dans un ET) : le sélecteur (`SettingNode.Condition`) ne relie qu'une liste de comparaisons toutes par ET ou toutes par OU, l'imbrication réservée à l'IA et au JSON.
- Un classement de groupes dans une lecture : la limite après le regroupement (« les 3 personnes que je vois le plus »), avec un tri des groupes, par leur valeur ou leur nom, une brique à part de celui des entrées.
- Démarrer et arrêter le chronomètre d'un Suivi depuis une Tâche : le Suivi ne déclare aucune opération (`getOperations`), quand `ToolDataService` sait déjà `start_duration` et `stop_duration` ; un premier repas noté qui arrête un jeûne. Avec, une condition qui dit si un chronomètre tourne (`state.running`), non vérifiée : le toucher du coucher qui prévient quand le jeûne ne tourne pas.
- Les liens d'un événement dans la config de sa zone : sous chacun, ce qui l'émet et ce qui l'écoute (les Tâches, les routines, les outils qui préviennent), que l'app connaît déjà (`EventUses`, qui refuse la suppression d'un événement utilisé).
- L'occurrence d'un questionnaire ouvert par sa notification ou sa tuile, dite quand plusieurs attendent (deux en retard, on croit répondre à la dernière) : sur l'écran de saisie (« Prévu il y a 2 jours · 1 sur 2 à remplir »), ou un écran intermédiaire, la liste « À remplir », quand plusieurs attendent.
- Le champ Image : la galerie comme affichage d'un outil (la grille des premières images de ses entrées).
- Le relais de l'accès externe (le projet `relay`) servi à d'autres : il n'a pas de licence aujourd'hui.
- Révision : la prévision des jours à venir, la liste des cartes et leur état, les réponses d'une ligne disparue de la source.
- Le texte d'une image d'un message (un ticket) transcrit par un modèle qui lit les images, réglé à part, pour un modèle qui ne les lit pas : modifiable dans son bloc, il part à la place de l'image.
- Un champ obligatoire dans `extra` : une saisie rapide ouvrirait alors la fenêtre d'édition préremplie.
- Les quasi-doublons d'un CHOICE ouvert (« Travail » / « travail » / « boulot ») : aujourd'hui chacun devient une option.
- Corriger une proposition de l'IA avant de la valider, avec le composant de saisie : l'IA apprendrait ce qui a été changé.
- Des modèles d'outils prédéfinis : un catalogue de parties à importer, dont les montages du Parcours (`docs/TOOLS.md`, « Path », seul l'Objectif étant dans le guide de conception).
- Lire un long texte du connecteur MCP par section (le sommaire des titres `##`, puis une section par son titre), en plus des tranches.
- Un modèle sous la classe 30B, ou dans l'app sur le téléphone (la campagne 1 du banc : `docs/AI.md`) : un prompt par portée de tâche plutôt que par taille de modèle, une session bornée à une zone ou un outil, le forçage par schéma seul, des exemples choisis selon la demande, un aiguillage vers un mini-prompt, l'appel de fonctions natif, des modèles mélangés par session, un fine-tuning léger en dernier recours — aucune piste mesurée.
- Des valeurs de champs de l'utilisateur recopiées dans chaque occurrence d'une série d'Agenda.
- Retenir un fichier sans le posséder (un historique qui le nomme, le fichier gardé tant qu'il le nomme) : une table `file_retentions` (`file_id`, `reason`, ce qui retient), le propriétaire d'un fichier qui ne l'emporte plus en partant (`ON DELETE SET NULL`), ce qui n'est plus que retenu listé par raison avec sa taille et libéré ; premier usage, une séance passée qui rejoue le média de chaque étape. Aujourd'hui un fichier n'a qu'un propriétaire, et une séance note d'où venait chaque média en texte.
- L'outil Révision, plus tard : le calcul aux valeurs tirées au hasard (des variables dans l'énoncé, la bonne réponse en formule, `FieldDraw` et les formules des champs calculés existant), l'import d'un paquet Anki (recto-verso, trous, images masquées, médias, historique FSRS ; un CSV passe déjà par l'IA), un ordre des nouvelles par raccourci, un échiquier dessiné depuis sa notation.
- Un pointeur touché dans un message ouvre sa cible.
- Un Repère qui ne se montre qu'à certains moments (le soir, le dimanche).
- Dupliquer un outil avec ses entrées (une Liste de courses avec ses articles), la duplication ne copiant que la config ; pour un Parcours, partager son plan seul : le dupliquer avec ses entrées, ouvrir dans la copie un passage qui copie le plan du courant, supprimer les autres, exporter.
- Lier un dossier entier à un outil, une entrée par fichier : aujourd'hui les fiches se créent une à une, par le connecteur.
- Changer le pas de la série d'une variable change le sens de ce qui la lit (un compte de jours devient un compte d'heures) : le dire au changement, comme la confirmation d'une suppression dit ce qui dépend de la chose.
- Le moment où une brique d'un Parcours entre dans un état : un réglage « À l'entrée » par état, un son (aucun, réussite, alerte, neutre, chaque thème fournissant le sien) et un battement de la boîte dans sa couleur, le ton choisi par l'auteur, l'outil ignorant toujours le sens d'un état (`docs/TOOLS.md`, « Path »).
- L'ordre des Notes et des Listes trié par des champs (la brique Tri, `SettingNode.Sort`, comme les Fiches), à la place de l'ordre manuel dans chaque section : écarté du regroupement du 2026-12-11 faute de besoin, ajoutable comme option de l'ordre sans rien casser.

## Écarté

- Une date « traité jusqu'au » gardée par outil pour qu'une séance prévue par l'horaire, supprimée, ne soit pas recréée par le planificateur (2026-12-23) : d'après le code, non essayé, supprimer la dernière séance issue de l'horaire la fait revenir au passage suivant ; le Questionnaire a le même calcul (`SequenceScheduler`, `QuestionnaireScheduler`). Laissé tel quel.
- Les dossiers à étapes et le TCS parmi les questions à réviser (2026-12-18) : propres à l'examen de médecine ; une ligne par étape les contourne (`docs/TOOLS.md`, « Study »).
- Le noir parmi les couleurs nommées (`TagColor`), pour une case « au pire » au-delà du rouge (2026-12-14) : noir, il disparaît sur un fond sombre ; éclairci, il devient le gris, qui existe déjà.
- Une pile en liste, chaque boîte d'une partie à la largeur de son cadre, le nom à gauche, la valeur à droite, la jauge sur toute la largeur (2026-12-05) : seule une partie d'une boîte pourrait le faire, des boîtes côte à côte restant des boîtes, et le même dessin parlerait deux langages ; les parties d'une pile, déjà à la même largeur, se lisent en bandes égales. Une liste voulue serait un autre affichage de tout le Parcours, comme le Plan.
- L'IA qui crée un fournisseur (« Recette sur GitHub » demandé par l'IA d'un autre utilisateur, le 2026-11-27) : aucune commande de l'IA ne touche aux fournisseurs ; la création finirait sur l'écran de toute façon, le jeton n'étant jamais lu ni écrit par l'IA ; le gain, deux champs non secrets.
- « Selon le contenu » comme taille par défaut d'une tuile (2026-11-30) : une tuile qui grandit avec ses entrées (Liste, Journal, Notes) deviendrait très longue ; la taille se choisit.
- Une Séance d'un autre outil qui démarre pendant qu'une Séance attend « Terminer la séance » (`to_finish`) : le blocage de toute l'app est gardé tel quel (2026-11-28).
- `step` pour un champ Nombre : `step` est l'écart entre deux crans du curseur d'une échelle ; un nombre se tape, sa précision est `decimals`.
- Accepter un identifiant court (8 caractères) en entrée : l'app rend toujours l'id entier (vérifié le 2026-11-27 dans `app_context` et `history`), les 8 caractères vus par une IA sont sa propre abréviation ; accepter un préfixe, c'est deviner.
- Obliger le client MCP à lire le schéma avant d'écrire : chaque écriture est validée, un refus dit quoi corriger.
- Un seul calcul du prochain envoi : Messages stocke des envois que l'utilisateur voit, une routine n'a qu'une heure.
- Un Suivi « étiquette » : le type « choix » le couvre.
- Le nombre d'entrées en attente sur la tuile, au lieu du point : le résumé des tuiles donne déjà ce compte.
- Un fichier joint au message de départ d'une routine : un pointeur vers un outil qui garde le contenu fait mieux, relu à chaque exécution.
- Un bouton qui émet un événement : une Tâche qui émet, lancée à la main, est ce bouton ; des valeurs à saisir au moment d'appuyer passent par une entrée écrite, qu'une Tâche écoute.
- Un déclencheur « à une date des données » (3 jours avant une péremption, un anniversaire) : une condition sur un comptage (« entrées dont la date approche > 0 ») le couvre. Ses limites, à rouvrir sur un cas qui gêne : un second élément ne repart pas tant que le premier attend, ce qui revient chaque année ne se dit pas en filtre, la précision est celle du tic.
- Un délai minimum entre deux départs d'un déclencheur : il ralentit une boucle sans l'arrêter, et les départs arrivés pendant, jetés ou regroupés, font plus de cas tordus qu'ils n'en règlent ; le plafond par chaîne arrête les boucles, le budget du jour les routines chères.
- Un « quand ? » qui n'écoute que des événements, écritures et conditions transformées en événements ailleurs : ça doublerait le « quand ? » ; une Tâche d'une étape « émettre » fait la règle « ceci arrive → émettre ».
- Une condition pour les rendez-vous de l'Agenda (« prochain Yoga ≤ dans 10 min ») : en retard du tic, aveugle au second de deux rendez-vous proches ; le rappel de l'Agenda émet.
- Interdire qu'une même chose repasse dans une chaîne : bloque le va-et-vient voulu entre deux routines et une Tâche qui aiguille.
