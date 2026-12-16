package it.spaziolibero.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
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
        return packages.any { it in OFFICIAL_PLUGINS }
    }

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
        return MatrixCursor(arrayOf(
            "theme_mode", "theme_dark", "bg_color", "language_mode", "language"
        )).apply {
            addRow(arrayOf<Any>(
                themeMode,
                if (dark) 1 else 0,
                prefs.getString("bg_color", "predefinito") ?: "predefinito",
                languageMode,
                language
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
