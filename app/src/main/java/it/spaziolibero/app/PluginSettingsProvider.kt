package it.spaziolibero.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import java.security.MessageDigest
import java.util.Locale

/**
 * Impostazioni visive correnti per i plugin ufficiali Krylo.
 *
 * Solo lettura e solo tema/lingua/sfondo: nessun file, nessuna
 * preferenza privata. Serve anche quando un plugin viene avviato dal
 * launcher dopo aver cambiato tema, lingua o sfondo in Krylo Manager:
 * l'extra nell'intent, da solo, in quel caso sarebbe vecchio.
 */
class PluginSettingsProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun callerAllowed(): Boolean {
        val ctx = context ?: return false
        val uid = Binder.getCallingUid()
        if (uid == android.os.Process.myUid()) return true
        val packages = try {
            ctx.packageManager.getPackagesForUid(uid)?.toSet() ?: emptySet()
        } catch (e: Exception) { emptySet() }
        return packages.any { it in OFFICIAL_PLUGINS && officialSignature(ctx, it) }
    }

    private fun officialSignature(ctx: Context, pkg: String): Boolean = try {
        val flags = if (android.os.Build.VERSION.SDK_INT >= 28)
            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") android.content.pm.PackageManager.GET_SIGNATURES
        val info = ctx.packageManager.getPackageInfo(pkg, flags)
        fun digest(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val signer = if (android.os.Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: return false
            if (signing.hasMultipleSigners()) {
                val current = signing.apkContentsSigners
                    ?.map { digest(it.toByteArray()) }?.toSet().orEmpty()
                if (current.isEmpty()) return false
                UpdateLogic.SignerInfo(current, multipleSigners = true)
            } else {
                val history = signing.signingCertificateHistory
                    ?.map { digest(it.toByteArray()) }.orEmpty()
                if (history.isEmpty()) return false
                UpdateLogic.SignerInfo(setOf(history.last()), history)
            }
        } else {
            @Suppress("DEPRECATION")
            val current = info.signatures
                ?.map { digest(it.toByteArray()) }?.toSet().orEmpty()
            if (current.isEmpty()) return false
            UpdateLogic.SignerInfo(current, multipleSigners = current.size > 1)
        }
        UpdateLogic.signerMatchesExpected(OFFICIAL_CERT_SHA256, signer)
    } catch (e: Exception) { false }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        if (!callerAllowed()) return null
        val ctx = context ?: return null
        val prefs = ctx.getSharedPreferences("spaziolibero", Context.MODE_PRIVATE)
        val themeMode = prefs.getString("theme", "sistema") ?: "sistema"
        val systemDark = (ctx.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val dark = when (themeMode) {
            "scuro" -> true
            "chiaro" -> false
            else -> systemDark
        }
        val languageMode = prefs.getString("language", "sistema") ?: "sistema"
        val language = if (languageMode == "sistema") {
            Locale.getDefault().language.takeIf { it in SUPPORTED } ?: "en"
        } else languageMode.takeIf { it in SUPPORTED } ?: "en"
        val fontScale = when (prefs.getString("font_size", "normale")) {
            "piccola" -> 0.9f; "grande" -> 1.15f; else -> 1f
        }
        return MatrixCursor(arrayOf(
            "theme_mode", "theme_dark", "bg_color", "language_mode", "language",
            "animations", "font_scale"
        )).apply {
            addRow(arrayOf<Any>(
                themeMode,
                if (dark) 1 else 0,
                prefs.getString("bg_color", "predefinito") ?: "predefinito",
                languageMode,
                language,
                if (prefs.getBoolean("animations", true)) 1 else 0,
                fontScale
            ))
        }
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.krylo.plugin-settings"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?,
                        selectionArgs: Array<out String>?): Int = 0

    companion object {
        private val SUPPORTED = setOf("it", "en", "es", "fr", "de", "pt")
        private const val OFFICIAL_CERT_SHA256 =
            "03afe19d62df543d47480cd4dfe379857f689284ff9c91d89e15b6a05e024d2a"
        private val OFFICIAL_PLUGINS = setOf(
            "it.spaziolibero.plugin.imageconverter",
            "it.spaziolibero.plugin.texteditor",
            "it.spaziolibero.plugin.batchrename",
            "it.spaziolibero.plugin.audioextractor",
            "it.spaziolibero.plugin.folderbackup",
            "it.spaziolibero.plugin.documentscanner"
        )
    }
}
