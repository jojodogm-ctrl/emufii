# Troubleshooting

[Wiki home](Home.md) · [Console guides](Consoles.md) · [Ask for help](#ask-for-help)

**Can you see both player names in the Emufii room?** If you can, [skip to the game checks](#the-match-is-missing-inside-the-game). Otherwise, start with the message on your screen.

## Find the message

| Message or symptom | First thing to try |
| --- | --- |
| **Update required** or the APK won’t install | [Update over your existing installation](Install-and-update.md#update-emufii). Keep the app installed. |
| **No games found** | [Choose the game folder and rescan](Game-library.md#my-game-is-missing). |
| **Nothing at this code** | Ask the host to read the current room code again. Codes expire when rooms close. |
| **No open room** | Private rooms are hidden. [Enter the code directly](Play-with-friends.md#join-a-room). |
| **Your copy differs from the host's** | Check **Version** on both game cards. [DS edition checks](DS.md#my-copy-doesnt-match) |
| **Waiting for everyone to choose a save** | Each player must choose a file or select **Play without a save**. |
| The 3DS relay room is unavailable | [Check who can use the VPN fallback](3DS-and-NS.md#the-relay-room-is-unavailable). |
| PSP setup or a PS2 profile is missing | [Select the right emulator folder](PSP-and-PS2.md). |
| The accessibility option is greyed out | [Review the permission and your options](Privacy-and-permissions.md#the-option-is-greyed-out). |
| **Box** is missing | [Check WebView](Game-library.md#covers-and-pdf-manuals). |

## There is no Host button

1. Turn on **Settings → Emufii Online**.
2. [Open the game card](Game-library.md#open-the-game-card) and read any message under the game title.
3. [Check the multiplayer mode for your console](Consoles.md). Some games only offer solo play or a separate online service. For DS, [check your edition](DS.md#which-mode-can-i-use).

## The room will not connect

- **Coordinator unreachable** — Check your connection on the affected device. If a maintenance notice is visible, wait until rooms reopen.
- **The host has not finished connecting** — Keep the host's room open. Join when the code is visible and the host has finished setup.
- **The tunnel did not start** — Check the [VPN request](Privacy-and-permissions.md#session-vpn). If the tunnel went offline, leave and rejoin before opening the emulator.

## The match is missing inside the game

1. Compare the game edition and update on both screens. If you use an external emulator, check its version too.
2. Finish the setup prompts on each device. If you use [GC or RVL](GC-and-RVL.md), [3DS or NS](3DS-and-NS.md), check that everyone appears in the emulator lobby too.
3. Only one person should create the match. Have everyone else look for it in the same game mode. For example, on [DS](DS.md) choose local wireless. On [PSP](PSP-and-PS2.md#psp) choose Ad hoc.

## The screen stays black

If you chose a manual black screen, tap **Show the emulator**. A permission prompt or emulator menu may be waiting underneath. If offered, choose **Launch normally** on the next attempt. For a built-in DS launch, use **Stop preparation** if available and check the room for a pending save choice.

## The game slows down or disconnects

- Try a two-player session on a stable connection. If the problem starts when you open another app, [check background access](Privacy-and-permissions.md#alerts-and-background-play).
- If it only happens in a busy scene or after several minutes, note the game and the point where it starts. [Standard DS play](DS.md#standard-play-slows-down) can be demanding on every device.
- In NetPlay, try [the buffer choices](GC-and-RVL.md#the-game-pauses-or-controls-feel-late). A good lobby ping alone can't tell you how fast the game is running.

## Ask for help

In the [community chat](https://discord.gg/emufii), tell us the last step that worked. This short example gives someone else enough to try it.

> System versions 15 and 16, Emufii 3.0 on both. DS, two players, Leap, edition `AMCE`. We both see the room and reach the title screen. The guest sees no match in local wireless.

Include your device models, emulator version if applicable and any exact error. Crop private codes and account details out of screenshots. Keep games, saves, keys and passwords private. Report security issues privately to the team.
