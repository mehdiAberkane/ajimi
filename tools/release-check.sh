#!/usr/bin/env bash
# Refuse un tag de release posé par erreur (AJI-146), avant toute construction et toute signature :
#   tools/release-check.sh vX.Y.Z
# Le tag doit avoir la bonne forme, désigner un commit déjà sur origin/main (donc passé par une PR), et porter une
# version plus haute que toutes celles déjà taguées. Demande l'historique complet et les tags (git fetch --tags).
set -euo pipefail
tag=${1:?Usage : tools/release-check.sh vX.Y.Z}
fail() { echo "::error::$1"; exit 1; }

[[ "$tag" =~ ^v[0-9]+\.[0-9]{1,2}\.[0-9]{1,2}$ ]] || fail "Tag $tag invalide : attendu vX.Y.Z avec Y et Z < 100"
commit=$(git rev-parse --verify --quiet "refs/tags/$tag^{commit}") || fail "Tag $tag introuvable"
git merge-base --is-ancestor "$commit" refs/remotes/origin/main \
  || fail "Le commit de $tag n'est pas sur main : fusionner d'abord la PR, puis taguer main"

# Le même ordre que versionCode : X*10000 + Y*100 + Z.
code() { local v=${1#v} x y z; IFS=. read -r x y z <<< "$v"; echo $((10#$x * 10000 + 10#$y * 100 + 10#$z)); }
mine=$(code "$tag")
while read -r other; do
  [[ "$other" != "$tag" && "$other" =~ ^v[0-9]+\.[0-9]{1,2}\.[0-9]{1,2}$ ]] || continue
  [ "$mine" -gt "$(code "$other")" ] || fail "$tag n'est pas plus haute que $other, déjà taguée"
done < <(git tag --list 'v*')
echo "$tag : sur main, et plus haute que toutes les versions déjà taguées."
