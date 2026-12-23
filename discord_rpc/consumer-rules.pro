# JNI exports are resolved by their Java class/method names.
-keep class net.kdt.pojavlaunch.discord.DiscordRpcClient { *; }
# The SDK activity initializer is intentionally accessed reflectively.
-keep class com.discord.socialsdk.DiscordSocialSdkInit {
    public static void setEngineActivity(android.app.Activity);
}
