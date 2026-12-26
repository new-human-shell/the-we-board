# Keep stack traces readable in sideload builds.
-dontobfuscate

# Only annotated methods on bundled agent bridges are callable by the local page.
-keepattributes RuntimeVisibleAnnotations
-keepclassmembers class app.optagent.** {
    @android.webkit.JavascriptInterface <methods>;
}

-keep class org.weboard.ime.speech.SpeechDecoder { native <methods>; }
