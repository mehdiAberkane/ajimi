# Sécurité et vie privée

Première revue d'ensemble pour AJI-13, puis complété ticket par ticket. Dernière revue de ce qui sort du téléphone :
27/12/2026 (AJI-154), sur le code de la version 0.10.0. À relire à chaque nouvelle fonctionnalité qui touche aux
permissions, au réseau, aux fichiers ou à la synchro.

## Signaler une faille

Une faille de sécurité ou un risque pour la vie privée se signale en privé, jamais dans une issue publique :
onglet **Security** du dépôt, puis **Report a vulnerability** (signalement privé de GitHub). Seuls les responsables du
dépôt le lisent. Décrire la version d'Ajimi, ce qui est exposé et comment le reproduire, avec des données inventées.

## Permissions

| Permission | Pourquoi | Quand |
|---|---|---|
| `INTERNET` | Synchro Firebase (AJI-72), mises à jour (AJI-26), recherche d'adresse (AJI-11), fond de carte (AJI-14), Google Places (AJI-104) | Voir « Ce qui sort du téléphone ». Seule la synchro Firebase part en tâche de fond, si l'utilisateur l'a choisie ; la recherche d'une mise à jour part au lancement (AJI-176) |
| `ACCESS_COARSE_LOCATION` | « Je suis ici » (AJI-11) ; ouvrir la carte là où l'on est (AJI-65) ; proposer des restos proches dans « Ce soir ? » (AJI-172) | Demandée au premier appui, ou une seule fois à la première ouverture de la carte et de « Ce soir ? », jamais au lancement ; la dernière lue est gardée sur le téléphone, arrondie à un kilomètre environ, pour le widget « Ce soir ? » qui ne la lit pas lui-même, et n'est ni synchronisée ni sauvegardée ; lue une fois, sans suivi, auprès de tous les fournisseurs à la fois (réseau, GPS : AJI-107) ; jamais la position précise, Android arrondit ce qu'il renvoie. Refusée, la carte s'ouvre sur la zone où il y a le plus de restos |
| `POST_NOTIFICATIONS` | Rappels des sorties prévues (AJI-29) ; fiches ajoutées ou modifiées par les autres membres (AJI-30) ; rappels « ça fait longtemps » (AJI-24) ; nouveaux succès (AJI-58) ; « C'était comment ? » le lendemain d'une sortie (AJI-96) | Demandée en enregistrant une sortie avec rappel, depuis l'agenda, ou en activant « Prévenir des changements », « Rappels “ça fait longtemps” », « C'était comment ? » ou « Nouveaux succès » ; refusée, rien ne s'affiche, rien d'autre ne change |
| `REQUEST_INSTALL_PACKAGES` | Installer une mise à jour téléchargée et vérifiée | Android la fait accorder dans ses réglages, une fois |
| `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED` | Ajoutées par WorkManager pour la synchro en arrière-plan | Permissions « normales », sans demande à l'utilisateur |

Les rappels sont posés sur chaque téléphone par WorkManager, à partir des sorties du carnet (les siennes et
celles des autres membres) : rien ne part du téléphone, pas de service de notifications push. Le texte de la
notification (nom du resto, jour, heure) peut s'afficher sur l'écran verrouillé selon les réglages Android.
Les notifications de changements sont calculées sur le téléphone, après la synchro, à partir du journal
reçu ; rien ne sort du téléphone. Elles montrent le prénom de l'auteur et le nom des restos.
Les rappels « ça fait longtemps » sont choisis sur le téléphone, à partir du carnet, au plus un
par semaine et en journée ; les jours des rappels restent dans les préférences du téléphone.
« C'était comment ? » (AJI-96) est calculé sur le téléphone, à partir des sorties et des visites du carnet ; les sorties
déjà demandées restent une semaine dans les préférences du téléphone. Le nom du resto peut s'afficher sur l'écran verrouillé.
Les succès (AJI-58) sont calculés sur le téléphone, à partir du carnet : ils ne sont ni enregistrés dans le
journal ni synchronisés. Ceux déjà annoncés restent dans les préférences du téléphone.
Pas d'`SCHEDULE_EXACT_ALARM` : un rappel peut arriver quelques minutes en retard, c'est assumé.

Retirées ou évitées :
- `FOREGROUND_SERVICE` (ajoutée par WorkManager, inutilisée) : retirée du manifeste fusionné.
- Pas de permission de stockage : photos via le sélecteur de photos d'Android ; appareil photo via un fichier temporaire partagé par `FileProvider`, sans permission `CAMERA`.
- Pas d'accès aux contacts : le carnet de personnes ne contient que des prénoms saisis à la main, et leurs régimes.
- **Régimes et contraintes** (AJI-163) : « végétarien », « sans gluten », « halal »… peuvent dire la santé ou la religion de
  quelqu'un. Ils sont facultatifs, choisis dans une liste fermée, sans texte libre, et ne servent qu'à « Ce soir ? », sur le
  téléphone. Ils suivent le sort du reste du carnet : chiffrés avant l'envoi avec Firebase, lisibles par qui ouvre le
  dossier partagé si l'on synchronise par un dossier. Le tableur de la sauvegarde ne contient que ceux des restos, pas ceux des personnes.

Composants exposés : `MainActivity` (lanceur, lien `ajimi://join`, partage de texte), et ceux de
WorkManager et ProfileInstaller, protégés par des permissions système (`BIND_JOB_SERVICE`, `DUMP`).
Le `FileProvider`, le récepteur d'installation et `OpenActivity` ne sont pas exportés : une autre appli ne peut donc pas
demander un écran précis d'Ajimi ni retirer ses notifications (AJI-127). Rouvrir l'app depuis les récentes ne rejoue ni
partage ni invitation. HTTP en clair interdit
(`usesCleartextTraffic="false"`).

## Ce qui sort du téléphone

Rien d'autre que ce qui suit. Chaque serveur voit aussi l'adresse IP du téléphone, comme tout site.

| Service | Adresse appelée | Quand | Facultatif |
|---|---|---|---|
| Dossier partagé | aucune : fichiers écrits par Android | Synchro, dès qu'un dossier est choisi | Oui |
| Firebase | `firestore.googleapis.com`, `identitytoolkit.googleapis.com`, `securetoken.googleapis.com` | Synchro, dès que Firebase est réglé | Oui |
| Recherche d'adresse | `nominatim.openstreetmap.org` | Appui sur « Chercher », puis sur un résultat sans numéro de rue | Oui |
| Google Places | `places.googleapis.com`, `mapstools.googleapis.com` | Essai de la clé, recherche des lieux, ouverture d'une fiche | Oui, sans clé rien ne part |
| Mises à jour | `github.com`, qui renvoie vers son stockage de fichiers | Ouverture de l'app, une fois par jour au plus, ou appui sur « Vérifier les mises à jour » ; l'APK seulement sur appui | Oui, « Vérifier au lancement » se coupe |
| Fond de carte | `tiles.openfreemap.org` | Onglet « Carte » ouvert | Oui |

Deux appels partent sans geste de l'utilisateur. La **recherche d'une mise à jour** (AJI-176), à l'ouverture de l'app, une
fois par jour au plus, sauf si elle est coupée. La **synchro** (dossier ou Firebase), une fois réglée : à l'ouverture de l'app et à son retour
au premier plan, 15 secondes après une modification, et toutes les deux heures en tâche de fond.

1. **Le dossier de synchro** choisi par l'utilisateur (SAF : Ajimi n'a accès qu'à ce dossier).
   On y écrit le journal des changements du carnet et les photos, **en clair** (voir « Risques restants »). Ajimi n'appelle
   aucun serveur : c'est l'outil de synchro (Syncthing, Nextcloud, Drive…) qui envoie les fichiers.
2. **Firebase** (AJI-72), sur le projet choisi par l'utilisateur, à la place du dossier : le journal et les photos, **chiffrés
   sur le téléphone** avant l'envoi, et un compte anonyme. Google voit les identifiants, les heures, les tailles et le
   nombre de photos, pas le contenu. Le détail est dans la partie « Firebase ».
3. **La recherche d'adresse** (AJI-11, AJI-173) : le texte cherché, envoyé à Nominatim avec le User-Agent générique
   `Ajimi-Android`, sans identifiant ni e-mail ; sans résultat, le même texte sans le numéro de rue, puis l'adresse seule.
   Quand le résultat choisi n'a pas de numéro de rue, sa position, celle donnée par OpenStreetMap, est envoyée pour
   connaître l'adresse la plus proche. Une requête par seconde et trois par recherche au plus, sur appui d'un bouton.
   La position du téléphone et celle de « Je suis ici » ne sont jamais envoyées.
4. **Google Places** (AJI-104 à AJI-106, AJI-171), seulement si une clé est réglée sur ce téléphone :
   - à l'essai de la clé, un lien et un lieu d'exemple, sans rapport avec le carnet ;
   - à la recherche des lieux, sur appui d'un bouton, les liens Google Maps des fiches, par lots de 100 au plus ;
   - à l'ajout d'un resto par un lien Google Maps, collé ou partagé vers Ajimi, ce lien ; si la fiche n'a pas de nom, son
     identifiant, pour montrer ce que Google en dit. Un nom cherché dans « Depuis Google Maps » part à Nominatim, pas à Google ;
   - à chaque ouverture d'une fiche reliée à un lieu, son identifiant Google (Place ID). Google voit donc quelles fiches sont ouvertes.

   Chaque demande porte la clé, le nom de paquet de l'app et l'empreinte de sa signature, pour une clé restreinte à Ajimi.
   Ni notes, ni visites, ni commentaires. Ce qui est gardé de la réponse : `docs/GOOGLE_PLACES.md`.
5. **Les mises à jour** (AJI-26, AJI-176) : lecture de `latest.json`, puis de l'APK, avec le User-Agent générique `Ajimi-Updater`.
   Rien du carnet ni de la version installée n'est envoyé : la comparaison se fait sur le téléphone.
   Au lancement, seul `latest.json` est lu, et l'app propose la nouvelle version ; l'APK attend un appui sur « Installer ».
   GitHub voit donc l'adresse IP du téléphone, une fois par jour au plus. Réglages → « Vérifier au lancement » la coupe.
6. **Le fond de carte** (AJI-14, onglet « Carte ») : style, tuiles, polices et icônes demandés à
   OpenFreeMap (`tiles.openfreemap.org`), en HTTPS, sans clé ni compte. Le serveur voit l'adresse IP
   et la zone affichée, jamais les restos, les épingles ni les notes : elles sont dessinées sur le
   téléphone. Rien n'est demandé tant qu'aucun resto n'a de position, ni hors de l'onglet Carte.
   MapLibre n'envoie pas de télémétrie.
   Chaque demande porte le nom et la version de l'app, la version d'Android et le type de processeur (User-Agent de
   MapLibre), mais ni le modèle du téléphone, ni un identifiant.
   Avec l'accès à la position, la carte s'ouvre là où l'on est (AJI-65) : OpenFreeMap peut donc en
   déduire à peu près où se trouve l'utilisateur, à l'échelle d'une ville. La position elle-même ne lui
   est pas envoyée ; elle reste en mémoire, ni enregistrée ni synchronisée. Refuser l'accès suffit à l'éviter.

Tous ces appels, sauf ceux de la carte (faits par MapLibre), passent par un seul client, `SafeHttp`
(AJI-153) : HTTPS uniquement, délais bornés, taille de réponse bornée, ni cookie ni cache, redirections
refusées. Seul le téléchargement des mises à jour en suit, cinq au plus et en HTTPS, car GitHub range
ses fichiers sur un autre serveur.

`NetworkGuardTest` échoue si le code appelle une adresse absente de ce document, ou se passe de `SafeHttp`.

Un lien partagé (AJI-10) est lu hors ligne : la page n'est ouverte que si l'utilisateur touche
« Ouvrir dans Maps » ou « Ouvrir le lien », et seuls les liens `http(s)` et `geo:` sont gardés.

Le widget « Prochaine sortie » (AJI-158) lit le carnet sur le téléphone. Il montre sur l'écran d'accueil le jour, l'heure et le
nom du resto ou de la sortie. « Itinéraire » remet à l'appli de cartes du téléphone la position (avec le nom) ou l'adresse, sinon le lien
Google Maps de la fiche ; « Appeler » ouvre le clavier avec le numéro, sans appeler. Rien ne part sans appui.
Les raccourcis de l'icône ouvrent un écran d'Ajimi ; le dernier est le nom du dernier resto ouvert, connu du lanceur du téléphone.

Le lien de réservation (AJI-62) passe par le même contrôle, à la saisie et avant ouverture. « Appeler »
ouvre le clavier du téléphone avec le numéro, sans permission d'appel ; les codes de service (`*`, `#`)
sont refusés. « Ajouter à l'agenda du téléphone » ouvre l'appli d'agenda sur un événement prérempli
(resto, adresse, note, heure), que l'utilisateur valide ; il peut alors être synchronisé par cette appli.

L'import des listes Google Maps (AJI-27) lit hors ligne l'archive Takeout choisie par
l'utilisateur : rien n'est envoyé à Google ni ailleurs, et l'archive n'est pas copiée. Seuls les
CSV sont décompressés, chacun borné à 2 Mo et 5 000 lignes, 20 Mo et 5 000 entrées au plus par
archive ; seuls les liens Google Maps sont gardés.

Un tableur CSV de restos (AJI-165) passe par le même chemin et les mêmes bornes. Chaque ligne est
vérifiée comme une saisie dans la fiche : longueurs bornées, numéro et liens refusés s'ils ne sont pas
valables (ils rejoignent alors la note, en texte), seuls les liens `http`, `https` et `geo` sont gardés.

Une trace GPX ouverte depuis la carte (AJI-59) est lue hors ligne, bornée à 10 Mo et 200 000 balises,
sans analyseur XML (ni entité, ni référence externe). Elle n'est gardée qu'en mémoire : ni enregistrée,
ni synchronisée, ni sauvegardée. La carte se cadre sur elle : le serveur de tuiles voit donc la région
parcourue, mais pas le tracé, dessiné sur le téléphone.

Partager une fiche (AJI-22) passe par le menu de partage d'Android, vers l'appli que l'utilisateur
choisit : Ajimi n'envoie rien lui-même. Ne sont partagés que le nom, la cuisine, la gamme de prix,
le quartier, l'adresse, la moyenne du carnet, les plats recommandés et un lien vers le lieu (celui
de la fiche, sinon une recherche Google Maps que l'ami ouvrira s'il veut) ; jamais les notes libres,
les commentaires, « Recommandé par » ni « Avec qui ». L'image est écrite dans le cache
(`cache/share/`), prêtée en lecture seule par FileProvider, et effacée au partage suivant.

Le livret PDF d'une liste ou d'une année (AJI-165) est dessiné sur le téléphone et écrit dans le
fichier que l'utilisateur choisit avec le sélecteur du système : aucune permission, aucun envoi. Il
contient en clair les noms, adresses, dates de visite, notes de chaque membre (avec son prénom), plats
et photos ; jamais les notes libres, les commentaires, les avis, « Recommandé par » ni « Avec qui ».

Le widget « Ce soir ? » (AJI-25) lit le carnet sur le téléphone et affiche sur l'écran d'accueil le
nom, la cuisine, le quartier et la note d'un resto : visible de qui voit l'écran d'accueil. Son
récepteur n'est pas exporté ; l'écran qu'il ouvre (« Ce soir ? » ou une fiche) passe par une
intention explicite vers `OpenActivity`, et l'id reçu ne sert qu'à naviguer.

La lecture du ticket de caisse (AJI-23) se fait sur le téléphone, avec ML Kit de Google et son modèle
embarqué dans l'application : ni la photo ni le texte lu ne sortent, ni ne sont gardés (la photo prise
depuis Ajimi est un fichier temporaire, effacé après lecture). Seul le prix va dans le carnet. ML Kit
envoie d'habitude des mesures d'usage à Google (modèle du téléphone, version de l'app, identifiant
d'installation, durées) : les composants qui les transportent (`datatransport`) sont retirés du manifeste,
et chaque mesure est jetée sur place, sans être stockée. La tâche Gradle `verifyNoTelemetry` fait échouer
le build s'ils reviennent. Mesuré sur l'émulateur, version de release : zéro octet échangé pendant et après
la lecture. À refaire à chaque montée de version de ML Kit, qui n'offre pas d'option officielle pour cela.

Aucun journal (`Log`), aucun outil d'analyse actif, aucune publicité.

## Sauvegarde Android

`allowBackup="false"`, `fullBackupContent="false"` et des règles d'extraction qui excluent tout,
pour la sauvegarde Google comme pour le transfert d'appareil. Décision : le carnet ne part pas
dans un nuage que l'utilisateur n'a pas choisi. L'autre membre en garde une copie complète ;
l'export (AJI-19) donne une sauvegarde explicite.

L'export (Réglages → Sauvegarde) prépare le fichier dans le cache privé de l'app (déjà chiffré, s'il doit l'être), le
copie, le relit, puis efface ce brouillon (AJI-124). Il écrit à l'endroit choisi par l'utilisateur, et nulle part
ailleurs : un zip avec manifeste, journal complet, photos et trois CSV lisibles.

**Par défaut, il est chiffré par une phrase de passe** (`PassphraseFile`, AJI-54) :
- Clé tirée de la phrase par PBKDF2-HMAC-SHA256, 600 000 tours et un sel propre à chaque fichier ; contenu en
  AES-256-GCM par blocs numérotés. Un fichier modifié, coupé ou rallongé est refusé **avant** de toucher au carnet.
- La phrase fait 12 caractères au moins. Courte ou devinable, elle reste le point faible : qui a le fichier peut en
  essayer autant qu'il veut. Oubliée, la sauvegarde est perdue.
- Elle contient aussi l'accès au carnet sur Firebase : la clé et le compte du téléphone (AJI-81). Qui a le fichier **et** la
  phrase peut donc lire la suite du carnet et y écrire, comme ce téléphone. Retirer ce téléphone du carnet y met fin.
- Affichée en clair (« Voir »), elle rend l'écran noir dans les captures et les applis récentes (AJI-127).
- Elle n'est jamais enregistrée. Si Android ferme l'app pendant le choix du fichier, l'export s'arrête : il n'écrit
  jamais en clair à la place.

**La sauvegarde automatique** (AJI-156), si l'utilisateur l'active : une par semaine, toujours chiffrée, dans un dossier qu'il
choisit une fois.
- La phrase n'est pas enregistrée. Le téléphone garde une clé qui en est tirée (le résultat de PBKDF2), fermée par une clé
  du Keystore d'Android, dans un dossier exclu des sauvegardes. Chaque fichier a ensuite sa propre clé, dérivée de celle-ci
  et d'un sel tiré pour lui (`PassphraseFile`, version 2 du format).
- Qui force ce téléphone peut donc ouvrir les sauvegardes automatiques, mais n'apprend pas la phrase, sauf à l'essayer
  comme sur un fichier volé. Une sauvegarde manuelle a un autre sel : cette clé ne l'ouvre pas.
- Sans la clé, rien n'est écrit : jamais de sauvegarde en clair à la place.
- Le fichier est écrit sous un nom provisoire, relu en entier, puis renommé. L'app n'efface ensuite que les sauvegardes
  automatiques de ce téléphone au-delà des trois dernières, reconnues à un repère tiré au hasard dans leur nom.
- Le dossier de synchro est refusé. Si le dossier choisi est un nuage, son hébergeur voit les dates et les tailles, pas le contenu.
- « Arrêter » efface la clé ; les sauvegardes restent, et la phrase les ouvre toujours.

Sans phrase, au choix de l'utilisateur, le zip est en clair (l'écran le dit) : qui l'a lit tout le carnet. Les cellules CSV qui commencent par
`=`, `+`, `-` ou `@` sont préfixées d'une apostrophe contre l'injection de formules dans un tableur, sauf un simple nombre négatif.

La restauration traite le fichier comme le dossier de synchro, c'est-à-dire comme non fiable :
le manifeste doit venir en premier et désigner le carnet de ce téléphone (sinon rien n'est appliqué ; un téléphone
sans carnet prend celui de la sauvegarde) ; l'accès à Firebase n'est lu que d'une sauvegarde chiffrée ;
chaque entrée du journal passe par le même applicateur que la synchro (forme, appartenance des notes,
doublons) ; le journal est borné à 200 Mo et 128 Ko par ligne, l'archive à 100 000 entrées, chaque
photo à 20 Mo et vérifiée par son empreinte ; les CSV et les noms inconnus sont ignorés. Une photo dont le journal
restauré ne parle pas n'est pas écrite. Au-delà de 4 Go de photos, ou s'il reste moins de 300 Mo libres, la restauration
n'en écrit plus et le dit (AJI-125).
Une restauration ne fait qu'ajouter les changements manquants, mais l'un d'eux peut être une suppression.

**Risque d'une sauvegarde en clair (AJI-123)** : rien ne prouve qui l'a écrite. Quelqu'un qui a eu le fichier entre les mains
peut y ajouter des changements au nom de n'importe quel membre, datés de maintenant ; restaurés, ils l'emportent et partent sur
tous les téléphones. Sur un téléphone qui a déjà un carnet, l'app répète donc la restauration sans rien écrire et, dès
qu'un élément serait modifié, supprimé ou mis de côté pour plus tard, affiche les nombres et demande confirmation. De simples ajouts
passent sans question. Sur un téléphone sans carnet, il n'y a rien à comparer : seule la sauvegarde chiffrée, dont chaque
bloc est authentifié, protège alors. C'est le choix par défaut à l'export, et celui à préférer partout.

## Photos

La photo choisie est décodée puis réencodée en WebP (plus grand côté à 1600 px) : la copie gardée
et synchronisée ne contient aucune métadonnée EXIF, dont la position GPS. L'original n'est pas
touché. Le fichier est nommé par son SHA-256, vérifié à l'écriture, à l'envoi et à la réception.
Une photo reçue de dimensions aberrantes (plus de 6 400 px de côté) n'est pas décodée.

Une photo retirée, ou dont la visite ou le resto est supprimé, quitte le carnet tout de suite. Son fichier est
effacé 30 jours plus tard (AJI-45) :
- **du téléphone**, 30 jours après que ce téléphone a vu que plus rien ne l'utilise, selon sa propre horloge :
  une date venue d'un autre téléphone ne peut pas avancer l'effacement. Ça marche aussi sans dossier de synchro ;
- **du dossier de synchro**, par le premier téléphone dont le délai est passé, et seulement si le journal dit la photo
  supprimée : une photo inconnue du carnet n'y est jamais effacée ;

Restent hors de portée : les sauvegardes déjà exportées, l'original dans la galerie, la corbeille ou les anciennes
versions gardées par l'outil de synchro (Syncthing, Nextcloud), et un téléphone qui ne synchronise plus.

## Ce qu'on lit dans le dossier de synchro

Le dossier peut être modifié de l'extérieur (outil de synchro, autre appareil, logiciel malveillant
ayant accès au dossier). Tout ce qui y est lu est donc validé :

- **Fichiers** : noms filtrés (pas de `..`, caractères restreints) ; un lot fait au plus 4 Mo et
  5 000 entrées ; une photo au plus 20 Mo et doit correspondre à son empreinte.
- **Entrées du journal** :
  - le corps fait au plus 64 Kio ;
  - il faut le bon carnet, un id UUIDv7 et un id d'entité d'au plus 200 caractères ;
  - l'horloge doit être signée par l'auteur ;
  - une entrée d'une version plus récente de l'app (`schemaVersion`, type inconnu) est gardée de côté sans être appliquée.
- **Champs** :
  - seulement des valeurs simples ou des listes de valeurs simples ;
  - au plus 50 champs, des noms de champ sûrs, 10 000 caractères par texte et 100 éléments par liste ;
  - un état qui ne correspond pas au modèle est refusé en entier.
- **Propriété** : un membre ne peut modifier que son propre nom et ses propres notes.
- **Liens** : un lien reçu n'est ouvert que s'il est `http(s)` ou `geo:`.

Ces règles sont dans `JournalApplier` (module `domain`), par lequel passent aussi les changements
faits sur le téléphone ; elles sont couvertes par `JournalApplierTest`, `FolderSyncBackendTest` et
`PhotoSyncTest`.

## Firebase (AJI-70 à AJI-72, AJI-80)

Choisi le 17/12/2026 pour remplacer le dossier partagé et le serveur auto-hébergé. **Rien n'est envoyé
sans le choix de l'utilisateur** dans les Réglages. Qui peut faire quoi, et la mise en place : `docs/FIREBASE.md`.
- **Accès** : tout est fermé par défaut (`firebase/firestore.rules`). `FirestoreRulesTest` joue dans la CI un inconnu,
  le membre d'un autre carnet, un téléphone retiré, l'usurpation d'un membre, un code expiré ou déjà utilisé.
- **Où vont les données** : la base se crée à Paris (`docs/FIREBASE.md`), mais Firebase Authentication traite les siennes **aux États-Unis
  seulement** (compte anonyme, adresse IP gardée quelques semaines).
- **Ce que Google peut lire** : ni restos, ni notes, ni photos, chiffrés sur le téléphone avant l'envoi
  (`NotebookCipher`, AES-256-GCM, AJI-53). Il voit les identifiants, les heures, les tailles et le nombre de photos,
  et l'adresse IP de chaque téléphone. Les demandes ne disent rien du modèle du téléphone.
  La clé reste entre les membres. Elle protège le contenu envoyé, pas le téléphone : qui le déverrouille lit le carnet.
- **Ce qui est gardé sur le téléphone** : de quoi se reconnecter au compte anonyme, et la clé du carnet, dans le
  stockage privé de l'app, chiffrés par une clé de l'Android Keystore (AJI-121) : une copie des fichiers ne sert à rien
  sur un autre appareil. Ils ne sortent du téléphone que dans une sauvegarde chiffrée. Qui fait tourner du code à la place
  de l'app sur ce téléphone peut encore s'en servir ; retirer le téléphone du carnet y met fin. Si le Keystore perd sa clé,
  le téléphone se relie à nouveau avec une invitation ou une sauvegarde chiffrée ; il ne crée jamais une autre clé.
- **Invitation** : le QR code et le lien contiennent la clé du carnet et un code valable une fois, un jour au plus. Qui
  intercepte le lien avant l'invité entre à sa place ; il apparaît dans la liste des téléphones et se retire. Le lien
  envoyé par une messagerie y reste : préférer le QR code. Une autre appli installée peut se déclarer pour les liens
  `ajimi://` : Android demande alors laquelle ouvrir.
- **Lien piégé** (AJI-82) : n'importe qui connaissant l'identifiant du carnet peut monter le même carnet sur son propre
  projet Firebase, et envoyer une invitation vers lui. Défenses :
  - rien ne se fait sans confirmation, et la confirmation affiche le projet ;
  - un téléphone qui a un carnet refuse une invitation pour un autre carnet ou un autre membre ;
  - un téléphone relié refuse tout autre projet, et la clé d'un carnet ne change jamais ;
  - un téléphone qui a des entrées n'entre que dans un carnet en ligne où il en retrouve une, ouverte par la clé reçue et
    identique à la sienne. Rien n'est envoyé avant. Il en va de même pour une sauvegarde chiffrée.
  Limite : un ancien membre a la clé et le contenu. Il peut monter une copie crédible, et piéger un téléphone **jamais
  relié** à Firebase. Seul le projet affiché le trahit.
- **Le propriétaire** peut écrire au nom d'un autre membre ; le compte qui a envoyé reste visible.
- **HTTP en clair** : permis dans la version de test seulement, et vers `127.0.0.1` seulement, pour l'émulateur Firestore.
- **Ce qui revient de Firebase** est une donnée externe : taille bornée, contenu authentifié par le chiffrement, puis
  contrôlé comme celui du dossier. Une entrée abîmée ou falsifiée est écartée et comptée.
- **Ce que les règles n'empêchent pas** : un membre peut effacer une photo du serveur ; le propriétaire peut inviter
  un téléphone au nom d'un autre membre (c'est ce qui permet de revenir après une perte) ; les membres voient
  l'inscription dans la liste des téléphones. Un inconnu qui connaîtrait le projet peut créer des comptes anonymes
  vides et envoyer des demandes, toutes refusées.

## Risques restants

- **Le journal est en clair dans le dossier partagé.** Noms, notes, commentaires et photos y sont
  lisibles par quiconque accède au dossier : l'hébergeur s'il s'agit d'un nuage (Nextcloud, Drive…),
  ou un autre appareil synchronisé. À préférer : Syncthing entre les téléphones du carnet, ou un dossier
  chiffré. Firebase, lui, chiffre tout sur le téléphone.
- **Qui peut écrire dans le dossier peut se faire passer pour un membre** : rien n'est signé
  cryptographiquement dans le dossier. Les validations ci-dessus limitent les dégâts (tailles, forme,
  chacun ses notes) mais ne remplacent pas une authentification : Firebase en a une, le dossier non.
- **Décodage d'images reçues** : confié au décodeur d'Android, avec bornes de taille et de dimensions.
