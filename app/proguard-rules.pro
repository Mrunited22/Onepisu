-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.**
-dontwarn com.sun.jna.**
-dontwarn java.security.interfaces.**
-dontwarn javax.crypto.interfaces.**

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
