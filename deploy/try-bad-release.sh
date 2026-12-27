#!/usr/bin/env bash
# Shows that, within a few minutes of a release that cannot start, the old revision keeps answering while it is awake.
# What a visitor gets after the old revision has scaled to zero was not tried. Staging only.
# The bad release is the same image with a database address that does not exist (the address is only made up for this
# trial). The new revision cannot start, so it must never get traffic. Because both revisions run the same image, /api/info
# shows the same commit whichever one answers, so the commit is printed as information and is NOT the proof.
# The proof is three facts, each a FAIL if untrue:
#   (a) the new revision is not Healthy (its runningState is printed as information: "not running" alone is no proof, because a healthy revision can be asleep)
#   (b) the revision that was active before is still active, Healthy, and Running (or RunningAtMaxScale)
#   (c) node deploy/smoke.mjs staging passes: it signs in, which needs the database, and only the old revision can reach it
# trafficWeight is printed as information and is not a check. On 26 December 2026 Azure showed trafficWeight 100 on the failed new
# revision and 0 on the old one while the old one kept answering. In single revision mode the weight names the target. Azure
# (Learn, container-apps/revisions, zero downtime deployment) keeps sending requests to the existing revision until the new one is ready.
# Use:  bash deploy/try-bad-release.sh
set -euo pipefail
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1
export MSYS2_ENV_CONV_EXCL='*'
environment=staging
group="$(node deploy/config.mjs get "$environment" resourceGroup)"
app="$(node deploy/config.mjs get "$environment" app)"
url="$(node deploy/config.mjs get "$environment" url)"
subscription="${AZURE_SUBSCRIPTION_ID:-$(az account show --query id -o tsv)}"

# Names, flags and numbers only. No setting of the application is ever printed.
revisions() {
  az containerapp revision list --subscription "$subscription" -g "$group" -n "$app" \
    --query "[].{name:name, active:properties.active, healthState:properties.healthState, runningState:properties.runningState, trafficWeight:properties.trafficWeight, createdTime:properties.createdTime}" -o json
}
table() { REVISIONS="$1" node -e '
  const rows = JSON.parse(process.env.REVISIONS);
  console.table(rows.map((r) => ({ name: r.name, active: r.active, health: r.healthState, running: r.runningState, traffic: r.trafficWeight, created: r.createdTime })));'; }

before_json="$(revisions)"
before_revision="$(REVISIONS="$before_json" node -e 'const r = JSON.parse(process.env.REVISIONS).filter((x) => x.active && x.healthState === "Healthy"); if (r.length !== 1) { console.error("FAIL Expected one active, healthy revision, found " + r.length); process.exit(1); } console.log(r[0].name)')"
before_image="$(az containerapp show --subscription "$subscription" -g "$group" -n "$app" --query "properties.template.containers[0].image" -o tsv)"
before_commit="$(curl -fsS --max-time 120 "$url/api/info" | node -e "process.stdin.on('data',d=>console.log(JSON.parse(d).commit))")"
echo "Before: revision $before_revision, commit ${before_commit:0:7} (information only)"

# From here on the application may hold the broken address, so the way back is printed whatever happens: a failed az or curl
# command (set -e), a sign-in that ends, or Ctrl+C. It is the last thing that this script says.
say_way_back() {
  echo "To put the true settings back, run:"
  echo "  bash deploy/release.sh $environment $before_image $before_commit"
}
trap say_way_back EXIT

echo "Starting a revision that cannot reach its database. An error from the update is expected."
az containerapp update --subscription "$subscription" -g "$group" -n "$app" \
  --set-env-vars "SPRING_DATASOURCE_URL=jdbc:postgresql://does-not-exist.invalid:5432/none" --only-show-errors -o none || echo "The update reported a failure, as it may."
new_revision="$(az containerapp show --subscription "$subscription" -g "$group" -n "$app" --query properties.latestRevisionName -o tsv)"
echo "New revision: $new_revision. Waiting 120 seconds."
sleep 120

after_json="$(revisions)"
table "$after_json"
echo "trafficWeight is shown for information only: it names the target, not where requests go."

failed=0
verdict="$(BEFORE="$before_revision" NEW="$new_revision" REVISIONS="$after_json" node -e '
  const rows = JSON.parse(process.env.REVISIONS);
  const fresh = rows.find((r) => r.name === process.env.NEW);
  const old = rows.find((r) => r.name === process.env.BEFORE);
  const problems = [];
  if (process.env.NEW === process.env.BEFORE) problems.push("no new revision was made");
  if (!fresh) problems.push("the new revision is not in the list");
  else if (fresh.healthState === "Healthy") problems.push("(a) the new revision is Healthy (runningState " + fresh.runningState + "), so the bad release did not fail");
  if (!old || !old.active || old.healthState !== "Healthy" || !["Running", "RunningAtMaxScale"].includes(old.runningState)) problems.push("(b) the old revision is not active, healthy and running");
  console.log(JSON.stringify(problems));')"
if [[ "$verdict" != "[]" ]]; then echo "FAIL $verdict"; failed=1; else echo "ok (a) the new revision $new_revision is not Healthy"; echo "ok (b) $before_revision is still active, healthy and running"; fi
if node deploy/smoke.mjs "$environment" --wait 180; then echo "ok (c) smoke passed: the old revision serves, and it reaches the database"; else echo "FAIL (c) smoke did not pass"; failed=1; fi

echo "Now answering: $(curl -fsS --max-time 120 "$url/api/info" | node -e "process.stdin.on('data',d=>console.log(JSON.parse(d).commit.slice(0,7)))") (information only, the same image runs in both)"
exit "$failed"
