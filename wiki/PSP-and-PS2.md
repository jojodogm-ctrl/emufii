# PSP and PS2

[Wiki home](Home.md) · [PSP](#psp) · [PS2](#ps2)

Set up your emulator once on **each** device. If a setting is missing, turn on **Settings → Emufii Online** and check the console is enabled in **Settings → Consoles**.

## PSP

1. Install [the PSP emulator](https://www.ppsspp.org), open it and choose a storage folder. Leave any running game and return to the emulator menu.
2. In Emufii, open **Settings → Emufii Online**. Select the automatic setup option for PSP.
3. Select the **parent folder** that contains `PSP/SYSTEM/ppsspp.ini`. For example, if the file is in `Games/Portable/PSP/SYSTEM/ppsspp.ini`, select **Portable**.
4. When the setting shows **Ready**, [host or join a room](Play-with-friends.md). Follow the launch prompt, then choose **Ad hoc** in the game. One player creates the match.

If you move the folder, grant access to its new location. Return to the emulator menu before changing from private to public play.

## PS2

1. Install [the PS2 emulator](https://github.com/ARMSX2/ARMSX2), finish its initial setup and close any running game. Back up your memory cards.
2. In Emufii, choose **Settings → Emufii Online → PS2 network profile**. Select the emulator’s custom folder that contains `memcards`. Select the parent folder, even when your card is inside `memcards`.
3. Let Emufii prepare the network profile. It uses a copy of the memory card where possible. If it reports that some saves did not fit, keep the original and check the copy before playing.
4. [Meet in a room](Play-with-friends.md). In the game, the host creates a **LAN** or **System Link** match. Guests open the same mode and join.

If Emufii points you to **Settings → PS2 network profile**, look under **Emufii Online**. If the emulator reports several possible BIOS files, select the active one there and retry setup.

**The game offers only split-screen** — A PS2 network room needs a game with LAN or System Link support. Check the game’s manual for its multiplayer modes.

## Public servers

Some PSP and PS2 games also show **Play on a revival server** on the game card. This connects to a community service. To play there together, select the same server and follow the setup prompts. To play in a private Emufii room, choose **Host** instead.
