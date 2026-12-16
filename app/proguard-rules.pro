# Keep serializers generated for the app's persisted/backup models.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keep,includedescriptorclasses class com.faro.finanzas.**$$serializer { *; }
-keepclassmembers class com.faro.finanzas.** { *** Companion; }
-keepclasseswithmembers class com.faro.finanzas.** { kotlinx.serialization.KSerializer serializer(...); }

# WorkManager instantiates workers by class name.
-keep class com.faro.finanzas.drive.DriveBackupWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }

# OkHttp / Conscrypt optional platform classes.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
