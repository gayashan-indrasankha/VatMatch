#!/usr/bin/env bash
# Starts one image on one environment and waits until that version answers. Going back starts an older image the same way: this command on staging, the Release workflow on production.
# Use:  bash deploy/release.sh <staging|production> <ghcr.io/owner/name@sha256:...> [commit] [--going-back]
# --going-back is the fourth word. Without a commit, give "" as the third one.
# Production only starts an image of this repository that staging runs now (deploy/guard.mjs). --going-back starts an older image
# on purpose: the owner and the label are still checked, only the question about staging is skipped.
# Without a commit, the image is pulled once and the commit is read from its label (the image is public, so no sign-in).
# A bad image ends here with an error and the image to go back to. The trial of 26 December 2026 showed that the old revision kept
# answering while it was awake. What a visitor gets after it has scaled to zero was not tried. No password is used here: the sign-in
# is the one of az (on the PC) or OIDC (in a workflow).
set -euo pipefail
cd "$(dirname "$0")/.."

environment="${1:?Use: release.sh <staging|production> <image@sha256:digest> [commit]}"
image="${2:?Give the image with its digest, such as ghcr.io/owner/name@sha256:...}"
commit="${3:-}"
# Only the fourth word is the switch, so --going-back typed in the place of the commit is refused as a commit.
[[ -z "${4:-}" || "${4:-}" == --going-back ]] || { echo "FAIL The fourth word can only be --going-back"; exit 1; }
going_back=()
[[ -z "${4:-}" ]] || going_back=(--going-back)

[[ "$image" =~ ^ghcr\.io/[a-z0-9._/-]+@sha256:[0-9a-f]{64}$ ]] || { echo "FAIL The image must be written as ghcr.io/<owner>/<name>@sha256:<64 hex digits>"; exit 1; }
[[ -z "$commit" || "$commit" =~ ^[0-9a-f]{40}$ ]] || { echo "FAIL The commit must be 40 hex digits"; exit 1; }

group="$(node deploy/config.mjs get "$environment" resourceGroup)"
app="$(node deploy/config.mjs get "$environment" app)"
settings_text="$(node deploy/config.mjs env-args "$environment")"
readarray -t settings <<< "$settings_text"
subscription="${AZURE_SUBSCRIPTION_ID:-$(az account show --query id -o tsv)}"

# The label is read when no commit was given, and always for production, where it must agree with the commit that was typed.
label=""
if [[ -z "$commit" || "$environment" == production ]]; then
  docker pull --quiet "$image" > /dev/null
  label="$(docker inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image")"
  [[ "$label" =~ ^[0-9a-f]{40}$ ]] || { echo "FAIL The image has no commit label. Give the commit as the third word"; exit 1; }
  [[ -n "$commit" ]] || commit="$label"
fi
if [[ "$environment" == production ]]; then
  node deploy/guard.mjs "$image" "$commit" "$label" "${going_back[@]}" || exit 1
fi

source "$(dirname "$0")/lib.sh"
ensure_containerapp_extension
# "Before" is the image of the revision that answers now. The template of the application is not used for it: after a failed
# release the template already holds the failed image, and going back to that would not go back.
answering="$(az containerapp show --subscription "$subscription" -g "$group" -n "$app" --query properties.latestReadyRevisionName -o tsv)"
[[ -n "$answering" ]] || { echo "FAIL The application has no ready revision, so there is nothing to go back to"; exit 1; }
before="$(az containerapp revision show --subscription "$subscription" -g "$group" -n "$app" --revision "$answering" --query "properties.template.containers[0].image" -o tsv)"
back="bash deploy/release.sh $environment $before"
# Production goes back through the Release workflow, never by a command on a PC: only the workflow waits for Gayashan's approval
# in the environment "production". The form asks for the commit of the old image, so it is read from its label here. A label
# that cannot be read must not stop the release.
if [[ "$environment" == production ]]; then
  before_commit="$(docker pull --quiet "$before" > /dev/null && docker inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$before")" || before_commit=""
  [[ "$before_commit" =~ ^[0-9a-f]{40}$ ]] || before_commit="(its label could not be read: on the repository's Packages page, take the 40-digit tag of the version with this digest)"
  back="Actions, workflow \"Release\", with image $before, commit $before_commit and going_back ticked"
fi
echo "Now running: $before (revision $answering)"
echo "Starting:    $image (commit ${commit:0:7})"

# The settings are stated again with every release, so a release always brings the settings of this repository.
# set -e would end the script on a failed update without a word about going back, so the failure is handled here.
if ! az containerapp update --subscription "$subscription" -g "$group" -n "$app" --image "$image" --set-env-vars "${settings[@]}" --only-show-errors --query "properties.latestRevisionName" -o tsv; then
  echo "FAIL The update of $app was refused or failed. Revision $answering was answering before. To go back, if anything changed: $back"
  exit 1
fi

smoke=0
node deploy/smoke.mjs "$environment" --commit "$commit" --wait 300 || smoke=$?
if [[ "$smoke" == 0 ]]; then
  echo "Released ${commit:0:7} on $environment. To go back: $back"
elif [[ "$smoke" == 3 ]]; then
  # Every other check passed. The release still ends as failed, because nobody has seen that the roles hold.
  echo "FAIL ${commit:0:7} answers on $environment, but the demo is full, so the check of the roles is not proven. Nothing shows that"
  echo "this version is broken, so this is no reason for an older one. Sign in as the preparer, press Reset the demo, and check again with:"
  echo "  node deploy/smoke.mjs $environment --commit $commit"
  exit 1
else
  echo "FAIL ${commit:0:7} did not become the answering version within 5 minutes."
  echo "The trial of 26 December 2026 showed that the old revision kept answering while it was awake. What a visitor gets after it has"
  echo "scaled to zero was not tried. So do not wait: go back with the image that was answering: $back"
  exit 1
fi
