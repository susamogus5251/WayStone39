# WayStone39 R8 / ProGuard rules
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve Room entities/DAOs and Parcelable/Enum types if accessed reflectively
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}

# Preserve Credential Manager & Google Identity reflection hooks
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }

# Preserve Firebase Auth & App Check classes
-keep class com.google.firebase.auth.** { *; }
-keep class com.google.firebase.appcheck.** { *; }

# Preserve ML Kit barcode/text recognition & Play Services Location
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.location.** { *; }

# Preserve OkHttp / Coroutines optional platform annotations without build warnings
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
