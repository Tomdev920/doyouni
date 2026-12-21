#!/usr/bin/env bash
# Deploy a whole site (several files at fixed routes) as one Cloudflare Worker.
#
#   ./deploy-site-worker.sh <manifest.json> [worker-name]
#
# The manifest lists each route, the file it serves, its content type and cache
# header; see make_site_worker.py for the format.
set -euo pipefail

MANIFEST="${1:?usage: deploy-site-worker.sh <manifest.json> [worker-name]}"
NAME="${2:-doyouni-ghost}"
CF_TOKEN="${CF_TOKEN:-/home/sandbox/.vault/cloudflare-api-token-salawat-bot-deploy-b02f8d/password}"
ACCOUNT="5b26d4797b41e3a9fd1546523ea5496f"

python3 /workspace/make_site_worker.py "$MANIFEST" /workspace/build/main.mjs
ls -l /workspace/build/main.mjs

curl -sS -m 180 -X PUT \
  "https://api.cloudflare.com/client/v4/accounts/$ACCOUNT/workers/scripts/$NAME" \
  -H "Authorization: Bearer $(cat "$CF_TOKEN")" \
  -F "metadata={\"main_module\":\"main.mjs\",\"compatibility_date\":\"2026-12-01\"};type=application/json" \
  -F "main.mjs=@/workspace/build/main.mjs;type=application/javascript+module" \
  | python3 -c 'import json,sys; d=json.load(sys.stdin); print("deploy:", "ok" if d.get("success") else d.get("errors"))'
