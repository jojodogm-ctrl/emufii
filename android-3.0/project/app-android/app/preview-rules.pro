# The offline TEST verifier reads these fields from the optimized APK.
-keep class eu.emufii.app.BuildConfig {
    public static final java.lang.String APPLICATION_ID;
    public static final java.lang.String COORDINATOR_BASE_URL;
    public static final int VERSION_CODE;
    public static final java.lang.String VERSION_NAME;
}
-keep class com.mpds.online.BuildConfig {
    public static final boolean TEST_HLE;
    public static final java.lang.String DIRECTORY_ENDPOINT;
    public static final java.lang.String GATEWAY_ENDPOINT;
    public static final java.lang.String GATEWAY_ORIGIN;
}
-keep class eu.emufii.app.ds.DsCatalog {
    private static final java.lang.String GOLD_RUNTIME;
    private static final java.lang.String GOLD_SHA;
    private static final java.lang.String SILVER_RUNTIME;
    private static final java.lang.String SILVER_SHA;
}
-keep class eu.emufii.dsnemul.NemulRoundRequest {
    public static final java.lang.String RUNTIME_VERSION;
    public static final java.lang.String ENGINE_SHA256;
    public static final java.lang.String WIRE_PROTOCOL;
}
-keep class com.mpds.online.MpdsTraffic {
    public static final com.mpds.online.MpdsTraffic INSTANCE;
    public com.mpds.online.MpdsTraffic$Window begin(boolean);
}
-keep class com.mpds.online.MpdsTraffic$Window {
    public boolean idle();
    public java.util.Map pausedCounters();
    public java.util.Map finish(boolean);
}
