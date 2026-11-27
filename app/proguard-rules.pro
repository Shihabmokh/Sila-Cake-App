# Keep the JavaScript bridge methods called from the web layer
-keepclassmembers class com.silacake.app.Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
