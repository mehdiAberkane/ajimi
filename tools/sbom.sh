#!/usr/bin/env bash
# Écrit l'inventaire (SBOM CycloneDX) des bibliothèques livrées dans l'application.
#   tools/sbom.sh <osv-scanner> <version d'Ajimi> <fichier à écrire>
# Part du verrou Gradle app/gradle.lockfile, donc des versions exactes de l'APK :
#   ./gradlew -Pajimi.lock --write-locks :app:dependencies --configuration releaseRuntimeClasspath
set -euo pipefail
osv=$1 version=$2 out=$3
lock=app/gradle.lockfile
raw=$(mktemp)
trap 'rm -f "$raw"' EXIT

"$osv" scan source --lockfile="$lock" --all-packages --format=cyclonedx-1-5 > "$raw"

jq --arg version "$version" '.metadata.component = {
    type: "application", "bom-ref": "app.ajimi", name: "Ajimi", version: $version
  }' "$raw" > "$out"

# Un inventaire incomplet serait pire que pas d'inventaire : autant de bibliothèques que dans le verrou.
expected=$(grep -c '=releaseRuntimeClasspath$' "$lock")
found=$(jq '[.components[] | select(.purl | startswith("pkg:maven/"))] | length' "$out")
echo "SBOM : $found bibliothèques, $expected dans le verrou."
[ "$found" -eq "$expected" ] || { echo "::error::SBOM incomplet"; exit 1; }
