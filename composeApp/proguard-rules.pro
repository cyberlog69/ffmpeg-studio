# youtubedl-android loads Python modules and Jackson mappers reflectively.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
-dontwarn com.yausername.youtubedl_android.YoutubeDLException
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
