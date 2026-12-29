# Preserve Retrofit & Gson DTOs for YouTube Data API v3
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations
-keep class com.youtubemobile.app.data.remote.dto.** { *; }
-keep class com.youtubemobile.app.domain.model.** { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Preserve Official YouTube IFrame Player JavascriptInterface bridge methods
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.youtubemobile.app.player.YouTubeIFrameBridge { *; }

# Retrofit & OkHttp warnings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
