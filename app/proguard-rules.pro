# WayStone39 R8 / ProGuard rules
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve Room entities/DAOs and Parcelable/Enum types if accessed reflectively
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}

# Preserve Java/OkHttp optional annotations warnings
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
