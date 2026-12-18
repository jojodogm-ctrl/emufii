# Android crash reports

Set the public GlitchTip ingestion DSNs before running Gradle. Environment variables take precedence over the ignored `app-android/local.properties` file.

| Android build | Variable | Project |
| --- | --- | --- |
| Release | `EMUFII_GLITCHTIP_PROD_DSN` | Emufii Prod |
| Preview and debug | `EMUFII_GLITCHTIP_BETA_DSN` | Emufii Beta |

Use distinct HTTPS projects. A DSN is visible in the APK. Never use an account password or an administration token. With no DSN for a build, local logs and the GitHub issue link still work. Changing a DSN invalidates previous consent and pending reports.

## What gets sent

The main process saves the latest uncaught Java or Kotlin exception for review on the next launch. The private pending file contains the exception types, stack locations, Android API level, build, timestamp and a random event ID. The full log, exception messages, filenames, account information and device identifiers stay out of the report. The server sees the connection IP address. Native crashes and ANRs are outside this handler.

The player can decline, send once or opt in to future reports. Settings → System → Crash logs controls automatic reporting. Delivery happens on the next start. A failed automatic submission waits for another start, unless a newer crash replaces it or the player disables sharing or deletes the log. Removing a pending report leaves the existing local crash logs intact.

Settings → System → Help → Report a problem sends only on request, independently of automatic crash reporting. The form includes a description, build information and an optional screenshot selected by the player. GlitchTip stores the re-encoded JPEG in `screenshot_base64`. Paste that value or the event JSON into [the offline viewer](../../tools/report-screenshot.html) to view it locally.

## Release checks

Exercise both flows against Emufii Beta on an isolated device. For a local unsigned release rehearsal, override the release DSN with the Beta DSN and leave the Beta variable blank for that invocation. Verify the final release uses Prod before signing. Keep the matching R8 `mapping.txt` with each APK to recover stack locations.
