# Google Places : régler sa clé

Ajimi peut retrouver un resto importé de Google Maps dans Google Places, puis afficher ses infos (adresse, horaires,
téléphone, prix, note) quand on ouvre sa fiche. C'est facultatif ; sans clé, rien ne change.

## Ce qui est gardé, et ce qui ne l'est pas

Les conditions de Google Maps Platform (§ 3.3.2) interdisent de stocker son contenu. Ajimi garde donc seulement :

- l'identifiant Google du lieu (Place ID), le seul contenu qu'on a le droit de conserver ;
- la clé d'API, sur le téléphone qui l'a saisie, et nulle part ailleurs.

Le reste est demandé à Google à chaque ouverture de fiche, puis oublié. Les infos ne sont jamais montrées sur la carte.

Google voit les liens et les identifiants envoyés, donc la liste de tes restos.

## La clé ne sort pas du téléphone

- Elle est chiffrée par une clé du Keystore d'Android, dans un dossier exclu des sauvegardes.
- Elle n'est ni synchronisée, ni mise dans la sauvegarde chiffrée d'Ajimi, ni écrite dans un journal.
- Elle passe dans l'en-tête `X-Goog-Api-Key`, jamais dans l'adresse.
- Elle n'est enregistrée qu'après un essai réussi auprès de Google.

Chaque téléphone qui veut ces infos règle sa clé, la même ou une autre.

## Pas à pas

1. **Un projet à part.** Dans la [console Google Cloud](https://console.cloud.google.com/), crée un projet, par
   exemple `ajimi-places`. Ne prends pas le projet Firebase : il resterait sans facturation.
2. **La facturation.** Associe un compte de facturation au projet. Google l'exige même pour la part gratuite.
3. **Les deux API.** Dans « API et services », puis « Bibliothèque », active :
   - **Places API (New)**, pour les infos d'une fiche ;
   - **Maps Tools API**, pour passer d'un lien Google Maps au Place ID (gratuit).
4. **La clé.** Dans « Identifiants », crée une clé d'API, puis restreins-la :
   - *Restrictions relatives aux applications* : « Applications Android ». Ajoute le nom de paquet et l'empreinte
     SHA-1 que montre Ajimi dans Réglages, puis « Clé Google Places ». La version publiée et la version de
     développement ont des empreintes différentes.
   - *Restrictions relatives aux API* : seulement Places API (New) et Maps Tools API.
5. **Un plafond.** Dans « Quotas et limites du système » de Places API (New), baisse la limite par jour de
   « Place Details », par exemple à 30. Un budget avec alerte, dans « Facturation », prévient en plus d'un dépassement.
6. **Dans Ajimi.** Réglages, puis « Clé Google Places » : colle la clé, puis « Essayer et enregistrer ». Ajimi fait
   deux appels gratuits pour vérifier la clé, et dit précisément ce qui manque si Google la refuse.

## Ce que ça coûte

Le gratuit est compté par mois et par type d'appel (tarifs consultés le 17/12/2026, à revérifier) :

| Usage | Appels gratuits par mois |
|-|-|
| Lien Google Maps vers Place ID | sans limite (0 $) |
| Fiche avec horaires, téléphone, prix ou note (« Enterprise ») | 1 000 |

Ajimi demande les infos d'une fiche au plus une fois par ouverture.

Ajouter un resto par son lien (« Depuis Google Maps », ou un partage) fait un appel gratuit pour trouver l'identifiant. Un
appel « Enterprise » s'y ajoute seulement si la fiche n'a pas encore de nom : par exemple avec un identifiant seul. Google
n'autorise pas à garder son texte, le nom se recopie donc à la main. La recherche par nom passe par OpenStreetMap,
sans clé.

## Effacer la clé

Réglages, puis « Clé Google Places », puis « Effacer la clé de ce téléphone ». Pour la rendre inutilisable partout,
supprime-la aussi dans la console.
