package eu.emufii.app.party

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings

class PartyGatewayActivity : Activity() {
    private var overlayAsked = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overlayAsked = savedInstanceState?.getBoolean("overlayAsked") ?: false
        proceed()
    }
    private fun proceed() {
        if (!Settings.canDrawOverlays(this)) {
            if (overlayAsked) { finish(); return }
            overlayAsked = true
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), 1)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            return
        }
        PartyService.show(this, openMenu = true); finish()
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1) proceed()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) { PartyService.show(this, openMenu = true); finish() }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("overlayAsked", overlayAsked); super.onSaveInstanceState(outState)
    }
}
