#!/data/data/com.termux/files/usr/bin/bash
# Dispatch the relay deployment, wait for completion, and retrieve its URL.
set -euo pipefail

REPO="mbr911/QalabKotlin"
BRANCH="chatgpt-edits"
WORKFLOW="deploy-telegram-relay.yml"
ARTIFACT="telegram-worker-url"
DEST="$HOME/.config/qalab"
mkdir -p "$DEST"

command -v gh >/dev/null || { echo "Install GitHub CLI first: pkg install gh"; exit 1; }
command -v jq >/dev/null || { echo "Install jq first: pkg install jq"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "Run: gh auth login"; exit 1; }

BEFORE="$(gh run list --repo "$REPO" --workflow "$WORKFLOW" --branch "$BRANCH" --limit 1 --json databaseId --jq '.[0].databaseId // empty')"
echo "Starting Telegram relay deployment..."
gh workflow run "$WORKFLOW" --repo "$REPO" --ref "$BRANCH"

RUN_ID=""
for i in $(seq 1 30); do
  RUN_ID="$(gh run list --repo "$REPO" --workflow "$WORKFLOW" --branch "$BRANCH" --limit 1 --json databaseId --jq '.[0].databaseId // empty')"
  if [ -n "$RUN_ID" ] && [ "$RUN_ID" != "$BEFORE" ]; then break; fi
  sleep 2
done
[ -n "$RUN_ID" ] || { echo "Could not find the newly started GitHub Actions run."; exit 1; }

echo "Following deployment run: $RUN_ID"
gh run watch "$RUN_ID" --repo "$REPO" --exit-status

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
gh run download "$RUN_ID" --repo "$REPO" --name "$ARTIFACT" --dir "$TMP"
URL_FILE="$TMP/worker-url.txt"
[ -s "$URL_FILE" ] || { echo "Worker URL artifact is missing."; exit 1; }
WORKER_URL="$(tr -d '\r\n' < "$URL_FILE")"
case "$WORKER_URL" in https://*.workers.dev) ;; *) echo "Invalid Worker URL in artifact."; exit 1 ;; esac

printf '%s\n' "$WORKER_URL" > "$DEST/telegram-worker-url.txt"
echo
echo "Worker deployed successfully:"
echo "$WORKER_URL"
if command -v termux-clipboard-set >/dev/null; then
  printf '%s' "$WORKER_URL" | termux-clipboard-set
  echo "Copied to clipboard."
fi
echo "Saved to: $DEST/telegram-worker-url.txt"
echo "Paste this URL into Qalab > Settings > Cloud backup > Server URL."
