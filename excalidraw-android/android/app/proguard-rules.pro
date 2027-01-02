# Keep JavascriptInterface methods from being stripped if R8 is enabled later.
-keepclassmembers class dev.personal.excalidroid.AndroidBridge {
    @android.webkit.JavascriptInterface <methods>;
}
