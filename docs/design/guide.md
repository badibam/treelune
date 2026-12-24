# Refonte du Guide — conception

En cours, ouverte le 2026-12-24. S'appuie sur la démo refaite (`docs/design/demo.md`). Les textes suivent `docs/WRITING.md`.

## Ce qui est décidé

Le Guide a trois parties, dans cet ordre : la visite, les envies, le manuel. Personne n'a besoin d'une IA pour faire la visite.

### La visite

Sept épisodes d'environ deux minutes (à chronométrer). Chacun a un geste à faire et se suffit à lui-même. Le bandeau en bas de l'écran guide.

| Titre | Où | Le geste | Ce qu'on voit |
|---|---|---|---|
| Note un repas de Camille | Cuisine | noter un repas | les calories restantes baissent |
| Allège son entraînement | Atelier, puis Course | noter 3 h de travail | Course attend moins de km et passe au vert |
| Découvre ce qui l'a allégé | Atelier | lire « Comment c'est fait », afficher les tuiles cachées | la Tâche, et son exécution toute récente |
| Occupe-toi d'un plant oublié | Balcon | dire comment va un plant pâli | il reprend sa couleur |
| Cherche ce qui l'aide à dormir | Moi | ouvrir la question sur la course et le sommeil | ce n'est pas net ; l'écran du soir, si |
| Lis une leçon de Giulia | Rome | ouvrir la leçon déjà faite | une IA qui relit la leçon d'avant et écrit la suivante |
| Choisis ce que tu veux faire | le Guide | ouvrir la liste des envies | la visite se termine là |

La fenêtre de fin d'un épisode dit, en phrases entières : qu'il est terminé, ce que le lecteur vient de faire et de voir, ce qu'il fera dans le prochain et combien de temps ça dure. Deux boutons : « Continuer la visite », « Reprendre plus tard ».

Écarté : un troisième bouton qui aiderait à fabriquer le même outil chez soi, un assistant trop compliqué ; des accroches en forme de devinette.

### Les envies

Une envie est une page à lire, sans bandeau : ce que ça apporte, avec l'exemple de Camille ; un bouton pour aller le voir ; cinq étapes au plus pour le faire chez soi, avec le nom exact des boutons ; une ou deux idées pour d'autres sujets. Plus longue, elle est coupée en deux.

Première liste, encore ouverte :

- Noter quelque chose d'un seul toucher (Humeur)
- Voir si je tiens ce que je me suis promis (les 7 jours de Course)
- Avancer vers un but, étape par étape (Vers Rome)
- Ne plus calculer à la main (Cuisine)
- Être prévenu quand un chiffre dépasse une limite (Lever le pied)
- Savoir ce que je n'ai pas regardé depuis longtemps (les plants)
- Répondre à quelques questions chaque soir (Le soir)
- Comprendre ce qui joue sur mon sommeil (Ce qui va ensemble)
- Apprendre et ne pas oublier (Lessico et Ripasso)
- Me faire aider par une IA qui me connaît (Giulia)
- Avoir une page qui me ressemble (le Balcon)

### Le manuel

Complet sur les sujets, pas sur les réglages : il dit ce qu'aucun écran ne dit seul. Un réglage s'explique à l'écran, derrière un « ? » à côté de son nom (`TODO.md`, « Textes »). `scripts/check_guide.py`, qui exige aujourd'hui que le Guide cite chaque réglage de quatre formulaires (`covers`), vérifierait à la place que chaque réglage a son explication ; combien en manquent n'est pas compté.

Ce que deviennent les chapitres d'aujourd'hui, tout étant écrit :

- Premiers pas, Les Tâches : remplacés par la visite.
- Relier des outils, Les Repères, Construire avec l'IA, Les routines : remplacés par les envies.
- Configurer un outil, Organiser, Apparence : leurs réglages s'expliquent à l'écran, le reste va dans l'envie « Avoir une page qui me ressemble ».
- Brancher une IA, Parler à l'IA, Les identités : un seul chapitre, « Utiliser une IA ».
- Tes données, Accès externe, En cas de problème : gardés, raccourcis.
- Les 7 chapitres d'approfondissement : gardés, réécrits.
- Les 14 chapitres d'outils : gardés, réduits à trois questions, à quoi sert cet outil, quand en choisir un autre, où le voir chez Camille.

## À décider

- Le premier écran de l'app.
- Une envie dont l'exemple est dans la démo, quand la démo est retirée.
