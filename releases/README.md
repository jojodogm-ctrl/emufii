# Android release files

To install Emufii, download the APK from [Releases](https://github.com/jojodogm-ctrl/emufii/releases/latest).

For the complete sources, match the version and build number in **Settings → About** to the archive in the corresponding version folder. See the [build instructions](../android-3.0/README.md) for [3.0.1 build 169](v3.0.1/Emufii-3.0.1-169-sources.zip) and [3.0.0 build 168](v3.0.0/Emufii-3.0.0-168-sources.zip).

## Publishing a build

Keep the original 3.0.0 release intact. Starting with 3.0.1, **attach only the signed APK** to GitHub Releases. The app reads the update manifest from the matching version folder on `main`.

1. Put the final signed APK in an empty staging directory. Use a new version and a higher version code. For 3.0.1 the filename is `Emufii-3.0.1-169.apk`.
2. From the repository root, run `python tools/prepare_android_release.py <apk> --build-tools <sdk>/build-tools/37.0.0` with Java on the path. This verifies the signer and package and writes `releases/v<version>/emufii-android-release.json`. Run the same command with `--check` to verify it against the APK.
3. Publish that manifest and the complete `Emufii-<version>-<build>-sources.zip` in the same version folder on `main`. Before publishing the release, check that `https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v<version>/emufii-android-release.json` is readable without signing in and matches the local manifest.
4. Create a draft release tagged `v<version>`. Upload the APK, link the source archive in the notes and check the uploaded APK size and SHA-256 against the manifest. Mark it as the latest stable release when the upload is complete.

Build 168 only checks release attachments. For 3.0.1, tell 3.0.0 users to open the new APK once and choose **Update**, keeping the existing installation. From build 169 onward, verify that the previous build offers the new version in the app.
