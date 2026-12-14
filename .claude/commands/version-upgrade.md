---
argument-hint: [version-number]
description: Complete version upgrade process including build, tag, and release
allowed-tools: Bash, Edit, Write, Read
---

On passe à la version $1

**Séquence complète :**

1. **Build release** : Tester sur device réel avec `./run release` timeout:10min — jamais `./gradlew assembleRelease` nu : sans les variables de la clé, Gradle sort un APK non signé, sans erreur, qu'Android refuse d'installer ; `./run release` charge la clé, refuse sans elle, et échoue si la signature ne se vérifie pas.
2. Si OK, **modifier les versions** dans `app/build.gradle.kts` :
   - Incrémenter `versionCode`
   - Mettre à jour `versionName` (actuel → "$1")
3. **README.md** à mettre à jour : avec numéro de version actuel + état actuel de l'app , sans mettre en valeur les changements récents. Il s'agit d'une vue d'ensemble concise de toutes les fonctionnalités présentes. Souvent, il n'y aura rien à changer (à part num de version). Prends du recul et décide de ce qui doit vraiment s'y trouver ou pas. **Présenter le README pour validation explicite** avant de commiter : il part au push de l'étape 6.
4. **Commiter** (sans mentionner claude) : "Version $1"
   - **Avant le tag, rien de personnel dans ce qui part.** Le dépôt est public, et une ligne retirée d'un fichier reste lisible dans l'historique : `./scripts/check_personal.py` liste, dans tous les commits pas encore poussés (messages compris), les noms tirés de `MY_SETUP.md` ; puis relire à l'œil `./scripts/check_personal.py --lines`, les lignes ajoutées à `TODO.md` et `docs/design/`. À chercher : une personne, une zone, un outil ou une routine de l'app réelle, une habitude. Un passage trouvé : le montrer, et demander avant de réécrire les commits non poussés (branche de secours locale, jamais poussée ; le diff final ne doit toucher aucun code).
5. **Tag** : `git tag v$1`
6. **Push develop + tag** : `git push origin develop --tags`
7. **Écrire notes de version** :
   - Analyser tous les commits depuis version précédente :lis les messages COMPLETS de commit
   - Créer fichier temporaire `release-notes-$1.txt`
   - Style : précis, simple, sans emoji, sans mentionner claude. Uniquement changements depuis dernière version.
   - Présenter pour correction avant release
8. **Build release** : `./run release-tag v$1` timeout:20min, en tâche de fond — il construit l'APK signé dans un clone propre du tag (`~/.cache/treelune/release/v$1`), hors de l'arbre de travail : ce qui n'est pas dans le tag n'entre pas dans l'APK, qui est alors celui que F-Droid reconstruit depuis le tag. Il écrit à la fin le chemin de l'APK.
9. **Release GitHub** : `scripts/publish_release.sh v$1 <fichier des notes>`, **en tâche de fond du harnais, sans limite de temps**.
   - L'upload de l'utilisateur est lent et coupe, et GitHub ne reprend pas un envoi interrompu : il repart de zéro. Jamais `gh release create` avec l'APK en une commande, ni `timeout` autour : le 2026-12-14, trois envois ont été coupés ainsi.
   - Le script crée un brouillon, invisible, envoie l'APK seul autant de fois qu'il faut, et ne publie que si le fichier reçu est celui construit (taille et SHA-256). Arrêté, il se relance tel quel : il reprend le brouillon.
   - Rien d'autre n'envoie pendant ce temps : le merge et le push de `main` (étape 11) se font avant ou après. Dire à l'utilisateur que ça peut prendre plusieurs dizaines de minutes ; le travail local continue.
10. **Cleanup** : Supprimer fichier notes de version temporaire
11. **Merge main** :
   - `git checkout main`
   - `git merge develop`
   - `git push origin main`
12. **Retour develop** : `git checkout develop`

**Note** : Cette commande gère uniquement la release de l'app. Pour les changements de DB, utiliser `/db-upgrade` avant.
