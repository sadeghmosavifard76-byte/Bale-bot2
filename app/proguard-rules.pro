# =====================================================================
# CharmYar Bale — Release R8 / ProGuard Rules
# =====================================================================

# Preserve stack trace line numbers with anonymized source file attribute
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod

# ---------------------------------------------------------------------
# 1. Domain Models, Firestore POJOs & JSON Contracts
# ---------------------------------------------------------------------
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep class com.example.data.model.** { *; }
-keep class com.example.ai.SmartCustomerReplyPayload { *; }
-keep class com.example.ai.AiModelOption { *; }
-keep class com.example.crm.ExtractedCustomerProfile { *; }
-keep class com.example.crm.LeadScoreBreakdown { *; }
-keep class com.example.studio.** { *; }
-keep class com.example.finance.** { *; }

# Keep enum values() / valueOf() used by Room, Firestore, and JSON converters
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---------------------------------------------------------------------
# 2. Room Database, Entities, DAOs & Generated _Impl Classes
# ---------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase
-keep class * extends androidx.room.RoomDatabase$Callback
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep class com.example.data.local.database.** { *; }
-dontwarn androidx.room.paging.**

# ---------------------------------------------------------------------
# 3. WorkManager Workers (Android 15 dataSync fallback worker)
# ---------------------------------------------------------------------
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.service.BalePollingWorker { *; }

# ---------------------------------------------------------------------
# 4. Firebase (Auth, Firestore, App Check, Firebase AI Logic)
# ---------------------------------------------------------------------
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keep class com.google.firebase.firestore.** { *; }
-keep class com.google.firebase.ai.** { *; }
-keep class com.google.firebase.appcheck.** { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
    @com.google.firebase.firestore.DocumentId <fields>;
    @com.google.firebase.firestore.ServerTimestamp <fields>;
}
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# ---------------------------------------------------------------------
# 5. OkHttp / Okio / Retrofit (if enabled)
# ---------------------------------------------------------------------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn retrofit2.**
-keepattributes Exceptions
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }

# ---------------------------------------------------------------------
# 6. Kotlin Coroutines & Serialization
# ---------------------------------------------------------------------
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-dontwarn kotlinx.coroutines.debug.**

# ---------------------------------------------------------------------
# 7. Strip verbose/debug Android Log calls in Release builds
# ---------------------------------------------------------------------
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
