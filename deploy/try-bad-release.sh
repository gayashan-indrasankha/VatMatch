#!/usr/bin/env bash
# Shows that a release that cannot start leaves the old version running. Staging only.
# It points the application at a database address that does not exist, which makes the new revision fail its probes,
# and then asks the public address which commit answers. Afterwards, release.sh puts the true settings back.
# Use:  bash deploy/try-bad-release.sh
set -euo pipefail
cd "$(dirname "$0")/.."
environment=staging
group="$(node deploy/config.mjs get "$environment" resourceGroup)"
app="$(node deploy/config.mjs get "$environment" app)"
url="$(node deploy/config.mjs get "$environment" url)"
subscription="${AZURE_SUBSCRIPTION_ID:-$(az account show --query id -o tsv)}"

before="$(curl -fsS --max-time 120 "$url/api/info" | node -e "process.stdin.on('data',d=>console.log(JSON.parse(d).commit))")"
echo "Answering before: $before"
echo "Starting a revision that cannot reach its database (an error below is expected)"
az containerapp update --subscription "$subscription" -g "$group" -n "$app" \
  --set-env-vars "SPRING_DATASOURCE_URL=jdbc:postgresql://does-not-exist.invalid:5432/none" --only-show-errors -o none || echo "The update reported a failure, as it should"
sleep 120
after="$(curl -fsS --max-time 120 "$url/api/info" | node -e "process.stdin.on('data',d=>console.log(JSON.parse(d).commit))")"
echo "Answering after:  $after"
az containerapp revision list --subscription "$subscription" -g "$group" -n "$app" --query "[].{name:name,active:properties.active,health:properties.healthState,traffic:properties.trafficWeight}" -o table
[[ "$before" == "$after" ]] || { echo "FAIL The commit changed, so the bad revision got traffic"; exit 1; }
echo "ok The old version kept answering. Now put the true settings back with release.sh"
