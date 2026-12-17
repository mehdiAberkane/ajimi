# Firebase (AJI-70, AJI-71, AJI-72)

Firebase remplacera le dossier partagé pour échanger le carnet entre les membres. **La version publiée ne le
propose pas encore** : dans la version de test seulement, les Réglages ont un bouton « Passer à Firebase ». Il sera
montré à tous quand un autre membre pourra rejoindre le carnet (AJI-80).

## Principe

- Un compte **anonyme** par téléphone : ni e-mail, ni mot de passe. Un membre peut avoir plusieurs téléphones.
- Les règles de [`firebase/firestore.rules`](../firebase/firestore.rules) décident de tout. Ce qui n'y est pas
  permis est refusé.
- Le contenu sera chiffré sur le téléphone avant l'envoi : voir « Chiffrement ».

| Qui | Peut |
|---|---|
| Un inconnu | Rien lire, rien écrire, même avec la clé d'API et l'identifiant du carnet |
| Un membre | Lire le carnet ; écrire sous son propre nom ; inviter ou retirer **ses** téléphones |
| Le propriétaire (celui qui a créé le carnet) | En plus : inviter n'importe qui, retirer n'importe quel téléphone |
| Un téléphone retiré | Plus rien, pour de bon ; ses invitations en attente ne valent plus rien |

- **Invitation** : un code tiré au hasard, valable une fois et 24 h au plus, fait pour un membre précis.
- **Journal** : une entrée ne se modifie pas et ne s'efface pas. Elle est refusée si elle est datée de plus de 24 h
  dans le futur, si son horloge n'est pas celle de son auteur, ou si elle dépasse 193 Kio.
- **Photos** : posées d'un bloc, 5 Mo au plus, jamais remplacées. Tout membre peut en effacer une : les règles ne
  peuvent pas lire le journal pour savoir si elle sert encore. Un téléphone qui l'a gardée la remet.
- **Suppression du carnet** : pas encore permise (AJI-81).

## Chiffrement (AJI-53)

`NotebookCipher` (module `sync`) chiffre chaque entrée du journal et chaque photo avec la clé du carnet, en
AES-256-GCM. La clé fait 32 octets tirés au hasard ; une sous-clé par usage (journal, photos, noms des photos).

- **Google ne pourra lire** ni restos, ni notes, ni commentaires, ni photos. Il verra : les identifiants du carnet,
  des membres et des comptes, l'horloge, la taille et l'heure d'arrivée de chaque entrée, et le nombre de photos.
- **Rien ne se falsifie ni ne se déplace** : un contenu modifié, ou présenté sous un autre auteur, une autre date ou
  un autre carnet, est refusé. Un hébergeur peut encore cacher des entrées.
- **Les règles et la clé se complètent** : un téléphone retiré garde la clé, mais n'a plus accès à la base.
- **La clé perdue ne se retrouve pas** : si plus aucun téléphone du carnet ne l'a, le contenu de Firebase est
  illisible. Elle devra aller dans la sauvegarde, seulement quand celle-ci est chiffrée (AJI-81).
- **Où elle est** : créée par le téléphone du propriétaire, dans le stockage privé de l'app, comme le carnet.
- **Pas encore fait** : la donner dans l'invitation (AJI-80).

Le format (version 1) est figé par un test, calculé par une autre implémentation. Le changer demande une nouvelle version.

## Transport (AJI-71)

`FirebaseSyncBackend` (module `sync`) parle à l'API web de Firestore, **sans bibliothèque Google** : l'APK ne grossit
pas et aucune mesure d'usage n'y entre. `FirebaseAccount` crée le compte anonyme et renouvelle son jeton.

- **Rien de sauté** : le serveur date une entrée un peu avant qu'elle ne soit visible. Chaque lecture reprend dix
  minutes avant la précédente et ignore ce qu'elle a déjà rendu.
- **Coupure** : un envoi passe en entier ou pas du tout. Renvoyer une entrée déjà arrivée est sans effet.
- **Entrée refusée** (téléphone réglé plus d'un jour en avance, contenu trop gros) : gardée sur le téléphone et
  renvoyée à chaque synchro, sans bloquer les autres.
- **Photos** : découpées en morceaux de 1 Mo dans Firestore (Cloud Storage exige une carte bancaire).
- **Erreurs** : quota atteint, téléphone retiré, compte perdu et panne sont distingués (`FirebaseException`).

Quota gratuit par jour : 20 000 écritures et 50 000 lectures ; 1 Gio en tout.

| | Coût |
|---|---|
| Premier envoi d'un carnet de 1 826 restos (2 307 entrées, mesuré) | 2 307 écritures, 12 demandes |
| Première lecture de ce carnet par un autre téléphone | 2 307 lectures, 24 demandes |
| Une photo | 2 écritures pour l'envoyer, 2 lectures pour la recevoir (1 de plus par Mo) |
| Une synchro sans rien de neuf | 2 demandes, quelques lectures |

Les règles ajoutent quelques lectures par demande. `firestore.indexes.json` retire les index inutiles, qui prendraient
de la place.

**À vérifier sur le vrai projet**, l'émulateur ne le dit pas : la taille des lots (200 entrées), le décompte réel du
quota, et la création du compte anonyme.

## Passer du dossier à Firebase (AJI-72)

- **Le choix est par téléphone**, et rien ne part avant. Si la connexion échoue, la synchro reste sur le dossier.
- **Chacun envoie ses propres entrées** : les règles interdisent d'écrire au nom d'un autre. Celles d'un autre membre,
  remises par une restauration, ne sont donc pas envoyées (AJI-42). Un membre pas encore relié est nommé à l'écran.
- **Retour au dossier** : tout le journal y est renvoyé, avec ce qui est venu de Firebase entre-temps. Un lot déjà là
  n'est jamais remplacé par un autre. Le carnet en ligne, le compte et la clé restent en place.

## Tester

```bash
tools/firestore-emulator.sh ./gradlew :sync:firestoreTest :app:testDebugUnitTest --tests '*FirebaseSwitchTest'
```

Pour essayer l'appli elle-même, version de test, sans rien envoyer en ligne :

1. `tools/firestore-emulator.sh sleep 3600`, puis `adb reverse tcp:8185 tcp:8185`.
2. Réglages → « Passer à Firebase » : projet `demo-ajimi`, clé `demo-ajimi-cle-de-test`.
3. Autoriser le carnet, comme le ferait la console (l'identifiant est affiché par l'appli) :

```bash
curl -H "Authorization: Bearer owner" -H "Content-Type: application/json" -d '{"writes":[{"update":{"name":"projects/demo-ajimi/databases/(default)/documents/openings/<carnet>","fields":{}}}]}' "http://127.0.0.1:8185/v1/projects/demo-ajimi/databases/(default)/documents:commit"
```

Le premier lancement télécharge l'émulateur officiel (137 Mo, vérifié par son empreinte). Il tourne sur la
machine, sans compte ni projet. La CI lance les mêmes tests sur chaque PR.

## Mettre en place un projet

À faire une seule fois, dans la console Firebase, par la personne à qui appartient le projet :

1. Créer le projet sans Google Analytics, sur l'offre gratuite Spark.
2. Créer la base Firestore à **Paris (`europe-west9`)**, en mode production. L'emplacement est définitif.
3. Authentication : activer seulement la connexion **anonyme**.
4. Publier les règles et les index, en nommant le projet (aucun n'est enregistré dans le dépôt, pour ne pas se tromper de cible) :
   `cd firebase && npx firebase-tools deploy --only firestore --project <projet>`
5. Autoriser le carnet : créer un document vide `openings/<identifiant du carnet>`. Sans lui, personne ne peut créer
   de carnet (les Réglages affichent cet identifiant) : un inconnu ne peut donc pas remplir la base ni épuiser le quota gratuit avec le sien.

L'identifiant et la clé d'API du projet **ne sont pas dans le dépôt ni dans l'APK** : le propriétaire les
saisit dans les Réglages, et l'invitation les transmettra aux autres (AJI-80). Ce ne sont pas des secrets, mais inutile de les
donner à tout le monde.

## Dépannage

- **Téléphone perdu ou désinstallé** : le propriétaire retire l'ancien et invite le nouveau pour le même membre.
- **Le propriétaire a perdu tous ses téléphones** : dans la console, créer `notebooks/<carnet>/invites/<code>` avec
  `memberId` (le sien, lisible dans `devices`), `createdBy` nul, `expiresAt` (dans l'heure) et `usedBy` nul. Le code fait 22 à 64
  caractères, lettres et chiffres, tirés au hasard.
