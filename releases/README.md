# Android release files

To install Emufii, download the APK from [Releases](https://github.com/jojodogm-ctrl/emufii/releases/latest).

For the complete sources, match the version and build number in **Settings → About** to the archive in the corresponding version folder. For [3.0.0 build 168](v3.0.0/Emufii-3.0.0-168-sources.zip), see the [build instructions and checksums](../android-3.0/README.md).

## Publishing a build

1. Put the complete source ZIP and `emufii-android-release.json` in `releases/v<version>/` on `main`. Keep the ZIP name in the form `Emufii-<version>-<build>-sources.zip`.
2. Attach only the signed `Emufii-<version>-<build>.apk` to the matching GitHub release. Link to the corresponding source archive beside the download.
3. Check that the manifest matches the APK name, version, package, signing certificate, size and SHA-256. Verify the download links without signing in.

Build 168 and earlier clients that look for a manifest in release assets need a manual APK update to switch to this layout.
