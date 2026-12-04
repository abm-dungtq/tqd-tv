#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
node "${ROOT_DIR}/cloudflare-worker/build-worker.mjs"
cd "${ROOT_DIR}/cloudflare-worker"
npx --yes wrangler deploy
