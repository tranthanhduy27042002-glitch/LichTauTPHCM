-keep class com.thanhduy.lichtautphcm.MainActivity
-keep class com.thanhduy.lichtautphcm.InstallResultReceiver

-repackageclasses ''
-allowaccessmodification

-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn org.jsoup.**
-dontwarn kotlinx.coroutines.**
-dontwarn kotlin.**
