# Ajimi (味見)

Carnet de restaurants privé, pour une personne seule ou un groupe : les restos à tester, ceux qu'on a aimés, nos notes,
nos plats, nos photos et nos sorties.

- **Hors ligne d'abord** : tout est sur le téléphone, qui reste la source de vérité.
- **Privé** : pas de compte à créer, aucune publicité, aucun suivi. Les membres d'un carnet le partagent entre eux
  seulement.
- **Android** : Kotlin, Jetpack Compose, Room, Hilt, WorkManager, MapLibre (cartes OpenStreetMap).

## Ce que fait l'appli

- Tous les restos dans une liste, avec recherche, tri et filtres : « À tester », « Testés », cuisine, quartier…
- Une fiche par resto : visites, notes et avis de chaque membre, plats, photos, horaires, appel et réservation.
- Une carte des restos, avec recherche, filtres, « Me localiser » (icône de sa position au choix) et les restos proches d'une trace GPX.
- « Autour de moi » : les restos à tester dans un rayon choisi.
- « Ce soir ? », pour choisir où aller ; un agenda des sorties prévues ; des statistiques et des succès.
- Sur l'écran d'accueil : un widget « Ce soir ? », un widget « Prochaine sortie », et des raccourcis sur l'icône.
- L'import des listes enregistrées de Google Maps (Google Takeout) ou d'un tableur CSV, et une sauvegarde chiffrée du carnet.
- « Souvenirs » : toutes les photos, par mois, par resto ou par liste.
- Un livret PDF d'une liste ou d'une année, avec notes, plats et photos.
- Les fiches en double repérées, et fusionnées si on le demande, sans perdre visites, plats ni photos.
- En option, avec une clé personnelle : les infos Google Places d'un resto, affichées sans être gardées
  ([docs/GOOGLE_PLACES.md](docs/GOOGLE_PLACES.md)).

## Synchro entre les membres

Chaque téléphone tient un journal des changements, fusionné de façon déterministe (horloge hybride, dernier qui écrit
gagne, champ par champ). Deux transports au choix, dans les Réglages :

- **Un dossier partagé** (Syncthing, un cloud…), choisi sur chaque téléphone ;
- **Firebase**, sur le projet du propriétaire du carnet : comptes anonymes, contenu chiffré sur le téléphone, accès
  réglé par des règles Firestore testées ([docs/FIREBASE.md](docs/FIREBASE.md)).

## Organisation

| Module | Rôle |
|---|---|
| `app/` | Application Android : UI Compose, base Room (source de vérité), injection Hilt. |
| `domain/` | Kotlin pur : modèles, règles et cas d'usage. Ne dépend ni d'Android ni de Room. |
| `sync/` | Kotlin pur : journal, chiffrement, transports (dossier, Firebase). |
| `firebase/` | Règles d'accès Firestore. |
| `tools/` | Scripts de CI : émulateur Firestore, couverture, taille de l'APK, inventaire des dépendances. |

Les schémas Room sont versionnés dans `app/schemas/`. Les règles de travail sont dans [AGENTS.md](AGENTS.md).

## Construire et vérifier

Prérequis :

- JDK 21 et le SDK Android (plateforme 37.2), indiqué par `ANDROID_HOME` ou `local.properties` ;
- pour les scripts de `tools/` : bash, curl et Python 3.12 ou plus récent. Le script de l'émulateur Firestore télécharge
  le jar officiel de Google et vérifie son empreinte.

**Sous Windows**, lancer ces commandes dans Git Bash (installé avec Git), pas dans PowerShell, avec Python de python.org.
Dans un dossier cloné avant l'arrivée de `.gitattributes`, remettre une fois les fins de ligne, sans changement en
cours : `git rm -rq --cached . && git reset -q --hard`. Toutes les commandes ci-dessous y passent, sauf
`tools/mobsfscan.sh`, que la CI lance sur chaque PR. L'APK de debug contient aussi le code natif x86_64, pour l'émulateur
d'un PC ; celui de release n'est qu'en arm64.

```bash
./gradlew ktlintFormat                                # met le code en forme
./gradlew ktlintCheck test lint assembleDebug assembleRelease
tools/firestore-emulator.sh ./gradlew :sync:firestoreTest :app:testDebugUnitTest --tests '*FirebaseSwitchTest'
./gradlew coverage && python3 tools/coverage.py       # seuils de couverture par module
```

La CI fait la même chose, et cherche en plus les secrets dans l'historique, les vulnérabilités connues des dépendances,
les défauts de sécurité propres à Android (`tools/mobsfscan.sh`) et les failles des workflows ; CodeQL analyse le code
Kotlin. Lint bloque les défauts de sécurité Android (TLS, fichiers partagés, composants ouverts…), et l'APK de release ne
peut être ni débogable ni autorisé au HTTP en clair. Gradle et ses dépendances sont vérifiés par empreinte (`gradle/verification-metadata.xml`, régénéré par
`tools/verification-metadata.sh` après une mise à jour). Les outils de la CI figés à la main sont comparés chaque mois aux
versions publiées (`tools/tool-updates.py`).

L'APK de debug est dans `app/build/outputs/apk/debug/`. Il s'installe à côté de la version publiée (identifiant
`app.ajimi.debug`).

## Versions et mises à jour

Un tag `vX.Y.Z` publie une release GitHub : APK signé, empreinte SHA-256, inventaire des bibliothèques (SBOM) et
`latest.json`. L'appli propose la nouvelle version au lancement (ou Réglages → « Vérifier les mises à jour »). Clé de signature et procédure :
[docs/RELEASE.md](docs/RELEASE.md).

Sécurité et vie privée : [docs/SECURITY.md](docs/SECURITY.md).

## Licence

[MIT](LICENSE).
