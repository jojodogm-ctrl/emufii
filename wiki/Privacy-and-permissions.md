# Privacy and permissions

[Wiki home](Home.md) · [Connection help](Troubleshooting.md)

You can start with **Continue as a guest**. Your device keeps your friend code. When you join a room, Emufii sends the identifier behind that code and your nickname to the coordinator. Signing in lets you use your friend list across devices. Emufii reads your profile ID, name, avatar and any roles in the Emufii community.

## Rooms and friends

- The coordinator handles room membership, presence and invitations. Other players can see your nickname and game. Use **Private** before hosting and share the room code only with people you trust.
- Each player supplies their own game. Standard DS and built-in retro rooms exchange inputs and synchronization data. Separate emulators have their own sharing settings. [Check the NetPlay save options](GC-and-RVL.md) before joining.
- If you prefer solo play, turn off **Settings → Emufii Online** after leaving your session. Game details, artwork and optional music sources can still use the network. A provider you configure can receive searches or track requests.

## Session VPN

Some rooms ask your device to open a VPN so the emulators can reach each other. In PS2 sessions, the relay may also handle DNS lookups from your device.

The system allows one active VPN per user profile. Accepting the request can interrupt another VPN. If you rely on it for work or privacy, leave it in place and use a mode that doesn't need the Emufii VPN. Check your usual VPN after playing. [How the system handles VPNs](https://developer.android.com/develop/connectivity/vpn)

## Seamless launch and automatic filling

**Settings → Consoles → Seamless launch** opens the system accessibility settings. The helper can hide an emulator's startup screen and fill in supported multiplayer menus. You can use **Manual setup** where offered. Built-in NES, SNES and N64 games don't need this permission.

### The option is greyed out

Accessibility access can read the screen and act on your behalf. Enable it only if you trust the installed app and want the helper. [Check the APK signature](Install-and-update.md#check-the-apk-signature) or read [the system guide on restricted settings](https://support.google.com/android/answer/12623953?hl=en).

1. Tap the disabled Emufii entry in the system accessibility list once.
2. Open Emufii's **App info → ⋮ → Allow restricted settings**, if available.
3. Return to **Accessibility**, choose **Emufii** and enable it. If the helper stopped responding after an update, turn it off and back on there.

## Alerts and background play

**Settings → System → Notifications** controls invitations and alerts. If a game disconnects when another app comes to the front, check **Settings → System → Battery optimisation**. Excluding Emufii may use more battery. The separate overlay permission lets the party panel appear over a game.
