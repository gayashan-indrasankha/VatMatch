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
