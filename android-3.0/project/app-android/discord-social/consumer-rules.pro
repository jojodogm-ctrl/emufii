# JNI looks these up by name from libemufiidiscord.so.
-keep class eu.emufii.discord.NativeDiscordBackend {
    native <methods>;
    private void on*(...);
}
-keep class com.discord.socialsdk.** { *; }
