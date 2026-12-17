# Keep Android WebView <-> JavaScript bridge intact under R8/ProGuard
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class id.web.moowpay.app.MainActivity$AndroidBridge { *; }

-keep class id.web.moowpay.app.MoowPayMessagingService { *; }
