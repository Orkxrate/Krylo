package it.spaziolibero.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast
import java.util.Locale

/**
 * Callback PackageInstaller.
 *
 * P0 audit 2026-12-19: questa azione NON deve passare da MainActivity, che è
 * esportata per Apri con/Condividi. Un'altra app poteva inviare
 * INSTALL_RESULT con un EXTRA_INTENT annidato e far lanciare a Krylo un
 * intent arbitrario con i suoi privilegi.
 *
 * Il receiver è dichiarato exported=false nel manifest: lo può raggiungere
 * solo il PendingIntent creato da Krylo stessa (PackageInstaller lo consegna
 * con l'identità del sistema). Qui non si lancia mai un intent ricevuto
 * dall'esterno se non quello di conferma utente fornito dal sistema in
 * STATUS_PENDING_USER_ACTION, e solo se è un Intent vero.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_INSTALL_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    try {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(confirm)
                    } catch (_: Exception) {
                        toast(context, "install_failed")
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> toast(context, "install_done")
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val base = text(context, "install_failed")
                Toast.makeText(
                    context,
                    if (msg.isNullOrBlank()) base else "$base: $msg",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun toast(context: Context, key: String) {
        Toast.makeText(context, text(context, key), Toast.LENGTH_LONG).show()
    }

    private fun text(context: Context, key: String): String {
        val prefs = context.getSharedPreferences("spaziolibero", Activity.MODE_PRIVATE)
        val saved = prefs.getString("language", "sistema") ?: "sistema"
        val lang = if (saved == "sistema") {
            Locale.getDefault().language.lowercase(Locale.ROOT)
        } else {
            saved
        }
        val table = STRINGS[lang] ?: STRINGS.getValue("en")
        return table[key] ?: STRINGS.getValue("en").getValue(key)
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "it.spaziolibero.INSTALL_RESULT"

        private val STRINGS: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "install_done" to "Installazione completata",
                "install_failed" to "Installazione non riuscita"
            ),
            "en" to mapOf(
                "install_done" to "Installation complete",
                "install_failed" to "Installation failed"
            ),
            "es" to mapOf(
                "install_done" to "Instalación completada",
                "install_failed" to "Instalación fallida"
            ),
            "fr" to mapOf(
                "install_done" to "Installation terminée",
                "install_failed" to "Échec de l'installation"
            ),
            "de" to mapOf(
                "install_done" to "Installation abgeschlossen",
                "install_failed" to "Installation fehlgeschlagen"
            ),
            "pt" to mapOf(
                "install_done" to "Instalação concluída",
                "install_failed" to "Falha na instalação"
            )
        )
    }
}
