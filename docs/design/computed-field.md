# Un champ calculé

Conçu le 2026-12-13 ; tout est codé, rien n'est vu sur le téléphone. Un champ qu'on ne remplit pas : une formule sur les autres champs de l'entrée, à travers une référence aussi, calculée à chaque lecture, jamais stockée. Cas réels du 2026-12-12 : l'âge d'une personne depuis sa naissance, les kcal de chaque aliment noté (la même formule vit aujourd'hui dans cinq variables, une par nutriment), les jours avant une péremption, une allure.

## Ce qui existe

- Le langage et son calcul (`Formula`, `FormulaType`) : `+ - × ÷`, `hours`, `minutes`, `seconds`, `now`, `min`, `max`, `day_at`.
- Le calcul sur une entrée (`VariableEvaluator.perEntry`) : un nom lit `data.<nom>`, sinon `extra.<nom>` ; `aliment.kcal_100_g` suit une référence, un pas. Il n'y lit ni variable ni date sans heure, et tout champ manquant est un échec qui nomme l'entrée.
- Les filtres, le tri et les pages d'une lecture se font en SQL (`EntryFilters.select`) ; un tri en mémoire existe (`EntrySort.ordered`), pour les séries d'une variable.

## Décidé

- **Il se range dans une liste à part de la config**, `computed_fields`, lue sous `computed.<nom>` (2026-12-13) : tout ce qui remplit, vérifie, migre ou écrit un champ lit `extra_fields` (formulaires, import, questionnaire, IA), et aucun n'a à apprendre qu'un champ ne se remplit pas. Limite acceptée : il se montre après les autres champs ; un réglage de place pourra s'ajouter. Écarté : une clé `formula` dans `extra_fields`, que chaque lecteur de la liste devrait écarter.
- **L'instant où une variable de la formule se lit est un réglage du champ calculé** (2026-12-13) : au moment de l'entrée (`timestamp`), par défaut, ou au moment où l'on regarde. Un repas garde la part de la cible de son jour ; une fiche (une personne, un aliment), dont la date n'est souvent que celle de sa création, se compare à la cible d'aujourd'hui. Un seul réglage pour toute la formule, montré seulement quand elle lit une variable. Limite : une cible écrite en dur dans la variable n'a pas d'ancienne valeur, les deux choix donnent alors la même.
- Le reste ne dépend pas de ce réglage : un champ de l'entrée est celui noté, un champ à travers une référence celui de la fiche aujourd'hui (corriger un aliment corrige les repas passés), `now()` le moment où l'on regarde.

## Proposé

- **Son type** : déduit de la formule comme pour une variable (`FormulaType.deduce`), corrigeable (une unité, des décimales, une allure en durée).
- **Une valeur manquante** : rien d'affiché, jamais 0 ni un résultat partiel ; la fiche de l'entrée dit quel champ manque.
- **Deux fonctions sur des jours**, qui acceptent une date sans heure comme un instant (pris à son jour dans le calendrier de l'utilisateur) : `years(de, à)`, les années révolues, et `days(de, à)`, les jours entiers, négatifs si la seconde est avant. `years(naissance, now())`, `days(now(), peremption)`. Partout ailleurs, une date sans heure reste refusée. Une naissance un 29 février compte le 28 les années sans 29, comme `YearlyDays`.
- **Où il se calcule** : dans `tool_data.get`, les références d'une page lues ensemble, pas une par entrée. Seulement si on le demande, s'il se montre ou s'il trie.
- **Trier dessus** : les entrées filtrées toutes lues, calculées, ordonnées en mémoire, puis la page prise. Le coût croît avec le nombre d'entrées de l'outil : à mesurer sur le plus gros outil réel avant de l'offrir partout.
- **Écrire dedans** : refusé, à l'utilisateur comme à l'IA, en disant qu'il se calcule. Son schéma le dit à l'IA, en lecture seule.
- **Un champ lu par une formule ne se supprime pas** tant qu'elle le lit : refusé en nommant le champ calculé, comme une condition de questionnaire.
- **Une formule ne lit pas un autre champ calculé** au premier pas : pas d'ordre ni de boucle à gérer. Les cinq nutriments n'en ont pas besoin.

## Dans l'ordre

1. `years` et `days`, dans les formules des variables aussi. **Fait le 2026-12-13**, `annees` et `jours` à l'écran.
2. `computed_fields` : la config, son contrôle, le calcul dans `tool_data.get`, l'entrée, la table. **Fait le 2026-12-13**, pas vu sur le téléphone : Fiche, Suivi, Liste, Notes, Journal, Agenda (`showsComputedFields`) ; la table d'une Fiche trie déjà dessus, en mémoire. Son type se choisit (Nombre, Durée) au lieu de se déduire : une durée déclarée en nombre est refusée. Les tuiles ne le montrent pas.
3. Le tri. **Fait le 2026-12-13** : toutes les entrées filtrées calculées et ordonnées en mémoire, puis la page prise ; jamais mesuré sur un gros outil.
4. Une variable dans la formule, et son réglage `variables_at`. **Fait le 2026-12-13.** Une lecture ne calcule que les champs qu'on lui demande, et une boucle entre une variable et un champ calculé est refusée à l'écriture.
5. Une lecture qui le prend comme un autre champ (somme, moyenne, graphique) : les cinq formules de nutriments ne vivent alors plus que sur l'aliment noté. **Fait le 2026-12-13**, graphique compris. La valeur est gardée entière et n'est arrondie qu'à l'affichage : une somme d'arrondis ne serait pas la somme.

## Hors de portée

- Filtrer ou poser une condition dessus ; une formule qui lit un autre outil (le dernier contact d'une personne).
