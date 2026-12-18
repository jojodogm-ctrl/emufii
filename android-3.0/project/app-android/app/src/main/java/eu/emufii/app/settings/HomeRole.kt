package eu.emufii.app.settings

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

object HomeRole {
    fun held(context: Context): Boolean =
        context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName == context.packageName

    /** Taking the role asks in one dialog; giving it back only goes through Android's own picker. */
    fun ask(context: Context) {
        val roles = context.getSystemService(RoleManager::class.java)
        val activity = context as? Activity
        if (!held(context) && activity != null && roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
            // RoleManager refuses a plain startActivity: it reads the caller from the result record.
            val asked = runCatching {
                @Suppress("DEPRECATION")
                activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 0)
            }
            if (asked.isSuccess) return
        }
        runCatching { context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
    }
}
