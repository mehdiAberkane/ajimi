#!/usr/bin/env bash
# Régénère gradle/verification-metadata.xml (AJI-46) après un changement de dépendance (PR Dependabot comprise).
#   tools/verification-metadata.sh
# Gradle n'accepte que les dépendances dont l'empreinte SHA-256 est notée dans ce fichier : une dépendance modifiée
# en amont fait échouer la construction. Ce script retélécharge tout, comme la CI qui part d'un cache vide, et
# relance chaque tâche de la CI et de la release pour noter toutes les dépendances. Relire le diff avant de commiter :
# il ne doit qu'ajouter ou retirer des versions, jamais changer l'empreinte d'une version déjà notée (la CI le refuse, tools/verification-diff.py).
set -euo pipefail
cd "$(dirname "$0")/.."
write=(--console=plain --refresh-dependencies --write-verification-metadata sha256)

./gradlew "${write[@]}" ktlintCheck test lint assembleDebug assembleRelease coverage
./gradlew "${write[@]}" -Pajimi.lock --write-locks \
  :app:dependencies --configuration releaseRuntimeClasspath
tools/firestore-emulator.sh ./gradlew "${write[@]}" :sync:firestoreTest :app:testDebugUnitTest --tests '*FirebaseSwitchTest'

# aapt2 a un binaire par système : Gradle n'a noté que celui de cette machine. La CI tourne sous Linux, le
# développement sous macOS et Windows : on note les trois.
# L'empreinte vient du dépôt de Google, comparée à celle qu'il publie à côté.
python=python3
"$python" -c "" 2> /dev/null || python=python # Windows
"$python" - <<'PY'
import hashlib, re, urllib.request
path = "gradle/verification-metadata.xml"
text = open(path, encoding="utf-8").read()
base = "https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2"
for version in sorted(set(re.findall(r'name="aapt2" version="([^"]+)"', text))):
    for system in ("linux", "osx", "windows"):
        name = f"aapt2-{version}-{system}.jar"
        if name in text:
            continue
        jar = urllib.request.urlopen(f"{base}/{version}/{name}").read()
        sha = hashlib.sha256(jar).hexdigest()
        published = urllib.request.urlopen(f"{base}/{version}/{name}.sha256").read().decode().split()[0]
        if sha != published:
            raise SystemExit(f"{name} : empreinte {sha} différente de celle publiée {published}")
        anchor = f'      <component group="com.android.tools.build" name="aapt2" version="{version}">\n'
        entry = (f'         <artifact name="{name}">\n'
                 f'            <sha256 value="{sha}" origin="dl.google.com (empreinte publiée vérifiée)"/>\n'
                 f'         </artifact>\n')
        text = text.replace(anchor, anchor + entry, 1)
        print(f"Ajouté : {name}")
open(path, "w", encoding="utf-8", newline="\n").write(text)
PY
