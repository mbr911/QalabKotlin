#!/data/data/com.termux/files/usr/bin/bash
# Securely save deployment credentials to GitHub, deploy the relay, and retrieve its URL.
set -euo pipefail

REPO="mbr911/QalabKotlin"
BRANCH="chatgpt-edits"
WORKFLOW="deploy-telegram-relay.yml"
ARTIFACT="telegram-worker-url"
DEST="$HOME/.config/qalab"
mkdir -p "$DEST"

for cmd in gh jq; do
  command -v "$cmd" >/dev/null || { echo "Missing $cmd. Install with: pkg install gh jq"; exit 1; }
done
gh auth status >/dev/null 2>&1 || { echo "Run: gh auth login"; exit 1; }

EXISTING_SECRETS="$(gh secret list --repo "$REPO" --json name --jq '.[].name')"
if grep -qx 'CLOUDFLARE_API_TOKEN' <<< "$EXISTING_SECRETS" && grep -qx 'TELEGRAM_BOT_TOKEN' <<< "$EXISTING_SECRETS"; then
  echo "Both required GitHub secrets are already saved. Reusing them."
else
  echo "You will enter the two secrets locally. They will be sent directly to GitHub Secrets."
  echo "Do NOT paste either secret into this chat or into a project file."
  echo
  read -r -p "Cloudflare API Token (input hidden): " -s CLOUDFLARE_API_TOKEN
  echo
  read -r -p "Telegram Bot Token from @BotFather (input hidden): " -s TELEGRAM_BOT_TOKEN
  echo
  if [[ -z "$CLOUDFLARE_API_TOKEN" || -z "$TELEGRAM_BOT_TOKEN" ]]; then
    echo "Both values are required. Nothing was uploaded."
    unset CLOUDFLARE_API_TOKEN TELEGRAM_BOT_TOKEN
    exit 1
  fi
  printf '%s' "$CLOUDFLARE_API_TOKEN" | gh secret set CLOUDFLARE_API_TOKEN --repo "$REPO"
  printf '%s' "$TELEGRAM_BOT_TOKEN" | gh secret set TELEGRAM_BOT_TOKEN --repo "$REPO"
  unset CLOUDFLARE_API_TOKEN TELEGRAM_BOT_TOKEN
  echo "GitHub secrets saved securely."
fi

BEFORE="$(gh run list --repo "$REPO" --workflow "$WORKFLOW" --branch "$BRANCH" --limit 1 --json databaseId --jq '.[0].databaseId // empty')"
echo "Starting Telegram relay deployment..."
gh workflow run "$WORKFLOW" --repo "$REPO" --ref "$BRANCH"

RUN_ID=""
for i in $(seq 1 30); do
  RUN_ID="$(gh run list --repo "$REPO" --workflow "$WORKFLOW" --branch "$BRANCH" --limit 1 --json databaseId --jq '.[0].databaseId // empty')"
  if [[ -n "$RUN_ID" && "$RUN_ID" != "$BEFORE" ]]; then break; fi
  sleep 2
done
[[ -n "$RUN_ID" && "$RUN_ID" != "$BEFORE" ]] || { echo "Could not find the newly started GitHub Actions run."; exit 1; }

echo "Following deployment run: $RUN_ID"
gh run watch "$RUN_ID" --repo "$REPO" --exit-status

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
gh run download "$RUN_ID" --repo "$REPO" --name "$ARTIFACT" --dir "$TMP"
URL_FILE="$TMP/worker-url.txt"
[[ -s "$URL_FILE" ]] || { echo "Worker URL artifact is missing."; exit 1; }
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
