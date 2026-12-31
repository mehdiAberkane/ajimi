# Publier une release

## Une fois : la clé de signature

Android n'installe une mise à jour que si elle est signée avec **la même clé** que la version installée.
Perdre cette clé oblige à désinstaller l'app (et donc à perdre les données locales non synchronisées).

1. Créer le keystore sur ta machine (jamais dans le dépôt) :

   ```bash
   keytool -genkeypair -v -keystore ajimi-release.jks -alias ajimi -keyalg RSA -keysize 4096 -validity 36500
   ```

2. **Le sauvegarder hors de GitHub**, avec ses deux mots de passe, dans ton gestionnaire de mots de passe.

3. Sur GitHub, créer l'environnement **`release`** (Settings → Environments) :
   - *Deployment branches and tags* : seulement les tags `v*.*.*` ;
   - secrets de l'environnement :
     - `ANDROID_KEYSTORE_BASE64` : le contenu de `base64 < ajimi-release.jks` ;
     - `ANDROID_KEYSTORE_PASSWORD` : le mot de passe du keystore ;
     - `ANDROID_KEY_ALIAS` : `ajimi` ;
     - `ANDROID_KEY_PASSWORD` : le mot de passe de la clé.

4. Protéger les tags `v*` (Settings → Rules → Rulesets, cible *Tag*) pour que personne d'autre ne puisse déclencher une release.

5. Activer les **releases immuables** (Settings → General → Releases) : une release publiée ne change plus, ni ses fichiers ni son
   tag. Une release ratée se corrige donc avec un nouveau numéro.

## À chaque version

```bash
git switch main && git pull --ff-only
git tag v0.2.0
git push origin v0.2.0
```

Le workflow `Release` contrôle d'abord le tag (`tools/release-check.sh`) : son commit doit être sur `main`, et sa version plus
haute que toutes les autres. Sinon il s'arrête là, sans rien construire ni signer. Un tag refusé se supprime :
`git push origin :refs/tags/vX.Y.Z`. Ce contrôle évite une erreur ; ce qui empêche quelqu'un d'autre de poser un tag, c'est la
règle de l'étape 4.

Il relance ensuite la CI, construit l'APK **sans** les secrets, le signe dans l'environnement `release`, **l'ouvre sur un
émulateur**, atteste la provenance des fichiers (sans la clé) puis publie la release avec :

- `ajimi-X.Y.Z.apk` ;
- `ajimi-X.Y.Z.apk.sha256` ;
- `ajimi-X.Y.Z.cdx.json` : l'inventaire (SBOM CycloneDX) des bibliothèques livrées dans l'APK ;
- `latest.json` (version, `versionCode`, SHA-256, adresse de l'APK, notes) que lit l'app,
  au lancement ou par « Vérifier les mises à jour ».

### L'essai de l'APK signé

Les autres tests tournent sur du code non minifié et sans code natif. Le job « Essayer l'APK signé » fait donc un vrai
parcours sur l'APK qui sera publié (`tools/smoke/smoke.py`) : ouverture, création du carnet, lien Google Maps partagé,
visite, lecture d'un ticket de caisse (ML Kit), carte (MapLibre), puis relance de l'app. S'il échoue, rien n'est publié.
Les captures et le journal sont dans l'artefact `smoke` du workflow. La CI fait le même parcours sur chaque PR, avec
une clé jetable.

- Si l'échec vient de l'émulateur ou du réseau : relancer le job (*Re-run failed jobs*).
- Si l'app plante : corriger, puis publier avec un nouveau tag.
- Un texte d'écran changé peut casser le parcours : le mettre à jour dans `tools/smoke/smoke.py`.

Sur ta machine, avec un émulateur ouvert où Ajimi n'est pas installé :

```bash
tools/smoke/smoke.py ajimi-X.Y.Z.apk /tmp/captures
```

## Vérifier qu'un APK sort bien de ce dépôt

Chaque APK publié a une **attestation de provenance** GitHub (AJI-78) : une preuve publique, signée avec Sigstore,
qu'il a été construit par le workflow `release.yml` de ce dépôt, à partir d'un tag donné. Depuis la v0.12.0, son inventaire
(`.cdx.json`) et `latest.json` en ont une aussi (AJI-146). Avec la CLI GitHub :

```bash
gh attestation verify ajimi-X.Y.Z.apk --repo mehdiAberkane/ajimi
```

La commande affiche le dépôt, le workflow et le commit d'origine. Elle échoue si l'APK a été modifié, même d'un
octet, ou s'il ne vient pas de ce dépôt. Le workflow la lance lui-même avant de publier, sur chaque fichier attesté et sur
une copie modifiée de l'APK, qui doit être refusée.

L'attestation complète l'empreinte `.sha256` et la vérification de signature faite par l'app : l'empreinte prouve que
le fichier n'a pas changé depuis la release, l'attestation dit d'où il vient.

`versionCode = X*10000 + Y*100 + Z` : Y et Z restent sous 100, et chaque tag doit être plus grand que le précédent.

## Première installation

Télécharger l'APK depuis la page de la release, l'ouvrir sur le téléphone et autoriser l'installation.
L'app propose les versions suivantes au lancement, dans la journée ; sinon, Réglages → « Vérifier les mises à jour ».
