# La worklist de la 0.9.14 (2026-11-30)

Les retours arrivés après la 0.9.13, ceux de l'utilisateur et ceux d'un nouvel utilisateur, triés le 2026-11-30. Ce fichier tient l'avancement : chaque point dit où il en est, « à faire », « à discuter », « décidé » ou « fait ». La 0.9.14 sort une fois tous les points faits. Les points laissés pour plus tard sont dans `TODO.md`. Le tri précédent est `docs/design/phone-inbox-2026-11-28.md`.

## Reprise

Où on en est le 2026-11-30 : le groupe A (1 à 10) est codé, le groupe B entièrement discuté et rien n'en est codé. Prochain geste : le 13 (le retro : `spacing(EDGE)`, `gridReachPx` et `SmallItemIcon` de `RetroTheme`, `reaching` de `GridLayout` et `GridWide`), puis 12, 15 et 11. La suite complète (`./run test`) n'a pas tourné : elle se lance une fois tout codé.

## La méthode

- Tout sur `develop`, un commit par intention, chaque commit compilant (`./run compile`) ; la suite complète (`./run test`) une seule fois, à la fin de l'ensemble.
- Dans le même commit que le code : la doc durable, les textes dans les deux langues, ceux de l'IA. Un point fait est réduit ici à une ligne et son commit, ses garanties devenues tests ; ce qui ne se voit que sur le téléphone va dans « À passer sur le téléphone » de `TODO.md`.
- Un choix non prévu se note sous son point, non tranché, et le point suivant avance s'il n'en dépend pas.
- Ce fichier est public : ni nom ni donnée personnelle.

## A. À coder

1. **Le plantage `Key "(TITLE, :)" was already used`** — fait : `UI.FittedText` mesure un mot sous sa place, plus sous le mot lui-même. Non reproduit avant ni essayé sur le téléphone ; la clé du logcat est celle que le code formait.
2. **Un import de pack d'icônes refusé laisse un pack cassé** — fait : le pack est relu avant d'être écrit, par la seule porte de toutes les écritures (`IconPacks.write`), un `pack.json` mal formé refusé en clair, « Remplacer » proposé quand l'id existe. Les packs que la 0.9.13 a écrits illisibles sont réparés au lancement, avant leur première lecture (`IconPacks.repairCategories`) : leurs catégories mal formées retirées, leurs icônes gardées. Décidé : réparer plutôt que sauter ou supprimer, et retirer la réparation dès la version qui suit la 0.9.14 (`TODO.md`). Garanties : `IconPacksTest`.
3. **Le journal du même rapport** — fait pour `shared_reference_kind_row`, le texte ajouté. `extra_fields[0].type: missing`, lu dans le code : le refus normal d'un champ enregistré sans type (`VariantErrors`), dont le message est écrit avec un chemin technique. Non vérifié : ce que l'écran en montre. Noté, non tranchés : montrer un refus de config par le nom du champ ; la sorte « Ligne d'une vue » offerte à un champ Référence, que le sélecteur de choses ne sait pas parcourir.
4. **L'icône d'une variable, invisible dans le sélecteur de pièces** — fait : `references.choices` ne la donnait pas. À voir sur le téléphone.
5. **La bordure des boîtes coupée sur les bords d'un Schéma** — fait : le dessin garde autour de lui la place d'une bordure (`DiagramSceneBuilder.borderRoom`, `DiagramReadoutTest`) ; à voir sur le téléphone, en retro et en cosy.
6. **Les images d'une entrée par le connecteur** — fait (`docs/EXTERNAL_ACCESS.md`, `McpServerTest`, `AccessTest`) ; jamais essayé avec une vraie IA. Non tranché : les bornes par réponse (700 Ko par le relais, 3 Mo par le nœud), choisies sans mesure. Un effet de plus : une routine sous masque d'accès peut montrer les images des outils qu'elle lit, ce qui lui était refusé.
7. **Toucher hors d'une fenêtre de saisie la ferme sans prévenir** — fait pour toutes les fenêtres de saisie de l'app (`docs/UI.md`, « Leaving a window without saving ») : un toucher à côté ou le retour demande si on ferme sans enregistrer, dès que quelque chose y a été saisi ; le bouton Annuler ferme sans demander. À voir sur le téléphone, aucun test.
8. **Un groupe vide de l'accueil** — fait : « Ajouter une zone », le groupe prérempli (`Place.CreateZone(group)`), hors du mode Ranger. À voir sur le téléphone. Non tranché : la même chose dans un groupe d'outils vide, sur la page d'une zone.
9. **Le réglage des éléments d'un Suivi sur sa tuile** — fait : leur largeur (par moitiés ou pleine) et leurs lignes, 2 à 10, les boutons d'un raccourci ne tenant pas sur une (`ItemSpec`). À voir sur le téléphone.
10. **`./run bugs`** — codé : chaque entrée rangée par sa Portée, ses images copiées dans `tmp/inbox/` (une entrée dont une image n'arrive pas reste sur le téléphone, entière), une pile de plantage mise dans un fichier ; `./run retrace` décode une pile arrivée sur une seule ligne (vérifié sur celle du point 2, même résultat qu'en lignes). Le rangement est vérifié hors téléphone ; la lecture et les images ne le seront qu'avec la 0.9.14 installée, l'app installée refusant `images`.

## B. Discuté le 2026-11-30, à coder

L'ordre : 13, 12, 15, puis 11.

11. **Le Parcours** — décidé, à coder : la refonte d'ensemble est dans `docs/design/path-flow.md` ; les points d'origine :
    1. Deux modes, plan et usage, qui ne montrent pas la même chose : les boutons d'édition en mode plan seulement ; en mode usage, la vie du parcours (toucher une tuile ouvre le choix de l'état, ou « montrer les détails »). Une idée parmi d'autres, à explorer.
    2. Le plan ne s'édite qu'après le démarrage, sans doute avant le premier démarrage seulement : pas intuitif.
    3. Dans l'éditeur de plan, modifier la brique passe par le bouton d'édition en haut à droite, une mauvaise place : un bouton nommé, qui cite la brique, ou introduit par un libellé.
    4. Les boutons d'état d'une étape. « Revenir à ouvert » et « Annuler fermer » : préciser ce que chacun fait à l'historique (le retire, ou y ajoute un mouvement). Annuler neutre, un bouton d'état dans sa couleur avec son icône. « Revenir à ouvert » ne se comprend pas. Proposé : tous les boutons d'état ensemble, sous la même forme, actifs ou non, « (auto) » et neutre pour un état qui ne se note pas. Options à discuter.
    5. Les sélecteurs : « peut contenir » et les cas semblables choisis parmi les sortes déjà écrites, la liste à jour pendant la saisie ; aujourd'hui le nom affiché tapé n'est pas reconnu, et le nom interne n'est montré nulle part. Est-ce que cela règle tout ?
    6. Choisir la sorte de la racine, qui impose de créer cette sorte d'abord : peu intuitif, comment le faire comprendre ?
    7. Faut-il des états pour chaque sorte ? Un état par défaut (« non spécifié ») quand on n'en veut pas ?
    8. Les liens : « attend » à remplir, un mot trop spécifique ; en lecture, dire la provenance et la destination, dans les deux sens (« lien “ouvre” depuis : A » sur B, « lien “ouvre” vers : B » sur A).
    9. Le résumé de la tuile, seulement s'il ne fait pas perdre de place ; autrement, une autre façon de dire ce statut, et de montrer l'état de la racine (arrière-plan à sa couleur, icône, libellé ou pastille au coin du schéma).
    10. Des textes courts qui décrivent mieux les champs de la config, dans le style de `docs/WRITING.md`, à valider avec l'utilisateur.
12. **Les icônes** — décidé, à coder. Une entrée à elles dans Réglages, section « App ». Un seul navigateur pour l'écran et pour le sélecteur : une recherche en haut qui filtre tout, les packs, puis les catégories. Un toucher choisit dans le sélecteur ; sur l'écran, il ouvre l'icône (son nom, ce qui l'emploie, la supprimer si son pack est importé). La gestion d'un pack (renommer, ajouter, « Chaque thème le redessine », supprimer) est en tête du pack ouvert ; la page d'accueil est la liste des packs sous la recherche.
13. **La marge de la page fournie par le thème** — décidé, à coder. Le thème la fournit déjà (`Spacing.EDGE`) : le débordement (`ThemeContract.gridReachPx`, `5cce0ca65`) est supprimé, et en retro la marge devient ce que laisse la page découpée en cellules entières, 2 pixels du dessin au moins, à ajuster sur le téléphone. Les autres thèmes ne changent pas.
14. **« Selon le contenu » comme taille par défaut d'une tuile** — écarté le 2026-11-30 : rien ne change.
15. **Un fournisseur d'IA de repli** — décidé, à coder.
    - Réglages : sur un fournisseur, « Premier choix » et « Choix de repli », deux marques du même nom ; « Par défaut » disparaît. Aucun repli au départ. Supprimer le repli vide le réglage ; supprimer le premier choix demande toujours par qui le remplacer. Une routine dont le premier choix est supprimé est vidée (« Comme dans les Réglages ») et éteinte, comme aujourd'hui ; son choix de repli supprimé est seulement vidé (décidé le 2026-11-30).
    - Une routine : deux champs facultatifs du même nom, indépendants ; vides, ils disent ce qui s'applique, « Comme dans les Réglages : Claude ». Rien de particulier si le repli est le même fournisseur que le premier choix. Une routine sans fournisseur prend celui des Réglages, là où c'est aujourd'hui un problème signalé.
    - Le repli est pris sur un refus (`REFUSED`), un réglage invalide (`CONFIG`) et une réponse vide deux fois de suite (`EMPTY`) ; jamais sans réseau (`NETWORK`), sur une réponse perdue (`LOST`, peut-être facturée) ni au budget du jour atteint.
    - Au milieu d'une exécution : le repli la continue jusqu'à sa fin. Vérifié dans le code le 2026-11-30 : l'historique part en texte à tout fournisseur, sans bloc de raisonnement ; « Recette sur GitHub » repart d'un nouveau job avec l'historique entier ; des images qu'il ne lit pas sont refusées avant l'appel, un réglage invalide, et l'exécution s'arrête.
    - Une conversation : rien, ni bascule ni bouton, le fournisseur se change à la main.
    - L'exécution le dit toujours : le premier choix, son échec, qui a répondu. Pas de repli du repli.
