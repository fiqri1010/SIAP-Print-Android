# Roux Print Service ProGuard / R8 rules
-keep class com.kemenkeu.bcpriok.rouxprint.service.** { *; }
-keep class androidx.core.content.FileProvider { *; }

# Optional JVM/TLS dependencies not present on Android
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
