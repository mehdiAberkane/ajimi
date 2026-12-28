# Firebase (AJI-70 à AJI-72, AJI-80, AJI-81)

Firebase remplacera le dossier partagé pour échanger le carnet entre les membres. Chaque
téléphone choisit, dans les Réglages : « Passer à Firebase » pour le propriétaire, une invitation pour les autres.

## Principe

- Un compte **anonyme** par téléphone : ni e-mail, ni mot de passe. Un membre peut avoir plusieurs téléphones.
- Les règles de [`firebase/firestore.rules`](../firebase/firestore.rules) décident de tout. Ce qui n'y est pas
  permis est refusé.
- Le contenu sera chiffré sur le téléphone avant l'envoi : voir « Chiffrement ».

| Qui | Peut |
|---|---|
| Un inconnu | Rien lire, rien écrire, même avec la clé d'API et l'identifiant du carnet |
| Un membre | Lire le carnet ; écrire sous son propre nom ; inviter ou retirer **ses** téléphones |
| Le propriétaire (celui qui a créé le carnet) | En plus : inviter n'importe qui, retirer n'importe quel téléphone, envoyer les entrées d'un autre membre, retirer un membre, effacer le carnet en ligne |
| Un téléphone retiré | Plus rien, pour de bon ; ses invitations en attente ne valent plus rien |
| Un membre retiré (AJI-83) | Plus rien, sur aucun de ses téléphones, même ceux qu'il a inscrits lui-même ; plus d'invitation à son nom |

- **Invitation** : un code tiré au hasard, valable une fois et 24 h au plus, fait pour un membre précis.
- **Entrées d'un autre membre** : seul le propriétaire peut les envoyer, pour qu'un membre sans téléphone ne disparaisse
  pas du carnet. Il pouvait déjà inscrire un téléphone à ce nom ; `deviceId` garde la trace du vrai expéditeur.
- **Journal** : une entrée ne se modifie pas, et ne s'efface qu'avec tout le carnet. Elle est refusée si elle est datée de plus de 24 h
  dans le futur, si son horloge n'est pas celle de son auteur, ou si elle dépasse 193 Kio.
- **Photos** : posées d'un bloc, 5 Mo au plus, jamais remplacées. Tout membre peut en effacer une : les règles ne
  peuvent pas lire le journal pour savoir si elle sert encore. Un téléphone qui l'a gardée la remet.
- **Effacement du carnet** : le propriétaire le ferme (`closedAt`), et seulement ensuite peut effacer ce qu'il contient.

## Chiffrement (AJI-53)

`NotebookCipher` (module `sync`) chiffre chaque entrée du journal et chaque photo avec la clé du carnet, en
AES-256-GCM. La clé fait 32 octets tirés au hasard ; une sous-clé par usage (journal, photos, noms des photos).

- **Google ne pourra lire** ni restos, ni notes, ni commentaires, ni photos. Il verra : les identifiants du carnet,
  des membres et des comptes, l'horloge, la taille et l'heure d'arrivée de chaque entrée, et le nombre de photos.
- **Rien ne se falsifie ni ne se déplace** : un contenu modifié, ou présenté sous un autre auteur, une autre date ou
  un autre carnet, est refusé. Un hébergeur peut encore cacher des entrées.
- **Les règles et la clé se complètent** : un téléphone retiré garde la clé, mais n'a plus accès à la base.
- **La clé perdue ne se retrouve pas** : si plus aucun téléphone du carnet ne l'a, le contenu de Firebase est
  illisible. Elle est aussi dans les sauvegardes chiffrées : voir « Tous les téléphones perdus ».
- **Où elle est** : créée par le téléphone du propriétaire, dans le stockage privé de l'app, comme le carnet.
- **Comment elle arrive aux autres** : dans l'invitation. Un téléphone ne l'accepte qu'après avoir ouvert une entrée du
  carnet avec, et n'en change plus ensuite.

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

En fond, la synchro passe toutes les deux heures, avec du réseau et une batterie qui n'est pas faible (AJI-49) ; elle part
aussi à l'ouverture et après chaque modification. Une coupure de réseau donne jusqu'à cinq nouveaux essais espacés.

Le journal reçu est lu par pages de 2 000 entrées, appliqué par lots de 500 dans une transaction, et la position est
sauvée après chaque page (AJI-48). Une première synchro coupée reprend après le dernier document lu, sans relire ni
recompter les lectures déjà faites.

Les règles ajoutent quelques lectures par demande. `firestore.indexes.json` retire les index inutiles, qui prendraient
de la place.

**À vérifier sur le vrai projet**, l'émulateur ne le dit pas : la taille des lots (200 entrées), le décompte réel du
quota, et la création du compte anonyme.

## Passer du dossier à Firebase (AJI-72)

- **Le choix est par téléphone**, et rien ne part avant. Si la connexion échoue, la synchro reste sur le dossier.
- **Le propriétaire envoie tout ce qu'il connaît**, les autres leurs propres entrées : celles d'un autre membre, remises
  par une restauration, ne partent pas de chez eux (AJI-42). Un membre sans téléphone relié est nommé à l'écran.
- **Retour au dossier** : tout le journal y est renvoyé, avec ce qui est venu de Firebase entre-temps. Un lot déjà là
  n'est jamais remplacé par un autre. Le carnet en ligne, le compte et la clé restent en place.

## Inviter (AJI-80)

Réglages → « Téléphones du carnet » : qui a accès, inviter, retirer.

- **Le QR code contient** le carnet, le membre, un code à usage unique, la clé du carnet et le projet. Il **donne accès à
  tout le carnet** : ne le montrer qu'à la personne invitée.
- **Membre déjà dans le carnet** : l'inviter depuis sa ligne, jamais comme « nouvelle personne », sinon ses notes seraient
  coupées en deux. Sur un téléphone qui a déjà le carnet, l'appli refuse l'invitation d'un autre membre.
- **Téléphone neuf ou appli réinstallée** : même invitation, depuis la ligne du membre. Tout le carnet revient.
- **Téléphone retiré** : il l'est pour de bon, et garde ce qu'il a déjà. Pour revenir, il faut une nouvelle invitation.
- **Membre retiré** (« Retirer ce membre », propriétaire seulement) : tous ses téléphones à la fois, y compris ceux qu'il
  aurait inscrits en chaîne, d'un seul document `removed/{membre}` que les règles consultent. C'est définitif : pour revenir,
  il faudrait l'inviter comme une nouvelle personne. **La clé du carnet ne change pas** : il garde ce qu'il a reçu, et peut
  lire ce qu'il aurait copié de la base avant. Rien de ce qui arrive ensuite ne lui parvient.
- **Coupure en rejoignant** : ouvrir à nouveau la même invitation sur le même téléphone.
- **Projet affiché** : la confirmation montre le projet de l'invitation. Ce doit être celui du carnet.
- **« Le carnet en ligne ne contient rien de ce que ce téléphone connaît »** : le téléphone a des entrées, et aucune
  n'est parmi les 20 premières en ligne (AJI-82). Soit le lien est un piège, soit le carnet en ligne a été fondé par un
  téléphone qui n'avait pas l'histoire commune : synchroniser d'abord par le dossier.

## Tous les téléphones perdus (AJI-81)

Une sauvegarde **chiffrée** contient la clé du carnet et le compte du téléphone qui l'a faite. Sur un téléphone vide :
« Restaurer une sauvegarde » dès l'accueil. Le carnet revient, au nom du membre qui a fait la sauvegarde, avec ce qui a
été ajouté en ligne depuis.

- **Le nouveau téléphone a son propre compte** : il s'invite avec l'ancien. On peut donc retirer le téléphone perdu.
- **Retirer un téléphone ferme ses sauvegardes** : elles rendent toujours le carnet, mais plus l'accès en ligne. En faire une
  nouvelle aussitôt.
- **Jamais dans un zip en clair**, ni lu depuis un zip en clair : n'importe qui a pu l'écrire.
- **Sans effet sur un téléphone déjà synchronisé**, par le dossier ou par Firebase.

## Effacer le carnet en ligne (AJI-81)

Réglages → « Téléphones du carnet » → « Effacer le carnet de Firebase ». Le propriétaire seulement.

- **D'abord une synchro** : ce qui est en ligne est reçu avant d'être effacé. Si elle échoue, rien n'est effacé.
- **Tout part** : journal, photos, invitations, téléphones, et le document `openings`. Recréer le carnet demande donc de
  l'autoriser à nouveau. Seuls restent les comptes anonymes, qui ne disent rien de personne.
- **Coupure** : la synchro de ce téléphone s'arrête et l'écran propose de finir. Un effacement compte dans le quota gratuit
  (20 000 par jour) : un gros carnet peut demander deux jours.
- **Les téléphones gardent leur copie**.

## Place en ligne (AJI-81)

Les Réglages disent la place prise par les photos et par l'instantané du journal (arrondi au Mo), et préviennent à 80 % du gigaoctet gratuit. Le reste est une marge pour le
journal lui-même et les index, que Firebase ne laisse pas mesurer depuis l'appli.

Mesuré en décembre 2026 sur dix photographies (1600 × 900 une fois réduites, WebP 80) : de 90 à 270 Ko, **200 Ko en
moyenne**. Une photo 4:3 a un tiers de pixels en plus : compter 270 Ko, soit environ 3 000 photos avant l'alerte et 3 900
avant la limite. Les photos n'étaient pas des plats : à revérifier sur un vrai carnet.

## Compaction du journal (AJI-110)

Un nouveau téléphone ne relit pas tout l'historique.

- **Où en est chaque téléphone** : après une lecture complète, une fois tout appliqué et sa position enregistrée (AJI-116), chaque téléphone écrit `seenUntil` sur sa fiche (`devices/<uid>`), au plus toutes les six heures. Cela veut dire : « j'ai lu tout ce qui est arrivé avant ».
- **Instantané** : une fois par jour, le téléphone du propriétaire regarde le plus petit `seenUntil` des téléphones actifs. Si un téléphone n'en a jamais écrit (par exemple une ancienne version de l'app), rien ne se fait. L'instantané contient les entrées du journal local qui comptent encore : celles qui donnent sa valeur actuelle à au moins un champ, plus celles pas encore appliquées ou pas encore envoyées. Il est compressé, chiffré avec la clé du carnet, puis rangé dans `snapshots/<id>/parts/<n>` (20 morceaux de 1 Mo au plus). La fiche `snapshots/<id>` et le pointeur du carnet (`snapshot`, `compactedUntil`) sont écrits ensemble. L'instantané précédent est ensuite effacé.
- **Marges (AJI-121)** : un instantané s'arrête au moins une heure avant maintenant, et les règles le vérifient. Une fois tout envoyé, juste avant de publier, le téléphone relit les `seenUntil` : si un téléphone est entré dans le carnet ou n'a pas lu jusque-là, il renonce et efface ce qu'il a envoyé.
- **Téléphone abandonné (AJI-118)** : perdu ou réinstallé, il ne lit plus rien et retient la compaction. « Téléphones du carnet » montre jusqu'où chacun a lu, lequel la retient (au-delà de deux jours de retard), et propose de retirer celui qui n'a plus donné signe depuis 30 jours. Rien n'est retiré tout seul. Une fois retiré, la compaction du jour suivant repart.
- **Restes (AJI-117)** : avant le premier morceau, le téléphone note l'instantané qu'il commence à envoyer. Au début de chaque compaction, il efface les morceaux des envois qui n'ont pas abouti, et tout instantané qui n'est plus celui en cours. « Effacer le carnet en ligne » les efface aussi. Seul le téléphone qui a commencé un envoi le sait : si l'app y est désinstallée juste après une coupure, ces morceaux (20 Mo au plus) ne se retirent plus que dans la console.
- **Lecture** : un téléphone sans position, ou dont la position est avant `compactedUntil` (même au milieu d'une lecture coupée), lit l'instantané (3 lectures pour un petit carnet), puis les entrées arrivées après. Sinon, il lit comme avant. Cela ajoute une lecture du carnet au début de chaque synchro, et de chaque page de 2 000 entrées.
- **Borné et lu en flux (AJI-119)** : l'instantané est décompressé entrée par entrée et rendu par pages de 2 000, sans jamais tenir en entier en mémoire. Au-delà de 400 Mo décompressés, d'un million d'entrées ou de 8 Mo pour une seule, il est refusé avec un message clair ; le propriétaire vérifie les mêmes bornes avant de publier.
- **Rien de perdu pour les autres (AJI-113)** : une entrée que le propriétaire refuse est notée, et reprise telle quelle dans chaque instantané ; au-delà de 2 000, il ne compacte plus. Un téléphone qui a mis de côté des entrées chiffrées par une version plus récente n'avance pas son `seenUntil` : la compaction attend sa mise à jour.
- **Effacement en ligne** : les règles laissent le propriétaire effacer les entrées arrivées avant `compactedUntil`. Il en efface au plus 2 000 par jour.
- **Sur le téléphone** : une fois par semaine, les entrées remplacées, déjà appliquées et déjà envoyées sont oubliées. La dernière insérée reste toujours, car le rang d'insertion sert de repère au retour vers un transport (AJI-93).
- **Mise en route** : tant que les règles qui permettent tout cela ne sont pas publiées, ces écritures sont refusées sans gêner la synchro.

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
saisit dans les Réglages, et l'invitation les transmet aux autres. Ce ne sont pas des secrets, mais inutile de les
donner à tout le monde.

## Dépannage

- **Téléphone perdu ou désinstallé** : le propriétaire retire l'ancien et invite le nouveau depuis la ligne du même membre.
- **Le propriétaire a perdu tous ses téléphones** : restaurer une sauvegarde chiffrée. Sans elle, l'appli n'a pas de
  moyen de rendre la clé ; la console peut seulement rouvrir l'accès. Créer `notebooks/<carnet>/invites/<code>` avec
  `memberId` (le sien, lisible dans `devices`), `createdBy` nul, `expiresAt` (dans l'heure) et `usedBy` nul. Le code fait 22 à 64
  caractères, lettres et chiffres, tirés au hasard.
