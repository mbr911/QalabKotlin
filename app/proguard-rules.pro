# Proguard rules for QalabKotlin
-allowaccessmodification

# Components referenced by the framework/manifest
-keep public class * extends android.app.Activity
-keep public class * extends androidx.work.CoroutineWorker
-keep public class * extends android.content.ContentProvider

# Keep annotations/metadata that may be needed by libraries
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Google Play Services / Auth (defensive; libraries usually ship consumer rules)
-dontwarn com.google.android.gms.**
-dontwarn com.google.common.**
-dontwarn sun.misc.**
-dontwarn android.support.**
