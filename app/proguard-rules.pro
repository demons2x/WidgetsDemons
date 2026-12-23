# Phase 6 (V8): R8 & Resource Shrinking rules for release builds.

# Keep line numbers for crash stack traces while hiding local source file paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Attributes required by Retrofit, Moshi codegen adapters, and generic signatures.
-keepattributes Signature,RuntimeVisibleAnnotations,AnnotationDefault

# Moshi (KSP codegen adapters; KotlinJsonAdapterFactory has been removed).
-keepclassmembers class com.squareup.moshi.** {
    <fields>;
    <methods>;
}
-keep class * extends com.squareup.moshi.JsonAdapter {
    public <init>(com.squareup.moshi.Moshi);
}
-keep @com.squareup.moshi.JsonClass class com.example.** { *; }
-keep class com.example.**JsonAdapter {
    public <init>(com.squareup.moshi.Moshi);
}
# Preserve enum constant names used by Moshi EnumJsonAdapter for WeatherDataSource.
-keepclassmembers enum com.example.model.WeatherDataSource {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}

# Retrofit service interfaces (dynamic proxy + annotations).
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keep interface com.example.data.MetNorwayForecastApi { *; }
-keep interface com.example.data.NominatimGeocodingApi { *; }
-keep interface com.example.data.BigDataCloudReverseGeocodeApi { *; }
-keep interface com.example.data.GitHubReleasesApi { *; }
-keep interface com.example.weather.OpenMeteoForecastApi { *; }
-keep interface com.example.weather.WeatherApiComForecastApi { *; }

# Keep widget provider and receiver class names (referenced by AndroidManifest.xml
# and matched by providerClass.name inside WidgetRefreshReceiver allowlist).
-keep public class com.example.widget.*WidgetProvider { *; }
-keep public class com.example.widget.WidgetRefreshReceiver { *; }
-keep public class com.example.widget.WidgetClockSyncReceiver { *; }

# Keep helpers performing getIdentifier / RemoteViews setInt("setBackgroundResource") / asset loading.
-keep class com.example.widget.HonorGlassMode { *; }
-keep class com.example.weather.WeatherIcons { *; }
-keep class com.example.weather.AnimScene { *; }

# Explicitly retain WidgetPerfLogger for release telemetry.
-keep class com.example.widget.WidgetPerfLogger { *; }

# OkHttp optional platform TLS providers not bundled on Android.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Room & WorkManager reflection-instantiated classes (fix release launch crash).
# room-runtime-2.6.1 omits <init>(), and work-runtime-2.10.0 uses -keepnames
# which lets R8 remove ConstraintTrackingWorker and unused InputMergers.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger { <init>(); }
