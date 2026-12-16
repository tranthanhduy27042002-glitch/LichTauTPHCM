-keep class com.thanhduy.lichtautphcm.MainActivity { *; }
-keep class com.thanhduy.lichtautphcm.InstallResultReceiver { *; }
-keep class com.thanhduy.lichtautphcm.ShipRepository { *; }
-keep class com.thanhduy.lichtautphcm.PilotcoRepository { *; }
-keep class com.thanhduy.lichtautphcm.PilotcoRepository$* { *; }
-keep class com.thanhduy.lichtautphcm.OtaUpdater { *; }
-keep class com.thanhduy.lichtautphcm.ParserConfig { *; }
-keep class com.thanhduy.lichtautphcm.ParserConfig$* { *; }

-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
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
