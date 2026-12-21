# Native Discord Rich Presence

This module publishes RwLauncher launcher/game activity through Discord's official
**Social SDK 1.10+ Android RPC** transport. It does not use Discord OAuth, a bot token,
a client secret, a gateway connection, or desktop IPC.

## Enable a real RPC build

1. Create or select an application in the Discord Developer Portal and copy its numeric
   **Application ID**. This is a public identifier, not a credential.
2. Download the official **Discord Social SDK for Android, version 1.10 or newer**, from
   that application's Social SDK downloads. The AAR and the Application ID entered in Settings
   must belong to the same Discord application.
3. Extract `discord_partner_sdk.aar` and place it at:

   `discord_rpc/libs/discord_partner_sdk.aar`

   The directory is gitignored. Do not commit the proprietary AAR or any Discord token.
4. Upload `discord_rpc/artwork/rw-launcher.png` in the Discord Developer Portal under
   **Rich Presence → Art Assets**. Use the lowercase asset key `rwlauncher` (or paste an
   HTTPS image URL instead). The APK cannot upload this image to Discord by itself.
5. Build the app. In **Settings → Discord Rich Presence**, enter the Application ID,
   confirm the artwork key or URL, and enable **Show activity on Discord**.

The Discord Android app must be installed and signed in on the same device. Rich Presence
can be published without an OAuth flow, but it cannot work without the official SDK and a
valid Application ID. Current Social SDK releases require C++20 and Android API 24+; an
SDK-enabled RwLauncher build therefore uses minSdk 24, while SDK-free builds retain minSdk 21.
The bridge uses `c++_shared` and pumps `discordpp::RunCallbacks()` on a daemon thread.

Without the AAR, the module builds with `HAS_DISCORD_SDK=false`; the native library is not
loaded and the settings screen reports that RPC is unavailable. There is no simulated or
fake presence fallback. Android can still terminate a process, so Discord may remove the
activity after an abrupt process/device shutdown.

Official reference: https://docs.discord.com/developers/discord-social-sdk/development-guides/setting-rich-presence
