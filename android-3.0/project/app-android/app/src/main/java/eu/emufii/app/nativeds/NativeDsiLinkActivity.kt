package eu.emufii.app.nativeds

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import eu.emufii.app.MainActivity
import eu.emufii.app.profile.AvatarSync
import eu.emufii.app.profile.ProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NativeDsiLinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = TextView(this).apply {
            text = "Vérification de la DSi…"
            setPadding(32, 64, 32, 32)
            textSize = 20f
        }
        setContentView(status)
        val uri = intent?.data
        // linkUri says "emufii-test" only when the coordinator's base is the sslip name; coop's page sends "emufii".
        val validUri = uri != null && uri.isHierarchical && uri.scheme in setOf("emufii-test", "emufii") &&
            uri.encodedAuthority == "dsi-link" && uri.path.isNullOrEmpty() && uri.fragment == null
        val code = if (validUri && uri!!.queryParameterNames == setOf("code"))
            uri.getQueryParameters("code").singleOrNull() else null
        if (code == null) {
            showError("Lien d’association invalide.")
            return
        }
        val profile = ProfileStore(this).profile.value
        if (!profile.isNamed) {
            AlertDialog.Builder(this).setTitle("Configure ton profil Emufii")
                .setMessage("Choisis ton pseudo dans Emufii, puis scanne à nouveau le code de la DSi.")
                .setPositiveButton("Ouvrir Emufii") { _, _ ->
                    startActivity(Intent(this, MainActivity::class.java)); finish()
                }.setOnCancelListener { finish() }.show()
            return
        }
        lifecycleScope.launch {
            runCatching { withContext(Dispatchers.IO) { NativeDsiLinkClient().inspect(code) } }
                .onSuccess { link ->
                    if (isFinishing || isDestroyed) return@onSuccess
                    AlertDialog.Builder(this@NativeDsiLinkActivity).setTitle("Associer ta DSi")
                        .setMessage("Code : ${link.code}\nDSi : ${link.deviceId.takeLast(8)}\nProfil : ${profile.name}\n\nConfirme si ce code est affiché sur ta console.")
                        .setNegativeButton("Annuler") { _, _ -> finish() }
                        .setPositiveButton("Associer") { _, _ ->
                            status.text = "Association en cours…"
                            lifecycleScope.launch {
                                runCatching { withContext(Dispatchers.IO) {
                                    NativeDsiLinkClient().approve(link, profile,
                                        AvatarSync.get(this@NativeDsiLinkActivity).ownerKey())
                                } }.onSuccess {
                                    status.text = "DSi associée. Tu peux reprendre sur la console."
                                    AlertDialog.Builder(this@NativeDsiLinkActivity).setTitle("DSi associée")
                                        .setMessage("Tu peux reprendre sur la console.")
                                        .setPositiveButton("Fermer") { _, _ -> finish() }
                                        .setOnCancelListener { finish() }.show()
                                }.onFailure { showError(it.message ?: "L’association a échoué.") }
                            }
                        }.setOnCancelListener { finish() }.show()
                }.onFailure { showError(it.message ?: "Impossible de joindre Emufii.") }
        }
    }

    private fun showError(message: String) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this).setTitle("Association DSi").setMessage(message)
            .setPositiveButton("Fermer") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
    }
}
