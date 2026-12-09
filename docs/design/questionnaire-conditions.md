# Questionnaire : une question posée selon une condition

Conçu le 2026-12-09. Une question d'un questionnaire n'est posée que si sa condition est vraie (« La saisie du jour est-elle fiable ? » oui → la question qui la double est sautée). Aujourd'hui, toutes les questions passent, une par écran, dans l'ordre.

## Usages visés

- Sauter une question selon une réponse d'avant.
- Poser une question selon les données de l'app : « À quelle heure as-tu fini ? » seulement si aucun toucher « fermer » n'est noté aujourd'hui dans le Suivi qui le tient.
- Un seul questionnaire au lieu de trois (matin, midi, soir) : chaque question selon le moment de l'invitation.
- Une question qui revient à chaque invitation tant qu'elle n'a pas de réponse aujourd'hui : sa condition, « le nombre d'entrées de ce questionnaire, aujourd'hui, où ce champ est présent = 0 ». Les données s'en souviennent, rien d'autre.

## Décisions

- **Une condition par question, pas de saut.** L'ordre reste celui de la liste ; une condition fausse saute la question. Pas de « aller à la question 5 » : la liste deviendrait un graphe (boucles, questions jamais atteintes, Précédent ambigu). « Si non, terminer ici » s'écrit en répétant la condition sur les questions suivantes ; s'il devient fréquent, une section (des questions qui partagent une condition) le fera, sans graphe.
- **Rangée dans la config du questionnaire**, `ask_if` : `{"<champ>": <condition>}`, la brique Condition telle quelle (`{"all"}` et `{"any"}` compris). Pas sur la définition du champ : la condition ne vaut que pour le passage, jugée une fois en arrivant à la question, quand un formulaire jugerait à chaque frappe ; aucun besoin relevé ailleurs. Si un formulaire en a besoin un jour, la condition passera sur le champ, la brique restant la même.
- **Les côtés possibles** : une question placée avant (`Side.Field` sur `extra.<champ>` de l'entrée en cours, qui existe déjà) ; le moment dont parlent les réponses, `state.planned_at`, par sa partie (`{"field": "state.planned_at", "part": "TIME"}` ou `"WEEKDAY"`, l'extraction conçue à part, en cours de codage) ; une variable, une lecture, une constante. Pas `timestamp`, qui est le moment où l'on a rempli : une invitation de 8 h remplie à 14 h pose les questions du matin.
- **Jugée en arrivant à la question**, toujours, quel que soit le côté : une réponse d'avant n'existe qu'à ce moment. Pas de jugement au lancement pour les données de l'app : une même condition peut mêler les deux sources, et un passage planifié repris le soir n'a pas de lancement unique.
- **Précédent** ramène à la dernière question posée dans ce passage, jamais à une question sautée.
- **Reprise** d'un passage planifié : à la première question sans réponse dont la condition est vraie maintenant.
- **Une réponse dont la question devient sautée est effacée**, quand le passage, en avançant de nouveau, juge la question sautée (une réponse d'avant changée après un retour). L'entrée enregistrée correspond toujours au chemin suivi ; une Tâche qui range les réponses ne lit jamais un mélange de deux chemins. Pas de mémoire pour la rendre si l'on revient à l'ancienne réponse.
- **Une question sautée est absente**, comme une question laissée vide ; aucune marque ne les distingue. Une Tâche qui veut savoir relit ce qui a décidé du saut (la réponse d'avant est dans l'entrée). Jamais remplie par sa valeur par défaut : la valeur par défaut ne remplit que la question affichée, ce qui tient déjà.
- **L'entrée en cours est exclue des lectures de ses propres conditions.** Elle se lit par ses champs, jamais par une lecture. Sans ça, une question à « pas encore répondue aujourd'hui », répondue puis revue après un Précédent, se compterait elle-même, serait sautée et sa réponse effacée. Même règle pour le passage planifié (entrée déjà enregistrée) et celui lancé à la main (pas encore). Moyen : un élément du contexte de coroutine portant l'id de l'entrée, sur le modèle de `ReadingScope`, posé autour du jugement ; la requête des entrées l'applique (`AND id != ?`) dans `ToolDataService.getEntries` et dans `Views` (la série d'une variable), si bien qu'une variable qui lit le questionnaire l'exclut aussi sans le savoir. **À vérifier avant de coder** : qu'aucune autre porte ne lit les entrées.
- **Pendant un passage lancé à la main**, l'entrée en cours porte déjà son `planned_at` (le moment dont elle parle), posé aujourd'hui seulement à l'enregistrement final (`QuestionnaireToolType.START`) : une condition sur le moment doit pouvoir le lire.
- **Un seul juge : `questionnaire.next`**, pour l'écran et l'IA. En entrée, l'entrée en cours (`id`, passage planifié) ou les réponses déjà données (passage lancé à la main), et la question où l'on en est ; en sortie, la prochaine question à poser ou « terminé », et les questions sautées en route dont la réponse est à effacer. L'écran l'appelle à chaque « Suivant », l'IA (la routine de réponse à côté du questionnaire) avant chaque question.
- **Rien n'est vérifié à l'écriture** : `update_data` qui porte la réponse d'une question dont la condition est fausse n'est pas refusé. La condition décide de ce qu'on demande, pas de ce qui est valide ; la rejuger à l'écriture la lirait à un autre moment.
- **Config** : « Seulement si » sous chaque question, dans la page de sa définition, avec `ConditionSetting` ; comme côtés, les questions d'avant seulement, `state.planned_at` et ses parties, les variables, les lectures, les constantes. Une condition cassée (elle lit une question placée après elle, elle-même, ou une question supprimée) est refusée à l'enregistrement, en nommant la question et ce qu'elle lit ; rien n'est réparé d'office. La vérification rejoint celle des autres conditions d'une config (`ConfigConditions`, `ConditionCheck`), avec une règle de plus : un `Side.Field` ne lit qu'une question d'avant. Le formulaire marque la ligne « À compléter ou corriger » avant l'enregistrement.

## Hors de portée

- Une section de questions qui partagent une condition.
- La distinction stockée entre sautée et laissée vide (`state.skipped`).
- La condition sur un champ de formulaire d'un autre outil.
