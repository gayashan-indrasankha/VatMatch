#!/usr/bin/env bash
# Creates the hosted copy of one environment, one phase at a time, so that each phase can be read first and repeated.
# Use:  bash deploy/azure.sh <phase> [argument]      The environment is staging unless ENVIRONMENT is set.
#   check        What az is signed in to, and which providers are registered. Creates nothing.
#   foundation   Providers, the resource group, the log workspace with its cap, and a Container Apps environment in WorkloadProfiles mode
#                with the Consumption profile only. It checks the result and stops with FAIL if the mode or a profile is wrong.
#   app <image>  The application, from deploy/app.template.yaml, with the image given as ghcr.io/...@sha256:...
#   restart      Restarts the newest revision, after the database password was typed into the portal.
#                Works in WorkloadProfiles mode. The Express mode of the extension refused it, which is why Express is not used.
#   identity     The identity for GitHub of this environment: its one federated credential, its two role assignments (the
#                application and the Container Apps environment) and GitHub's variables. Staging and production each have their
#                own identity. They share the resource group and the Container Apps environment (the limit read from this
#                student subscription is one environment in the region). For production, GitHub's environment must exist first.
#   cleanup      Deletes the resource group and everything in it, so staging and production together. Asks for its name first.
# No password is read, written or printed anywhere here. The database password is typed by Gayashan into the portal.
set -euo pipefail
cd "$(dirname "$0")/.."
# Git Bash on Windows rewrites a word that starts with "/" (such as /subscriptions/...) into a path of Git's own folder.
# These two settings stop that. They do nothing on Linux, where the script also runs in the workflows.
export MSYS_NO_PATHCONV=1
export MSYS2_ENV_CONV_EXCL='*'

phase="${1:?Use: azure.sh <check|foundation|app|restart|identity|cleanup>}"
environment="${ENVIRONMENT:-staging}"
# az on Windows is a Windows program and cannot read the Unix path that mktemp gives in Git Bash (/tmp/...).
# cygpath -m turns it into C:/Users/.../Temp/..., which az reads. On Linux there is no cygpath and the path stays as it is.
source "$(dirname "$0")/lib.sh"
native_path() { if command -v cygpath > /dev/null; then cygpath -m "$1"; else printf '%s\n' "$1"; fi; }
cfg() { node deploy/config.mjs get "$environment" "$1"; }
group="$(cfg resourceGroup)"; location="$(cfg location)"; env_name="$(cfg environment)"; app="$(cfg app)"
subscription="$(az account show --query id -o tsv)"
repository="gayashan-indrasankha/VatMatch"
workspace="$(cfg logWorkspace)"
workspace_cap_gb="0.15" # about 4.5 GB a month, under the 5 GB that is free

case "$phase" in
  check)
    az account show --query "{name:name, id:id, state:state}" -o table
    for p in Microsoft.App Microsoft.OperationalInsights Microsoft.ManagedIdentity; do
      echo "$p: $(az provider show --namespace "$p" --query registrationState -o tsv)"
    done
    ensure_containerapp_extension
    az --version | head -1
    ;;
  foundation)
    ensure_containerapp_extension
    for p in Microsoft.App Microsoft.OperationalInsights Microsoft.Insights; do az provider register --namespace "$p" --wait; done
    az group create -n "$group" -l "$location" -o none

    # The log workspace comes first, because the environment only sends to it by a diagnostic setting.
    # That way no shared key of the workspace is ever read, put on a command line or kept in a variable.
    if ! az monitor log-analytics workspace show -g "$group" -n "$workspace" -o none 2>/dev/null; then
      az monitor log-analytics workspace create -g "$group" -n "$workspace" -l "$location" --sku PerGB2018 -o none
    fi
    # 31 days is what the free retention covers, and the cap stops ingestion for the day before it could cost money.
    az monitor log-analytics workspace update -g "$group" -n "$workspace" --retention-time 31 --quota "$workspace_cap_gb" -o none
    workspace_id="$(az monitor log-analytics workspace show -g "$group" -n "$workspace" --query id -o tsv)"

    # WorkloadProfiles mode comes with the Consumption profile and nothing else. No profile is added here, because a dedicated
    # one is billed for every hour. The default mode of the extension (1.3.0b6) was Express, which is refused below.
    if ! az containerapp env show -n "$env_name" -g "$group" -o none 2>/dev/null; then
      az containerapp env create -n "$env_name" -g "$group" -l "$location" --environment-mode WorkloadProfiles \
        --logs-destination azure-monitor -o none
    fi
    env_id="$(az containerapp env show -n "$env_name" -g "$group" --query id -o tsv)"
    if ! az monitor diagnostic-settings show --name "logs-to-workspace" --resource "$env_id" -o none 2>/dev/null; then
      # Logs only. Metrics would add ingestion for nothing the demo needs.
      az monitor diagnostic-settings create --name "logs-to-workspace" --resource "$env_id" \
        --logs '[{"categoryGroup":"allLogs","enabled":true}]' --workspace "$workspace_id" -o none
    fi

    # Proof, printed for Gayashan. Any other result stops here before an application is made.
    mode="$(az containerapp env show -n "$env_name" -g "$group" --query properties.environmentMode -o tsv)"
    profiles="$(az containerapp env show -n "$env_name" -g "$group" --query properties.workloadProfiles -o json)"
    echo "environmentMode: $mode"
    echo "workloadProfiles: $profiles"
    PROFILES="$profiles" MODE="$mode" node -e '
      const mode = process.env.MODE;
      const profiles = JSON.parse(process.env.PROFILES || "null") ?? [];
      const type = (p) => p.workloadProfileType ?? p.properties?.workloadProfileType;
      const bad = profiles.filter((p) => type(p) !== "Consumption");
      const problems = [];
      if (mode !== "WorkloadProfiles") problems.push("environmentMode is \"" + mode + "\", not WorkloadProfiles");
      if (profiles.length === 0) problems.push("the environment shows no Consumption profile");
      if (bad.length) problems.push("a profile that is not Consumption: " + JSON.stringify(bad));
      if (problems.length) { console.error("FAIL " + problems.join("; ")); process.exit(1); }
      console.log("ok environmentMode WorkloadProfiles, and every profile is Consumption (" + profiles.length + ")");
    '
    az monitor log-analytics workspace show -g "$group" -n "$workspace" \
      --query "{name:name, sku:sku.name, retentionInDays:retentionInDays, dailyCapGb:workspaceCapping.dailyQuotaGb, capStatus:workspaceCapping.dataIngestionStatus}" -o table
    cap="$(az monitor log-analytics workspace show -g "$group" -n "$workspace" --query workspaceCapping.dailyQuotaGb -o tsv)"
    [[ "$cap" == "$workspace_cap_gb" ]] || { echo "FAIL The daily cap is $cap GB, not $workspace_cap_gb GB"; exit 1; }
    ;;
  app)
    image="${2:?Give the image as ghcr.io/<owner>/<name>@sha256:<digest>}"
    [[ "$image" =~ ^ghcr\.io/[a-z0-9._/-]+@sha256:[0-9a-f]{64}$ ]] || { echo "FAIL The image must carry its digest"; exit 1; }
    # A second creation would send the placeholder text as the secret again and replace the password typed in the portal.
    require_no_app "$group" "$app" "$environment" || exit 1
    scratch="$(native_path "$(mktemp -d)")"; trap 'rm -rf "$scratch"' EXIT
    ENVIRONMENT_ID="$(az containerapp env show -n "$env_name" -g "$group" --query id -o tsv)" \
      node deploy/config.mjs render "$environment" "$image" > "$scratch/app.yaml"
    az containerapp create -n "$app" -g "$group" --yaml "$(native_path "$scratch/app.yaml")" -o none
    fqdn="$(az containerapp show -n "$app" -g "$group" --query properties.configuration.ingress.fqdn -o tsv)"
    echo "Address: https://$fqdn"
    echo "Write it as url in deploy/environments.json. The secret still has a placeholder: Gayashan types the password in the portal, then run: bash deploy/azure.sh restart"
    ;;
  restart)
    revision="$(az containerapp show -n "$app" -g "$group" --query properties.latestRevisionName -o tsv)"
    az containerapp revision restart -n "$app" -g "$group" --revision "$revision" -o none
    echo "Restarted $revision"
    ;;
  identity)
    identity="$(cfg identity)"; subject="$(cfg oidcSubject)"
    # The application comes first. A credential for one that does not exist would stop every later run of this phase.
    az containerapp show -n "$app" -g "$group" -o none
    # A subject that ends in ":environment:<name>" has no branch in it, so the rules of that GitHub environment are what
    # protects the identity. They are read before anything is made: a reviewer must approve,
    # administrators cannot skip that, and only the branch main may deploy.
    github_environment=""
    if [[ "$subject" =~ :environment:([A-Za-z0-9_-]+)$ ]]; then
      github_environment="${BASH_REMATCH[1]}"
      rules="$(gh api "repos/$repository/environments/$github_environment" --jq '[.protection_rules[].type] + (if .can_admins_bypass == false then [] else ["admins_may_bypass"] end) | join(" ")' | tr -d '\r')"
      [[ " $rules " == *" required_reviewers "* ]] || { echo "FAIL The GitHub environment $github_environment has no required reviewer"; exit 1; }
      [[ " $rules " != *" admins_may_bypass "* ]] || { echo "FAIL Administrators can skip the approval of the GitHub environment $github_environment. Gayashan clears that in Settings, Environments"; exit 1; }
      branches="$(gh api "repos/$repository/environments/$github_environment/deployment-branch-policies" --jq '[.branch_policies[] | .type + ":" + .name] | join(" ")' | tr -d '\r')"
      [[ "$branches" == "branch:main" ]] || { echo "FAIL The GitHub environment $github_environment must allow the branch main and nothing else, not: $branches"; exit 1; }
    fi
    az identity create -n "$identity" -g "$group" -l "$location" -o none
    client_id="$(az identity show -n "$identity" -g "$group" --query clientId -o tsv)"
    principal_id="$(az identity show -n "$identity" -g "$group" --query principalId -o tsv)"
    # A rerun creates only what is missing and deletes nothing. An existing credential with another subject stops the script.
    existing_subject="$(az identity federated-credential list --identity-name "$identity" -g "$group" --query "[?name=='github-$environment'].subject | [0]" -o tsv)"
    if [[ -z "$existing_subject" ]]; then
      az identity federated-credential create --name "github-$environment" --identity-name "$identity" -g "$group" \
        --issuer "https://token.actions.githubusercontent.com" --subject "$subject" --audiences "api://AzureADTokenExchange" -o none
    elif [[ "$existing_subject" != "$subject" ]]; then
      echo "FAIL The credential github-$environment exists with another subject: $existing_subject"; exit 1
    else
      echo "The credential github-$environment already exists with the right subject"
    fi
    # A custom role, not the built-in Container Apps Contributor: that one can delete the application and, through its
    # */action right, read its secrets. The role is in deploy/deployer-role.json, and its scope is this resource group only.
    scratch="$(native_path "$(mktemp -d)")"; trap 'rm -rf "$scratch"' EXIT
    group_scope="$(az group show -n "$group" --query id -o tsv)"
    role_name="$(node -e 'console.log(JSON.parse(require("fs").readFileSync("deploy/deployer-role.json", "utf8")).Name)')"
    role_id="$(az role definition list --name "$role_name" --custom-role-only true --query "[0].id" -o tsv | tr -d '\r')"
    GROUP_SCOPE="$group_scope" ROLE_ID="$role_id" node -e '
      const fs = require("fs");
      const role = JSON.parse(fs.readFileSync("deploy/deployer-role.json", "utf8").replace("{{RESOURCE_GROUP_SCOPE}}", process.env.GROUP_SCOPE));
      // An update names the role it changes: with an id, az reads the name from RoleName (read in azure-cli 2.94.1).
      if (process.env.ROLE_ID) { role.Id = process.env.ROLE_ID; role.RoleName = role.Name; delete role.Name; }
      fs.writeFileSync(process.argv[1], JSON.stringify(role, null, 2));
    ' "$scratch/role.json"
    if [[ -n "$role_id" ]]; then
      az role definition update --role-definition "$(native_path "$scratch/role.json")" -o none
    else
      az role definition create --role-definition "$(native_path "$scratch/role.json")" -o none
    fi
    # This identity may change the application of this environment, and join it to the Container Apps environment. Nothing
    # wider, and nothing of another environment.
    app_id="$(az containerapp show -n "$app" -g "$group" --query id -o tsv)"
    env_id="$(az containerapp env show -n "$env_name" -g "$group" --query id -o tsv)"
    for scope in "$app_id" "$env_id"; do
      if [[ -z "$(az role assignment list --assignee "$principal_id" --scope "$scope" --role "$role_name" --query "[0].id" -o tsv)" ]]; then
        az role assignment create --assignee-object-id "$principal_id" --assignee-principal-type ServicePrincipal \
          --role "$role_name" --scope "$scope" -o none
      fi
    done
    # These three are identifiers, not secrets. The client id differs between the environments: staging's is a variable of the
    # repository, and production's is a variable of the GitHub environment, which wins there and is not seen elsewhere.
    variable_of=()
    [[ -z "$github_environment" ]] || variable_of=(--env "$github_environment")
    gh variable set AZURE_CLIENT_ID --repo "$repository" "${variable_of[@]}" --body "$client_id"
    gh variable set AZURE_TENANT_ID --repo "$repository" --body "$(az account show --query tenantId -o tsv)"
    gh variable set AZURE_SUBSCRIPTION_ID --repo "$repository" --body "$subscription"
    # Proof, read back from Azure and printed, for every identity of environments.json that exists, not only this one.
    # deploy/identity-check.mjs fails on anything wider: another role or action, another scope (so also a right on the
    # application of the other environment), or another credential.
    az role definition list --name "$role_name" --custom-role-only true --query "[0].{actions:permissions[0].actions, notActions:permissions[0].notActions, dataActions:permissions[0].dataActions, notDataActions:permissions[0].notDataActions, scopes:assignableScopes}" -o json > "$scratch/definition.json"
    existing_identities="$(az identity list -g "$group" --query "[].name" -o tsv | tr -d '\r')"
    checked=()
    for name in $(node deploy/config.mjs names); do
      other_identity="$(node deploy/config.mjs get "$name" identity)"
      grep -qx "$other_identity" <<< "$existing_identities" || continue
      checked+=("$name")
      other_group="$(node deploy/config.mjs get "$name" resourceGroup)"
      other_principal="$(az identity show -n "$other_identity" -g "$other_group" --query principalId -o tsv)"
      az containerapp show -n "$(node deploy/config.mjs get "$name" app)" -g "$other_group" --query id -o tsv > "$scratch/$name.scopes"
      az containerapp env show -n "$(node deploy/config.mjs get "$name" environment)" -g "$other_group" --query id -o tsv >> "$scratch/$name.scopes"
      echo "$other_identity:"
      az role assignment list --assignee "$other_principal" --all --query "[].{role:roleDefinitionName, scope:scope}" -o table
      az role assignment list --assignee "$other_principal" --all --query "[].{role:roleDefinitionName, scope:scope}" -o json > "$scratch/$name.assignments.json"
      az identity federated-credential list --identity-name "$other_identity" -g "$other_group" --query "[].{name:name, issuer:issuer, subject:subject, audiences:audiences}" -o json > "$scratch/$name.credentials.json"
    done
    GROUP_SCOPE="$group_scope" node deploy/identity-check.mjs "$scratch" "${checked[@]}"
    ;;
  cleanup)
    echo "Applications in $group, all of which would be deleted:"
    az containerapp list -g "$group" --query "[].name" -o tsv
    read -r -p "Type the name of the resource group to delete everything in it ($group): " typed
    [[ "$typed" == "$group" ]] || { echo "Not deleted"; exit 1; }
    az group delete -n "$group" --yes
    ;;
  *) echo "Unknown phase $phase"; exit 1 ;;
esac
