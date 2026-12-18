# Android release files

To install Emufii, download the APK from [Releases](https://github.com/jojodogm-ctrl/emufii/releases/latest).

For the complete sources, match the version and build number in **Settings → About** to the archive in the corresponding version folder. For [3.0.0 build 168](v3.0.0/Emufii-3.0.0-168-sources.zip), see the [build instructions and checksums](../android-3.0/README.md).

## Publishing a build

Build 168 reads the manifest from GitHub release assets. Keep both copies identical so installed 3.0.0 clients can upgrade directly.

1. Put the final signed APK in an empty staging directory. Use a new version and a higher version code. For 3.0.1 the filename is `Emufii-3.0.1-169.apk`.
2. From the repository root, run `python tools/prepare_android_release.py <apk> --build-tools <sdk>/build-tools/37.0.0` with Java on the path. This verifies the signer and package and writes `emufii-android-release.json` beside the APK.
3. Copy that manifest and the complete `Emufii-<version>-<build>-sources.zip` to `releases/v<version>/` on `main`. Run the same command with `--check` to verify both manifests against the signed APK.
4. Attach **both the signed APK and the manifest** to a draft GitHub release tagged `v<version>`. Link the source archive in the notes. Wait until both assets finish uploading and check their SHA-256 digests before marking the release as the latest stable version.
5. Verify the downloads without signing in. Check that 3.0.0 offers the update, that Android installs it in place and that the updated app no longer offers the same build.
