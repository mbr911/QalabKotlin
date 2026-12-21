# إعداد النسخ الاحتياطي على Telegram

النسخ يمر عبر Cloudflare Worker؛ رمز البوت لا يوضع داخل تطبيق Android ولا في ملفات المستودع. محتوى النسخة يُشفّر داخل قِلاب قبل إرساله.

## المطلوب مرة واحدة

### 1) إنشاء بوت Telegram
1. افتح Telegram وابحث عن **@BotFather** أو افتح https://t.me/BotFather.
2. أرسل `/newbot`.
3. اختر اسماً للبوت ثم username ينتهي بـ `bot`.
4. احتفظ بالرمز الذي يرسله لك BotFather. لا ترسله في المحادثات.

### 2) إنشاء رمز Cloudflare
1. افتح https://dash.cloudflare.com/profile/api-tokens.
2. أنشئ API Token مخصصاً.
3. الصلاحيات المطلوبة:
   - Account → Workers Scripts → Edit
   - Account → Workers KV Storage → Edit
   - Account → Account Settings → Read
4. حدّد حساب Cloudflare المقصود فقط، ثم أنشئ الرمز واحتفظ به.

## تشغيل كل شيء من Termux

ما محتاج تدخل GitHub وتضيف الأسرار يدوياً. السكربت حيسألك عن الرمزين داخل Termux ويخفيهما أثناء الكتابة، ثم يرسلهما مباشرة إلى GitHub Secrets باستخدام GitHub CLI، وبعدها يشغّل النشر وينتظر النتيجة وينزّل الرابط.

نفّذ:

```bash
cd ~/QalabKotlin
git switch chatgpt-edits
git pull origin chatgpt-edits
pkg install gh jq
gh auth login
bash scripts/deploy-telegram-backup-from-termux.sh
```

لما يطلب منك:
- **Cloudflare API Token:** الصق الرمز الذي أنشأته في Cloudflare.
- **Telegram Bot Token:** الصق الرمز الذي أخدته من @BotFather.

الكتابة مخفية، والرمزين لا يُحفظان في ملفات المشروع. السكربت يرفعهم إلى GitHub Secrets مباشرة. ما ترسلهم لي ولا لأي زول.

بعد نجاح النشر، السكربت يحفظ رابط Worker في:

`~/.config/qalab/telegram-worker-url.txt`

ولو Termux:API مثبت، بينسخ الرابط للحافظة تلقائياً.

## ربط Telegram داخل قِلاب
1. افتح **الإعدادات ← النسخ السحابي**.
2. أدخل كلمة مرور النسخ الاحتياطي (10 أحرف أو أكثر).
3. ألصق رابط Worker في حقل رابط الخادم.
4. اضغط **ربط Telegram**.
5. افتح البوت واضغط **Start**.
6. ارجع لقِلاب واضغط **تحقق من الربط**، وبعدها جرّب **نسخ الآن**.

## ملاحظات مهمة
- فقدان كلمة مرور النسخ يعني تعذّر فك النسخة المشفّرة.
- Telegram Bot API يتيح تنزيل ملفات البوت حتى 20 MB؛ النسخ الأكبر لا تُرفع إلى Telegram، ويظل Google Drive مناسباً لها.
- لا تضع الرموز في ملفات المشروع أو المحادثات.
