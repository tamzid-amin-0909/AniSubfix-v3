# AniLab Release R8 / ProGuard Configuration
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-repackageclasses 'o'
-allowaccessmodification
-obfuscationdictionary proguard-dict.txt
-classobfuscationdictionary proguard-dict.txt
-packageobfuscationdictionary proguard-dict.txt

-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Kotlin reflection, metadata, generics & annotations
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlin.Metadata { *; }
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod,*Annotation*,JavascriptInterface

-keepclassmembers class * extends java.lang.Enum {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# WebView JS bridges
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Room Database & generated _Impl class-name contract
-keepnames class * extends androidx.room.RoomDatabase
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <init>();
}
-keep class com.example.data.local.AniLabDatabase_Impl { *; }

# Retrofit service interfaces & suspend continuations
-keep,allowobfuscation,allowshrinking interface com.example.data.remote.** { *; }
-keep,allowobfuscation,allowshrinking interface com.example.data.testapi.** { *; }
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Moshi @JsonClass models & KSP-generated *JsonAdapter classes + @Json field bindings
-keepnames @com.squareup.moshi.JsonClass class *
-keepclassmembers @com.squareup.moshi.JsonClass class * {
    public <init>(...);
}
-keep class * extends com.squareup.moshi.JsonAdapter {
    public <init>(...);
}
-keepclassmembers,allowobfuscation,allowshrinking class * {
    @com.squareup.moshi.Json <fields>;
}

# Kotlinx Serialization serializers
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keep,includedescriptorclasses class com.anilili.**$$serializer { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}

# Lean Anilili backend
-keep class com.anilili.** { *; }

# Coil & Media3 runtime-instantiated extractors/sources/decoders
-keep class coil.** { *; }
-keep class androidx.media3.** { *; }

# WebView compatibility reflection boundaries
-keep class androidx.webkit.** { *; }
-keep class org.chromium.support_lib_boundary.** { *; }

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn coil.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.android.gms.**
-dontwarn androidx.webkit.**
