package it.spaziolibero.app

import android.app.Activity
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PackageInstaller
import android.os.Build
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
 *
 * P1 background: startActivity() da receiver con app in background puo'
 * essere bloccato in silenzio dalle restrizioni BAL (Android 10+) e
 * l'utente vedeva solo "Installazione non riuscita". Se Krylo non e' in
 * primo piano, la conferma passa da una notifica ad alta priorita': il
 * tocco dell'utente sulla notifica e' esente da BAL e apre la finestra
 * di sistema. In primo piano resta il lancio diretto come prima.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_INSTALL_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (isAppForeground(context)) {
                        if (!launchConfirm(context, confirm))
                            notifyConfirm(context, confirm)
                    } else if (!notifyConfirm(context, confirm)) {
                        // Niente permesso notifiche: ultimo tentativo
                        // diretto, puo' passare per l'esenzione BAL del
                        // PendingIntent consegnato dal sistema.
                        if (!launchConfirm(context, confirm))
                            toast(context, "install_failed")
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                cancelConfirmNotification(context)
                toast(context, "install_done")
            }
            else -> {
                cancelConfirmNotification(context)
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

    private fun isAppForeground(context: Context): Boolean = try {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        am.runningAppProcesses?.any {
            it.processName == context.packageName &&
                it.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } == true
    } catch (_: Exception) {
        false
    }

    private fun launchConfirm(context: Context, confirm: Intent): Boolean = try {
        context.startActivity(confirm)
        true
    } catch (_: Exception) {
        false
    }

    private fun notifyConfirm(context: Context, confirm: Intent): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) return false
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
                android.app.NotificationChannel(
                    CHANNEL_ID, text(context, "install_confirm_title"),
                    NotificationManager.IMPORTANCE_HIGH))
            val pending = PendingIntent.getActivity(
                context, NOTIFICATION_ID, confirm,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val builder = if (Build.VERSION.SDK_INT >= 26)
                Notification.Builder(context, CHANNEL_ID)
            else @Suppress("DEPRECATION") Notification.Builder(context)
            nm.notify(NOTIFICATION_ID, builder
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(text(context, "install_confirm_title"))
                .setContentText(text(context, "install_confirm_text"))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .build())
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun cancelConfirmNotification(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager).cancel(NOTIFICATION_ID)
        } catch (_: Exception) { }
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
        private const val CHANNEL_ID = "krylo_install"
        private const val NOTIFICATION_ID = 7002

        private val STRINGS: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "install_done" to "Installazione completata",
                "install_failed" to "Installazione non riuscita",
                "install_confirm_title" to "Conferma installazione",
                "install_confirm_text" to "Tocca per confermare l'installazione nella finestra di sistema"
            ),
            "en" to mapOf(
                "install_done" to "Installation complete",
                "install_failed" to "Installation failed",
                "install_confirm_title" to "Confirm installation",
                "install_confirm_text" to "Tap to confirm the installation in the system window"
            ),
            "es" to mapOf(
                "install_done" to "Instalación completada",
                "install_failed" to "Instalación fallida",
                "install_confirm_title" to "Confirmar instalación",
                "install_confirm_text" to "Toca para confirmar la instalación en la ventana del sistema"
            ),
            "fr" to mapOf(
                "install_done" to "Installation terminée",
                "install_failed" to "Échec de l'installation",
                "install_confirm_title" to "Confirmer l'installation",
                "install_confirm_text" to "Touchez pour confirmer l'installation dans la fenêtre du système"
            ),
            "de" to mapOf(
                "install_done" to "Installation abgeschlossen",
                "install_failed" to "Installation fehlgeschlagen",
                "install_confirm_title" to "Installation bestätigen",
                "install_confirm_text" to "Tippen, um die Installation im Systemfenster zu bestätigen"
            ),
            "pt" to mapOf(
                "install_done" to "Instalação concluída",
                "install_failed" to "Falha na instalação",
                "install_confirm_title" to "Confirmar instalação",
                "install_confirm_text" to "Toque para confirmar a instalação na janela do sistema"
            )
        )
    }
}
