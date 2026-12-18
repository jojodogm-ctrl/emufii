# Install and update Emufii

[Wiki home](Home.md) · [Update an existing installation](#update-emufii) · [Check the signature](#check-the-apk-signature)

Use a 64-bit phone or handheld that can install APKs. Emufii requires **system version 12 or later** (API 31+, `arm64-v8a`). Built-in DS multiplayer requires **version 13 or later** (API 33+).

## First installation

1. Open [Emufii Releases](https://github.com/jojodogm-ctrl/emufii/releases/latest). Under **Assets**, download the file ending in `.apk`. The ZIP files contain source code.
2. Open the APK and choose **Install**. If your device asks for permission, check that the download came from the Emufii release page before allowing your browser or file manager to install it.
3. Open Emufii and select **With Emufii Online** to play with friends. **Continue as a guest** works for your first room. You can also choose **Offline** and turn on **Settings → Emufii Online** later.
4. Choose **Pick the folder** and select a folder containing your games. Keep the consoles you use selected. The scan continues while you finish setup.

**You’re ready when your game appears in the library.** [Open your first room](Play-with-friends.md) or [find a missing game](Game-library.md#my-game-is-missing).

## Update Emufii

Back up any saves you care about. Keep the existing app installed.

- **2.0.2 or 2.0.3** requires a manual update. Download the latest APK from [Releases](https://github.com/jojodogm-ctrl/emufii/releases/latest) and open it on the device.
- **2.0.4 or later** can use the in-app update when offered. You can also open the official APK manually.

Choose **Update** when prompted. Afterwards, check **Settings → About → Version** and open your library.

## The update fails

Keep your current installation and its data. Uninstalling or clearing storage can erase local progress.

1. Check the version in **Settings → About**. Your device can reject a downgrade.
2. Download the APK again from the official release. If your device offers a second install instead of an update, check whether you have a separate test edition.
3. If the problem persists, [send the version numbers and the exact message to support](Troubleshooting.md#ask-for-help).

## Check the APK signature

<details>
<summary>Optional check on a computer with the SDK Build Tools</summary>

Open a terminal in the folder containing the download. Replace the filename below if yours differs.

```sh
apksigner verify --print-certs Emufii-3.0.0-168.apk
```

Check that verification succeeds and the **signer certificate SHA-256 digest** matches this value.

```text
21ef2dd611e0965a708f61f60077de97d40d59fd562f1dc5f6ef6c87775e81d5
```

The file checksum changes between builds. Compare the certificate line here. If verification fails or the signer differs, stop before installing. [Official apksigner guide](https://developer.android.com/tools/apksigner)

</details>
