# La worklist de la 0.9.14 (2026-11-30)

Les retours arrivés après la 0.9.13, ceux de l'utilisateur et ceux d'un nouvel utilisateur, triés le 2026-11-30. Ce fichier tient l'avancement : chaque point dit où il en est, « à faire », « à discuter », « décidé » ou « fait ». La 0.9.14 sort une fois tous les points faits. Les points laissés pour plus tard sont dans `TODO.md`. Le tri précédent est `docs/design/phone-inbox-2026-11-28.md`.

## La méthode

- Tout sur `develop`, un commit par intention, chaque commit compilant (`./run compile`) ; la suite complète (`./run test`) une seule fois, à la fin de l'ensemble.
- Dans le même commit que le code : la doc durable, les textes dans les deux langues, ceux de l'IA. Un point fait est réduit ici à une ligne et son commit, ses garanties devenues tests ; ce qui ne se voit que sur le téléphone va dans « À passer sur le téléphone » de `TODO.md`.
- Un choix non prévu se note sous son point, non tranché, et le point suivant avance s'il n'en dépend pas.
- Ce fichier est public : ni nom ni donnée personnelle.

## A. À coder

1. **Le plantage `Key "(TITLE, :)" was already used`** (0.9.13, thème metro, Android 17) — à faire. `UI.FittedText`, qui choisit la taille d'une valeur sur une tuile, mesure chaque mot sous la clé « taille + mot » : un mot présent deux fois donne deux clés identiques. Non reproduit.
2. **Un import de pack d'icônes refusé laisse un pack cassé** — à faire. Un `pack.json` aux catégories en mots (`["nature"]`) au lieu d'objets `{"id", "icon"}` : `IconPacks.import` écrit le dossier avant de relire l'index par `IconIndex.parse`, qui lève ; le pack n'est ni listé, ni remplaçable, ni supprimable, et un réimport répond que l'id existe déjà. Une pile reçue montre `IconPacks.all()` qui plante pendant l'affichage, jusque dans l'écran qui signale un plantage. Demandé : valider avant d'écrire, dans `import` et `addIcons`, catégories comprises, avec un refus lisible ; proposer « Remplacer » quand l'id existe ; pouvoir supprimer un pack illisible ; un test (refus, aucun dossier écrit, `all()` inchangé). À trancher avec l'utilisateur, car c'est un mécanisme de repli : un pack déjà illisible sur le téléphone, sauté, noté au journal et listé « illisible » avec Supprimer.
3. **Le journal du même rapport** — à faire. Le texte `shared_reference_kind_row` n'existe pas, alors que la sorte « ligne » est proposée dans la config d'un champ Référence ; `Validation failed for extra_fields: $.extra_fields[0].type: missing`, à comprendre.
4. **L'icône d'une variable, invisible dans le sélecteur de pièces** d'une tuile de zone, visible une fois la variable choisie — à faire.
5. **La bordure des boîtes coupée sur les bords d'un Schéma**, comme s'il manquait quelques pixels, vue en retro et en cosy — à faire.
6. **Les images d'une entrée par le connecteur** — à faire. `IMAGES` refuse hors d'une conversation de l'app (`image_error_no_conversation`, `FileService`).
7. **Toucher hors d'une fenêtre de saisie la ferme sans prévenir**, même remplie (une note par exemple) — à faire : prévenir.
8. **Un groupe vide de l'accueil** — à faire : un bouton pour y ajouter une zone, comme le « + » du haut, le groupe prérempli.
9. **Le Suivi n'a pas de réglage pour l'affichage de ses éléments sur sa tuile**, alors que d'autres outils en ont un (Notes, Liste…) — à faire.
10. **`./run bugs`** — à faire, après 6 : ranger selon la Portée (« Setup perso » dans sa section de `TODO.md`, le reste dans « En provenance du tel »), copier les images dans `tmp/` et les référencer. Avec lui, `./run retrace` qui décode une pile arrivée sur une seule ligne, coupée à chaque « at ».

## B. À discuter, puis coder

11. **Le Parcours** — à discuter, ses points ensemble, en commençant par 11.1 dont d'autres dépendent :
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
12. **Les icônes** — à discuter. Un menu à elles dans les Réglages, hors d'« Interface utilisateur » ; naviguer dans chaque pack, avec une recherche qui filtre tout le reste et un affichage par catégorie ; mettre en commun le code avec le sélecteur d'icône, et peut-être l'aligner sur la même forme.
13. **La marge de la page fournie par le thème**, à la place du réglage par lequel un thème laisse ses tuiles mordre sur la marge (`ThemeContract.gridReachPx`, `5cce0ca65`) ; le retro garde le plus de place possible, avec un minimum (5 px ?) — à discuter.
14. **« Selon le contenu » comme taille par défaut d'une tuile** — à discuter.
15. **Un fournisseur d'IA de secours** — à discuter, l'idée est à expliquer par l'utilisateur.
