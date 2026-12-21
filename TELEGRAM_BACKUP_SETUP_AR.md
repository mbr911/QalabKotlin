# إعداد النسخ الاحتياطي على Telegram

النسخ يمر عبر Cloudflare Worker؛ رمز البوت لا يوضع داخل تطبيق Android ولا يُرفع إلى GitHub. محتوى النسخة يُشفّر داخل قِلاب قبل إرساله، والخادم يحتفظ بآخر ملف فقط.

## 1. إنشاء بوت Telegram

1. افتح Telegram وابحث عن **@BotFather**.
2. أرسل `/newbot`.
3. اختر اسماً للبوت ثم username ينتهي بـ `bot`.
4. انسخ Bot Token واحتفظ به. لا ترسله في المحادثات ولا تضفه لأي ملف في المستودع.

## 2. إعداد ونشر الخادم عبر GitHub Actions

**ملاحظة:** نشر Cloudflare Wrangler مباشرة من Termux غير مدعوم؛ لأن أداة `workerd` لا تعمل على Android. النشر يتم على خادم GitHub Actions (Linux) تلقائياً.

### أ) إنشاء Cloudflare API Token

1. افتح لوحة Cloudflare: https://dash.cloudflare.com/profile/api-tokens
2. أنشئ Token مخصصاً بصلاحيات:
   - Account → Workers Scripts → Edit
   - Account → Workers KV Storage → Edit
   - Account → Account Settings → Read
3. حدّد حساب Cloudflare المقصود فقط، ثم أنشئ الرمز وانسخه.

### ب) حفظ الأسرار في GitHub

افتح المستودع https://github.com/mbr911/QalabKotlin/settings/secrets/actions ثم أضف Repository secrets التالية:

- `CLOUDFLARE_API_TOKEN`: الرمز الذي أنشأته في Cloudflare.
- `TELEGRAM_BOT_TOKEN`: رمز البوت الذي أخذته من @BotFather.

لا تضع أي رمز في ملفات المشروع أو ترسله في المحادثات.

### ج) تشغيل النشر من Termux واستلام الرابط تلقائياً (الطريقة الأسهل)

بعد إضافة الأسرار أعلاه، نفّذ الأوامر دي في Termux:

```bash
pkg update
pkg install gh jq
gh auth login
gh repo clone mbr911/QalabKotlin
cd QalabKotlin
git switch chatgpt-edits
git pull
bash scripts/deploy-telegram-backup-from-termux.sh
```

السكربت بيشغّل GitHub Actions، ينتظر اكتمال النشر، ينزّل رابط Worker الناتج، يحفظه في:

`~/.config/qalab/telegram-worker-url.txt`

ولو إضافة Termux:API موجودة، بينسخ الرابط للحافظة تلقائياً. بعد كده ألصق الرابط في إعدادات قِلاب. ما محتاج تفتح GitHub Actions أو تنسخ الرابط يدوياً.

لو سبق استنسخت المستودع، ما تعيد أمر `gh repo clone`؛ ادخل مجلد `QalabKotlin` ونفّذ أوامر `git switch` و`git pull` ثم شغّل السكربت.

### د) التشغيل اليدوي من GitHub (بديل)

1. افتح https://github.com/mbr911/QalabKotlin/actions
2. اختر **Deploy Telegram Backup Relay**.
3. اضغط **Run workflow** واختر فرع `chatgpt-edits`.
4. انتظر علامة النجاح الخضراء. رابط Worker محفوظ كذلك كـ Artifact باسم `telegram-worker-url`، وبيظهر في **Summary**.

الـ Workflow ينشئ KV namespace باسم `QALAB_BACKUPS` أو يعيد استخدام الموجود، ثم يضبط أسرار Worker وينشره ويضبط Telegram Webhook. Wrangler يعمل على خادم GitHub Linux، وليس داخل Android.

**مهم:** لازم تكون أضفت أسرار Cloudflare وTelegram في GitHub قبل تشغيل السكربت. ما تدخل الأسرار في Termux أو ترسلها في المحادثات.

## 3. ربط Telegram من قِلاب

1. افتح **الإعدادات ← النسخ السحابي التلقائي**.
2. أعدّ كلمة مرور النسخ الاحتياطي إذا ما عملتها من قبل. لازم تكون 10 أحرف أو أكثر.
3. ألصق رابط Worker في حقل **رابط خادم النسخ**.
4. أدخل نفس كلمة مرور النسخ واضغط **ربط Telegram**.
5. التطبيق حيفتح البوت؛ اضغط **Start**.
6. ارجع لقِلاب واضغط **تحقق من الربط**.
7. جرّب **نسخ الآن**.

بعد الربط، النسخ اليومي المجدول يرسل نسخة مشفّرة إلى Google Drive وTelegram معاً إذا كان النسخ التلقائي مربوطاً ومفعّلاً.

## 4. الاستعادة

- من نفس الجهاز، التطبيق يستخدم المفتاح المحفوظ محلياً في Android Keystore.
- في جهاز جديد، أدخل كلمة مرور النسخ نفسها ثم اضغط **استعادة من Telegram**.
- بعد تنزيل النسخة، راجع ملخص البيانات وأكد الاستعادة.

**مهم جداً:** فقدان كلمة مرور النسخ يعني تعذّر فك النسخة المشفّرة. لا توجد وسيلة لاستعادتها من Telegram أو Cloudflare.

## حد حجم Telegram

Telegram Bot API يسمح بتنزيل ملفات البوت حتى **20 MB** عبر `getFile`. لذلك قِلاب يمنع رفع نسخة أكبر من 20 MB إلى Telegram حتى لا يحفظ نسخة لا يمكن استعادتها بالطريقة دي. Google Drive يظل متاحاً للنسخ الأكبر.

## ملاحظات أمنية

- انشر Worker والبوت في حساباتك الخاصة، وما تشارك رابط Worker أو البوت مع أشخاص غير موثوقين؛ الإعداد الحالي مخصص لنسخة قِلاب الشخصية وليس خدمة حسابات عامة متعددة العملاء.
- لا ترفع Bot Token أو Webhook Secret إلى GitHub.
- لا تشارك رابط Worker مع أشخاص غير موثوقين؛ عمليات الرفع والاستعادة محمية بمفتاح مشتق من كلمة مرور النسخ.
- Cloudflare KV يحفظ بيانات الربط ومعرّف الملف فقط؛ محتوى النسخة مشفّر قبل وصوله للخادم.
- النسخ المحلية الحالية تظل بصيغتها JSON المعتادة؛ التشفير المضاف هنا خاص بالنسخ السحابية.
