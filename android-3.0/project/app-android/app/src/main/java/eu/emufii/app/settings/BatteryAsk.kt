package eu.emufii.app.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.edit

// Realme/Oppo "smart control" froze the tunnel behind Azahar mid-battle (2026-10-07).
object BatteryAsk {
    private const val PREFS = "battery_ask"
    private const val KEY_ASKED = "asked"

    fun exempt(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    fun asked(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED, false)

    fun markAsked(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_ASKED, true) }

    fun intent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:${context.packageName}"))

    /** The first session asks once ever; Settings and the onboarding ask whenever the player taps. */
    fun dueAtSession(context: Context): Boolean = !exempt(context) && !asked(context)
}
