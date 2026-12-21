# Keep Android WebView <-> JavaScript bridge intact under R8/ProGuard
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class id.web.moowpay.app.MainActivity$AndroidBridge { *; }

-keep class id.web.moowpay.app.MoowPayMessagingService { *; }

# Keep AndroidX Credential Manager & Google Identity Services (Native Google Sign-In)
-keep class androidx.credentials.playservices.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod
