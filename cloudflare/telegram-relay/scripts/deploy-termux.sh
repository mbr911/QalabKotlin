#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

cd "$(dirname "$0")/.."

echo "قِلاب - إعداد خادم النسخ الاحتياطي عبر Telegram"
echo "تأكد أنك أنشأت Bot من @BotFather قبل المتابعة."
read -r -s -p "الصق Bot Token: " BOT_TOKEN
echo
if [[ -z "$BOT_TOKEN" ]]; then echo "Bot Token مطلوب"; exit 1; fi

pkg install -y nodejs-lts curl openssl
npm install --global wrangler

echo
echo "سجّل الدخول إلى Cloudflare؛ حيفتح المتصفح للتأكيد."
npx wrangler login

if grep -q "REPLACE_WITH_KV_NAMESPACE_ID" wrangler.toml; then
  KV_OUTPUT="$(npx wrangler kv namespace create QALAB_BACKUPS)"
  KV_ID="$(printf '%s\n' "$KV_OUTPUT" | sed -n 's/.*id = "\([a-f0-9-]*\)".*/\1/p' | head -n 1)"
  if [[ -z "$KV_ID" ]]; then
    echo "ما قدرت أستخرج KV ID. الناتج:"
    printf '%s\n' "$KV_OUTPUT"
    exit 1
  fi
  sed -i "s/REPLACE_WITH_KV_NAMESPACE_ID/$KV_ID/" wrangler.toml
fi

WEBHOOK_SECRET="$(openssl rand -hex 32)"
printf '%s' "$BOT_TOKEN" | npx wrangler secret put TELEGRAM_BOT_TOKEN
printf '%s' "$WEBHOOK_SECRET" | npx wrangler secret put TELEGRAM_WEBHOOK_SECRET

DEPLOY_OUTPUT="$(npx wrangler deploy)"
printf '%s\n' "$DEPLOY_OUTPUT"
WORKER_URL="$(printf '%s\n' "$DEPLOY_OUTPUT" | grep -Eo 'https://[a-zA-Z0-9.-]+\.workers\.dev' | head -n 1)"
if [[ -z "$WORKER_URL" ]]; then
  echo "ما قدرت أستخرج رابط Worker من ناتج النشر. انسخ الرابط الظاهر فوق واحتفظ بيه."
  exit 1
fi
if ! curl -fsS "$WORKER_URL/health" >/dev/null; then
  echo "تعذر فحص Worker على الرابط: $WORKER_URL"
  exit 1
fi

WEBHOOK_RESULT="$(curl -fsS -X POST "https://api.telegram.org/bot${BOT_TOKEN}/setWebhook" \
  --data-urlencode "url=${WORKER_URL}/telegram/webhook" \
  --data-urlencode "secret_token=${WEBHOOK_SECRET}")"
printf '%s\n' "$WEBHOOK_RESULT"
if ! printf '%s' "$WEBHOOK_RESULT" | grep -q '"ok":true'; then
  echo "فشل إعداد Telegram Webhook. راجع Bot Token وحاول تشغيل السكربت مرة أخرى."
  exit 1
fi
echo
echo "تم إعداد Webhook. رابط الخدمة:"
echo "$WORKER_URL"
echo "احتفظ بالرابط؛ حتدخله داخل إعدادات قِلاب."
