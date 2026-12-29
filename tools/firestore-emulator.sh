#!/usr/bin/env bash
# Lance une commande avec l'émulateur Firestore et nos règles, puis l'arrête (AJI-70) :
#   tools/firestore-emulator.sh ./gradlew :sync:firestoreTest
# L'émulateur est le jar officiel de Google, vérifié par son empreinte et gardé dans le cache de l'outil
# Firebase. Le jar seul évite d'installer firebase-tools et ses centaines de paquets npm. Il tourne en local,
# sans compte ni projet. Version et empreinte : src/emulator/downloadableEmulatorInfo.json de firebase-tools 15.39.0.
set -euo pipefail
version=1.22.0
sha256=9b6498b7f62714d67f48f59b3818883cd682dbcd46b9f59511de81c97bb5166c
port="${FIRESTORE_EMULATOR_PORT:-8185}"

[ $# -gt 0 ] || { echo "Usage : $0 <commande>" >&2; exit 2; }
repo=$(cd "$(dirname "$0")/.." && pwd)
cache="$HOME/.cache/firebase/emulators"
jar="$cache/cloud-firestore-emulator-v$version.jar"

# sha256sum : Linux, Git Bash et macOS récent ; shasum : macOS plus ancien.
sha256check=(sha256sum -c -)
command -v sha256sum > /dev/null || sha256check=(shasum -a 256 -c -)
verify() { echo "$sha256  $1" | "${sha256check[@]}" > /dev/null; }

if [ ! -f "$jar" ]; then
  mkdir -p "$cache"
  curl -sSfL --retry 4 --retry-all-errors -o "$jar.part" "https://storage.googleapis.com/firebase-preview-drop/emulator/cloud-firestore-emulator-v$version.jar"
  verify "$jar.part"
  mv "$jar.part" "$jar"
fi
verify "$jar"

if curl -s -o /dev/null "http://127.0.0.1:$port/"; then
  echo "Le port $port est déjà pris : choisir FIRESTORE_EMULATOR_PORT." >&2
  exit 1
fi

log=$(mktemp)
# En anglais : sur une machine en français, l'émulateur 1.22.0 plante en écrivant certains refus (traduction
# absente), répond 500 au lieu de 403 et garde un verrou sur le document.
java -Duser.language=en -Duser.country=US -jar "$jar" --host 127.0.0.1 --port "$port" --rules "$repo/firebase/firestore.rules" > "$log" 2>&1 &
pid=$!
trap 'kill "$pid" 2> /dev/null || true; wait "$pid" 2> /dev/null || true; rm -f "$log"' EXIT

for _ in $(seq 60); do
  curl -s -o /dev/null "http://127.0.0.1:$port/" && break
  kill -0 "$pid" 2> /dev/null || break
  sleep 0.5
done
curl -s -o /dev/null "http://127.0.0.1:$port/" || { cat "$log" >&2; echo "L'émulateur n'a pas démarré." >&2; exit 1; }

FIRESTORE_EMULATOR_HOST="127.0.0.1:$port" "$@"
