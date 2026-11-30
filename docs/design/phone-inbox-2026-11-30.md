# La worklist de la 0.9.14 (2026-11-30)

Les retours arrivés après la 0.9.13, ceux de l'utilisateur et ceux d'un nouvel utilisateur, triés le 2026-11-30. Ce fichier tient l'avancement : chaque point dit où il en est, « à faire », « à discuter », « décidé » ou « fait ». La 0.9.14 sort une fois tous les points faits. Les points laissés pour plus tard sont dans `TODO.md`. Le tri précédent est `docs/design/phone-inbox-2026-11-28.md`.

## Reprise

Où on en est le 2026-11-30 : tout est codé (1 à 13 et 15 ; 14 écarté), rien n'est vu sur le téléphone. La suite complète (`./run test`) a tourné une fois, avec 5 échecs et 3 contrôles de sources en défaut : un échec reste, admis (la démo sans Parcours, `docs/design/phone-inbox-2026-11-28.md`, 2.5) ; le reste est corrigé et vérifié par les seuls tests et contrôles concernés, la suite n'ayant pas retourné depuis. Depuis, la fenêtre d'une brique du Parcours et l'état par défaut (migration 131, `docs/design/path-flow.md`, « Les états d'une brique »), seuls leurs tests lancés. Prochain geste : la passe sur le téléphone (`TODO.md`, « À passer sur le téléphone ») et ce que dit le point 11.

## La méthode

- Tout sur `develop`, un commit par intention, chaque commit compilant (`./run compile`) ; la suite complète (`./run test`) une seule fois, à la fin de l'ensemble.
- Dans le même commit que le code : la doc durable, les textes dans les deux langues, ceux de l'IA. Un point fait est réduit ici à une ligne et son commit, ses garanties devenues tests ; ce qui ne se voit que sur le téléphone va dans « À passer sur le téléphone » de `TODO.md`.
- Un choix non prévu se note sous son point, non tranché, et le point suivant avance s'il n'en dépend pas.
- Ce fichier est public : ni nom ni donnée personnelle.

## A. À coder

1. **Le plantage `Key "(TITLE, :)" was already used`** — fait : `UI.FittedText` mesure un mot sous sa place, plus sous le mot lui-même. Non reproduit avant ni essayé sur le téléphone ; la clé du logcat est celle que le code formait.
2. **Un import de pack d'icônes refusé laisse un pack cassé** — fait : le pack est relu avant d'être écrit, par la seule porte de toutes les écritures (`IconPacks.write`), un `pack.json` mal formé refusé en clair, « Remplacer » proposé quand l'id existe. Les packs que la 0.9.13 a écrits illisibles sont supprimés au lancement, avant leur première lecture (`IconPacks.deleteUnreadable`) : leur import avait été refusé, aucune icône de l'app ne peut les nommer. Décidé avec l'utilisateur : supprimer plutôt que réparer, plus simple et plus sûr ; retirer cette suppression dès la version qui suit la 0.9.14 (`TODO.md`). Essayé le 2026-11-30 sur l'app principale : la 0.9.13 plantait avec un pack ainsi fait, le build corrigé l'a rouverte. Noté, non tranché : un pack dont les icônes nomment des catégories qu'il ne déclare pas s'ouvre sans elles (`IconBrowser`), la recherche seule les trouvant. Garanties : `IconPacksTest`.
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

11. **Le Parcours** — codé : la refonte d'ensemble est dans `docs/design/path-flow.md`, dont une section dit ce qui s'écrit autrement et reste à juger. Rien vu sur le téléphone ; restent la preuve (un Parcours monté à la main), les textes de la config à juger sur les écrans, et le temps de lecture de 365 passages à mesurer.
12. **Les icônes** — fait : un seul navigateur (`IconBrowser`, `docs/UI.md`) pour Réglages › Icônes (section « App ») et pour le sélecteur, qui garde ses icônes suggérées en tête. La recherche couvre tous les packs, où qu'on soit. Un nom de Lucide n'est dit employé par un outil que sous une clé d'icône de sa config. À voir sur le téléphone. Noté, non tranché : avec Lucide seul, le sélecteur ouvre sur une liste d'un seul pack, un toucher de plus qu'avant pour ses catégories.
13. **La marge de la page fournie par le thème** — fait : le débordement (`gridReachPx`) supprimé, en retro la marge est ce que laisse la page découpée en cellules entières, 2 pixels du dessin au moins (`RetroGrid.edgePx`, `RetroEdgeTest`). À voir sur le téléphone, les 2 pixels à ajuster.
14. **« Selon le contenu » comme taille par défaut d'une tuile** — écarté le 2026-11-30 : rien ne change.
15. **Un fournisseur d'IA de repli** — fait (`docs/AI.md`, « Who calls what », migration 129, `ProviderFallbackTest`, `InUseTest`) : premier choix et choix de repli dans les Réglages et sur une routine, pris par une exécution sur `REFUSED`, `CONFIG` ou un second `EMPTY`, une fois, jusqu'à sa fin, dit dans l'exécution. Une routine dont le premier choix est supprimé est vidée et éteinte ; avec le dernier fournisseur, celles sur le choix des Réglages aussi (écrit ainsi faute de fournisseur à appeler). `CREATE_ROUTINE` n'exige plus `provider_id`. Jamais essayé avec un vrai fournisseur.
