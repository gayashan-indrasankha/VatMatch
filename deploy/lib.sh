# Shared by azure.sh and release.sh. Sourced, never run.

# The containerapp extension is pinned to the version that was tried on this PC. An unpinned "latest" once made a beta that
# changed the default environment mode to Express without a word, and the staging job of every merge would pick up the same
# kind of surprise. A newer version is adopted by changing this number, after one run of the trial in docs/runbook.md.
CONTAINERAPP_EXTENSION_VERSION="1.3.0b6"

ensure_containerapp_extension() {
  local installed
  installed="$(az extension show --name containerapp --query version -o tsv 2>/dev/null || true)"
  if [[ "$installed" != "$CONTAINERAPP_EXTENSION_VERSION" ]]; then
    az extension add --name containerapp --version "$CONTAINERAPP_EXTENSION_VERSION" --allow-preview true --upgrade --yes --only-show-errors
    installed="$(az extension show --name containerapp --query version -o tsv)"
  fi
  [[ "$installed" == "$CONTAINERAPP_EXTENSION_VERSION" ]] || { echo "FAIL The containerapp extension is $installed, not $CONTAINERAPP_EXTENSION_VERSION"; exit 1; }
}

# Stops unless it is certain that the application does not exist. Any failure of the question itself (an expired sign-in, no network,
# a refused request) is a failure here and not "no application", because creating it again would replace the password in the secret.
require_no_app() {
  local group="$1" app="$2" environment="${3:-staging}" count
  if ! count="$(az containerapp list -g "$group" --query "[?name=='$app'] | length(@)" -o tsv 2>/dev/null)"; then
    echo "FAIL Could not ask Azure whether $app exists (sign-in expired, no network, or a refusal). Nothing was created"
    return 1
  fi
  count="${count//[$'\r\n ']/}"
  if [[ ! "$count" =~ ^[0-9]+$ ]]; then
    echo "FAIL Azure gave an answer that is not a number: \"$count\". Nothing was created"
    return 1
  fi
  if [[ "$count" != "0" ]]; then
    echo "FAIL The application $app already exists. This phase only creates it. A new image goes through: bash deploy/release.sh $environment <image@sha256:digest>"
    return 1
  fi
}
