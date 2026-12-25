#!/usr/bin/env bash
# Creates the hosted copy of one environment, one phase at a time, so that each phase can be read first and repeated.
# Use:  bash deploy/azure.sh <phase> [argument]      The environment is staging unless ENVIRONMENT is set.
#   check        What az is signed in to, and which providers are registered. Creates nothing.
#   foundation   Providers, the resource group, the Container Apps environment, and a cap on the log workspace.
#   app <image>  The application, from deploy/app.template.yaml, with the image given as ghcr.io/...@sha256:...
#   restart      Restarts the newest revision, after the database password was typed into the portal.
#   identity     The identity for GitHub with its federated credential, the two role assignments, and GitHub's variables.
#   cleanup      Deletes the resource group and everything in it. Asks for the name of the group first.
# No password is read, written or printed anywhere here. The database password is typed by Gayashan into the portal.
set -euo pipefail
cd "$(dirname "$0")/.."

phase="${1:?Use: azure.sh <check|foundation|app|restart|identity|cleanup>}"
environment="${ENVIRONMENT:-staging}"
cfg() { node deploy/config.mjs get "$environment" "$1"; }
group="$(cfg resourceGroup)"; location="$(cfg location)"; env_name="$(cfg environment)"; app="$(cfg app)"
subscription="$(az account show --query id -o tsv)"
repository="gayashan-indrasankha/VatMatch"
workspace_cap_gb="0.15" # about 4.5 GB a month, under the 5 GB that is free

case "$phase" in
  check)
    az account show --query "{name:name, id:id, state:state, user:user.name}" -o table
    for p in Microsoft.App Microsoft.OperationalInsights Microsoft.ManagedIdentity; do
      echo "$p: $(az provider show --namespace "$p" --query registrationState -o tsv)"
    done
    az extension add --name containerapp --upgrade --yes --only-show-errors
    az --version | head -1
    ;;
  foundation)
    az extension add --name containerapp --upgrade --yes --only-show-errors
    az provider register --namespace Microsoft.App --wait
    az provider register --namespace Microsoft.OperationalInsights --wait
    az group create -n "$group" -l "$location" -o none
    # The consumption plan only: no workload profile is added, because a dedicated profile is billed for every hour.
    az containerapp env create -n "$env_name" -g "$group" -l "$location" --logs-destination log-analytics -o none
    ws_id="$(az containerapp env show -n "$env_name" -g "$group" --query properties.appLogsConfiguration.logAnalyticsConfiguration.customerId -o tsv)"
    ws_name="$(az monitor log-analytics workspace list -g "$group" --query "[?customerId=='$ws_id'].name | [0]" -o tsv)"
    # 31 days is what the free retention covers, and the cap stops ingestion for the day before it could cost money.
    az monitor log-analytics workspace update -g "$group" -n "$ws_name" --retention-time 31 --quota "$workspace_cap_gb" -o none
    az monitor log-analytics workspace show -g "$group" -n "$ws_name" --query "{name:name, sku:sku.name, retentionInDays:retentionInDays, dailyCapGb:workspaceCapping.dailyQuotaGb}" -o table
    ;;
  app)
    image="${2:?Give the image as ghcr.io/<owner>/<name>@sha256:<digest>}"
    [[ "$image" =~ ^ghcr\.io/[a-z0-9._/-]+@sha256:[0-9a-f]{64}$ ]] || { echo "FAIL The image must carry its digest"; exit 1; }
    scratch="$(mktemp -d)"; trap 'rm -rf "$scratch"' EXIT
    ENVIRONMENT_ID="$(az containerapp env show -n "$env_name" -g "$group" --query id -o tsv)" \
      node deploy/config.mjs render "$environment" "$image" > "$scratch/app.yaml"
    az containerapp create -n "$app" -g "$group" --yaml "$scratch/app.yaml" -o none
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
    az identity create -n "$identity" -g "$group" -l "$location" -o none
    client_id="$(az identity show -n "$identity" -g "$group" --query clientId -o tsv)"
    principal_id="$(az identity show -n "$identity" -g "$group" --query principalId -o tsv)"
    az identity federated-credential create --name "github-$environment" --identity-name "$identity" -g "$group" \
      --issuer "https://token.actions.githubusercontent.com" --subject "$subject" --audiences "api://AzureADTokenExchange" -o none
    # Two scopes and nothing wider: the one application, and the environment it joins.
    app_id="$(az containerapp show -n "$app" -g "$group" --query id -o tsv)"
    env_id="$(az containerapp env show -n "$env_name" -g "$group" --query id -o tsv)"
    for scope in "$app_id" "$env_id"; do
      az role assignment create --assignee-object-id "$principal_id" --assignee-principal-type ServicePrincipal \
        --role "Container Apps Contributor" --scope "$scope" -o none
    done
    # These three are identifiers, not secrets. They are variables of the repository, not secrets.
    gh variable set AZURE_CLIENT_ID --repo "$repository" --body "$client_id"
    gh variable set AZURE_TENANT_ID --repo "$repository" --body "$(az account show --query tenantId -o tsv)"
    gh variable set AZURE_SUBSCRIPTION_ID --repo "$repository" --body "$subscription"
    az role assignment list --assignee "$principal_id" --all --query "[].{role:roleDefinitionName, scope:scope}" -o table
    ;;
  cleanup)
    read -r -p "Type the name of the resource group to delete everything in it ($group): " typed
    [[ "$typed" == "$group" ]] || { echo "Not deleted"; exit 1; }
    az group delete -n "$group" --yes
    ;;
  *) echo "Unknown phase $phase"; exit 1 ;;
esac
