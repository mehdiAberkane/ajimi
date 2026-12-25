#!/usr/bin/env bash
# Défauts de sécurité propres à Android, par mobsfscan (AJI-76) : analyse locale, rien n'est envoyé.
#   tools/mobsfscan.sh [dossier de travail]
# Sans dossier, un dossier temporaire, effacé à la fin.
# Installe la version figée (empreintes vérifiées) dans un environnement Python à part, vérifie sur un
# témoin que l'analyse voit bien des défauts, puis analyse les sources : un ERROR ou un WARNING fait échouer.
# Exceptions : .mobsf et les commentaires « mobsf-ignore: ».
set -euo pipefail
# libsast, sur lequel il repose, n'analyse rien sous Windows et conclut « aucun problème ».
case "$(uname -s)" in
  MINGW* | MSYS* | CYGWIN*) echo "mobsfscan ne marche pas sous Windows : la CI le lance sur chaque PR." >&2; exit 2 ;;
esac
repo=$(cd "$(dirname "$0")/.." && pwd)
work=${1:-}
if [ -z "$work" ]; then
  work=$(mktemp -d)
  trap 'rm -rf "$work"' EXIT
fi
venv="$work/mobsfscan-venv"

python3 -m venv "$venv"
"$venv/bin/pip" install --quiet --disable-pip-version-check --require-hashes --no-deps \
  -r "$repo/tools/mobsfscan-requirements.txt"

# mobsfscan appelle la commande semgrep : sans elle, il conclut « aucun problème ».
export PATH="$venv/bin:$PATH"
export SEMGREP_ENABLE_VERSION_CHECK=0 SEMGREP_SEND_METRICS=off
semgrep --version > /dev/null
cd "$repo"

if mobsfscan --config .mobsf --exit-warning tools/mobsfscan-canary > /dev/null 2>&1; then
  echo "Le témoin passe sans défaut : l'analyse ne fonctionne pas." >&2
  exit 1
fi

mobsfscan --config .mobsf --exit-warning app/src/main sync/src/main domain/src/main
