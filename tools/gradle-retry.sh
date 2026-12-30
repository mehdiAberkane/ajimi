#!/usr/bin/env bash
# Lance ./gradlew, et le relance si un téléchargement a échoué (AJI-152) :
#   tools/gradle-retry.sh test lint
# Une panne de quelques secondes d'un dépôt Maven faisait échouer la CI. Seules ces pannes sont rejouées : un test, une
# compilation ou une empreinte refusée échoue du premier coup.
set -uo pipefail
delays=(${GRADLE_RETRY_DELAYS:-15 60})
cd "$(dirname "$0")/.." || exit 2

network='Could not (GET|HEAD|download|get resource)|Plugin .* was not found in any of the following sources'
network+='|Connection (reset|refused|timed out)|Read timed out|UnknownHostException|Remote host terminated the handshake'
network+='|Received status code (429|5[0-9][0-9]) from server'
never='Dependency verification failed|There were failing tests|Compilation error'

log=$(mktemp)
trap 'rm -f "$log"' EXIT
for try in $(seq 0 ${#delays[@]}); do
  ./gradlew "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  [ "$status" -eq 0 ] && exit 0
  if [ "$try" -eq ${#delays[@]} ] || grep -qE "$never" "$log" || ! grep -qE "$network" "$log"; then exit "$status"; fi
  echo "::warning::Téléchargement en panne : nouvel essai dans ${delays[$try]} s."
  sleep "${delays[$try]}"
done
