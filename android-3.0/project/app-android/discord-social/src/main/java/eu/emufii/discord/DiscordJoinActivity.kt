package eu.emufii.discord

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Receives Discord's `https://<join host>/_discord/join?secret=...` link,
 * hands the room to [DiscordSocial.pendingJoin] and brings the launcher up.
 * No UI of its own.
 */
class DiscordJoinActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.dataString?.let(DiscordSocial::handleLink)
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        }
        finish()
    }
}
