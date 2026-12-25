#!/usr/bin/env bash
# Starts one image on one environment and waits until that version answers. Going back is the same command with an older image.
# Use:  bash deploy/release.sh <staging|production> <ghcr.io/owner/name@sha256:...> [commit]
# Without a commit, the image is pulled once and the commit is read from its label (the image is public, so no sign-in).
# Azure keeps the old revision running until the new one passes its probes, so a bad image ends here with an error
# and the visitors still get the old version. No password is used here: the sign-in is the one of az (on the PC) or OIDC (in a workflow).
set -euo pipefail
cd "$(dirname "$0")/.."

environment="${1:?Use: release.sh <staging|production> <image@sha256:digest> [commit]}"
image="${2:?Give the image with its digest, such as ghcr.io/owner/name@sha256:...}"
commit="${3:-}"

[[ "$image" =~ ^ghcr\.io/[a-z0-9._/-]+@sha256:[0-9a-f]{64}$ ]] || { echo "FAIL The image must be written as ghcr.io/<owner>/<name>@sha256:<64 hex digits>"; exit 1; }
[[ -z "$commit" || "$commit" =~ ^[0-9a-f]{40}$ ]] || { echo "FAIL The commit must be 40 hex digits"; exit 1; }

group="$(node deploy/config.mjs get "$environment" resourceGroup)"
app="$(node deploy/config.mjs get "$environment" app)"
settings_text="$(node deploy/config.mjs env-args "$environment")"
readarray -t settings <<< "$settings_text"
subscription="${AZURE_SUBSCRIPTION_ID:-$(az account show --query id -o tsv)}"

if [[ -z "$commit" ]]; then
  docker pull --quiet "$image" > /dev/null
  commit="$(docker inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image")"
  [[ "$commit" =~ ^[0-9a-f]{40}$ ]] || { echo "FAIL The image has no commit label. Give the commit as the third word"; exit 1; }
fi

az extension add --name containerapp --upgrade --yes --only-show-errors
before="$(az containerapp show --subscription "$subscription" -g "$group" -n "$app" --query "properties.template.containers[0].image" -o tsv)"
echo "Now running: $before"
echo "Starting:    $image (commit ${commit:0:7})"

# The settings are stated again with every release, so a release always brings the settings of this repository.
az containerapp update --subscription "$subscription" -g "$group" -n "$app" --image "$image" --set-env-vars "${settings[@]}" --only-show-errors --query "properties.latestRevisionName" -o tsv

if node deploy/smoke.mjs "$environment" --commit "$commit" --wait 300; then
  echo "Released ${commit:0:7} on $environment. To go back: bash deploy/release.sh $environment $before"
else
  echo "FAIL ${commit:0:7} did not become the answering version. Azure keeps sending visitors to the old revision. It was: $before"
  exit 1
fi
