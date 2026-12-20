# دليل نشر تحديثات قلاب

## متطلبات التحديث

- يجب أن يكون المستودع عاماً حتى يستطيع التطبيق قراءة GitHub Releases دون تسجيل دخول.
- كل إصدار يجب أن يحتوي على ملف APK واحد على الأقل.
- يجب توقيع كل APK بنفس مفتاح التوقيع المستخدم في النسخة المثبتة حالياً؛ تغيير المفتاح يمنع التثبيت كتحديث.
- يجب زيادة `versionCode` في كل إصدار، وكتابة `versionName` أعلى من الإصدار السابق.
- اسم Tag الإصدار يكون مطابقاً لـ `versionName`، مع أو بدون بادئة `v`، مثل `v1.3`.

## تحويل المستودع إلى عام من Termux

ثبّت GitHub CLI ثم سجّل الدخول:
```sh
pkg update
pkg install gh git
gh auth login
```

بعد إكمال تسجيل الدخول بالحساب المالك للمستودع:
```sh
gh repo edit mbr911/QalabKotlin --visibility public --accept-visibility-change-consequences
gh repo view mbr911/QalabKotlin --json nameWithOwner,visibility,url
```

## بناء ونشر الإصدار

افتح نسخة المشروع في Android Studio أو بيئة Gradle المجهزة، وتأكد من وجود `keystore.properties` ومفتاح التوقيع الأصلي خارج Git. لا ترفع ملف المفتاح أو كلمات مروره للمستودع.

ابنِ نسخة Release موقعة:
```sh
./gradlew :app:assembleRelease
```

تحقق من ملف APK وتوقيعه قبل النشر:
```sh
ls -lh app/build/outputs/apk/release/app-release.apk
apksigner verify --verbose app/build/outputs/apk/release/app-release.apk
```

انشر الملف كإصدار GitHub:
```sh
gh release create v1.3 app/build/outputs/apk/release/app-release.apk --title "قلاب 1.3" --notes "أول إصدار يدعم فحص التحديثات من داخل التطبيق."
```

بعد النشر، افتح صفحة الإعدادات في التطبيق واضغط «فحص التحديثات». عند ظهور إصدار أحدث، اسمح لقلاب بتثبيت التطبيقات من إعدادات Android، ثم نزّل APK وافتح إشعار اكتمال التنزيل لإكمال التثبيت.

## ملاحظات أمان

- لا تستخدم APK من مصدر غير موثوق.
- لا تغيّر مفتاح التوقيع بين الإصدارات.
- لا ترفع `keystore.properties` أو ملفات keystore أو OAuth secrets إلى GitHub.
- فحص التحديثات لا يثبت أي شيء بصمت؛ المستخدم يوافق على التنزيل والتثبيت بنفسه.
