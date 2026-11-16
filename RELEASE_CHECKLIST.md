# قائمة الإطلاق النهائي – قلاب

## 1) التوقيع وإخراج AAB (مطلوب للنشر)
1. أنشئ مفتاح توقيع مرة واحدة واحتفظ به للأبد:
   ```
   keytool -genkeypair -v -keystore app/qalab-release.jks -alias qalab -keyalg RSA -keysize 2048 -validity 10000
   ```
   > مهم: إذا كان التطبيق منشوراً سابقاً على Google Play بنفس الحزمة `com.qalab.hisabat`
   > فيجب استخدام **نفس مفتاح التوقيع القديم** وليس مفتاحاً جديداً.
2. انسخ `keystore.properties.example` إلى `keystore.properties` واملأ كلمات المرور.
3. من Android Studio: Build > Generate Signed App Bundle / APK، أو من الطرفية:
   ```
   gradlew.bat bundleRelease
   ```
   الناتج: `app/build/outputs/bundle/release/app-release.aab` (موقّع إن وُجد keystore.properties).
4. ارفع الـ AAB على Google Play Console.

## 2) متطلبات Google Play الحالية
- `targetSdk = 36` (مضبوط في `app/build.gradle.kts`).
- دعم مقاس صفحة الذاكرة 16KB: تحقق بعد البناء:
  ```
  zipalign -c -P 16 -v 4 app-release.aab
  ```
  (المكتبات الأصلية الوحيدة هي `libandroidx.graphics.path.so` من AndroidX الحديثة وهي متوافقة).
- سياسة الخصوصية: التطبيق يخزّن البيانات محلياً فقط، والنسخ السحابي اختياري عبر حساب Google.
  يلزم رابط سياسة خصوصية في Play Console.
- Data safety: صرّح بأن البيانات تُخزّن محلياً، وأن النسخ الاحتياطي (إن فُعّل) يذهب إلى Google Drive الخاص بالمستخدم.

## 3) Gmail / Google Drive (نسخ سحابي اختياري)
- النطاق `gmail.send` المستخدم لإرسال كود استعادة الرمز هو **Restricted Scope**.
- قبل النشر العام يجب توثيق التطبيق لدى Google (OAuth verification + CASA) أو إزالة الميزة.
- في وضع Testing يبقى الربط مقصوراً على حسابات Test Users المسجلة في Google Cloud.

## 4) قبل الرفع
- [ ] Gradle Sync ثم Build > Clean Project ثم Rebuild.
- [ ] تجربة فتح التطبيق على أندرويد 15/16 للتأكد من شريط الحالة والحواف (edge-to-edge).
- [ ] تجربة: إضافة شحنة/دفعة/تسوية بصورة ثم نسخة احتياطية ثم استعادة على جهاز آخر.
- [ ] تجربة قفل التطبيق (PIN + بصمة) وإلغاء القفل.
- [ ] تجربة تصدير PDF وExcel ومشاركة الصورة على واتساب.
- [ ] التأكد من توقيع AAB بنفس مفتاح الإصدار السابق.
