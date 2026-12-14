# Serveur de synchro auto-hébergé

Le serveur (module `server/`, AJI-20) remplacera le dossier partagé comme transport de la synchro.
Il est **auto-hébergé** : il tourne sur une machine du propriétaire du carnet, aucun service tiers.

État : le serveur existe et est testé. L'appli ne sait pas encore lui parler (AJI-35), la bascule depuis
le dossier partagé et les invitations par QR viendront ensuite (AJI-36), puis le déploiement complet
(TLS, sauvegardes, AJI-37).

## Ce qu'il fait

- Il garde le **journal** de chaque carnet, dans l'ordre d'arrivée, et le rend page par page.
  Il ne lit pas le contenu des entrées : il vérifie seulement qu'un membre n'écrit que **dans son
  carnet et en son nom**, et que chaque entrée a une forme sage (identifiant, horloge, taille).
  Un lot avec une entrée refusée est refusé en entier.
- Il garde les **photos**, rangées par carnet et nommées par leur SHA-256, vérifié à l'envoi.
- Chaque membre a un **jeton secret** (pas de mot de passe). Le serveur n'en garde que l'empreinte.

Contrat HTTP : `sync/src/main/kotlin/app/ajimi/sync/server/ServerApi.kt`.

| Requête | Rôle |
|---|---|
| `GET /health` | Vivant ? (sans jeton) |
| `POST /v1/journal` | Envoie un lot d'entrées (idempotent) |
| `GET /v1/journal?since=<curseur>&limit=<n>` | Les entrées arrivées depuis le curseur |
| `PUT /v1/photos/<sha256>` | Envoie une photo |
| `GET /v1/photos/<sha256>` | Lit une photo |
| `DELETE /v1/photos/<sha256>` | Efface une photo (sans effet si elle n'y est pas) |
| `GET /v1/photos` | Liste les empreintes des photos du carnet |

Toutes, sauf `/health`, portent `Authorization: Bearer <jeton>`. Aucun identifiant de carnet ni de
membre n'apparaît dans les adresses : le serveur les déduit du jeton.

## Lancer en local

```sh
./gradlew :server:installDist
export AJIMI_DATA=./server/data
server/build/install/ajimi-server/bin/ajimi-server token <id du carnet> <id du membre>   # affiche le jeton, une fois
server/build/install/ajimi-server/bin/ajimi-server serve                                # écoute sur 127.0.0.1:8080
```

`ajimi-server revoke <carnet> <membre>` retire les jetons d'un membre (téléphone perdu).

Réglages : `AJIMI_DATA` (dossier des données : `ajimi.db` et `photos/`), `AJIMI_HOST`
(`127.0.0.1` par défaut), `AJIMI_PORT` (`8080`).

## Docker

```sh
./gradlew :server:installDist
docker build -f server/Dockerfile -t ajimi-server .
docker run -d --name ajimi -v ajimi-data:/data -p 127.0.0.1:8080:8080 ajimi-server
docker exec ajimi /opt/ajimi-server/bin/ajimi-server token <carnet> <membre>
```

Le conteneur tourne sans droits root, avec les données dans le volume `/data`.

**Ne pas l'exposer tel quel sur Internet** : il parle HTTP. Il faut un reverse proxy TLS devant
(Caddy, Traefik, nginx) ; l'appli refusera toute adresse qui n'est pas en `https://`. Le guide de
déploiement, les sauvegardes et les limites de débit sont l'objet d'AJI-37.
