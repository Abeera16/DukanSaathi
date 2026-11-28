#!/usr/bin/env bash
# Cloud Scheduler jobs for the nightly and morning agent runs (plan §7.1, §20).
# Run once after Esha's first Cloud Run deploy. Not run automatically.
#
#   PROJECT=<gcp-project> REGION=asia-south1 SERVICE_URL=https://<service>-<hash>.a.run.app ./backend/deploy/scheduler.sh
#
# Scheduler calls the service with an OIDC token from a dedicated service account. Set the same
# values on Cloud Run so uswa_routes.verify_scheduler checks them:
#   JOBS_OIDC_AUDIENCE=$SERVICE_URL   JOBS_INVOKER_EMAIL=$SA_EMAIL
set -euo pipefail

: "${PROJECT:?set PROJECT}"
: "${REGION:=asia-south1}"
: "${SERVICE_URL:?set SERVICE_URL (Cloud Run URL)}"
SA_NAME=agents-scheduler
SA_EMAIL="${SA_NAME}@${PROJECT}.iam.gserviceaccount.com"

gcloud services enable cloudscheduler.googleapis.com --project "$PROJECT"
gcloud iam service-accounts describe "$SA_EMAIL" --project "$PROJECT" >/dev/null 2>&1 || \
  gcloud iam service-accounts create "$SA_NAME" --project "$PROJECT" --display-name "Agent jobs scheduler"

upsert() {  # name, schedule, path
  local verb=create
  gcloud scheduler jobs describe "$1" --location "$REGION" --project "$PROJECT" >/dev/null 2>&1 && verb=update
  gcloud scheduler jobs "$verb" http "$1" --project "$PROJECT" --location "$REGION" \
    --schedule "$2" --time-zone "Asia/Karachi" \
    --uri "${SERVICE_URL}$3" --http-method POST \
    --headers "Content-Type=application/json" --message-body '{}' \
    --oidc-service-account-email "$SA_EMAIL" --oidc-token-audience "$SERVICE_URL" \
    --attempt-deadline 900s
}

upsert agents-nightly "30 23 * * *" /v1/jobs/nightly   # Mashwara -> Jaanch -> briefing
upsert agents-morning "30 7 * * *"  /v1/jobs/morning   # Wasooli -> Jaanch -> briefing refresh

echo "Done. Test with: gcloud scheduler jobs run agents-nightly --location $REGION --project $PROJECT"
