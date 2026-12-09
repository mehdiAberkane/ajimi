# Ajimi (味見)

Carnet de restaurants privé, pour une personne seule ou un groupe : les restos à tester, ceux qu'on a aimés, nos notes, nos plats.

- **Privé** : pas de compte en ligne, rien n'est publié.
- **Hors ligne d'abord** : tout est sur le téléphone ; la synchro entre les membres, s'il y en a plusieurs, passe par un dossier partagé (puis un serveur auto-hébergé).
- **Android** : Kotlin, Jetpack Compose, Room, Hilt.

## Organisation

| Module | Rôle |
|---|---|
| `app/` | Application Android : UI Compose, base Room (source de vérité), injection Hilt. |
| `domain/` | Kotlin pur : modèles, interfaces des dépôts, cas d'usage. Ne dépend ni d'Android ni de Room. |
| `sync/` | Kotlin pur : l'interface `SyncBackend` et ses transports. L'app ne voit la synchro qu'à travers elle. |

Les schémas Room sont versionnés dans `app/schemas/`.

## Construire

Prérequis : JDK 21 et le SDK Android (plateforme 37.2).

```bash
./gradlew test lint assembleDebug
```

L'APK de debug est dans `app/build/outputs/apk/debug/`. Il s'installe à côté de la version de release (identifiant `app.ajimi.debug`).

## Releases et mises à jour

Un tag `vX.Y.Z` publie une release GitHub (APK signé + `latest.json`) ; l'app se met à jour depuis
Réglages → « Vérifier les mises à jour ». Mise en place de la clé et procédure : [docs/RELEASE.md](docs/RELEASE.md).

Sécurité et vie privée : voir [docs/SECURITY.md](docs/SECURITY.md).
