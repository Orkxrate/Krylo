package it.spaziolibero.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.concurrent.thread
import rikka.shizuku.Shizuku
import rikka.sui.Sui

/** Krylo Manager 2.0 — file manager + pulizia onesta, ispirato a Files by Google e Cx File Explorer. */
class MainActivity : Activity() {

    // Colori dinamici: Monet (Material You) su Pixel/Android 12+, tema chiaro/scuro/sistema
    private var ink = Color.parseColor("#1C1917")
    private var gold = Color.parseColor("#8A6D00")
    private var cream = Color.parseColor("#FAF7F0")
    private var cardBg = Color.WHITE
    private var muted = Color.parseColor("#6F655C")
    private var line = Color.parseColor("#E7E0D2")
    private var accentSoft = Color.parseColor("#F5ECD7")
    private var dark = false
    private var themeMode: String
        get() = prefs.getString("theme", "sistema") ?: "sistema"
        set(v) = prefs.edit().putString("theme", v).apply()

    private fun applyTheme() {
        val systemDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        dark = when (themeMode) { "scuro" -> true; "chiaro" -> false; else -> systemDark }
        // Monet: colori dal sistema (sfondo/tema Pixel)
        val monetAccent = if (Build.VERSION.SDK_INT >= 31) try {
            getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
        } catch (e: Exception) { null } else null
        val monetBg = if (Build.VERSION.SDK_INT >= 31) try {
            getColor(if (dark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50)
        } catch (e: Exception) { null } else null
        val monetAccentSoft = if (Build.VERSION.SDK_INT >= 31) try {
            getColor(if (dark) android.R.color.system_accent1_800 else android.R.color.system_accent1_100)
        } catch (e: Exception) { null } else null
        val monetCard = if (Build.VERSION.SDK_INT >= 31) try {
            getColor(if (dark) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_10)
        } catch (e: Exception) { null } else null
        if (dark) {
            ink = Color.parseColor("#F5F0E8"); muted = Color.parseColor("#A8A29E")
            cream = monetBg ?: Color.parseColor("#141210")
            cardBg = monetCard ?: Color.parseColor("#221F1B")
            line = Color.parseColor("#3A352E"); accentSoft = monetAccentSoft ?: Color.parseColor("#3A3222")
            gold = monetAccent ?: Color.parseColor("#E3B341")
        } else {
            ink = Color.parseColor("#1C1917"); muted = Color.parseColor("#6F655C")
            cream = monetBg ?: Color.parseColor("#FAF7F0")
            cardBg = monetCard ?: Color.WHITE
            line = Color.parseColor("#E7E0D2"); accentSoft = monetAccentSoft ?: Color.parseColor("#F5ECD7")
            gold = monetAccent ?: Color.parseColor("#8A6D00")
        }
        // Contrasto WCAG >= 4.5:1 per oro/muted su crema e card, anche
        // con accent Monet chiaro: si scurisce (tema chiaro) o si
        // schiarisce (tema scuro) finche' il rapporto non basta.
        fun linC(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        fun lumC(col: Int) = 0.2126 * linC(Color.red(col)) +
            0.7152 * linC(Color.green(col)) + 0.0722 * linC(Color.blue(col))
        fun ratioC(a: Int, b: Int): Double {
            val la = lumC(a); val lb = lumC(b)
            return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
        }
        fun ensureContrast(col: Int): Int {
            var c = col
            repeat(16) {
                if (ratioC(c, cream) >= 4.5 && ratioC(c, cardBg) >= 4.5) return c
                c = if (dark) Color.rgb(
                    minOf(255, (Color.red(c) * 1.18f + 12).toInt()),
                    minOf(255, (Color.green(c) * 1.18f + 12).toInt()),
                    minOf(255, (Color.blue(c) * 1.18f + 12).toInt()))
                else Color.rgb(
                    (Color.red(c) * 0.82f).toInt(),
                    (Color.green(c) * 0.82f).toInt(),
                    (Color.blue(c) * 0.82f).toInt())
            }
            return c
        }
        gold = ensureContrast(gold)
        muted = ensureContrast(muted)
        bgOverride()?.let { cream = it }
        // Tracker 16/12: sfondo scelto anche sulla finestra, non solo
        // root/frame: in Impostazioni si vedeva il fondo del tema XML.
        try { window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(cream)) } catch (e: Exception) { }
        applySystemBars()
    }

    // Barre di sistema immersive: trasparenti, sotto si vede lo sfondo
    // Monet dell'app (chiaro/scuro/personalizzato); icone scure su
    // sfondo chiaro e chiare su sfondo scuro, in base alla luminosita'
    // reale dello sfondo. Niente piu' marrone fisso del tema XML.
    private var sysInsetBottom = 0
    private fun barBottomMargin(baseDp: Int) = dp(baseDp) + sysInsetBottom
    private fun applySystemBars() {
        try {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            val lum = (0.299 * Color.red(cream) + 0.587 * Color.green(cream) +
                0.114 * Color.blue(cream)) / 255.0
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (lum > 0.5) {
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                if (Build.VERSION.SDK_INT >= 26)
                    flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = flags
        } catch (e: Exception) { }
    }

    private lateinit var content: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var overlay: FrameLayout
    private var fabView: TextView? = null
    private val rowViews = mutableMapOf<String, Pair<LinearLayout, ImageView>>()
    private var savedScrollY = 0
    private var settingsScrollY = 0
    private var rebuildingSettings = false
    private lateinit var bottomNav: LinearLayout
    private var tab = "home"
    private var lastKnownAccess: Boolean? = null
    private var searchActive = false
    private var fileSearchOpen = false
    private var lastSearchQuery: String? = null
    private var searchToken = 0
    private var headerSelectBtn: Button? = null
    private var headerVisible: (() -> List<File>)? = null
    private var restoreScroll = false
    private var currentDir: File = Environment.getExternalStorageDirectory()
    private val navBackStack = mutableListOf<String>()
    private val rootListCache = java.util.concurrent.ConcurrentHashMap<String, List<File>>()
    private val rootListPending = mutableSetOf<String>()
    // Listing shell non privilegiato: mai sincrono sul thread UI,
    // cache LRU con tetto 64 cartelle.
    private val shellListCache = object : LinkedHashMap<String, List<File>>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<File>>) = size > 64
    }
    private val shellListPending = mutableSetOf<String>()
    // Conteggi cartelle privilegiate (1.6.6): prima fileRow/fileCell
    // usavano solo listFiles() normale -> null in root mode -> "0
    // elementi" anche con file dentro (aprendola si vedevano, perche'
    // listChildren ha il fallback root). Ora conteggio vero via
    // backend privilegiato in batch, "…" mentre arriva, mai 0 finto.
    private val folderCountCache = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val folderCountPending = mutableSetOf<String>()
    private val folderCountLabels = mutableMapOf<String, MutableList<Pair<TextView, String>>>()
    private val folderCountQueue = mutableListOf<File>()
    private var folderCountFlushScheduled = false
    private var privilegedListenersReady = false
    private val navForwardStack = mutableListOf<String>()
    private var searchRoot: File? = null
    private var sortMode = "nome" // nome | dimensione | data
    private val selected = mutableSetOf<String>()
    private var clipboard: Pair<List<File>, Boolean>? = null // files, isCut
    private var pendingRingtone: Triple<File, Int, String>? = null
    private var pendingRingtoneAwaiting = false
    private var categoryFilter: Pair<String, Set<String>>? = null
    // Cache categorie: niente walkFiles completo a ogni refresh/operazione
    private val categoryCache = java.util.concurrent.ConcurrentHashMap<String, List<File>>()
    @Volatile private var cacheGeneration = 0L
    private val fileOperationLock = java.util.concurrent.locks.ReentrantLock()
    private var statsCache: Map<String, Pair<Int, Long>>? = null
    private var recentCache: List<File>? = null
    private var recentCacheAt = 0L
    // Cache pagine: i dati restano visibili (niente "carico..." a ogni
    // passaggio di pagina); "stale" = da aggiornare in silenzio in
    // background o col pull-to-refresh, mai svuotando la pagina.
    private var recentStale = true
    private var statsStale = true
    private var homeLoadToken = 0
    private var homeRefreshing = false
    private var lastSilentRefreshAt = 0L
    private var homeRecentBox: LinearLayout? = null
    private var homeTileLabels: Map<String, TextView> = emptyMap()
    private var homeRecentShown: List<String> = emptyList()
    private lateinit var pullIndicator: TextView
    private fun invalidateCache() {
        cacheGeneration++
        categoryCache.clear(); statsStale = true; invalidateRecent()
        rootListCache.clear(); folderCountCache.clear(); synchronized(shellListCache) { shellListCache.clear() }
    }
    // Segna solo "da aggiornare": la cache resta a schermo finche' il
    // nuovo elenco non e' pronto (aggiornamento silenzioso, in posto).
    private fun invalidateRecent() { recentStale = true }

    // ---------- ELIMINAZIONE REALE / MEDIASTORE ----------
    // Bug segnalato: file eliminati o spostati nel cestino ricomparivano
    // in altri manager/galleria. Causa: si toccava solo il filesystem e
    // mai MediaStore, quindi restava la riga indicizzata col vecchio
    // percorso (fantasma con miniatura) finche' Android non rescansionava.
    // Ora ogni rimozione/spostamento: (1) cancella la riga MediaStore per
    // percorso, (2) chiede la scansione del vecchio percorso (il sistema
    // vede che non esiste piu' e ripulisce), (3) invalida le cache Krylo.
    private fun notifyMediaRemoved(paths: Collection<String>) {
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) return
        // Mai cancellare la riga di un file che esiste ancora: un
        // completamento vecchio non deve far sparire un file nuovo.
        val clean = paths.filter { it.isNotBlank() && !File(it).exists() }.distinct()
        if (clean.isEmpty()) return
        for (path in clean) {
            try {
                contentResolver.delete(
                    android.provider.MediaStore.Files.getContentUri("external"),
                    android.provider.MediaStore.MediaColumns.DATA + "=?",
                    arrayOf(path))
            } catch (e: Exception) { }
        }
        try {
            android.media.MediaScannerConnection.scanFile(
                this, clean.toTypedArray(), null, null)
        } catch (e: Exception) { }
        invalidateCache()
    }
    private fun notifyMediaAdded(paths: Collection<String>) {
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) return
        val clean = paths.flatMap { path ->
            val f = File(path)
            when {
                f.isFile -> listOf(f.absolutePath)
                f.isDirectory -> f.walkTopDown().filter { it.isFile }
                    .map { it.absolutePath }.toList()
                else -> emptyList()
            }
        }.distinct()
        if (clean.isEmpty()) return
        try {
            android.media.MediaScannerConnection.scanFile(
                this, clean.toTypedArray(), null, null)
        } catch (e: Exception) { }
        invalidateCache()
    }
    // Percorsi di file (ricorsivo) prima di cancellare/spostare una cartella.
    private fun collectPaths(f: File): List<String> {
        val out = mutableListOf(f.absolutePath)
        if (f.isDirectory) {
            try {
                f.walkTopDown().forEach { if (it.absolutePath != f.absolutePath) out.add(it.absolutePath) }
            } catch (e: Exception) { }
        }
        return out
    }
    // Pulizia una-tantum (1.6.2) delle righe MediaStore fantasma create
    // dalle versioni precedenti: percorso sulla memoria interna che sul
    // disco non esiste piu' (o dentro il cestino Krylo) = riga rimossa.
    // In background, una volta sola; le nuove operazioni restano pulite
    // grazie a notifyMediaRemoved/Added.
    private fun cleanupStaleMediaStoreOnce() {
        // v2: la v1 poteva rimuovere righe valide sotto Android/data e
        // Android/obb di altre app (File.exists() false da API 30 anche
        // se il file c'e'). Chi ha gia' eseguito la v1 riesegue questa.
        if (prefs.getBoolean("mediastore_cleanup_v2", false)) return
        thread {
            try {
                if (!hasAccess() || Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) return@thread
                val rootPath = Environment.getExternalStorageDirectory().absolutePath
                var totalRows = 0
                val stale = mutableListOf<String>()
                contentResolver.query(
                    android.provider.MediaStore.Files.getContentUri("external"),
                    arrayOf(android.provider.MediaStore.MediaColumns.DATA),
                    null, null, null)?.use { c ->
                    val iData = c.getColumnIndex(android.provider.MediaStore.MediaColumns.DATA)
                    while (c.moveToNext()) {
                        totalRows++
                        val path = if (iData >= 0) c.getString(iData) else null
                        if (path.isNullOrBlank() || !(path == rootPath || path.startsWith(rootPath + "/"))) continue
                        val inTrash = path.contains("/.KryloManagerTrash/") ||
                            path.contains("/.KryloTrash/") ||
                            path.contains("/.SpazioLiberoTrash/")
                        if (inTrash) { stale.add(path); continue }
                        // Android/data e Android/obb di ALTRE app: da API 30
                        // exists() e' false anche per file presenti (accesso
                        // negato), quindi non sono prova di riga fantasma.
                        // Le cartelle proprie di Krylo restano controllabili.
                        val ownData = "/Android/data/$packageName/"
                        val ownObb = "/Android/obb/$packageName/"
                        if ((path.contains("/Android/data/") && !path.contains(ownData)) ||
                            (path.contains("/Android/obb/") && !path.contains(ownObb)))
                            continue
                        val file = File(path)
                        if (file.exists()) continue
                        // Solo se la cartella madre e' leggibile: se non
                        // possiamo guardare dentro, "non esiste" non e'
                        // verificato e la riga resta.
                        val parent = file.parentFile
                        if (parent != null && parent.isDirectory && parent.canRead())
                            stale.add(path)
                    }
                }
                // Se quasi tutto sembra sparito, volume/accesso non sono
                // pronti: non svuotare l'indice e riprova in futuro.
                if (totalRows > 20 && stale.size > totalRows / 2) return@thread
                if (stale.isNotEmpty()) notifyMediaRemoved(stale)
                prefs.edit().putBoolean("mediastore_cleanup_v2", true).apply()
            } catch (e: Exception) {
                android.util.Log.e("Krylo Manager", "cleanup MediaStore", e)
            }
        }
    }
    // Eliminazione definitiva verificata: ricorsiva anche per cartelle,
    // fallback root solo se il toggle root e' attivo, successo solo se
    // il percorso non esiste piu' sul disco. MediaStore ripulito sempre.
    private fun isProtectedPrivilegedPath(path: String): Boolean =
        path.contains("/Android/data/") || path.contains("/Android/obb/") ||
            path.endsWith("/Android/data") || path.endsWith("/Android/obb") ||
            (path.startsWith("/data/") && !path.startsWith("/data/media/")) ||
            path.startsWith("/system/") || path.startsWith("/sys/") ||
            path.startsWith("/vendor/") || path.startsWith("/product/")
    private fun privilegedAllowedFor(path: String): Boolean {
        if (!prefBool("root_ops", false)) return false
        // Canonical fresco a ogni decisione root: nessun cache senza
        // scadenza, un symlink ripuntato non eredita il permesso.
        val canon = try { File(path).canonicalPath } catch (e: Exception) { path }
        return !isProtectedPrivilegedPath(canon) || prefBool("root_data", false)
    }
    /** Rimuove riferimenti stantii (selezione/appunti/segnalibri/Pulizia)
     *  ai percorsi eliminati o rinominati, inclusi i figli di cartelle. */
    private fun purgeReferences(paths: Collection<String>) {
        if (paths.isEmpty()) return
        fun stale(p: String) = paths.any { p == it || p.startsWith(it + "/") }
        selected.removeAll { stale(it) }
        cleanSelectedPaths.removeAll { stale(it) }
        clipboard?.let { (files, isCut) ->
            val kept = files.filter { !stale(it.absolutePath) }
            clipboard = if (kept.isEmpty()) null else kept to isCut
        }
        val marks = bookmarks()
        val keptMarks = marks.filter { !stale(it) }
        if (keptMarks.size != marks.size) saveBookmarks(keptMarks)
    }
    /** Lettura con tetto byte (QR/immagini 32 MiB): null se oltre. */
    private fun readBytesCapped(input: java.io.InputStream, maxBytes: Long): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(65536)
        var total = 0L
        while (true) {
            val n = input.read(buf); if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
    /** ClipData con grant per intent esterni (APK/Apri con/plugin/share):
     *  senza, alcuni installer/chooser non ricevono il permesso URI. */
    private fun grantClip(intent: Intent, uris: List<Uri>, label: String) {
        if (uris.isEmpty()) return
        val clip = android.content.ClipData.newUri(contentResolver, label, uris[0])
        for (u in uris.drop(1)) clip.addItem(android.content.ClipData.Item(u))
        intent.clipData = clip
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    private fun deleteForeverReal(f: File): Boolean {
        val canon = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
        if (canon in setOf("/", "/storage", "/storage/emulated/0", "/data",
                "/system", "/vendor", "/product", "/sys", "/proc", "/dev"))
            return false
        val paths = collectPaths(f)
        // P1: deleteRecursively() segue i symlink e cancellava il target
        // fuori dall'albero scelto. SafeFileOps.deleteTree scollega il
        // symlink senza toccare cio' a cui punta.
        var gone = SafeFileOps.deleteTree(f)
        if (!gone && privilegedAllowedFor(f.absolutePath) &&
            f.absolutePath !in setOf("/", "/storage", "/storage/emulated/0", "/data", "/system")) {
            gone = execPrivileged("rm -rf " + shellQuote(f.absolutePath), timeoutMs = 120_000)?.first == 0 &&
                !SafeFileOps.existsNoFollow(f)
        }
        if (gone) notifyMediaRemoved(paths)
        return gone
    }

    private val prefs by lazy { getSharedPreferences("spaziolibero", Context.MODE_PRIVATE) }
    private var showHidden: Boolean
        get() = prefs.getBoolean("show_hidden", false)
        set(v) = prefs.edit().putBoolean("show_hidden", v).apply()
    private var bigFileMb: Int
        get() = prefs.getInt("big_file_mb", 100)
        set(v) = prefs.edit().putInt("big_file_mb", v).apply()
    private var oldDays: Int
        get() = prefs.getInt("old_days", 180)
        set(v) = prefs.edit().putInt("old_days", v).apply()
    private fun prefBool(key: String, def: Boolean) = prefs.getBoolean(key, def)
    private fun setPrefBool(key: String, v: Boolean) = prefs.edit().putBoolean(key, v).apply()
    private fun fontScale() = when (prefs.getString("font_size", "normale")) {
        "piccola" -> 0.9f; "grande" -> 1.15f; else -> 1f
    }
    private fun compactList() = prefs.getString("list_density", "normale") == "compatta"
    private fun folderTint(f: File): Int = folderTint(f, f.isDirectory)
    private fun folderTint(f: File, isDir: Boolean): Int {
        when (prefs.getString("icon_theme", "piatto")) {
            "monet" -> return gold
            "minimal" -> return ink
        }
        if (!isDir) return muted
        return when (prefs.getString("folder_color", "monet")) {
            "azzurro" -> Color.parseColor(if (dark) "#38BDF8" else "#0284C7")
            "verde" -> Color.parseColor(if (dark) "#4ADE80" else "#15803D")
            "arancio" -> Color.parseColor(if (dark) "#FB923C" else "#C2410C")
            else -> gold
        }
    }

    private fun squareThumbs() = prefBool("square_thumbs", false)
    private fun gridMode() = prefs.getString("view_mode", "elenco") == "griglia"
    private fun bookmarks(): MutableList<String> =
        (prefs.getString("bookmarks", "") ?: "").split("\n").filter { it.isNotEmpty() }.toMutableList()
    private fun saveBookmarks(list: List<String>) =
        prefs.edit().putString("bookmarks", list.distinct().joinToString("\n")).apply()
    private fun toggleBookmark(dir: File) {
        val list = bookmarks()
        if (dir.absolutePath in list) { list.remove(dir.absolutePath); saveBookmarks(list); toast(t("bookmark_removed")) }
        else { list.add(dir.absolutePath); saveBookmarks(list); toast(t("bookmark_added")) }
    }
    private fun zipCharset(): java.nio.charset.Charset = try {
        java.nio.charset.Charset.forName(prefs.getString("zip_charset", "UTF-8") ?: "UTF-8")
    } catch (e: Exception) { Charsets.UTF_8 }
    private fun bgOverride(): Int? {
        val key = prefs.getString("bg_color", "predefinito") ?: "predefinito"
        val pair = when (key) {
            "azzurro" -> "#E3F2FD" to "#0D2538"
            "verde" -> "#E6F4EA" to "#12291A"
            "arancio" -> "#FFF1E0" to "#33200E"
            "rosa" -> "#FCE7F1" to "#331623"
            "viola" -> "#EDE7F6" to "#211636"
            else -> return null
        }
        return Color.parseColor(if (dark) pair.second else pair.first)
    }

    data class Found(
        val file: File,
        val reason: String,
        val flagged: Boolean = false,
        val duplicate: Boolean = false,
        // Snapshot P0: Pulizia non deve cestinare sulla base di una
        // scansione stantia. Size/mtime (e keeper/hash per i duplicati)
        // vengono riverificati subito prima dello spostamento.
        val scanSize: Long = -1L,
        val scanMtime: Long = -1L,
        val keeperPath: String? = null,
        val keeperSize: Long = -1L,
        val keeperMtime: Long = -1L,
        val duplicateHash: String? = null,
        val keeper: Boolean = false
    )
    private val checks = mutableListOf<Pair<android.widget.TextView, Found>>()
    // Selezione Pulizia per percorso: resta valida anche con le righe paginate
    private val cleanSelectedPaths = mutableSetOf<String>()
    // Lista attualmente mostrata: il visualizzatore scorre tra le sue immagini
    private var displayedFiles: List<File> = emptyList()
    private var lastScan: List<Found>? = null
    private var lastScanAt: Long = 0L
    private var lastScanBigMb: Int = -1
    private var lastScanOldDays: Int = -1
    private var scanTruncated = false
    private var cleanGroup: String? = null
    // Pulizia paginata: carica i blocchi fino alla riga da mostrare
    private var cleanReveal: ((String) -> Unit)? = null
    private var operationCount = 0
    private val operationInProgress: Boolean
        get() = synchronized(this) { operationCount > 0 }
    // Cancel cooperativo: il bottone Annulla della progress card alza
    // il flag; paste/cestino/compressione/estrazione lo controllano
    // tra un elemento e l'altro (e nei loop di copia) e si fermano
    // senza committare parziali con nome definitivo.
    private val operationCancel = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun operationCancelled() = operationCancel.get()
    private var progressCardView: View? = null
    private fun showProgressCard() {
        if (!::overlay.isInitialized) return
        runOnUiThread {
            if (progressCardView?.parent != null) return@runOnUiThread
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = rounded(cardBg, 16); setPadding(dp(14), dp(10), dp(14), dp(10))
                elevation = dp(14).toFloat()
            }
            card.addView(ProgressBar(this).apply {
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(gold)
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { rightMargin = dp(12) }
            })
            card.addView(label(t("working"), 15f, ink, true).apply { maxLines = 1 },
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
            card.addView(btn(t("cancel"), accentSoft, ink) {
                operationCancel.set(true)
                toast(t("operation_cancelled"))
            }.apply { minHeight = dp(48); minimumHeight = dp(48); maxLines = 1 })
            progressCardView = card
            if (animationsOn()) {
                card.alpha = 0f; card.translationY = dp(18).toFloat()
                card.animate().alpha(1f).translationY(0f).setDuration(240)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            }
            overlay.addView(card, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM).apply {
                leftMargin = dp(12); rightMargin = dp(12); bottomMargin = barBottomMargin(150)
            })
        }
    }
    private fun hideProgressCard() {
        runOnUiThread {
            progressCardView?.let { (it.parent as? ViewGroup)?.removeView(it) }
            progressCardView = null
        }
    }
    private fun beginOperation() {
        val first = synchronized(this) { operationCount++; operationCount == 1 }
        if (first) { operationCancel.set(false); showProgressCard() }
    }
    private inline fun <T> withFileOperationLock(block: () -> T): T {
        fileOperationLock.lock()
        try { return block() } finally { fileOperationLock.unlock() }
    }
    @Volatile private var inForeground = true
    private fun endOperation() {
        val finished = synchronized(this) {
            if (operationCount > 0) operationCount--
            operationCount == 0
        }
        if (finished) hideProgressCard()
        if (finished && !inForeground) notifyOperationDone()
    }
    private fun notifyOperationDone() {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED) return
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
                android.app.NotificationChannel("krylo_ops", t("notif_ops"),
                    android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val open = android.app.PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            val builder = if (Build.VERSION.SDK_INT >= 26)
                android.app.Notification.Builder(this, "krylo_ops")
                else @Suppress("DEPRECATION") android.app.Notification.Builder(this)
            nm.notify(7001, builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Krylo Manager").setContentText(t("op_done_notif"))
                .setContentIntent(open).setAutoCancel(true).build())
        } catch (e: Exception) { }
    }
    // Data/ora nella lingua scelta in app, non sempre italiano.
    private fun dateFmt() = SimpleDateFormat("d MMM yyyy", appLocale())
    private fun timeFmt() = SimpleDateFormat("HH:mm", appLocale())

    // Contenitori video riconosciuti ovunque (categoria, miniature,
    // anteprima Pulizia, menu, apertura): il lettore interno li prova
    // tutti; se il codec dentro non e' supportato dal telefono lo dice
    // onestamente e offre "Apri con..." (vedi playVideo).
    private val videoExts = setOf("mp4","m4v","mkv","webm","mov","avi","3gp","3gpp",
        "ts","m2ts","mts","mpg","mpeg","wmv","flv","f4v","ogv","divx","vob","asf","rm","rmvb")
    private fun isVideoFile(f: File) = f.extension.lowercase(Locale.ROOT) in videoExts
    private val categories = listOf(
        Triple("images", R.drawable.ic_image, setOf("jpg","jpeg","png","webp","gif","heic","bmp")),
        Triple("videos", R.drawable.ic_video, videoExts),
        Triple("audio", R.drawable.ic_audio, setOf("mp3","wav","ogg","flac","m4a","aac")),
        Triple("documents", R.drawable.ic_doc, setOf("pdf","doc","docx","xls","xlsx","ppt","pptx","txt","odt")),
        Triple("archives", R.drawable.ic_archive, setOf("zip","rar","7z","tar","gz","tgz","xz")),
        Triple("apks", R.drawable.ic_apk, setOf("apk","apks","xapk"))
    )


    // Traduzioni: segue la lingua di sistema (it/en/es/fr/de/pt, fallback inglese)
    private fun langCode(): String {
        val chosen = prefs.getString("language", "sistema") ?: "sistema"
        return if (chosen == "sistema") Locale.getDefault().language else chosen
    }
    private fun appLocale(): Locale = Locale(langCode())
    private fun t(key: String): String {
        val lang = langCode()
        (STRINGS46[lang]?.get(key) ?: STRINGS46["en"]?.get(key))?.let { return it }
        (STRINGS45[lang]?.get(key) ?: STRINGS45["en"]?.get(key))?.let { return it }
        (STRINGS44[lang]?.get(key) ?: STRINGS44["en"]?.get(key))?.let { return it }
        (STRINGS43[lang]?.get(key) ?: STRINGS43["en"]?.get(key))?.let { return it }
        (STRINGS42[lang]?.get(key) ?: STRINGS42["en"]?.get(key))?.let { return it }
        (STRINGS41[lang]?.get(key) ?: STRINGS41["en"]?.get(key))?.let { return it }
        STRINGS40[lang]?.get(key)?.let { return it }
        (STRINGS39[lang]?.get(key) ?: STRINGS39["en"]?.get(key))?.let { return it }
        if (STABLE_CHANNEL) (STRINGS38[lang]?.get(key) ?: STRINGS38["en"]?.get(key))?.let { return it }
        (STRINGS37[lang]?.get(key) ?: STRINGS37["en"]?.get(key))?.let { return it }
        (STRINGS36[lang]?.get(key) ?: STRINGS36["en"]?.get(key))?.let { return it }
        (STRINGS35[lang]?.get(key) ?: STRINGS35["en"]?.get(key))?.let { return it }
        (STRINGS34[lang]?.get(key) ?: STRINGS34["en"]?.get(key))?.let { return it }
        (STRINGS33[lang]?.get(key) ?: STRINGS33["en"]?.get(key))?.let { return it }
        (STRINGS32[lang]?.get(key) ?: STRINGS32["en"]?.get(key))?.let { return it }
        (STRINGS31[lang]?.get(key) ?: STRINGS31["en"]?.get(key))?.let { return it }
        (STRINGS30[lang]?.get(key) ?: STRINGS30["en"]?.get(key))?.let { return it }
        (STRINGS29[lang]?.get(key) ?: STRINGS29["en"]?.get(key))?.let { return it }
        (STRINGS28[lang]?.get(key) ?: STRINGS28["en"]?.get(key))?.let { return it }
        (STRINGS27[lang]?.get(key) ?: STRINGS27["en"]?.get(key))?.let { return it }
        (STRINGS26[lang]?.get(key) ?: STRINGS26["en"]?.get(key))?.let { return it }
        if (STABLE_CHANNEL) (STRINGS25[lang]?.get(key) ?: STRINGS25["en"]?.get(key))?.let { return it }
        return STRINGS24[lang]?.get(key) ?: STRINGS23[lang]?.get(key) ?: STRINGS22[lang]?.get(key) ?: STRINGS21[lang]?.get(key) ?: STRINGS20[lang]?.get(key) ?: STRINGS19[lang]?.get(key) ?: STRINGS18[lang]?.get(key) ?: STRINGS17[lang]?.get(key) ?: STRINGS16[lang]?.get(key) ?: STRINGS15[lang]?.get(key) ?: STRINGS14[lang]?.get(key) ?: STRINGS13[lang]?.get(key) ?: STRINGS12[lang]?.get(key) ?: STRINGS11[lang]?.get(key) ?: STRINGS10[lang]?.get(key) ?: STRINGS9[lang]?.get(key) ?: STRINGS8[lang]?.get(key) ?: STRINGS7[lang]?.get(key) ?: STRINGS6[lang]?.get(key) ?: STRINGS5[lang]?.get(key) ?: STRINGS4[lang]?.get(key) ?: STRINGS3[lang]?.get(key) ?: STRINGS2[lang]?.get(key) ?: STRINGS[lang]?.get(key)
            ?: STRINGS24["en"]?.get(key) ?: STRINGS23["en"]?.get(key) ?: STRINGS22["en"]?.get(key) ?: STRINGS21["en"]?.get(key) ?: STRINGS20["en"]?.get(key) ?: STRINGS19["en"]?.get(key) ?: STRINGS18["en"]?.get(key) ?: STRINGS17["en"]?.get(key) ?: STRINGS16["en"]?.get(key) ?: STRINGS15["en"]?.get(key) ?: STRINGS14["en"]?.get(key) ?: STRINGS13["en"]?.get(key) ?: STRINGS12["en"]?.get(key) ?: STRINGS11["en"]?.get(key) ?: STRINGS10["en"]?.get(key) ?: STRINGS9["en"]?.get(key) ?: STRINGS8["en"]?.get(key) ?: STRINGS7["en"]?.get(key) ?: STRINGS6["en"]?.get(key) ?: STRINGS5["en"]?.get(key) ?: STRINGS4["en"]?.get(key) ?: STRINGS3["en"]?.get(key) ?: STRINGS2["en"]?.get(key) ?: STRINGS["en"]!![key] ?: key
    }
    companion object {
        // Canale stable (Orion/GitHub stable): false in canary e beta.
        // build-release.sh lo imposta a true SOLO nella copia di
        // compilazione stable: niente permesso INTERNET, niente
        // controllo aggiornamenti in app (li gestisce lo store),
        // testi stable in STRINGS25. Gli aggiornamenti automatici
        // restano solo nel canale beta, come deciso da Stefano.
        private const val STABLE_CHANNEL = false
        // Marker verificato da build.sh nel dex finale: la build stable
        // lo riscrive a krylo-channel:stable solo nella copia di staging,
        // insieme a STABLE_CHANNEL=true. Se il dex contiene il marker
        // dell'altro canale, la build fallisce invece di consegnare
        // una stable compilata come beta (bug 2.0.7).
        private const val CHANNEL_MARKER = "krylo-channel:beta"
        // 1.6.5 canary interna: audit traduzioni. Testi prima hardcoded
        // in italiano (installazione APK/APKS, soglie Pulizia, lingua,
        // plugin, bug report) ora in tutte e 6 le lingue.
        // 1.6.6 canary interna: conteggi veri in root mode + backend
        // privilegiati passivi Shizuku (ADB, uid shell) e Sui (modulo
        // Magisk, uid 0) oltre a SU generico KernelSU/Magisk/APatch.
        // 1.6.7 canary interna: impostazioni ROOT senza duplicati.
        // 1.6.8 canary interna: sezione Permessi ripristinata con voce
        // root che si aggiorna se concesso e spunte allineate a destra;
        // sezione ROOT nel layout precedente (stato, tipo accesso con
        // Shizuku/Sui, operazioni, Android/data-obb, esplora, SELinux).
        // 1.6.12 canary interna: Step 1 plugin. Catalogo ufficiale
        // GitHub (release plugins-v1.1.0, separata dalle beta: niente
        // riga versionCode nelle note, update checker non la confonde)
        // + plugin pilota Convertitore immagini scaricabile/verificato.
        // 1.6.14 canary interna: Step 2 plugin Editor testo avanzato
        // nel catalogo ufficiale GitHub (stessa release plugins-v1.1.0).
        // 1.6.15 canary interna: Step 3 plugin Rinomina in massa nel
        // catalogo + fix tracker (posizione Impostazioni, sfondo,
        // elimina APK beta dopo aggiornamento automatico).
        // 1.6.16 canary interna: Step 4 plugin Estrattore audio
        // nel catalogo ufficiale GitHub (stessa release plugins-v1.1.0).
        // 1.6.17 canary interna: UI Monet coerente Krylo in tutti
        // i 4 plugin (header/schede/pills/icone), catalogo aggiornato
        // alle nuove versioni plugin, nessuna funzione cambiata.
        // 1.6.18 canary interna: Step 5 plugin Backup cartelle nel
        // catalogo ufficiale GitHub (stessa release plugins-v1.1.0) +
        // fix inset plugin: finestra non full immersive in tutti i
        // 5 plugin, header non piu' accavallato alla status bar.
        // 1.6.19 canary interna: catalogo plugin confronta la
        // versione installata con quella ufficiale e propone
        // l'aggiornamento (prima diceva "Installato: apri" anche con
        // plugin vecchi, quindi il fix inset non arrivava mai);
        // tema scelto in Krylo (sistema/chiaro/scuro + sfondo)
        // passato ai plugin nell'intent e ricordato da loro.
        // 1.6.21 canary interna: Step 6 plugin Scanner documenti
        // nel catalogo ufficiale GitHub (stessa release plugins-v1.1.0).
        // 1.6.25 canary interna: icone plugin nascoste dal launcher
        // di sistema (nuove versioni di tutti e 6 i plugin); se ci
        // sono plugin installati, nella bottom bar accanto a Cestino
        // compare "Plug-in" e da li' si seleziona il plugin da aprire.
        // Stable Orion: niente INTERNET in app, quindi il catalogo
        // plugin apre il download ufficiale GitHub nel browser.
        // I plugin installati si aprono da Krylo (bottom bar Plug-in).
        // P0 audit 2026-12-19: seleziona segnalati Pulizia, avvisi
        // keeper/stale, firma aggiornamento. 6 lingue.
        // 1.6.30 canary interna: Apri con non copia piu' in Download;
        // Condividi chiede Salva oppure Apri anteprima. 6 lingue.
        // Audit: options TalkBack, cancel cooperativo, validazione
        // split pre-sessione, hint cestino (origine), 6 lingue.
        // Beta 1.9.17: cambio firma, alert pre-installazione. 6 lingue.
        // 1.6.56 canary interna: editor testo interno scrivibile.
        // 2.0.9 stable: nomi con / bloccati con errore chiaro,
        // editor su symlink, licenze terze nell'app. 6 lingue.
        private val STRINGS46: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("invalid_name" to "Nome non valido: usa un solo nome, senza \u00ab/\u00bb.", "text_symlink_broken" to "Questo \u00e8 un collegamento a un file che non esiste pi\u00f9: salvataggio bloccato, originale non toccato.", "licenses_title" to "Licenze di terze parti", "licenses_sub" to "Shizuku, XZ, PDFBox e ZXing: testi completi dentro l'app"),
            "en" to mapOf("invalid_name" to "Invalid name: use a single name, without \u201c/\u201d.", "text_symlink_broken" to "This is a link to a file that no longer exists: saving blocked, original untouched.", "licenses_title" to "Third-party licenses", "licenses_sub" to "Shizuku, XZ, PDFBox and ZXing: full texts inside the app"),
            "es" to mapOf("invalid_name" to "Nombre no v\u00e1lido: usa un solo nombre, sin \u00ab/\u00bb.", "text_symlink_broken" to "Esto es un enlace a un archivo que ya no existe: guardado bloqueado, original intacto.", "licenses_title" to "Licencias de terceros", "licenses_sub" to "Shizuku, XZ, PDFBox y ZXing: textos completos dentro de la app"),
            "fr" to mapOf("invalid_name" to "Nom invalide : utilisez un seul nom, sans \u00ab / \u00bb.", "text_symlink_broken" to "Ceci est un lien vers un fichier qui n'existe plus : enregistrement bloqu\u00e9, original intact.", "licenses_title" to "Licences tierces", "licenses_sub" to "Shizuku, XZ, PDFBox et ZXing : textes complets dans l'app"),
            "de" to mapOf("invalid_name" to "Ung\u00fcltiger Name: nur ein Name, ohne \u201e/\u201c.", "text_symlink_broken" to "Dies ist ein Link zu einer Datei, die es nicht mehr gibt: Speichern blockiert, Original unver\u00e4ndert.", "licenses_title" to "Lizenzen Dritter", "licenses_sub" to "Shizuku, XZ, PDFBox und ZXing: vollst\u00e4ndige Texte in der App"),
            "pt" to mapOf("invalid_name" to "Nome inv\u00e1lido: usa um s\u00f3 nome, sem \u00ab/\u00bb.", "text_symlink_broken" to "Isto \u00e9 uma liga\u00e7\u00e3o para um ficheiro que j\u00e1 n\u00e3o existe: guardar bloqueado, original intacto.", "licenses_title" to "Licen\u00e7as de terceiros", "licenses_sub" to "Shizuku, XZ, PDFBox e ZXing: textos completos dentro da app")
        )
        private val STRINGS45: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("text_save" to "Salva", "text_saved" to "File salvato", "text_save_fail" to "Salvataggio non riuscito: file originale non toccato", "text_write_here" to "Scrivi qui\u2026", "text_too_large_ro" to "File grande: anteprima dei primi 512 KB, sola lettura per non perdere il resto.", "text_binary_ro" to "Contenuto non testuale o non UTF-8: sola lettura, niente salvataggio.", "text_unsaved_t" to "Modifiche non salvate", "text_unsaved_msg" to "Chiudere senza salvare le modifiche?", "text_discard" to "Chiudi senza salvare", "text_changed_on_disk" to "Il file \u00e8 cambiato su disco: salvataggio bloccato per non sovrascrivere le altre modifiche."),
            "en" to mapOf("text_save" to "Save", "text_saved" to "File saved", "text_save_fail" to "Save failed: original file untouched", "text_write_here" to "Write here\u2026", "text_too_large_ro" to "Large file: preview of the first 512 KB, read-only so the rest is not lost.", "text_binary_ro" to "Non-text or non-UTF-8 content: read-only, saving disabled.", "text_unsaved_t" to "Unsaved changes", "text_unsaved_msg" to "Close without saving your changes?", "text_discard" to "Close without saving", "text_changed_on_disk" to "The file changed on disk: saving blocked so the other changes are not overwritten."),
            "es" to mapOf("text_save" to "Guardar", "text_saved" to "Archivo guardado", "text_save_fail" to "No se pudo guardar: archivo original intacto", "text_write_here" to "Escribe aqu\u00ed\u2026", "text_too_large_ro" to "Archivo grande: vista previa de los primeros 512 KB, solo lectura para no perder el resto.", "text_binary_ro" to "Contenido no textual o no UTF-8: solo lectura, sin guardar.", "text_unsaved_t" to "Cambios sin guardar", "text_unsaved_msg" to "\u00bfCerrar sin guardar los cambios?", "text_discard" to "Cerrar sin guardar", "text_changed_on_disk" to "El archivo cambi\u00f3 en disco: guardado bloqueado para no sobrescribir los otros cambios."),
            "fr" to mapOf("text_save" to "Enregistrer", "text_saved" to "Fichier enregistr\u00e9", "text_save_fail" to "\u00c9chec de l'enregistrement : fichier original intact", "text_write_here" to "\u00c9crivez ici\u2026", "text_too_large_ro" to "Gros fichier : aper\u00e7u des premiers 512 Ko, lecture seule pour ne pas perdre le reste.", "text_binary_ro" to "Contenu non textuel ou non UTF-8 : lecture seule, enregistrement d\u00e9sactiv\u00e9.", "text_unsaved_t" to "Modifications non enregistr\u00e9es", "text_unsaved_msg" to "Fermer sans enregistrer les modifications ?", "text_discard" to "Fermer sans enregistrer", "text_changed_on_disk" to "Le fichier a chang\u00e9 sur le disque : enregistrement bloqu\u00e9 pour ne pas \u00e9craser les autres modifications."),
            "de" to mapOf("text_save" to "Speichern", "text_saved" to "Datei gespeichert", "text_save_fail" to "Speichern fehlgeschlagen: Originaldatei unver\u00e4ndert", "text_write_here" to "Hier schreiben\u2026", "text_too_large_ro" to "Gro\u00dfe Datei: Vorschau der ersten 512 KB, nur Lesen, damit der Rest nicht verloren geht.", "text_binary_ro" to "Kein Text oder kein UTF-8: nur Lesen, Speichern deaktiviert.", "text_unsaved_t" to "Nicht gespeicherte \u00c4nderungen", "text_unsaved_msg" to "Ohne Speichern der \u00c4nderungen schlie\u00dfen?", "text_discard" to "Ohne Speichern schlie\u00dfen", "text_changed_on_disk" to "Die Datei wurde auf dem Datentr\u00e4ger ge\u00e4ndert: Speichern blockiert, damit die anderen \u00c4nderungen nicht \u00fcberschrieben werden."),
            "pt" to mapOf("text_save" to "Guardar", "text_saved" to "Ficheiro guardado", "text_save_fail" to "Falha ao guardar: ficheiro original intacto", "text_write_here" to "Escreve aqui\u2026", "text_too_large_ro" to "Ficheiro grande: pr\u00e9-visualiza\u00e7\u00e3o dos primeiros 512 KB, s\u00f3 leitura para n\u00e3o perder o resto.", "text_binary_ro" to "Conte\u00fado n\u00e3o textual ou n\u00e3o UTF-8: s\u00f3 leitura, guardar desativado.", "text_unsaved_t" to "Altera\u00e7\u00f5es n\u00e3o guardadas", "text_unsaved_msg" to "Fechar sem guardar as altera\u00e7\u00f5es?", "text_discard" to "Fechar sem guardar", "text_changed_on_disk" to "O ficheiro mudou no disco: guardar bloqueado para n\u00e3o substituir as outras altera\u00e7\u00f5es.")
        )
        private val STRINGS44: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("upd_sig_change_warn" to "\u26a0\ufe0f Firma cambiata in questa beta: non si installa sopra la vecchia. Scarica l'APK in Download, disinstalla la vecchia beta, poi installa l'APK da Download. Impostazioni app perse; il cestino Krylo in memoria resta.", "upd_sig_download" to "Scarica in Download", "upd_sig_saved" to "APK salvato in Download. Ora disinstalla la vecchia beta Krylo, poi installa questo APK da Download. Impostazioni app perse; il cestino Krylo in memoria resta.", "upd_sig_verify_fail" to "Download bloccato: firma nuova non corrispondente a quella dichiarata. File eliminato, niente installazione."),
            "en" to mapOf("upd_sig_change_warn" to "\u26a0\ufe0f Signing key changed in this beta: it cannot install over the old one. Download the APK to Download, uninstall the old beta, then install the APK from Download. App settings are lost; the Krylo trash in storage stays.", "upd_sig_download" to "Download to Download folder", "upd_sig_saved" to "APK saved to Download. Now uninstall the old Krylo beta, then install this APK from Download. App settings are lost; the Krylo trash in storage stays.", "upd_sig_verify_fail" to "Download blocked: new signature does not match the declared one. File deleted, nothing installed."),
            "es" to mapOf("upd_sig_change_warn" to "\u26a0\ufe0f Firma cambiada en esta beta: no se instala sobre la antigua. Descarga el APK en Descargas, desinstala la beta antigua e instala el APK desde Descargas. Se pierden los ajustes; la papelera Krylo en memoria se conserva.", "upd_sig_download" to "Descargar en Descargas", "upd_sig_saved" to "APK guardado en Descargas. Desinstala la beta antigua de Krylo e instala este APK desde Descargas. Se pierden los ajustes; la papelera Krylo se conserva.", "upd_sig_verify_fail" to "Descarga bloqueada: la firma nueva no coincide con la declarada. Archivo eliminado, nada instalado."),
            "fr" to mapOf("upd_sig_change_warn" to "\u26a0\ufe0f Signature changée dans cette bêta : elle ne s'installe pas sur l'ancienne. Téléchargez l'APK dans Téléchargements, désinstallez l'ancienne bêta, puis installez l'APK. Réglages perdus ; la corbeille Krylo reste.", "upd_sig_download" to "Télécharger dans Téléchargements", "upd_sig_saved" to "APK enregistré dans Téléchargements. Désinstallez l'ancienne bêta Krylo, puis installez cet APK. Réglages perdus ; la corbeille Krylo reste.", "upd_sig_verify_fail" to "Téléchargement bloqué : nouvelle signature différente de celle déclarée. Fichier supprimé, rien installé."),
            "de" to mapOf("upd_sig_change_warn" to "\u26a0\ufe0f Signatur in dieser Beta geändert: Installation über die alte Beta nicht möglich. APK in Download laden, alte Beta deinstallieren, dann APK aus Download installieren. App-Einstellungen gehen verloren; Krylo-Papierkorb bleibt.", "upd_sig_download" to "In Download laden", "upd_sig_saved" to "APK in Download gespeichert. Alte Krylo-Beta deinstallieren, dann diese APK aus Download installieren. Einstellungen gehen verloren; Krylo-Papierkorb bleibt.", "upd_sig_verify_fail" to "Download blockiert: neue Signatur stimmt nicht mit der deklarierten überein. Datei gelöscht, nichts installiert."),
            "pt" to mapOf("upd_sig_change_warn" to "\u26a0\ufe0f Assinatura alterada nesta beta: não instala sobre a antiga. Descarrega o APK para Downloads, desinstala a beta antiga e instala o APK de Downloads. Definições perdidas; o lixo Krylo na memória fica.", "upd_sig_download" to "Descarregar para Downloads", "upd_sig_saved" to "APK guardado em Downloads. Desinstala a beta antiga do Krylo e instala este APK de Downloads. Definições perdidas; o lixo Krylo fica.", "upd_sig_verify_fail" to "Download bloqueado: assinatura nova diferente da declarada. Ficheiro eliminado, nada instalado.")
        )
        private val STRINGS43: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("app_icon" to "Icona app", "icon_static" to "Statica", "icon_dynamic" to "Dinamica (Monet)", "app_icon_sub" to "Statica A2 oppure colori del tema telefono. Per la Dinamica attiva anche Icone a tema nel launcher (Sfondo e stile). Il launcher può aggiornarla con ritardo.", "app_icon_changed" to "Icona aggiornata: il launcher può mostrarla con ritardo"),
            "en" to mapOf("app_icon" to "App icon", "icon_static" to "Static", "icon_dynamic" to "Dynamic (Monet)", "app_icon_sub" to "Static A2 or phone theme colors. For Dynamic also enable Themed icons in the launcher (Wallpaper & style). The launcher may update it with a delay.", "app_icon_changed" to "Icon updated: the launcher may show it with a delay"),
            "es" to mapOf("app_icon" to "Icono de la app", "icon_static" to "Estático", "icon_dynamic" to "Dinámico (Monet)", "app_icon_sub" to "A2 estático o colores del tema del teléfono. Para el Dinámico activa también Iconos temáticos en el lanzador (Fondo y estilo). El lanzador puede tardar en actualizarlo.", "app_icon_changed" to "Icono actualizado: el lanzador puede tardar en mostrarlo"),
            "fr" to mapOf("app_icon" to "Icône de l'app", "icon_static" to "Statique", "icon_dynamic" to "Dynamique (Monet)", "app_icon_sub" to "A2 statique ou couleurs du thème du téléphone. Pour le Dynamique, active aussi les Icônes à thème du lanceur (Fond d'écran et style). Le lanceur peut mettre du temps à la mettre à jour.", "app_icon_changed" to "Icône mise à jour : le lanceur peut tarder à l'afficher"),
            "de" to mapOf("app_icon" to "App-Symbol", "icon_static" to "Statisch", "icon_dynamic" to "Dynamisch (Monet)", "app_icon_sub" to "Statisches A2 oder Farben des Telefon-Designs. Für Dynamisch auch Themen-Symbole im Launcher aktivieren (Hintergrund & Stil). Der Launcher kann es verzögert aktualisieren.", "app_icon_changed" to "Symbol aktualisiert: Der Launcher kann es verzögert anzeigen"),
            "pt" to mapOf("app_icon" to "Ícone da app", "icon_static" to "Estático", "icon_dynamic" to "Dinâmico (Monet)", "app_icon_sub" to "A2 estático ou cores do tema do telemóvel. Para o Dinâmico ativa também Ícones temáticos no lançador (Papel de parede e estilo). O lançador pode demorar a atualizá-lo.", "app_icon_changed" to "Ícone atualizado: o lançador pode demorar a mostrá-lo")
        )
        private val STRINGS42: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("options" to "Opzioni", "working" to "Operazione in corso\u2026", "operation_cancelled" to "Annullamento richiesto: mi fermo appena possibile", "split_obb_unsupported" to "Contiene file OBB: Krylo non li installa, niente installato", "split_invalid" to "Pacchetto split non valido: niente installato", "split_too_many" to "Troppi APK nello split (max 64): niente installato", "split_too_big" to "Split troppo grande (max 4 GiB): niente installato", "split_duplicate" to "Split duplicati nel pacchetto: niente installato", "split_mismatch" to "Gli APK dello split non sono della stessa app/versione/firma: niente installato", "split_no_base" to "Manca l'APK base nello split: niente installato", "split_abi_incompatible" to "Nessuno split ABI compatibile con questo telefono: niente installato", "trash_hint" to "Tocca per ripristinare nella cartella di origine (Download se sconosciuta), tieni premuto per eliminare definitivamente.", "restore_item" to "Ripristina"),
            "en" to mapOf("options" to "Options", "working" to "Working\u2026", "operation_cancelled" to "Cancellation requested: stopping as soon as possible", "split_obb_unsupported" to "Contains OBB files: Krylo does not install them, nothing installed", "split_invalid" to "Invalid split package: nothing installed", "split_too_many" to "Too many APKs in the split (max 64): nothing installed", "split_too_big" to "Split too large (max 4 GiB): nothing installed", "split_duplicate" to "Duplicate splits in the package: nothing installed", "split_mismatch" to "Split APKs are not the same app/version/signature: nothing installed", "split_no_base" to "Base APK missing in the split: nothing installed", "split_abi_incompatible" to "No ABI split compatible with this phone: nothing installed", "trash_hint" to "Tap to restore to the original folder (Download if unknown), long-press to delete forever.", "restore_item" to "Restore"),
            "es" to mapOf("options" to "Opciones", "working" to "Operación en curso\u2026", "operation_cancelled" to "Cancelación solicitada: me detengo cuanto antes", "split_obb_unsupported" to "Contiene archivos OBB: Krylo no los instala, nada instalado", "split_invalid" to "Paquete split no válido: nada instalado", "split_too_many" to "Demasiados APK en el split (máx. 64): nada instalado", "split_too_big" to "Split demasiado grande (máx. 4 GiB): nada instalado", "split_duplicate" to "Splits duplicados en el paquete: nada instalado", "split_mismatch" to "Los APK del split no son de la misma app/versión/firma: nada instalado", "split_no_base" to "Falta el APK base en el split: nada instalado", "split_abi_incompatible" to "Ningún split ABI compatible con este teléfono: nada instalado", "trash_hint" to "Toca para restaurar en la carpeta de origen (Descargas si se desconoce), mantén pulsado para eliminar definitivamente.", "restore_item" to "Restaurar"),
            "fr" to mapOf("options" to "Options", "working" to "Opération en cours\u2026", "operation_cancelled" to "Annulation demandée : arrêt dès que possible", "split_obb_unsupported" to "Contient des fichiers OBB : Krylo ne les installe pas, rien installé", "split_invalid" to "Paquet split invalide : rien installé", "split_too_many" to "Trop d'APK dans le split (max 64) : rien installé", "split_too_big" to "Split trop volumineux (max 4 Gio) : rien installé", "split_duplicate" to "Splits en double dans le paquet : rien installé", "split_mismatch" to "Les APK du split ne sont pas de la même app/version/signature : rien installé", "split_no_base" to "APK de base manquant dans le split : rien installé", "split_abi_incompatible" to "Aucun split ABI compatible avec ce téléphone : rien installé", "trash_hint" to "Touchez pour restaurer dans le dossier d'origine (Téléchargements si inconnu), appui long pour supprimer définitivement.", "restore_item" to "Restaurer"),
            "de" to mapOf("options" to "Optionen", "working" to "Vorgang läuft\u2026", "operation_cancelled" to "Abbruch angefordert: Stopp so bald wie möglich", "split_obb_unsupported" to "Enthält OBB-Dateien: Krylo installiert sie nicht, nichts installiert", "split_invalid" to "Ungültiges Split-Paket: nichts installiert", "split_too_many" to "Zu viele APKs im Split (max. 64): nichts installiert", "split_too_big" to "Split zu groß (max. 4 GiB): nichts installiert", "split_duplicate" to "Doppelte Splits im Paket: nichts installiert", "split_mismatch" to "Split-APKs sind nicht dieselbe App/Version/Signatur: nichts installiert", "split_no_base" to "Basis-APK fehlt im Split: nichts installiert", "split_abi_incompatible" to "Kein ABI-Split für dieses Telefon kompatibel: nichts installiert", "trash_hint" to "Tippen zum Wiederherstellen in den Ursprungsordner (Download, falls unbekannt), lange drücken zum endgültigen Löschen.", "restore_item" to "Wiederherstellen"),
            "pt" to mapOf("options" to "Opções", "working" to "Operação em curso\u2026", "operation_cancelled" to "Cancelamento pedido: paro assim que possível", "split_obb_unsupported" to "Contém ficheiros OBB: o Krylo não os instala, nada instalado", "split_invalid" to "Pacote split inválido: nada instalado", "split_too_many" to "APKs a mais no split (máx. 64): nada instalado", "split_too_big" to "Split demasiado grande (máx. 4 GiB): nada instalado", "split_duplicate" to "Splits duplicados no pacote: nada instalado", "split_mismatch" to "Os APK do split não são da mesma app/versão/assinatura: nada instalado", "split_no_base" to "Falta o APK base no split: nada instalado", "split_abi_incompatible" to "Nenhum split ABI compatível com este telefone: nada instalado", "trash_hint" to "Toque para restaurar na pasta de origem (Downloads se desconhecida), pressione longamente para apagar definitivamente.", "restore_item" to "Restaurar")
        )
        private val STRINGS41: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("share_choice_title" to "File condiviso con Krylo", "share_save_download" to "Salva in Download", "share_open_preview" to "Apri anteprima", "share_save_all_download" to "Salva tutti in Download", "share_preview_first" to "Apri anteprima del primo (gli altri non vengono salvati)", "share_text_title" to "Testo condiviso con Krylo"),
            "en" to mapOf("share_choice_title" to "File shared with Krylo", "share_save_download" to "Save to Download", "share_open_preview" to "Open preview", "share_save_all_download" to "Save all to Download", "share_preview_first" to "Preview the first file (the others will not be saved)", "share_text_title" to "Text shared with Krylo"),
            "es" to mapOf("share_choice_title" to "Archivo compartido con Krylo", "share_save_download" to "Guardar en Descargas", "share_open_preview" to "Abrir vista previa", "share_save_all_download" to "Guardar todo en Descargas", "share_preview_first" to "Vista previa del primero (los demás no se guardarán)", "share_text_title" to "Texto compartido con Krylo"),
            "fr" to mapOf("share_choice_title" to "Fichier partagé avec Krylo", "share_save_download" to "Enregistrer dans Téléchargements", "share_open_preview" to "Ouvrir l'aperçu", "share_save_all_download" to "Tout enregistrer dans Téléchargements", "share_preview_first" to "Aperçu du premier (les autres ne seront pas enregistrés)", "share_text_title" to "Texte partagé avec Krylo"),
            "de" to mapOf("share_choice_title" to "Datei mit Krylo geteilt", "share_save_download" to "In Download speichern", "share_open_preview" to "Vorschau öffnen", "share_save_all_download" to "Alle in Download speichern", "share_preview_first" to "Vorschau der ersten Datei (die anderen werden nicht gespeichert)", "share_text_title" to "Text mit Krylo geteilt"),
            "pt" to mapOf("share_choice_title" to "Ficheiro partilhado com o Krylo", "share_save_download" to "Guardar em Downloads", "share_open_preview" to "Abrir pré-visualização", "share_save_all_download" to "Guardar tudo em Downloads", "share_preview_first" to "Pré-visualizar o primeiro (os outros não serão guardados)", "share_text_title" to "Texto partilhado com o Krylo")
        )
        private val STRINGS40: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("incoming_too_big" to "File troppo grande o spazio insufficiente: non salvato", "archive_conflicts" to "Conflitti nell'estrazione", "archive_conflict_msg" to "Questi file esistono già e non saranno sovrascritti:", "plugin_unverified" to "Plugin non ufficiale", "plugin_unverified_msg" to "Questo plugin non è firmato con la chiave ufficiale Krylo. Aprirlo e passargli il file/cartella selezionati?", "root_sui_not_running" to "Sui non è attivo: verifica il modulo Magisk Sui e riavvia, poi riprova.", "root_timeout" to "Backend privilegiato non risponde: operazione interrotta", "clone_shared_key_warn" to "Tutti i cloni Krylo condividono la stessa chiave di firma locale: se la perdi disinstallando Krylo, i cloni non potranno essere aggiornati con la stessa firma.", "incoming_private_blocked" to "File bloccato: proviene dai dati privati di Krylo Manager e non viene copiato", "incoming_unreadable" to "File non leggibile: l'altra app non ha concesso l'accesso o il file non è più disponibile", "incoming_failed" to "Salvataggio del file in arrivo non riuscito", "zip_sources_kept" to "Originali conservati: non è stato possibile verificare che lo ZIP contenga tutto", "zip_partial" to "Attenzione: alcuni file non erano leggibili e non sono entrati nello ZIP", "extract_too_many_entries" to "Archivio con troppe voci: estrazione interrotta", "extract_skipped_entries" to "%1\$d voci saltate (percorsi non sicuri o tipi non supportati)", "residue_restored" to "Ripristinati %1\$d file da operazioni interrotte"),
            "en" to mapOf("incoming_too_big" to "File too large or not enough space: not saved", "archive_conflicts" to "Extraction conflicts", "archive_conflict_msg" to "These files already exist and will not be overwritten:", "plugin_unverified" to "Unofficial plugin", "plugin_unverified_msg" to "This plugin is not signed with the official Krylo key. Open it and pass the selected file/folder?", "root_sui_not_running" to "Sui is not active: check the Sui Magisk module and reboot, then try again.", "root_timeout" to "Privileged backend is not responding: operation stopped", "clone_shared_key_warn" to "All Krylo clones share the same local signing key: if you lose it by uninstalling Krylo, clones cannot be updated with the same signature.", "incoming_private_blocked" to "Blocked: this file comes from Krylo Manager private data and will not be copied", "incoming_unreadable" to "File not readable: the other app did not grant access or the file is no longer available", "incoming_failed" to "Saving the incoming file failed", "zip_sources_kept" to "Originals kept: could not verify the ZIP contains everything", "zip_partial" to "Warning: some files were not readable and are not in the ZIP", "extract_too_many_entries" to "Archive has too many entries: extraction stopped", "extract_skipped_entries" to "%1\$d entries skipped (unsafe paths or unsupported types)", "residue_restored" to "Restored %1\$d files from interrupted operations"),
            "es" to mapOf("incoming_too_big" to "Archivo demasiado grande o espacio insuficiente: no guardado", "archive_conflicts" to "Conflictos de extracción", "archive_conflict_msg" to "Estos archivos ya existen y no se sobrescribirán:", "plugin_unverified" to "Plugin no oficial", "plugin_unverified_msg" to "Este plugin no está firmado con la clave oficial de Krylo. ¿Abrirlo y pasarle el archivo/carpeta seleccionado?", "root_sui_not_running" to "Sui no está activo: comprueba el módulo Magisk Sui y reinicia, luego inténtalo de nuevo.", "root_timeout" to "El backend privilegiado no responde: operación detenida", "clone_shared_key_warn" to "Todos los clones Krylo comparten la misma clave local de firma: si la pierdes al desinstalar Krylo, los clones no podrán actualizarse con la misma firma.", "incoming_private_blocked" to "Archivo bloqueado: procede de los datos privados de Krylo Manager y no se copiará", "incoming_unreadable" to "Archivo no legible: la otra app no concedió acceso o ya no está disponible", "incoming_failed" to "No se pudo guardar el archivo entrante", "zip_sources_kept" to "Originales conservados: no se pudo verificar que el ZIP contenga todo", "zip_partial" to "Atención: algunos archivos no eran legibles y no entraron en el ZIP", "extract_too_many_entries" to "Archivo con demasiadas entradas: extracción detenida", "extract_skipped_entries" to "%1\$d entradas omitidas (rutas no seguras o tipos no compatibles)", "residue_restored" to "Restaurados %1\$d archivos de operaciones interrumpidas"),
            "fr" to mapOf("incoming_too_big" to "Fichier trop grand ou espace insuffisant : non enregistré", "archive_conflicts" to "Conflits d'extraction", "archive_conflict_msg" to "Ces fichiers existent déjà et ne seront pas écrasés :", "plugin_unverified" to "Plugin non officiel", "plugin_unverified_msg" to "Ce plugin n'est pas signé avec la clé officielle Krylo. L'ouvrir et lui transmettre le fichier/dossier sélectionné ?", "root_sui_not_running" to "Sui n'est pas actif : vérifiez le module Magisk Sui et redémarrez, puis réessayez.", "root_timeout" to "Le backend privilégié ne répond pas : opération arrêtée", "clone_shared_key_warn" to "Tous les clones Krylo partagent la même clé locale de signature : si vous la perdez en désinstallant Krylo, les clones ne pourront pas être mis à jour avec la même signature.", "incoming_private_blocked" to "Fichier bloqué : il provient des données privées de Krylo Manager et ne sera pas copié", "incoming_unreadable" to "Fichier illisible : l'autre application n'a pas accordé l'accès ou il n'est plus disponible", "incoming_failed" to "Échec de l'enregistrement du fichier entrant", "zip_sources_kept" to "Originaux conservés : impossible de vérifier que le ZIP contient tout", "zip_partial" to "Attention : certains fichiers étaient illisibles et ne sont pas dans le ZIP", "extract_too_many_entries" to "Archive avec trop d'entrées : extraction arrêtée", "extract_skipped_entries" to "%1\$d entrées ignorées (chemins dangereux ou types non pris en charge)", "residue_restored" to "%1\$d fichiers restaurés depuis des opérations interrompues"),
            "de" to mapOf("incoming_too_big" to "Datei zu groß oder nicht genug Speicher: nicht gespeichert", "archive_conflicts" to "Konflikte beim Entpacken", "archive_conflict_msg" to "Diese Dateien existieren bereits und werden nicht überschrieben:", "plugin_unverified" to "Inoffizielles Plugin", "plugin_unverified_msg" to "Dieses Plugin ist nicht mit dem offiziellen Krylo-Schlüssel signiert. Öffnen und ausgewählte Datei/Ordner übergeben?", "root_sui_not_running" to "Sui ist nicht aktiv: Sui-Magisk-Modul prüfen und neu starten, dann erneut versuchen.", "root_timeout" to "Privilegiertes Backend antwortet nicht: Vorgang gestoppt", "clone_shared_key_warn" to "Alle Krylo-Klone teilen denselben lokalen Signaturschlüssel: Geht er durch Deinstallation von Krylo verloren, können Klone nicht mit derselben Signatur aktualisiert werden.", "incoming_private_blocked" to "Datei blockiert: Sie stammt aus privaten Krylo-Manager-Daten und wird nicht kopiert", "incoming_unreadable" to "Datei nicht lesbar: Die andere App hat keinen Zugriff gewährt oder sie ist nicht mehr verfügbar", "incoming_failed" to "Eingehende Datei konnte nicht gespeichert werden", "zip_sources_kept" to "Originale behalten: Es konnte nicht geprüft werden, ob das ZIP alles enthält", "zip_partial" to "Achtung: Einige Dateien waren nicht lesbar und sind nicht im ZIP", "extract_too_many_entries" to "Archiv mit zu vielen Einträgen: Entpacken gestoppt", "extract_skipped_entries" to "%1\$d Einträge übersprungen (unsichere Pfade oder nicht unterstützte Typen)", "residue_restored" to "%1\$d Dateien aus unterbrochenen Vorgängen wiederhergestellt"),
            "pt" to mapOf("incoming_too_big" to "Ficheiro demasiado grande ou espaço insuficiente: não guardado", "archive_conflicts" to "Conflitos de extração", "archive_conflict_msg" to "Estes ficheiros já existem e não serão substituídos:", "plugin_unverified" to "Plugin não oficial", "plugin_unverified_msg" to "Este plugin não está assinado com a chave oficial Krylo. Abrir e passar o ficheiro/pasta selecionado?", "root_sui_not_running" to "O Sui não está ativo: verifica o módulo Magisk Sui e reinicia, depois tenta novamente.", "root_timeout" to "Backend privilegiado sem resposta: operação interrompida", "clone_shared_key_warn" to "Todos os clones Krylo partilham a mesma chave local de assinatura: se a perderes ao desinstalar o Krylo, os clones não poderão ser atualizados com a mesma assinatura.", "incoming_private_blocked" to "Ficheiro bloqueado: vem dos dados privados do Krylo Manager e não será copiado", "incoming_unreadable" to "Ficheiro ilegível: a outra app não concedeu acesso ou já não está disponível", "incoming_failed" to "Não foi possível guardar o ficheiro recebido", "zip_sources_kept" to "Originais mantidos: não foi possível verificar se o ZIP contém tudo", "zip_partial" to "Atenção: alguns ficheiros eram ilegíveis e não entraram no ZIP", "extract_too_many_entries" to "Arquivo com entradas a mais: extração interrompida", "extract_skipped_entries" to "%1\$d entradas ignoradas (caminhos inseguros ou tipos não suportados)", "residue_restored" to "Restaurados %1\$d ficheiros de operações interrompidas")
        )
        private val STRINGS39: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("select_flagged" to "Seleziona segnalati", "deselect_flagged" to "Deseleziona segnalati", "clean_stale_skipped" to "Alcuni file sono cambiati dopo l'analisi e non sono stati spostati: rifai l'analisi", "clean_keeper_warn" to "Attenzione: la selezione include l'originale da conservare o file non segnalati. Se sposti anche l'originale, nel cestino finiscono tutte le copie.", "upd_verify_signature" to "Download bloccato: l'APK scaricato è firmato con un certificato diverso da Krylo Manager installata (canale diverso). File eliminato, niente installazione."),
            "en" to mapOf("select_flagged" to "Select flagged", "deselect_flagged" to "Deselect flagged", "clean_stale_skipped" to "Some files changed after the scan and were not moved: run the scan again", "clean_keeper_warn" to "Warning: the selection includes the original to keep or unflagged files. If you move the original too, every copy ends up in the trash.", "upd_verify_signature" to "Download blocked: the downloaded APK is signed with a different certificate than the installed Krylo Manager (different channel). File deleted, nothing installed."),
            "es" to mapOf("select_flagged" to "Seleccionar marcados", "deselect_flagged" to "Deseleccionar marcados", "clean_stale_skipped" to "Algunos archivos cambiaron después del análisis y no se movieron: repite el análisis", "clean_keeper_warn" to "Atención: la selección incluye el original a conservar o archivos no marcados. Si mueves también el original, todas las copias acaban en la papelera.", "upd_verify_signature" to "Descarga bloqueada: el APK descargado está firmado con un certificado distinto al de Krylo Manager instalada (canal diferente). Archivo eliminado, nada instalado."),
            "fr" to mapOf("select_flagged" to "Sélectionner les signalés", "deselect_flagged" to "Désélectionner les signalés", "clean_stale_skipped" to "Certains fichiers ont changé après l'analyse et n'ont pas été déplacés : relancez l'analyse", "clean_keeper_warn" to "Attention : la sélection inclut l'original à conserver ou des fichiers non signalés. Si vous déplacez aussi l'original, toutes les copies finissent dans la corbeille.", "upd_verify_signature" to "Téléchargement bloqué : l'APK téléchargé est signé avec un certificat différent de Krylo Manager installée (canal différent). Fichier supprimé, rien installé."),
            "de" to mapOf("select_flagged" to "Markierte auswählen", "deselect_flagged" to "Markierte abwählen", "clean_stale_skipped" to "Einige Dateien haben sich nach der Analyse geändert und wurden nicht verschoben: Analyse erneut ausführen", "clean_keeper_warn" to "Achtung: Die Auswahl enthält das zu behaltende Original oder nicht markierte Dateien. Wenn du auch das Original verschiebst, landen alle Kopien im Papierkorb.", "upd_verify_signature" to "Download blockiert: Die heruntergeladene APK ist mit einem anderen Zertifikat signiert als das installierte Krylo Manager (anderer Kanal). Datei gelöscht, nichts installiert."),
            "pt" to mapOf("select_flagged" to "Selecionar sinalizados", "deselect_flagged" to "Desselecionar sinalizados", "clean_stale_skipped" to "Alguns ficheiros mudaram depois da análise e não foram movidos: repete a análise", "clean_keeper_warn" to "Atenção: a seleção inclui o original a conservar ou ficheiros não sinalizados. Se moveres também o original, todas as cópias vão para o lixo.", "upd_verify_signature" to "Download bloqueado: o APK descarregado está assinado com um certificado diferente do Krylo Manager instalado (canal diferente). Ficheiro eliminado, nada instalado.")
        )
        private val STRINGS38: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_catalog_sub" to "Plugin ufficiali su GitHub: il download si apre nel browser, Krylo stable non ha internet", "plugin_not_installed" to "Non installato: tocca per aprire il download GitHub nel browser", "plugin_update_available" to "Aggiornamento disponibile: %1\$s \u2192 %2\$s, tocca per aprire il download GitHub nel browser"),
            "en" to mapOf("plugin_catalog_sub" to "Official plugins on GitHub: download opens in your browser, stable Krylo has no internet permission", "plugin_not_installed" to "Not installed: tap to open the GitHub download in your browser", "plugin_update_available" to "Update available: %1\$s \u2192 %2\$s, tap to open the GitHub download in your browser"),
            "es" to mapOf("plugin_catalog_sub" to "Plugins oficiales en GitHub: la descarga se abre en el navegador, Krylo estable no tiene internet", "plugin_not_installed" to "No instalado: toca para abrir la descarga de GitHub en el navegador", "plugin_update_available" to "Actualización disponible: %1\$s \u2192 %2\$s, toca para abrir la descarga de GitHub en el navegador"),
            "fr" to mapOf("plugin_catalog_sub" to "Plugins officiels sur GitHub : le téléchargement s'ouvre dans le navigateur, Krylo stable n'a pas internet", "plugin_not_installed" to "Non installé : touchez pour ouvrir le téléchargement GitHub dans le navigateur", "plugin_update_available" to "Mise à jour disponible : %1\$s \u2192 %2\$s, touchez pour ouvrir le téléchargement GitHub dans le navigateur"),
            "de" to mapOf("plugin_catalog_sub" to "Offizielle Plugins auf GitHub: Download öffnet im Browser, stabiles Krylo hat kein Internet", "plugin_not_installed" to "Nicht installiert: tippen, um den GitHub-Download im Browser zu öffnen", "plugin_update_available" to "Update verfügbar: %1\$s \u2192 %2\$s, tippen, um den GitHub-Download im Browser zu öffnen"),
            "pt" to mapOf("plugin_catalog_sub" to "Plugins oficiais no GitHub: o download abre no navegador, o Krylo estável não tem internet", "plugin_not_installed" to "Não instalado: toque para abrir o download do GitHub no navegador", "plugin_update_available" to "Atualização disponível: %1\$s \u2192 %2\$s, toque para abrir o download do GitHub no navegador")
        )
        private val STRINGS37: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_nav" to "Plug-in"),
            "en" to mapOf("plugin_nav" to "Plugins"),
            "es" to mapOf("plugin_nav" to "Complementos"),
            "fr" to mapOf("plugin_nav" to "Extensions"),
            "de" to mapOf("plugin_nav" to "Plugins"),
            "pt" to mapOf("plugin_nav" to "Plugins")
        )
        private val STRINGS36: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_official_scanner" to "Scanner documenti", "plugin_official_scanner_sub" to "Fotocamera o immagini in PDF multipagina o JPG, niente OCR"),
            "en" to mapOf("plugin_official_scanner" to "Document scanner", "plugin_official_scanner_sub" to "Camera or images to multi-page PDF or JPG, no OCR"),
            "es" to mapOf("plugin_official_scanner" to "Escáner de documentos", "plugin_official_scanner_sub" to "Cámara o imágenes a PDF de varias páginas o JPG, sin OCR"),
            "fr" to mapOf("plugin_official_scanner" to "Scanner de documents", "plugin_official_scanner_sub" to "Appareil photo ou images en PDF multipage ou JPG, sans OCR"),
            "de" to mapOf("plugin_official_scanner" to "Dokumentenscanner", "plugin_official_scanner_sub" to "Kamera oder Bilder als mehrseitige PDF oder JPG, kein OCR"),
            "pt" to mapOf("plugin_official_scanner" to "Scanner de documentos", "plugin_official_scanner_sub" to "Câmara ou imagens em PDF multipágina ou JPG, sem OCR")
        )
        private val STRINGS35: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_update_available" to "Aggiornamento disponibile: %1\$s \u2192 %2\$s, tocca per aggiornare"),
            "en" to mapOf("plugin_update_available" to "Update available: %1\$s \u2192 %2\$s, tap to update"),
            "es" to mapOf("plugin_update_available" to "Actualización disponible: %1\$s \u2192 %2\$s, toca para actualizar"),
            "fr" to mapOf("plugin_update_available" to "Mise à jour disponible : %1\$s \u2192 %2\$s, touchez pour mettre à jour"),
            "de" to mapOf("plugin_update_available" to "Update verfügbar: %1\$s \u2192 %2\$s, tippen zum Aktualisieren"),
            "pt" to mapOf("plugin_update_available" to "Atualização disponível: %1\$s \u2192 %2\$s, toque para atualizar")
        )
        private val STRINGS34: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_official_backup" to "Backup cartelle", "plugin_official_backup_sub" to "ZIP ricorsivo in Download con verifica, ripristino senza sovrascrivere"),
            "en" to mapOf("plugin_official_backup" to "Folder backup", "plugin_official_backup_sub" to "Recursive ZIP to Download with verification, restore without overwriting"),
            "es" to mapOf("plugin_official_backup" to "Copia de carpetas", "plugin_official_backup_sub" to "ZIP recursivo en Descargas con verificación, restauración sin sobrescribir"),
            "fr" to mapOf("plugin_official_backup" to "Sauvegarde de dossiers", "plugin_official_backup_sub" to "ZIP récursif dans Téléchargements avec vérification, restauration sans écraser"),
            "de" to mapOf("plugin_official_backup" to "Ordner-Backup", "plugin_official_backup_sub" to "Rekursives ZIP in Downloads mit Prüfung, Wiederherstellung ohne Überschreiben"),
            "pt" to mapOf("plugin_official_backup" to "Backup de pastas", "plugin_official_backup_sub" to "ZIP recursivo em Downloads com verificação, restauro sem substituir")
        )
        private val STRINGS33: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_official_audio" to "Estrattore audio", "plugin_official_audio_sub" to "Audio da video: originale senza ricodifica o AAC .m4a"),
            "en" to mapOf("plugin_official_audio" to "Audio extractor", "plugin_official_audio_sub" to "Audio from video: original without re-encoding or AAC .m4a"),
            "es" to mapOf("plugin_official_audio" to "Extractor de audio", "plugin_official_audio_sub" to "Audio de vídeo: original sin recodificar o AAC .m4a"),
            "fr" to mapOf("plugin_official_audio" to "Extracteur audio", "plugin_official_audio_sub" to "Audio depuis vidéo : original sans réencodage ou AAC .m4a"),
            "de" to mapOf("plugin_official_audio" to "Audio-Extraktor", "plugin_official_audio_sub" to "Audio aus Video: Original ohne Neukodierung oder AAC .m4a"),
            "pt" to mapOf("plugin_official_audio" to "Extrator de áudio", "plugin_official_audio_sub" to "Áudio de vídeo: original sem recodificar ou AAC .m4a")
        )
        private val STRINGS32: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_official_rename" to "Rinomina in massa", "plugin_official_rename_sub" to "Trova/sostituisci, prefisso/suffisso, numerazione, anteprima obbligatoria", "upd_apk_deleted" to "APK di aggiornamento eliminato"),
            "en" to mapOf("plugin_official_rename" to "Batch rename", "plugin_official_rename_sub" to "Find/replace, prefix/suffix, numbering, mandatory preview", "upd_apk_deleted" to "Update APK deleted"),
            "es" to mapOf("plugin_official_rename" to "Renombrado en masa", "plugin_official_rename_sub" to "Buscar/reemplazar, prefijo/sufijo, numeración, vista previa obligatoria", "upd_apk_deleted" to "APK de actualización eliminado"),
            "fr" to mapOf("plugin_official_rename" to "Renommage en masse", "plugin_official_rename_sub" to "Rechercher/remplacer, préfixe/suffixe, numérotation, aperçu obligatoire", "upd_apk_deleted" to "APK de mise à jour supprimé"),
            "de" to mapOf("plugin_official_rename" to "Massenumbenennung", "plugin_official_rename_sub" to "Suchen/Ersetzen, Präfix/Suffix, Nummerierung, Pflichtvorschau", "upd_apk_deleted" to "Update-APK gelöscht"),
            "pt" to mapOf("plugin_official_rename" to "Renomear em massa", "plugin_official_rename_sub" to "Procurar/substituir, prefixo/sufixo, numeração, pré-visualização obrigatória", "upd_apk_deleted" to "APK de atualização eliminado")
        )
        private val STRINGS31: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_official_text" to "Editor testo avanzato", "plugin_official_text_sub" to "Testo e codice: cerca/sostituisci, statistiche, a capo, annulla"),
            "en" to mapOf("plugin_official_text" to "Advanced text editor", "plugin_official_text_sub" to "Text and code: find/replace, stats, wrap, undo"),
            "es" to mapOf("plugin_official_text" to "Editor de texto avanzado", "plugin_official_text_sub" to "Texto y código: buscar/reemplazar, estadísticas, ajuste, deshacer"),
            "fr" to mapOf("plugin_official_text" to "Éditeur de texte avancé", "plugin_official_text_sub" to "Texte et code : rechercher/remplacer, statistiques, retour à la ligne, annuler"),
            "de" to mapOf("plugin_official_text" to "Erweiterter Texteditor", "plugin_official_text_sub" to "Text und Code: Suchen/Ersetzen, Statistik, Umbruch, Rückgängig"),
            "pt" to mapOf("plugin_official_text" to "Editor de texto avançado", "plugin_official_text_sub" to "Texto e código: procurar/substituir, estatísticas, quebra de linha, anular")
        )
        private val STRINGS30: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("plugin_catalog" to "Catalogo plugin ufficiali", "plugin_catalog_sub" to "Plugin scaricabili da GitHub, verificati SHA-256", "plugin_official_image" to "Convertitore immagini", "plugin_official_image_sub" to "Converti, ridimensiona e comprimi JPEG/PNG/WebP", "plugin_installed_open" to "Installato: tocca per aprire", "plugin_not_installed" to "Non installato: tocca per scaricare da GitHub", "plugin_downloading" to "Download plugin in corso\u2026", "plugin_download_fail" to "Download plugin non riuscito. Controlla la connessione e riprova.", "plugin_verify_fail" to "Plugin scaricato non valido (verifica fallita): non lo installo."),
            "en" to mapOf("plugin_catalog" to "Official plugin catalog", "plugin_catalog_sub" to "Downloadable plugins from GitHub, SHA-256 verified", "plugin_official_image" to "Image converter", "plugin_official_image_sub" to "Convert, resize and compress JPEG/PNG/WebP", "plugin_installed_open" to "Installed: tap to open", "plugin_not_installed" to "Not installed: tap to download from GitHub", "plugin_downloading" to "Downloading plugin\u2026", "plugin_download_fail" to "Plugin download failed. Check your connection and try again.", "plugin_verify_fail" to "Downloaded plugin is not valid (verification failed): not installing it."),
            "es" to mapOf("plugin_catalog" to "Catálogo oficial de plugins", "plugin_catalog_sub" to "Plugins descargables de GitHub, verificados SHA-256", "plugin_official_image" to "Convertidor de imágenes", "plugin_official_image_sub" to "Convierte, redimensiona y comprime JPEG/PNG/WebP", "plugin_installed_open" to "Instalado: toca para abrir", "plugin_not_installed" to "No instalado: toca para descargar de GitHub", "plugin_downloading" to "Descargando plugin\u2026", "plugin_download_fail" to "Descarga del plugin fallida. Comprueba la conexión y reintenta.", "plugin_verify_fail" to "El plugin descargado no es válido (verificación fallida): no lo instalo."),
            "fr" to mapOf("plugin_catalog" to "Catalogue officiel de plugins", "plugin_catalog_sub" to "Plugins téléchargeables depuis GitHub, vérifiés SHA-256", "plugin_official_image" to "Convertisseur d'images", "plugin_official_image_sub" to "Convertir, redimensionner et compresser JPEG/PNG/WebP", "plugin_installed_open" to "Installé : touchez pour ouvrir", "plugin_not_installed" to "Non installé : touchez pour télécharger depuis GitHub", "plugin_downloading" to "Téléchargement du plugin\u2026", "plugin_download_fail" to "Échec du téléchargement du plugin. Vérifiez la connexion et réessayez.", "plugin_verify_fail" to "Plugin téléchargé invalide (vérification échouée) : je ne l'installe pas."),
            "de" to mapOf("plugin_catalog" to "Offizieller Plugin-Katalog", "plugin_catalog_sub" to "Plugins von GitHub herunterladen, SHA-256 geprüft", "plugin_official_image" to "Bildkonverter", "plugin_official_image_sub" to "JPEG/PNG/WebP konvertieren, skalieren und komprimieren", "plugin_installed_open" to "Installiert: tippen zum Öffnen", "plugin_not_installed" to "Nicht installiert: tippen zum Herunterladen von GitHub", "plugin_downloading" to "Plugin wird heruntergeladen\u2026", "plugin_download_fail" to "Plugin-Download fehlgeschlagen. Verbindung prüfen und erneut versuchen.", "plugin_verify_fail" to "Heruntergeladenes Plugin ungültig (Prüfung fehlgeschlagen): wird nicht installiert."),
            "pt" to mapOf("plugin_catalog" to "Catálogo oficial de plugins", "plugin_catalog_sub" to "Plugins descarregáveis do GitHub, verificados SHA-256", "plugin_official_image" to "Conversor de imagens", "plugin_official_image_sub" to "Converter, redimensionar e comprimir JPEG/PNG/WebP", "plugin_installed_open" to "Instalado: toque para abrir", "plugin_not_installed" to "Não instalado: toque para descarregar do GitHub", "plugin_downloading" to "A descarregar plugin\u2026", "plugin_download_fail" to "Falha ao descarregar o plugin. Verifique a ligação e tente de novo.", "plugin_verify_fail" to "Plugin descarregado inválido (verificação falhou): não o instalo.")
        )
        private val STRINGS29: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("root_access_type" to "Tipo di accesso privilegiato", "root_access_type_sub" to "SU per root vero, Shizuku senza root pieno, Sui per root via Magisk", "root_status" to "Stato accesso", "root_status_active" to "✓ Accesso attivo", "root_status_denied" to "Accesso non concesso a Krylo Manager", "root_status_none" to "Nessun accesso privilegiato su questo telefono", "root_check_sub" to "Tocca per verificare il backend scelto", "root_ops_t" to "Operazioni file privilegiate", "root_ops_sub" to "Usa il backend scelto anche in Android/data e Android/obb", "root_active_msg" to "✓ Accesso privilegiato attivo", "root_denied_msg" to "Accesso non concesso. Approva la richiesta nel backend scelto (KernelSU/Magisk/APatch, Shizuku o Sui) e riprova.", "root_none_msg" to "Nessun accesso privilegiato su questo telefono: normale senza root o Shizuku. Krylo Manager funziona comunque sulla memoria interna.", "root_unavailable" to "Accesso privilegiato non disponibile su questo telefono.", "root_enable_first" to "Attiva prima le operazioni privilegiate qui sopra"),
            "en" to mapOf("root_access_type" to "Privileged access type", "root_access_type_sub" to "SU for true root, Shizuku without full root, Sui for root via Magisk", "root_status" to "Access status", "root_status_active" to "✓ Access active", "root_status_denied" to "Access not granted to Krylo Manager", "root_status_none" to "No privileged access on this phone", "root_check_sub" to "Tap to check the chosen backend", "root_ops_t" to "Privileged file operations", "root_ops_sub" to "Use the chosen backend in Android/data and Android/obb too", "root_active_msg" to "✓ Privileged access active", "root_denied_msg" to "Access not granted. Approve the request in the chosen backend (KernelSU/Magisk/APatch, Shizuku or Sui) and try again.", "root_none_msg" to "No privileged access on this phone: normal without root or Shizuku. Krylo Manager still works on internal storage.", "root_unavailable" to "Privileged access not available on this phone.", "root_enable_first" to "Enable privileged operations above first"),
            "es" to mapOf("root_access_type" to "Tipo de acceso privilegiado", "root_access_type_sub" to "SU para root real, Shizuku sin root completo, Sui para root vía Magisk", "root_status" to "Estado de acceso", "root_status_active" to "✓ Acceso activo", "root_status_denied" to "Acceso no concedido a Krylo Manager", "root_status_none" to "Sin acceso privilegiado en este teléfono", "root_check_sub" to "Toca para comprobar el backend elegido", "root_ops_t" to "Operaciones de archivos privilegiadas", "root_ops_sub" to "Usa el backend elegido también en Android/data y Android/obb", "root_active_msg" to "✓ Acceso privilegiado activo", "root_denied_msg" to "Acceso no concedido. Aprueba la solicitud en el backend elegido (KernelSU/Magisk/APatch, Shizuku o Sui) y reintenta.", "root_none_msg" to "Sin acceso privilegiado en este teléfono: normal sin root ni Shizuku. Krylo Manager funciona igual en el almacenamiento interno.", "root_unavailable" to "Acceso privilegiado no disponible en este teléfono.", "root_enable_first" to "Activa primero las operaciones privilegiadas arriba"),
            "fr" to mapOf("root_access_type" to "Type d'accès privilégié", "root_access_type_sub" to "SU pour le vrai root, Shizuku sans root complet, Sui pour root via Magisk", "root_status" to "État d'accès", "root_status_active" to "✓ Accès actif", "root_status_denied" to "Accès non accordé à Krylo Manager", "root_status_none" to "Aucun accès privilégié sur ce téléphone", "root_check_sub" to "Touchez pour vérifier le backend choisi", "root_ops_t" to "Opérations fichiers privilégiées", "root_ops_sub" to "Utiliser le backend choisi aussi dans Android/data et Android/obb", "root_active_msg" to "✓ Accès privilégié actif", "root_denied_msg" to "Accès non accordé. Approuvez la demande dans le backend choisi (KernelSU/Magisk/APatch, Shizuku ou Sui) et réessayez.", "root_none_msg" to "Aucun accès privilégié sur ce téléphone : normal sans root ni Shizuku. Krylo Manager fonctionne quand même sur le stockage interne.", "root_unavailable" to "Accès privilégié non disponible sur ce téléphone.", "root_enable_first" to "Activez d'abord les opérations privilégiées ci-dessus"),
            "de" to mapOf("root_access_type" to "Art des privilegierten Zugriffs", "root_access_type_sub" to "SU für echtes Root, Shizuku ohne volles Root, Sui für Root per Magisk", "root_status" to "Zugriffsstatus", "root_status_active" to "✓ Zugriff aktiv", "root_status_denied" to "Zugriff Krylo Manager nicht gewährt", "root_status_none" to "Kein privilegierter Zugriff auf diesem Telefon", "root_check_sub" to "Tippen, um das gewählte Backend zu prüfen", "root_ops_t" to "Privilegierte Dateioperationen", "root_ops_sub" to "Gewähltes Backend auch in Android/data und Android/obb nutzen", "root_active_msg" to "✓ Privilegierter Zugriff aktiv", "root_denied_msg" to "Zugriff nicht gewährt. Anfrage im gewählten Backend (KernelSU/Magisk/APatch, Shizuku oder Sui) genehmigen und erneut versuchen.", "root_none_msg" to "Kein privilegierter Zugriff auf diesem Telefon: normal ohne Root oder Shizuku. Krylo Manager funktioniert trotzdem im internen Speicher.", "root_unavailable" to "Privilegierter Zugriff auf diesem Telefon nicht verfügbar.", "root_enable_first" to "Zuerst privilegierte Operationen oben aktivieren"),
            "pt" to mapOf("root_access_type" to "Tipo de acesso privilegiado", "root_access_type_sub" to "SU para root real, Shizuku sem root completo, Sui para root via Magisk", "root_status" to "Estado de acesso", "root_status_active" to "✓ Acesso ativo", "root_status_denied" to "Acesso não concedido ao Krylo Manager", "root_status_none" to "Sem acesso privilegiado neste telefone", "root_check_sub" to "Toque para verificar o backend escolhido", "root_ops_t" to "Operações de ficheiros privilegiadas", "root_ops_sub" to "Usar o backend escolhido também em Android/data e Android/obb", "root_active_msg" to "✓ Acesso privilegiado ativo", "root_denied_msg" to "Acesso não concedido. Aprove o pedido no backend escolhido (KernelSU/Magisk/APatch, Shizuku ou Sui) e tente de novo.", "root_none_msg" to "Sem acesso privilegiado neste telefone: normal sem root nem Shizuku. O Krylo Manager funciona na mesma no armazenamento interno.", "root_unavailable" to "Acesso privilegiado não disponível neste telefone.", "root_enable_first" to "Ative primeiro as operações privilegiadas acima")
        )
        private val STRINGS28: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "root_su" to "SU (KernelSU/Magisk/APatch)",
                "root_shizuku" to "Shizuku (ADB, senza root pieno)",
                "root_sui" to "Sui (modulo Magisk, root)",
                "root_ops_sub" to "Esegui le operazioni sui file con il backend scelto sopra",
                "shizuku_not_running" to "Shizuku non è in esecuzione. Avvialo dall'app Shizuku (via ADB o root), poi riprova.",
                "shizuku_granted" to "✓ Shizuku attivo e concesso a Krylo Manager",
                "shizuku_denied" to "Shizuku non concesso a Krylo Manager",
                "shizuku_limits" to "Limiti onesti: Shizuku via ADB gira come utente shell (uid 2000), non root pieno: vede Android/data e molte zone protette, ma non /data delle altre app né può fare tutto ciò che fa SU. Sui (modulo Magisk) invece gira come root (uid 0) tramite la stessa API Shizuku. Dhizuku non è integrato.",
                "root_backend_active" to "✓ Backend privilegiato attivo"),
            "en" to mapOf(
                "root_su" to "SU (KernelSU/Magisk/APatch)",
                "root_shizuku" to "Shizuku (ADB, no full root)",
                "root_sui" to "Sui (Magisk module, root)",
                "root_ops_sub" to "Run file operations with the backend chosen above",
                "shizuku_not_running" to "Shizuku is not running. Start it from the Shizuku app (via ADB or root), then try again.",
                "shizuku_granted" to "✓ Shizuku active and granted to Krylo Manager",
                "shizuku_denied" to "Shizuku not granted to Krylo Manager",
                "shizuku_limits" to "Honest limits: Shizuku via ADB runs as shell user (uid 2000), not full root: it sees Android/data and many protected areas, but not other apps' /data and cannot do everything SU does. Sui (Magisk module) runs as root (uid 0) through the same Shizuku API. Dhizuku is not integrated.",
                "root_backend_active" to "✓ Privileged backend active"),
            "es" to mapOf(
                "root_su" to "SU (KernelSU/Magisk/APatch)",
                "root_shizuku" to "Shizuku (ADB, sin root completo)",
                "root_sui" to "Sui (módulo Magisk, root)",
                "root_ops_sub" to "Ejecuta operaciones con el backend elegido arriba",
                "shizuku_not_running" to "Shizuku no está en ejecución. Inícialo desde la app Shizuku (por ADB o root) y reintenta.",
                "shizuku_granted" to "✓ Shizuku activo y concedido a Krylo Manager",
                "shizuku_denied" to "Shizuku no concedido a Krylo Manager",
                "shizuku_limits" to "Límites honestos: Shizuku por ADB corre como shell (uid 2000), no root completo: ve Android/data y muchas zonas protegidas, pero no el /data de otras apps ni todo lo que hace SU. Sui (módulo Magisk) corre como root (uid 0) con la misma API Shizuku. Dhizuku no está integrado.",
                "root_backend_active" to "✓ Backend privilegiado activo"),
            "fr" to mapOf(
                "root_su" to "SU (KernelSU/Magisk/APatch)",
                "root_shizuku" to "Shizuku (ADB, sans root complet)",
                "root_sui" to "Sui (module Magisk, root)",
                "root_ops_sub" to "Exécuter les opérations avec le backend choisi ci-dessus",
                "shizuku_not_running" to "Shizuku n'est pas en cours d'exécution. Démarrez-le depuis l'app Shizuku (ADB ou root), puis réessayez.",
                "shizuku_granted" to "✓ Shizuku actif et accordé à Krylo Manager",
                "shizuku_denied" to "Shizuku non accordé à Krylo Manager",
                "shizuku_limits" to "Limites honnêtes : Shizuku via ADB tourne en shell (uid 2000), pas en root complet : il voit Android/data et beaucoup de zones protégées, mais pas le /data des autres apps ni tout ce que fait SU. Sui (module Magisk) tourne en root (uid 0) via la même API Shizuku. Dhizuku n'est pas intégré.",
                "root_backend_active" to "✓ Backend privilégié actif"),
            "de" to mapOf(
                "root_su" to "SU (KernelSU/Magisk/APatch)",
                "root_shizuku" to "Shizuku (ADB, kein volles Root)",
                "root_sui" to "Sui (Magisk-Modul, Root)",
                "root_ops_sub" to "Operationen mit dem oben gewählten Backend ausführen",
                "shizuku_not_running" to "Shizuku läuft nicht. Starte es in der Shizuku-App (per ADB oder Root) und versuche es erneut.",
                "shizuku_granted" to "✓ Shizuku aktiv und Krylo Manager gewährt",
                "shizuku_denied" to "Shizuku Krylo Manager nicht gewährt",
                "shizuku_limits" to "Ehrliche Grenzen: Shizuku per ADB läuft als Shell (uid 2000), kein volles Root: sieht Android/data und viele geschützte Bereiche, aber nicht /data anderer Apps und nicht alles wie SU. Sui (Magisk-Modul) läuft als Root (uid 0) über dieselbe Shizuku-API. Dhizuku ist nicht integriert.",
                "root_backend_active" to "✓ Privilegiertes Backend aktiv"),
            "pt" to mapOf(
                "root_su" to "SU (KernelSU/Magisk/APatch)",
                "root_shizuku" to "Shizuku (ADB, sem root completo)",
                "root_sui" to "Sui (módulo Magisk, root)",
                "root_ops_sub" to "Executar operações com o backend escolhido acima",
                "shizuku_not_running" to "O Shizuku não está em execução. Inicie-o na app Shizuku (por ADB ou root) e tente de novo.",
                "shizuku_granted" to "✓ Shizuku ativo e concedido ao Krylo Manager",
                "shizuku_denied" to "Shizuku não concedido ao Krylo Manager",
                "shizuku_limits" to "Limites honestos: o Shizuku por ADB corre como shell (uid 2000), não root completo: vê Android/data e muitas zonas protegidas, mas não o /data de outras apps nem tudo o que o SU faz. O Sui (módulo Magisk) corre como root (uid 0) pela mesma API Shizuku. O Dhizuku não está integrado.",
                "root_backend_active" to "✓ Backend privilegiado ativo")
        )
        private val STRINGS27: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "install_preparing" to "Preparazione installazione…",
                "install_confirm_system" to "Conferma l'installazione nella finestra di sistema",
                "install_started" to "Installazione avviata",
                "parts_word" to "parti",
                "apks_no_apk" to "Nessun APK dentro il file APKS",
                "apks_install_failed" to "Installazione APKS fallita",
                "invalid_apk" to "APK non valido",
                "empty_file_word" to "file vuoto",
                "big_threshold_title" to "Soglia file grandi (MB)",
                "old_downloads_title" to "Giorni prima di segnalare un download",
                "hidden_tap_hide" to "Tocca per nasconderli",
                "hidden_tap_show" to "Tocca per mostrarli",
                "language_title" to "Lingua / Language",
                "system_word" to "Sistema",
                "plugin_section" to "Plugin",
                "bug_language" to "Lingua",
                "bug_theme" to "Tema",
                "bug_describe" to "Descrivi il problema:",
                "bug_subject" to "Krylo Manager - bug report",
                "support_subject" to "Krylo Manager - supporto"),
            "en" to mapOf(
                "install_preparing" to "Preparing installation…",
                "install_confirm_system" to "Confirm the installation in the system window",
                "install_started" to "Installation started",
                "parts_word" to "parts",
                "apks_no_apk" to "No APK inside the APKS file",
                "apks_install_failed" to "APKS installation failed",
                "invalid_apk" to "Invalid APK",
                "empty_file_word" to "empty file",
                "big_threshold_title" to "Large file threshold (MB)",
                "old_downloads_title" to "Days before flagging a download",
                "hidden_tap_hide" to "Tap to hide them",
                "hidden_tap_show" to "Tap to show them",
                "language_title" to "Language / Lingua",
                "system_word" to "System",
                "plugin_section" to "Plugins",
                "bug_language" to "Language",
                "bug_theme" to "Theme",
                "bug_describe" to "Describe the problem:",
                "bug_subject" to "Krylo Manager - bug report",
                "support_subject" to "Krylo Manager - support"),
            "es" to mapOf(
                "install_preparing" to "Preparando instalación…",
                "install_confirm_system" to "Confirma la instalación en la ventana del sistema",
                "install_started" to "Instalación iniciada",
                "parts_word" to "partes",
                "apks_no_apk" to "Ningún APK dentro del archivo APKS",
                "apks_install_failed" to "Instalación APKS fallida",
                "invalid_apk" to "APK no válido",
                "empty_file_word" to "archivo vacío",
                "big_threshold_title" to "Umbral de archivos grandes (MB)",
                "old_downloads_title" to "Días antes de señalar una descarga",
                "hidden_tap_hide" to "Toca para ocultarlos",
                "hidden_tap_show" to "Toca para mostrarlos",
                "language_title" to "Idioma / Language",
                "system_word" to "Sistema",
                "plugin_section" to "Complementos",
                "bug_language" to "Idioma",
                "bug_theme" to "Tema",
                "bug_describe" to "Describe el problema:",
                "bug_subject" to "Krylo Manager - informe de error",
                "support_subject" to "Krylo Manager - soporte"),
            "fr" to mapOf(
                "install_preparing" to "Préparation de l'installation…",
                "install_confirm_system" to "Confirmez l'installation dans la fenêtre du système",
                "install_started" to "Installation démarrée",
                "parts_word" to "parties",
                "apks_no_apk" to "Aucun APK dans le fichier APKS",
                "apks_install_failed" to "Échec de l'installation APKS",
                "invalid_apk" to "APK invalide",
                "empty_file_word" to "fichier vide",
                "big_threshold_title" to "Seuil des gros fichiers (Mo)",
                "old_downloads_title" to "Jours avant de signaler un téléchargement",
                "hidden_tap_hide" to "Touchez pour les masquer",
                "hidden_tap_show" to "Touchez pour les afficher",
                "language_title" to "Langue / Language",
                "system_word" to "Système",
                "plugin_section" to "Extensions",
                "bug_language" to "Langue",
                "bug_theme" to "Thème",
                "bug_describe" to "Décrivez le problème :",
                "bug_subject" to "Krylo Manager - rapport de bug",
                "support_subject" to "Krylo Manager - assistance"),
            "de" to mapOf(
                "install_preparing" to "Installation wird vorbereitet…",
                "install_confirm_system" to "Installation im Systemfenster bestätigen",
                "install_started" to "Installation gestartet",
                "parts_word" to "Teile",
                "apks_no_apk" to "Keine APK in der APKS-Datei",
                "apks_install_failed" to "APKS-Installation fehlgeschlagen",
                "invalid_apk" to "Ungültige APK",
                "empty_file_word" to "leere Datei",
                "big_threshold_title" to "Schwelle für große Dateien (MB)",
                "old_downloads_title" to "Tage, bevor ein Download markiert wird",
                "hidden_tap_hide" to "Tippen zum Ausblenden",
                "hidden_tap_show" to "Tippen zum Anzeigen",
                "language_title" to "Sprache / Language",
                "system_word" to "System",
                "plugin_section" to "Plugins",
                "bug_language" to "Sprache",
                "bug_theme" to "Design",
                "bug_describe" to "Beschreibe das Problem:",
                "bug_subject" to "Krylo Manager - Fehlerbericht",
                "support_subject" to "Krylo Manager - Support"),
            "pt" to mapOf(
                "install_preparing" to "A preparar instalação…",
                "install_confirm_system" to "Confirme a instalação na janela do sistema",
                "install_started" to "Instalação iniciada",
                "parts_word" to "partes",
                "apks_no_apk" to "Nenhum APK dentro do ficheiro APKS",
                "apks_install_failed" to "Instalação APKS falhou",
                "invalid_apk" to "APK inválido",
                "empty_file_word" to "ficheiro vazio",
                "big_threshold_title" to "Limite de ficheiros grandes (MB)",
                "old_downloads_title" to "Dias antes de assinalar um download",
                "hidden_tap_hide" to "Toque para os ocultar",
                "hidden_tap_show" to "Toque para os mostrar",
                "language_title" to "Idioma / Language",
                "system_word" to "Sistema",
                "plugin_section" to "Plugins",
                "bug_language" to "Idioma",
                "bug_theme" to "Tema",
                "bug_describe" to "Descreva o problema:",
                "bug_subject" to "Krylo Manager - relatório de erro",
                "support_subject" to "Krylo Manager - suporte")
        )
        // 1.6.3 canary interna: donazioni volontarie via Revolut.
        // Il link si apre fuori dall'app (browser/app Revolut):
        // nessun pagamento dentro Krylo Manager, nessun IBAN.
        private val STRINGS26: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "donate_sub" to "Sostieni Krylo Manager con una donazione libera su Revolut",
                "donate_msg" to "Krylo Manager è gratuito e senza pubblicità. Se ti è utile, puoi sostenere lo sviluppo con una donazione libera su Revolut.\n\nIl link si apre fuori dall'app, nel browser o nell'app Revolut: nessun pagamento avviene dentro Krylo Manager.\n\nhttps://revolut.me/stefanyh5g",
                "donate_open" to "Apri Revolut"),
            "en" to mapOf(
                "donate_sub" to "Support Krylo Manager with a voluntary donation on Revolut",
                "donate_msg" to "Krylo Manager is free and ad-free. If it helps you, you can support development with a voluntary donation on Revolut.\n\nThe link opens outside the app, in your browser or the Revolut app: no payment happens inside Krylo Manager.\n\nhttps://revolut.me/stefanyh5g",
                "donate_open" to "Open Revolut"),
            "es" to mapOf(
                "donate_sub" to "Apoya Krylo Manager con una donación libre en Revolut",
                "donate_msg" to "Krylo Manager es gratuito y sin publicidad. Si te resulta útil, puedes apoyar el desarrollo con una donación libre en Revolut.\n\nEl enlace se abre fuera de la app, en el navegador o en la app Revolut: ningún pago ocurre dentro de Krylo Manager.\n\nhttps://revolut.me/stefanyh5g",
                "donate_open" to "Abrir Revolut"),
            "fr" to mapOf(
                "donate_sub" to "Soutenez Krylo Manager avec un don libre sur Revolut",
                "donate_msg" to "Krylo Manager est gratuit et sans publicité. S'il vous est utile, vous pouvez soutenir le développement avec un don libre sur Revolut.\n\nLe lien s'ouvre hors de l'app, dans le navigateur ou l'app Revolut : aucun paiement n'a lieu dans Krylo Manager.\n\nhttps://revolut.me/stefanyh5g",
                "donate_open" to "Ouvrir Revolut"),
            "de" to mapOf(
                "donate_sub" to "Krylo Manager mit einer freiwilligen Spende über Revolut unterstützen",
                "donate_msg" to "Krylo Manager ist kostenlos und werbefrei. Wenn er dir hilft, kannst du die Entwicklung mit einer freiwilligen Spende über Revolut unterstützen.\n\nDer Link öffnet sich außerhalb der App, im Browser oder in der Revolut-App: In Krylo Manager findet keine Zahlung statt.\n\nhttps://revolut.me/stefanyh5g",
                "donate_open" to "Revolut öffnen"),
            "pt" to mapOf(
                "donate_sub" to "Apoie o Krylo Manager com um donativo livre no Revolut",
                "donate_msg" to "O Krylo Manager é gratuito e sem publicidade. Se lhe for útil, pode apoiar o desenvolvimento com um donativo livre no Revolut.\n\nO link abre fora da app, no navegador ou na app Revolut: nenhum pagamento acontece dentro do Krylo Manager.\n\nhttps://revolut.me/stefanyh5g",
                "donate_open" to "Abrir Revolut")
        )
        private val STRINGS25: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "upd_channel" to "stable",
                "sec_sub" to "Nessun permesso internet, niente tracciamento",
                "sec_msg" to "Questa versione stable non ha il permesso internet: nessun file inviato, nessun tracciamento, nessuna pubblicità. Gli aggiornamenti arrivano da Orion Store o dalla pagina GitHub ufficiale.\n\nNon è un client email e non può filtrare lo spam della tua casella: quello lo fa il provider email (Gmail ecc.).\n\nProtezioni attive:\n- Link e QR: prima di aprire mostra destinazione vera e avvisa su http, indirizzi IP, nomi camuffati e azioni email/SMS/telefono.\n- File in arrivo da altre app: nomi ripuliti, mai scritture fuori da Download/cache.\n- Archivi: estrazione bloccata fuori dalla cartella scelta e limite anti zip-bomb sullo spazio libero.\n- Dati privati (chiave clone, firma, impostazioni) esclusi da backup e condivisione.\n- APK: installazione solo con conferma/selettore di sistema; controlla sempre la provenienza.",
                "perm_msg" to "Per leggere e gestire i file serve l'accesso alla memoria. I file restano sul telefono: questa versione stable non ha il permesso internet.",
                "about_desc" to "File manager e pulizia onesta. Nessuna pubblicita, nessun tracciamento, nessun permesso internet."),
            "en" to mapOf(
                "upd_channel" to "stable",
                "sec_sub" to "No internet permission, no tracking",
                "sec_msg" to "This stable version has no internet permission: no files sent, no tracking, no ads. Updates come from Orion Store or the official GitHub page.\n\nIt is not an email client and cannot filter your mailbox spam: your email provider does that.\n\nActive protections:\n- Links & QR: shows the real destination first and warns about http, IP addresses, disguised names and email/SMS/phone actions.\n- Files from other apps: names sanitized, never writes outside Download/cache.\n- Archives: extraction blocked outside the chosen folder, anti zip-bomb free-space limit.\n- Private data (clone key, signature, settings) excluded from backup and sharing.\n- APKs: install only with system confirmation/chooser; always check the source.",
                "perm_msg" to "File access is needed to read and manage files. Files stay on the phone: this stable version has no internet permission.",
                "about_desc" to "File manager and honest cleaning. No ads, no tracking, no internet permission."),
            "es" to mapOf(
                "upd_channel" to "estable",
                "sec_sub" to "Sin permiso de internet, sin rastreo",
                "sec_msg" to "Esta versión estable no tiene permiso de internet: sin envío de archivos, sin rastreo, sin publicidad. Las actualizaciones llegan desde Orion Store o la página oficial de GitHub.\n\nNo es un cliente de correo y no puede filtrar el spam de tu buzón: eso lo hace tu proveedor.\n\nProtecciones: destino real antes de abrir enlaces/QR con avisos, nombres entrantes saneados, extracción limitada anti zip-bomb, datos privados fuera de copias y compartidos, APK solo con confirmación/selector del sistema.",
                "perm_msg" to "Se necesita acceso al almacenamiento para leer y gestionar archivos. Los archivos quedan en el telefono: esta versión estable no tiene permiso de internet.",
                "about_desc" to "Gestor de archivos y limpieza honesta. Sin publicidad, sin rastreo, sin permiso de internet."),
            "fr" to mapOf(
                "upd_channel" to "stable",
                "sec_sub" to "Aucune autorisation internet, aucun pistage",
                "sec_msg" to "Cette version stable n'a pas l'autorisation internet : aucun fichier envoyé, aucun pistage, aucune publicité. Les mises à jour viennent d'Orion Store ou de la page GitHub officielle.\n\nCe n'est pas un client e-mail et il ne peut pas filtrer le spam de votre boîte : c'est le rôle du fournisseur.\n\nProtections : destination réelle avant l'ouverture des liens/QR avec avertissements, noms entrants nettoyés, extraction limitée anti zip-bomb, données privées hors sauvegardes et partages, APK uniquement avec confirmation/sélecteur du systeme.",
                "perm_msg" to "L'accès au stockage est nécessaire pour lire et gérer les fichiers. Les fichiers restent sur le téléphone : cette version stable n'a pas l'autorisation internet.",
                "about_desc" to "Gestionnaire de fichiers et nettoyage honnête. Aucune pub, aucun pistage, aucune autorisation internet."),
            "de" to mapOf(
                "upd_channel" to "Stable",
                "sec_sub" to "Keine Internetberechtigung, kein Tracking",
                "sec_msg" to "Diese Stable-Version hat keine Internetberechtigung: kein Dateiversand, kein Tracking, keine Werbung. Updates kommen aus dem Orion Store oder von der offiziellen GitHub-Seite.\n\nEs ist kein E-Mail-Programm und kann Spam im Postfach nicht filtern: das macht der Anbieter.\n\nSchutz: echtes Ziel vor Link/QR mit Warnungen, bereinigte Dateinamen, begrenztes Entpacken gegen Zip-Bomben, private Daten aus Backup/Teilen ausgeschlossen, APK nur mit Systembestätigung/-auswahl.",
                "perm_msg" to "Für Dateien ist Speicherzugriff nötig. Dateien bleiben auf dem Handy: diese Stable-Version hat keine Internetberechtigung.",
                "about_desc" to "Dateimanager und ehrliche Reinigung. Keine Werbung, kein Tracking, keine Internetberechtigung."),
            "pt" to mapOf(
                "upd_channel" to "estável",
                "sec_sub" to "Sem permissão de internet, sem rastreio",
                "sec_msg" to "Esta versão estável não tem permissão de internet: sem envio de ficheiros, sem rastreio, sem publicidade. As atualizações chegam da Orion Store ou da página oficial do GitHub.\n\nNão é um cliente de email e não pode filtrar o spam da caixa: isso faz o fornecedor.\n\nProteções: destino real antes de abrir links/QR com avisos, nomes recebidos limpos, extração limitada anti zip-bomb, dados privados fora de cópias e partilhas, APK só com confirmação/seletor do sistema.",
                "perm_msg" to "É necessário acesso ao armazenamento para ler e gerir ficheiros. Os ficheiros ficam no telemovel: esta versão estável não tem permissão de internet.",
                "about_desc" to "Gestor de ficheiros e limpeza honesta. Sem publicidade, sem rastreio, sem permissão de internet.")
        )




        // 1.5.9 canary interna: lettore video interno per le anteprime.
        private val STRINGS24: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("video_player" to "Lettore video", "fullscreen" to "Schermo intero",
                "exit_fullscreen" to "Esci da schermo intero", "replay" to "Rivedi",
                "video_unsupported" to "Questo video non si riproduce in Krylo Manager: il contenitore è riconosciuto, ma il codec interno non è supportato dal telefono (tipico di alcuni AVI/WMV/FLV o audio particolari). Prova con un'altra app:",
                "video_loading" to "Caricamento video…"),
            "en" to mapOf("video_player" to "Video player", "fullscreen" to "Full screen",
                "exit_fullscreen" to "Exit full screen", "replay" to "Replay",
                "video_unsupported" to "This video does not play in Krylo Manager: the container is recognized, but the codec inside is not supported by the phone (typical of some AVI/WMV/FLV or unusual audio). Try another app:",
                "video_loading" to "Loading video…"),
            "es" to mapOf("video_player" to "Reproductor de vídeo", "fullscreen" to "Pantalla completa",
                "exit_fullscreen" to "Salir de pantalla completa", "replay" to "Repetir",
                "video_unsupported" to "Este vídeo no se reproduce en Krylo Manager: el contenedor se reconoce, pero el códec interno no es compatible con el teléfono (típico de algunos AVI/WMV/FLV o audios especiales). Prueba con otra app:",
                "video_loading" to "Cargando vídeo…"),
            "fr" to mapOf("video_player" to "Lecteur vidéo", "fullscreen" to "Plein écran",
                "exit_fullscreen" to "Quitter le plein écran", "replay" to "Revoir",
                "video_unsupported" to "Cette vidéo ne se lit pas dans Krylo Manager : le conteneur est reconnu, mais le codec interne n'est pas pris en charge par le téléphone (typique de certains AVI/WMV/FLV ou audios particuliers). Essayez une autre app :",
                "video_loading" to "Chargement de la vidéo…"),
            "de" to mapOf("video_player" to "Videoplayer", "fullscreen" to "Vollbild",
                "exit_fullscreen" to "Vollbild beenden", "replay" to "Erneut ansehen",
                "video_unsupported" to "Dieses Video spielt in Krylo Manager nicht: Der Container wird erkannt, aber der Codec darin wird vom Telefon nicht unterstützt (typisch bei manchen AVI/WMV/FLV oder besonderem Audio). Versuche eine andere App:",
                "video_loading" to "Video wird geladen…"),
            "pt" to mapOf("video_player" to "Leitor de vídeo", "fullscreen" to "Ecrã inteiro",
                "exit_fullscreen" to "Sair do ecrã inteiro", "replay" to "Rever",
                "video_unsupported" to "Este vídeo não reproduz no Krylo Manager: o contentor é reconhecido, mas o codec interno não é suportado pelo telemóvel (típico de alguns AVI/WMV/FLV ou áudios especiais). Experimente outra app:",
                "video_loading" to "A carregar vídeo…")
        )
        // 1.4.6 canary interna: update checker GitHub (permesso INTERNET
        // solo per questo, toggle in Impostazioni). Sovrascrive i testi
        // "nessun permesso internet" delle versioni precedenti: in questa
        // canary sarebbero falsi.
        private val STRINGS23: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "sec_sub" to "Internet per aggiornamenti GitHub (disattivabili) e plugin ufficiali su tocco, niente tracciamento",
                "sec_msg" to "In questa beta Krylo Manager ha il permesso internet per il controllo aggiornamenti e, solo se tocchi un plugin ufficiale nel catalogo, per scaricarlo da GitHub: con il toggle attivo contatta GitHub (release pubbliche di Orkxrate/Krylo) al massimo una volta al giorno e scarica l'APK da GitHub solo se tocchi Scarica e installa. Nessun file inviato, nessun tracciamento, nessuna pubblicità. Toggle spento = nessun controllo automatico; restano solo azioni manuali che tocchi tu (controllo aggiornamenti o download plugin ufficiale).\n\nNon è un client email e non può filtrare lo spam della tua casella: quello lo fa il provider email (Gmail ecc.).\n\nProtezioni attive:\n- Link e QR: prima di aprire mostra destinazione vera e avvisa su http, indirizzi IP, nomi camuffati e azioni email/SMS/telefono.\n- File in arrivo da altre app: nomi ripuliti, mai scritture fuori da Download/cache.\n- Archivi: estrazione bloccata fuori dalla cartella scelta e limite anti zip-bomb sullo spazio libero.\n- Dati privati (chiave clone, firma, impostazioni) esclusi da backup e condivisione.\n- APK: installazione solo con conferma/selettore di sistema; controlla sempre la provenienza.\n- Aggiornamenti: download in cache privata verificato (dimensione, SHA-256 se dichiarato, package e versionCode reale dell'APK) prima di proporre l'installazione; mai una versione uguale o più vecchia.",
                "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 e altri: decodifica locale, nessuna rete per la scansione",
                "perm_msg" to "Per leggere e gestire i file serve l'accesso alla memoria. I file restano sul telefono: in questa beta internet serve solo al controllo aggiornamenti GitHub, disattivabile in Impostazioni.",
                "about_desc" to "File manager e pulizia onesta. Nessuna pubblicità, nessun tracciamento. In questa beta internet serve solo al controllo aggiornamenti GitHub (disattivabile).",
                "upd_channel" to "beta pubblica",
                "upd_title" to "Aggiornamenti",
                "upd_auto" to "Controllo automatico aggiornamenti",
                "upd_auto_sub" to "All'avvio, max una volta al giorno, solo GitHub. Spento = nessuna chiamata automatica",
                "upd_check_now" to "Controlla aggiornamenti ora",
                "upd_check_sub" to "Release beta pubbliche su GitHub (Orkxrate/Krylo)",
                "upd_checking" to "Controllo aggiornamenti…",
                "upd_up_to_date" to "Krylo Manager è aggiornato: nessuna beta più recente trovata su GitHub.",
                "upd_available" to "Aggiornamento disponibile",
                "upd_no_code_warn" to "Attenzione: le note non dichiarano il versionCode. Proposto solo dal confronto del tag; Krylo Manager riverificherà il versionCode reale dell'APK scaricato prima di installare.",
                "upd_download_install" to "Scarica e installa",
                "upd_open_release" to "Apri release GitHub",
                "upd_later" to "Più tardi",
                "upd_notes" to "Note di rilascio",
                "upd_no_notes" to "Nessuna nota di rilascio.",
                "upd_error" to "Controllo aggiornamenti non riuscito. Controlla la connessione e riprova.",
                "upd_dns_error" to "GitHub non raggiungibile da questa rete (DNS). Prova altra rete, disattiva VPN/blocco annunci o imposta DNS privato automatico, poi riprova. In alternativa apri la pagina release nel browser.",
                "upd_retry" to "Riprova",
                "upd_rate_limit" to "GitHub ha limitato le richieste anonime (rate limit). Riprova più tardi.",
                "upd_downloading" to "Download aggiornamento…",
                "upd_cancelled" to "Download annullato",
                "upd_verify_size" to "Download bloccato: dimensione diversa da quella dichiarata da GitHub. File eliminato, niente installazione.",
                "upd_verify_sha" to "Download bloccato: SHA-256 diverso da quello dichiarato nelle note. File eliminato, niente installazione.",
                "upd_verify_pkg" to "Download bloccato: l'APK scaricato non è un aggiornamento valido di Krylo Manager (package o versionCode non superiore). File eliminato, niente installazione.",
                "upd_downloaded" to "Aggiornamento scaricato e verificato in cache privata: scegli/conferma l'installer di sistema",
                "upd_current" to "Installata",
                "upd_new" to "Nuova"
            ),
            "en" to mapOf(
                "sec_sub" to "Internet for GitHub updates (can be turned off) and official plugins on tap, no tracking",
                "sec_msg" to "In this beta Krylo Manager has the internet permission for update checks and, only if you tap an official plugin in the catalog, to download it from GitHub: with the toggle on it contacts GitHub (public Orkxrate/Krylo releases) at most once a day and downloads the APK from GitHub only if you tap Download and install. No files sent, no tracking, no ads. Toggle off = no automatic checks; only manual actions you tap remain (update check or official plugin download).\n\nIt is not an email client and cannot filter your mailbox spam: your email provider does that.\n\nActive protections:\n- Links & QR: shows the real destination first and warns about http, IP addresses, disguised names and email/SMS/phone actions.\n- Files from other apps: names sanitized, never writes outside Download/cache.\n- Archives: extraction blocked outside the chosen folder, anti zip-bomb free-space limit.\n- Private data (clone key, signature, settings) excluded from backup and sharing.\n- APKs: install only with system confirmation/chooser; always check the source.\n- Updates: download to private cache verified (size, SHA-256 if declared, package and real APK versionCode) before install is offered; never an equal or older version.",
                "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 and more: local decoding, no network for scanning",
                "perm_msg" to "File access is needed to read and manage files. Files stay on the phone: in this beta internet is only for GitHub update checks, which can be turned off in Settings.",
                "about_desc" to "File manager and honest cleaning. No ads, no tracking. In this beta internet is only for GitHub update checks (can be turned off).",
                "upd_channel" to "public beta",
                "upd_title" to "Updates",
                "upd_auto" to "Automatic update check",
                "upd_auto_sub" to "On launch, at most once a day, GitHub only. Off = no automatic calls",
                "upd_check_now" to "Check for updates now",
                "upd_check_sub" to "Public beta releases on GitHub (Orkxrate/Krylo)",
                "upd_checking" to "Checking for updates…",
                "upd_up_to_date" to "Krylo Manager is up to date: no newer beta found on GitHub.",
                "upd_available" to "Update available",
                "upd_no_code_warn" to "Warning: the notes do not declare a versionCode. Offered from the tag comparison only; Krylo Manager will re-verify the downloaded APK's real versionCode before installing.",
                "upd_download_install" to "Download and install",
                "upd_open_release" to "Open GitHub release",
                "upd_later" to "Later",
                "upd_notes" to "Release notes",
                "upd_no_notes" to "No release notes.",
                "upd_error" to "Update check failed. Check your connection and try again.",
                "upd_dns_error" to "GitHub is unreachable from this network (DNS). Try another network, turn off VPN/ad blocking or set Private DNS to automatic, then retry. Or open the releases page in the browser.",
                "upd_retry" to "Try again",
                "upd_rate_limit" to "GitHub rate-limited anonymous requests. Try again later.",
                "upd_downloading" to "Downloading update…",
                "upd_cancelled" to "Download cancelled",
                "upd_verify_size" to "Download blocked: size differs from GitHub's declared size. File deleted, nothing installed.",
                "upd_verify_sha" to "Download blocked: SHA-256 differs from the one declared in the notes. File deleted, nothing installed.",
                "upd_verify_pkg" to "Download blocked: the downloaded APK is not a valid Krylo Manager update (package or versionCode not higher). File deleted, nothing installed.",
                "upd_downloaded" to "Update downloaded and verified in private cache: choose/confirm the system installer",
                "upd_current" to "Installed",
                "upd_new" to "New"
            ),
            "es" to mapOf(
                "sec_sub" to "Internet para actualizaciones de GitHub (desactivables) y plugins oficiales al tocar, sin rastreo",
                "sec_msg" to "En esta beta Krylo Manager tiene permiso de internet para buscar actualizaciones y, solo si tocas un plugin oficial del catálogo, para descargarlo de GitHub: con el interruptor activo contacta GitHub (releases públicas de Orkxrate/Krylo) como máximo una vez al día y descarga el APK de GitHub solo si tocas Descargar e instalar. Sin envío de archivos, sin rastreo, sin publicidad. Interruptor apagado = sin comprobaciones automáticas; solo acciones manuales que toques (actualizaciones o descarga de plugin oficial).\n\nNo es un cliente de correo y no puede filtrar el spam de tu buzón: eso lo hace tu proveedor.\n\nProtecciones: destino real antes de abrir enlaces/QR con avisos, nombres entrantes saneados, extracción limitada anti zip-bomb, datos privados fuera de copias y compartidos, APK solo con confirmación/selector del sistema, actualizaciones verificadas (tamaño, SHA-256 si se declara, paquete y versionCode real) y nunca una versión igual o anterior.",
                "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 y más: decodificación local, sin red para escanear",
                "perm_msg" to "Se necesita acceso al almacenamiento para leer y gestionar archivos. Los archivos quedan en el teléfono: en esta beta internet es solo para buscar actualizaciones en GitHub, desactivable en Ajustes.",
                "about_desc" to "Gestor de archivos y limpieza honesta. Sin publicidad ni rastreo. En esta beta internet es solo para buscar actualizaciones en GitHub (desactivable).",
                "upd_channel" to "beta pública",
                "upd_title" to "Actualizaciones",
                "upd_auto" to "Búsqueda automática de actualizaciones",
                "upd_auto_sub" to "Al abrir, máximo una vez al día, solo GitHub. Apagado = sin llamadas automáticas",
                "upd_check_now" to "Buscar actualizaciones ahora",
                "upd_check_sub" to "Releases beta públicas en GitHub (Orkxrate/Krylo)",
                "upd_checking" to "Buscando actualizaciones…",
                "upd_up_to_date" to "Krylo Manager está actualizado: no hay beta más reciente en GitHub.",
                "upd_available" to "Actualización disponible",
                "upd_no_code_warn" to "Aviso: las notas no declaran versionCode. Se ofrece solo por la etiqueta; Krylo Manager reverificará el versionCode real del APK descargado antes de instalar.",
                "upd_download_install" to "Descargar e instalar",
                "upd_open_release" to "Abrir release de GitHub",
                "upd_later" to "Más tarde",
                "upd_notes" to "Notas de la versión",
                "upd_no_notes" to "Sin notas de la versión.",
                "upd_error" to "La búsqueda de actualizaciones falló. Comprueba la conexión e inténtalo de nuevo.",
                "upd_dns_error" to "GitHub no es accesible desde esta red (DNS). Prueba otra red, desactiva VPN/bloqueo de anuncios o pon DNS privado en automático y reintenta. O abre la página de releases en el navegador.",
                "upd_retry" to "Reintentar",
                "upd_rate_limit" to "GitHub limitó las peticiones anónimas (rate limit). Inténtalo más tarde.",
                "upd_downloading" to "Descargando actualización…",
                "upd_cancelled" to "Descarga cancelada",
                "upd_verify_size" to "Descarga bloqueada: tamaño distinto del declarado por GitHub. Archivo eliminado, nada instalado.",
                "upd_verify_sha" to "Descarga bloqueada: SHA-256 distinto del declarado en las notas. Archivo eliminado, nada instalado.",
                "upd_verify_pkg" to "Descarga bloqueada: el APK descargado no es una actualización válida de Krylo Manager (paquete o versionCode no superior). Archivo eliminado, nada instalado.",
                "upd_downloaded" to "Actualización descargada y verificada en caché privada: elige/confirma el instalador del sistema",
                "upd_current" to "Instalada",
                "upd_new" to "Nueva"
            ),
            "fr" to mapOf(
                "sec_sub" to "Internet pour les mises à jour GitHub (désactivables) et plugins officiels sur demande, aucun pistage",
                "sec_msg" to "Dans cette bêta, Krylo Manager a l'autorisation internet pour vérifier les mises à jour et, seulement si vous touchez un plugin officiel du catalogue, pour le télécharger depuis GitHub : interrupteur actif, il contacte GitHub (releases publiques Orkxrate/Krylo) au maximum une fois par jour et télécharge l'APK depuis GitHub seulement si vous touchez Télécharger et installer. Aucun envoi de fichiers, aucun pistage, aucune pub. Interrupteur éteint = aucune vérification automatique ; seules les actions manuelles que vous touchez restent (mises à jour ou téléchargement de plugin officiel).\n\nCe n'est pas un client mail et il ne peut pas filtrer le spam de votre boîte : c'est le rôle du fournisseur.\n\nProtections : destination réelle avant ouverture des liens/QR avec alertes, noms entrants nettoyés, extraction limitée anti zip-bomb, données privées exclues des sauvegardes et partages, APK uniquement avec confirmation/sélecteur système, mises à jour vérifiées (taille, SHA-256 si déclaré, package et versionCode réel) et jamais une version égale ou plus ancienne.",
                "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 et autres : décodage local, aucun réseau pour le scan",
                "perm_msg" to "L'accès au stockage est nécessaire pour lire et gérer les fichiers. Les fichiers restent sur le téléphone : dans cette bêta, internet sert uniquement aux mises à jour GitHub, désactivables dans les Réglages.",
                "about_desc" to "Gestionnaire de fichiers et nettoyage honnête. Aucune pub, aucun pistage. Dans cette bêta, internet sert uniquement aux mises à jour GitHub (désactivables).",
                "upd_channel" to "bêta publique",
                "upd_title" to "Mises à jour",
                "upd_auto" to "Vérification automatique des mises à jour",
                "upd_auto_sub" to "Au lancement, une fois par jour max, GitHub uniquement. Éteint = aucun appel automatique",
                "upd_check_now" to "Vérifier les mises à jour",
                "upd_check_sub" to "Releases beta publiques sur GitHub (Orkxrate/Krylo)",
                "upd_checking" to "Vérification des mises à jour…",
                "upd_up_to_date" to "Krylo Manager est à jour : aucune beta plus récente sur GitHub.",
                "upd_available" to "Mise à jour disponible",
                "upd_no_code_warn" to "Attention : les notes ne déclarent pas de versionCode. Proposée d'après le tag seulement ; Krylo Manager revérifiera le versionCode réel de l'APK téléchargé avant installation.",
                "upd_download_install" to "Télécharger et installer",
                "upd_open_release" to "Ouvrir la release GitHub",
                "upd_later" to "Plus tard",
                "upd_notes" to "Notes de version",
                "upd_no_notes" to "Aucune note de version.",
                "upd_error" to "Échec de la vérification. Vérifiez la connexion et réessayez.",
                "upd_dns_error" to "GitHub est injoignable depuis ce réseau (DNS). Essayez un autre réseau, désactivez VPN/blocage de pubs ou mettez le DNS privé en automatique, puis réessayez. Ou ouvrez la page des releases dans le navigateur.",
                "upd_retry" to "Réessayer",
                "upd_rate_limit" to "GitHub a limité les requêtes anonymes (rate limit). Réessayez plus tard.",
                "upd_downloading" to "Téléchargement de la mise à jour…",
                "upd_cancelled" to "Téléchargement annulé",
                "upd_verify_size" to "Téléchargement bloqué : taille différente de celle déclarée par GitHub. Fichier supprimé, rien installé.",
                "upd_verify_sha" to "Téléchargement bloqué : SHA-256 différent de celui déclaré dans les notes. Fichier supprimé, rien installé.",
                "upd_verify_pkg" to "Téléchargement bloqué : l'APK téléchargé n'est pas une mise à jour Krylo Manager valide (package ou versionCode non supérieur). Fichier supprimé, rien installé.",
                "upd_downloaded" to "Mise à jour téléchargée et vérifiée en cache privé : choisissez/confirmez l'installateur système",
                "upd_current" to "Installée",
                "upd_new" to "Nouvelle"
            ),
            "de" to mapOf(
                "sec_sub" to "Internet für GitHub-Updates (abschaltbar) und offizielle Plugins auf Tipp, kein Tracking",
                "sec_msg" to "In dieser Beta hat Krylo Manager die Internetberechtigung für die Update-Prüfung und, nur wenn du ein offizielles Plugin im Katalog antippst, zum Download von GitHub: mit aktivem Schalter kontaktiert sie GitHub (öffentliche Orkxrate/Krylo-Releases) höchstens einmal am Tag und lädt das APK von GitHub nur herunter, wenn du Herunterladen und installieren antippst. Kein Dateiversand, kein Tracking, keine Werbung. Schalter aus = keine automatischen Prüfungen; nur manuelle Aktionen bleiben (Update-Prüfung oder Download offizieller Plugins).\n\nEs ist kein E-Mail-Programm und kann Spam im Postfach nicht filtern: das macht der Anbieter.\n\nSchutz: echtes Ziel vor Link/QR mit Warnungen, bereinigte Dateinamen, begrenztes Entpacken gegen Zip-Bomben, private Daten aus Backup/Teilen ausgeschlossen, APK nur mit Systembestätigung/-auswahl, Updates geprüft (Größe, SHA-256 falls deklariert, Paket und echter versionCode) und nie eine gleiche oder ältere Version.",
                "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 und mehr: lokale Dekodierung, kein Netz zum Scannen",
                "perm_msg" to "Für Dateien ist Speicherzugriff nötig. Dateien bleiben auf dem Handy: in dieser Beta ist Internet nur für GitHub-Update-Prüfungen, in den Einstellungen abschaltbar.",
                "about_desc" to "Dateimanager und ehrliche Reinigung. Keine Werbung, kein Tracking. In dieser Beta ist Internet nur für GitHub-Update-Prüfungen (abschaltbar).",
                "upd_channel" to "öffentliche Beta",
                "upd_title" to "Updates",
                "upd_auto" to "Automatische Update-Prüfung",
                "upd_auto_sub" to "Beim Start, höchstens einmal am Tag, nur GitHub. Aus = keine automatischen Aufrufe",
                "upd_check_now" to "Jetzt nach Updates suchen",
                "upd_check_sub" to "Öffentliche Beta-Releases auf GitHub (Orkxrate/Krylo)",
                "upd_checking" to "Suche nach Updates…",
                "upd_up_to_date" to "Krylo Manager ist aktuell: keine neuere Beta auf GitHub gefunden.",
                "upd_available" to "Update verfügbar",
                "upd_no_code_warn" to "Achtung: die Notizen deklarieren keinen versionCode. Nur nach Tag-Vergleich angeboten; Krylo Manager prüft den echten versionCode des heruntergeladenen APK vor der Installation erneut.",
                "upd_download_install" to "Herunterladen und installieren",
                "upd_open_release" to "GitHub-Release öffnen",
                "upd_later" to "Später",
                "upd_notes" to "Versionshinweise",
                "upd_no_notes" to "Keine Versionshinweise.",
                "upd_error" to "Update-Prüfung fehlgeschlagen. Verbindung prüfen und erneut versuchen.",
                "upd_dns_error" to "GitHub ist aus diesem Netz nicht erreichbar (DNS). Anderes Netz versuchen, VPN/Werbeblocker aus oder Privates DNS auf automatisch, dann erneut. Oder die Release-Seite im Browser öffnen.",
                "upd_retry" to "Erneut versuchen",
                "upd_rate_limit" to "GitHub hat anonyme Anfragen begrenzt (Rate Limit). Später erneut versuchen.",
                "upd_downloading" to "Update wird heruntergeladen…",
                "upd_cancelled" to "Download abgebrochen",
                "upd_verify_size" to "Download blockiert: Größe weicht von GitHubs Angabe ab. Datei gelöscht, nichts installiert.",
                "upd_verify_sha" to "Download blockiert: SHA-256 weicht von den Notizen ab. Datei gelöscht, nichts installiert.",
                "upd_verify_pkg" to "Download blockiert: das APK ist kein gültiges Krylo Manager-Update (Paket oder versionCode nicht höher). Datei gelöscht, nichts installiert.",
                "upd_downloaded" to "Update im privaten Cache heruntergeladen und geprüft: System-Installer wählen/bestätigen",
                "upd_current" to "Installiert",
                "upd_new" to "Neu"
            ),
            "pt" to mapOf(
                "sec_sub" to "Internet para atualizações do GitHub (desativáveis) e plugins oficiais ao tocar, sem rastreio",
                "sec_msg" to "Nesta beta o Krylo Manager tem permissão de internet para verificar atualizações e, só se tocares num plugin oficial do catálogo, para o descarregar do GitHub: com o interruptor ativo contacta GitHub (releases públicas Orkxrate/Krylo) no máximo uma vez por dia e transfere o APK do GitHub só se tocar em Transferir e instalar. Sem envio de ficheiros, sem rastreio, sem publicidade. Interruptor desligado = sem verificações automáticas; só ações manuais que tocares (atualizações ou download de plugin oficial).\n\nNão é um cliente de email e não pode filtrar o spam da caixa: isso faz o fornecedor.\n\nProteções: destino real antes de abrir links/QR com avisos, nomes recebidos limpos, extração limitada anti zip-bomb, dados privados fora de cópias e partilhas, APK só com confirmação/seletor do sistema, atualizações verificadas (tamanho, SHA-256 se declarado, pacote e versionCode real) e nunca uma versão igual ou mais antiga.",
                "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 e outros: descodificação local, sem rede para digitalizar",
                "perm_msg" to "É necessário acesso ao armazenamento para ler e gerir ficheiros. Os ficheiros ficam no telemóvel: nesta beta a internet é só para verificar atualizações no GitHub, desativável nas Definições.",
                "about_desc" to "Gestor de ficheiros e limpeza honesta. Sem publicidade nem rastreio. Nesta beta a internet é só para verificar atualizações no GitHub (desativável).",
                "upd_channel" to "beta pública",
                "upd_title" to "Atualizações",
                "upd_auto" to "Verificação automática de atualizações",
                "upd_auto_sub" to "Ao abrir, no máximo uma vez por dia, só GitHub. Desligado = sem chamadas automáticas",
                "upd_check_now" to "Verificar atualizações agora",
                "upd_check_sub" to "Releases beta públicas no GitHub (Orkxrate/Krylo)",
                "upd_checking" to "A verificar atualizações…",
                "upd_up_to_date" to "O Krylo Manager está atualizado: nenhuma beta mais recente no GitHub.",
                "upd_available" to "Atualização disponível",
                "upd_no_code_warn" to "Aviso: as notas não declaram versionCode. Oferecida só pela comparação da tag; o Krylo Manager reverificará o versionCode real do APK transferido antes de instalar.",
                "upd_download_install" to "Transferir e instalar",
                "upd_open_release" to "Abrir release do GitHub",
                "upd_later" to "Mais tarde",
                "upd_notes" to "Notas da versão",
                "upd_no_notes" to "Sem notas da versão.",
                "upd_error" to "A verificação de atualizações falhou. Verifique a ligação e tente de novo.",
                "upd_dns_error" to "GitHub inacessível nesta rede (DNS). Tente outra rede, desligue VPN/bloqueio de anúncios ou ponha DNS privado em automático e tente de novo. Ou abra a página de releases no navegador.",
                "upd_retry" to "Tentar de novo",
                "upd_rate_limit" to "O GitHub limitou os pedidos anónimos (rate limit). Tente mais tarde.",
                "upd_downloading" to "A transferir atualização…",
                "upd_cancelled" to "Transferência cancelada",
                "upd_verify_size" to "Transferência bloqueada: tamanho diferente do declarado pelo GitHub. Ficheiro eliminado, nada instalado.",
                "upd_verify_sha" to "Transferência bloqueada: SHA-256 diferente do declarado nas notas. Ficheiro eliminado, nada instalado.",
                "upd_verify_pkg" to "Transferência bloqueada: o APK transferido não é uma atualização Krylo Manager válida (pacote ou versionCode não superior). Ficheiro eliminado, nada instalado.",
                "upd_downloaded" to "Atualização transferida e verificada em cache privada: escolha/confirme o instalador do sistema",
                "upd_current" to "Instalada",
                "upd_new" to "Nova"
            )
        )
        private val STRINGS22: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("sec_title" to "Sicurezza e privacy", "sec_sub" to "Niente internet, niente tracciamento: cosa fa e cosa non fa Krylo Manager", "sec_msg" to "Krylo Manager non ha il permesso internet: non invia file, non traccia, non mostra pubblicita'. Non e' un client email e non puo' filtrare lo spam della tua casella: quello lo fa il provider email (Gmail ecc.).\n\nProtezioni attive:\n- Link e QR: prima di aprire mostra destinazione vera e avvisa su http, indirizzi IP, nomi camuffati e azioni email/SMS/telefono.\n- File in arrivo da altre app: nomi ripuliti, mai scritture fuori da Download/cache.\n- Archivi: estrazione bloccata fuori dalla cartella scelta e limite anti zip-bomb sullo spazio libero.\n- Dati privati (chiave clone, firma, impostazioni) esclusi da backup e condivisione.\n- APK: installazione solo con conferma di sistema; controlla sempre la provenienza.", "link_warn_title" to "Controlla la destinazione", "link_warn_msg" to "Il codice vuole aprire:", "link_open_anyway" to "Apri comunque", "link_risk_http" to "Connessione non cifrata (http)", "link_risk_ip" to "Indirizzo IP invece di un nome: spesso usato per truffe", "link_risk_puny" to "Nome camuffato (punycode): puo' imitare un sito vero", "link_risk_userinfo" to "Trucco @: il sito vero e' quello dopo la @", "link_risk_action" to "Azione email/SMS/telefono: verifica destinatario e testo prima di inviare", "extract_too_big" to "Archivio troppo grande o sospetto: estrazione interrotta per proteggere lo spazio"),
            "en" to mapOf("sec_title" to "Security & privacy", "sec_sub" to "No internet, no tracking: what Krylo Manager does and does not do", "sec_msg" to "Krylo Manager has no internet permission: it sends no files, tracks nothing, shows no ads. It is not an email client and cannot filter your mailbox spam: your email provider does that.\n\nActive protections:\n- Links & QR: shows the real destination first and warns about http, IP addresses, disguised names and email/SMS/phone actions.\n- Files from other apps: names sanitized, never writes outside Download/cache.\n- Archives: extraction blocked outside the chosen folder, anti zip-bomb free-space limit.\n- Private data (clone key, signature, settings) excluded from backup and sharing.\n- APKs: install only with system confirmation; always check the source.", "link_warn_title" to "Check the destination", "link_warn_msg" to "The code wants to open:", "link_open_anyway" to "Open anyway", "link_risk_http" to "Unencrypted connection (http)", "link_risk_ip" to "IP address instead of a name: often used for scams", "link_risk_puny" to "Disguised name (punycode): may imitate a real site", "link_risk_userinfo" to "@ trick: the real site is after the @", "link_risk_action" to "Email/SMS/phone action: check recipient and text before sending", "extract_too_big" to "Archive too large or suspicious: extraction stopped to protect storage"),
            "es" to mapOf("sec_title" to "Seguridad y privacidad", "sec_sub" to "Sin internet ni rastreo", "sec_msg" to "Krylo Manager no tiene permiso de internet: no envia archivos ni rastrea. No es un cliente de correo y no puede filtrar el spam de tu buzón: eso lo hace tu proveedor.\n\nProtecciones: destino real antes de abrir enlaces/QR con avisos, nombres entrantes saneados, extraccion de archivos limitada y anti zip-bomb, datos privados fuera de copias y compartidos, APK solo con confirmacion del sistema.", "link_warn_title" to "Comprueba el destino", "link_warn_msg" to "El codigo quiere abrir:", "link_open_anyway" to "Abrir igualmente", "link_risk_http" to "Conexion sin cifrar (http)", "link_risk_ip" to "Direccion IP en vez de nombre: frecuente en estafas", "link_risk_puny" to "Nombre disfrazado (punycode)", "link_risk_userinfo" to "Truco @: el sitio real va despues de la @", "link_risk_action" to "Accion correo/SMS/telefono: verifica destinatario y texto", "extract_too_big" to "Archivo demasiado grande o sospechoso: extraccion detenida"),
            "fr" to mapOf("sec_title" to "Securite et confidentialite", "sec_sub" to "Aucun internet, aucun pistage", "sec_msg" to "Krylo Manager n'a pas l'autorisation internet : aucun envoi, aucun pistage. Ce n'est pas un client mail et il ne peut pas filtrer le spam de votre boite : c'est le role du fournisseur.\n\nProtections : destination réelle avant ouverture des liens/QR avec alertes, noms entrants nettoyés, extraction limitée anti zip-bomb, données privées exclues des sauvegardes et partages, APK uniquement avec confirmation systeme.", "link_warn_title" to "Verifiez la destination", "link_warn_msg" to "Le code veut ouvrir :", "link_open_anyway" to "Ouvrir quand meme", "link_risk_http" to "Connexion non chiffree (http)", "link_risk_ip" to "Adresse IP au lieu d'un nom : souvent une arnaque", "link_risk_puny" to "Nom deguise (punycode)", "link_risk_userinfo" to "Piege @ : le vrai site est apres le @", "link_risk_action" to "Action mail/SMS/telephone : verifiez destinataire et texte", "extract_too_big" to "Archive trop grande ou suspecte : extraction arretee"),
            "de" to mapOf("sec_title" to "Sicherheit & Datenschutz", "sec_sub" to "Kein Internet, kein Tracking", "sec_msg" to "Krylo Manager hat keine Internetberechtigung: kein Senden, kein Tracking. Es ist kein E-Mail-Programm und kann Spam im Postfach nicht filtern: das macht der Anbieter.\n\nSchutz: echtes Ziel vor Link/QR mit Warnungen, bereinigte Dateinamen, begrenztes Entpacken gegen Zip-Bomben, private Daten aus Backup/Teilen ausgeschlossen, APK nur mit Systembestätigung.", "link_warn_title" to "Ziel pruefen", "link_warn_msg" to "Der Code will oeffnen:", "link_open_anyway" to "Trotzdem oeffnen", "link_risk_http" to "Unverschluesselte Verbindung (http)", "link_risk_ip" to "IP-Adresse statt Name: oft Betrug", "link_risk_puny" to "Verkleideter Name (Punycode)", "link_risk_userinfo" to "@-Trick: echte Seite steht nach dem @", "link_risk_action" to "E-Mail/SMS/Telefon: Empfaenger und Text pruefen", "extract_too_big" to "Archiv zu gross oder verdaechtig: Entpacken gestoppt"),
            "pt" to mapOf("sec_title" to "Seguranca e privacidade", "sec_sub" to "Sem internet nem rastreio", "sec_msg" to "O Krylo Manager nao tem permissao de internet: nao envia ficheiros nem rastreia. Não é um cliente de email e não pode filtrar o spam da caixa: isso faz o fornecedor.\n\nProteções: destino real antes de abrir links/QR com avisos, nomes recebidos limpos, extração limitada anti zip-bomb, dados privados fora de cópias e partilhas, APK só com confirmação do sistema.", "link_warn_title" to "Verifique o destino", "link_warn_msg" to "O codigo quer abrir:", "link_open_anyway" to "Abrir mesmo assim", "link_risk_http" to "Ligacao sem encriptacao (http)", "link_risk_ip" to "Endereco IP em vez de nome: comum em burlas", "link_risk_puny" to "Nome disfarcado (punycode)", "link_risk_userinfo" to "Truque @: o site real vem depois do @", "link_risk_action" to "Acao email/SMS/telefone: verifique destinatario e texto", "extract_too_big" to "Arquivo demasiado grande ou suspeito: extracao parada")
        )
        private val STRINGS21: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("qr_scanner" to "Scanner QR e codici a barre", "qr_from_image" to "Codice da immagine", "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 e altri: decodifica locale, nessun permesso internet", "qr_not_found" to "Nessun codice trovato. Riprova pi\u00f9 vicino, con pi\u00f9 luce e il codice ben inquadrato.", "qr_result" to "Codice letto", "qr_read_image" to "Leggi codice da questa immagine", "code_format" to "Formato", "code_others" to "Altri codici nella stessa immagine", "clean_analyzed" to "file analizzati", "clean_flagged" to "da valutare", "scan_partial" to "Elenco parziale: troppi file, mostrati prima quelli da valutare."),
            "en" to mapOf("qr_scanner" to "QR & barcode scanner", "qr_from_image" to "Code from image", "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 and more: local decoding, no internet permission", "qr_not_found" to "No code found. Try closer, with more light and the code well framed.", "qr_result" to "Code read", "qr_read_image" to "Read code from this image", "code_format" to "Format", "code_others" to "Other codes in the same image", "clean_analyzed" to "files analyzed", "clean_flagged" to "to review", "scan_partial" to "Partial list: too many files, flagged ones shown first."),
            "es" to mapOf("qr_scanner" to "Esc\u00e1ner QR y c\u00f3digos de barras", "qr_from_image" to "C\u00f3digo desde imagen", "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 y m\u00e1s: decodificaci\u00f3n local, sin permiso de internet", "qr_not_found" to "No se encontr\u00f3 ning\u00fan c\u00f3digo. Prueba m\u00e1s cerca, con m\u00e1s luz y el c\u00f3digo bien encuadrado.", "qr_result" to "C\u00f3digo le\u00eddo", "qr_read_image" to "Leer c\u00f3digo de esta imagen", "code_format" to "Formato", "code_others" to "Otros c\u00f3digos en la misma imagen", "clean_analyzed" to "archivos analizados", "clean_flagged" to "para revisar", "scan_partial" to "Lista parcial: demasiados archivos, primero los se\u00f1alados."),
            "fr" to mapOf("qr_scanner" to "Scanner QR et codes-barres", "qr_from_image" to "Code depuis une image", "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 et autres : d\u00e9codage local, aucune autorisation internet", "qr_not_found" to "Aucun code trouv\u00e9. R\u00e9essayez de plus pr\u00e8s, avec plus de lumi\u00e8re et le code bien cadr\u00e9.", "qr_result" to "Code lu", "qr_read_image" to "Lire le code de cette image", "code_format" to "Format", "code_others" to "Autres codes dans la m\u00eame image", "clean_analyzed" to "fichiers analys\u00e9s", "clean_flagged" to "\u00e0 v\u00e9rifier", "scan_partial" to "Liste partielle : trop de fichiers, signal\u00e9s affich\u00e9s d'abord."),
            "de" to mapOf("qr_scanner" to "QR- und Barcode-Scanner", "qr_from_image" to "Code aus Bild", "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 und mehr: lokale Dekodierung, keine Internetberechtigung", "qr_not_found" to "Kein Code gefunden. N\u00e4her heran, mehr Licht und Code gut eingerahmt versuchen.", "qr_result" to "Code gelesen", "qr_read_image" to "Code aus diesem Bild lesen", "code_format" to "Format", "code_others" to "Weitere Codes im selben Bild", "clean_analyzed" to "Dateien analysiert", "clean_flagged" to "zu pr\u00fcfen", "scan_partial" to "Teilliste: zu viele Dateien, markierte zuerst."),
            "pt" to mapOf("qr_scanner" to "Scanner QR e c\u00f3digos de barras", "qr_from_image" to "C\u00f3digo de imagem", "qr_scan_sub" to "QR, DataMatrix, PDF417, EAN, Code 128 e outros: descodifica\u00e7\u00e3o local, sem permiss\u00e3o de internet", "qr_not_found" to "Nenhum c\u00f3digo encontrado. Tente mais perto, com mais luz e o c\u00f3digo bem enquadrado.", "qr_result" to "C\u00f3digo lido", "qr_read_image" to "Ler c\u00f3digo desta imagem", "code_format" to "Formato", "code_others" to "Outros c\u00f3digos na mesma imagem", "clean_analyzed" to "ficheiros analisados", "clean_flagged" to "para rever", "scan_partial" to "Lista parcial: ficheiros a mais, assinalados primeiro.")
        )
        private val STRINGS20: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("fast_scroll" to "Barra di scorrimento", "fast_scroll_sub" to "Mostra la barra di scorrimento laterale nelle liste", "notif_ops" to "Notifiche operazioni", "notif_ops_sub" to "Avvisa quando un'operazione lunga finisce mentre Krylo Manager \u00e8 in background", "notif_on" to "Notifiche operazioni: attive \u2713", "notif_off" to "Notifiche operazioni: da concedere", "install_perm_on" to "Installa app: permesso concesso \u2713", "install_perm_off" to "Installa app: permesso da concedere", "install_perm_sub" to "Serve per installare APK e APKS da Krylo Manager", "perm_already" to "Permesso gi\u00e0 concesso", "op_done_notif" to "Operazione completata", "root_ops_sub" to "Se una copia/spostamento normale fallisce, riprova come root (KernelSU/Magisk)", "root_data_sub" to "Consenti le operazioni root anche in Android/data e Android/obb"),
            "en" to mapOf("fast_scroll" to "Scrollbar", "fast_scroll_sub" to "Show the side scrollbar in lists", "notif_ops" to "Operation notifications", "notif_ops_sub" to "Notify when a long operation finishes while Krylo Manager is in the background", "notif_on" to "Operation notifications: on \u2713", "notif_off" to "Operation notifications: not granted", "install_perm_on" to "Install apps: permission granted \u2713", "install_perm_off" to "Install apps: permission needed", "install_perm_sub" to "Needed to install APK and APKS from Krylo Manager", "perm_already" to "Permission already granted", "op_done_notif" to "Operation completed", "root_ops_sub" to "If a normal copy/move fails, retry as root (KernelSU/Magisk)", "root_data_sub" to "Allow root operations in Android/data and Android/obb too"),
            "es" to mapOf("fast_scroll" to "Barra de desplazamiento", "fast_scroll_sub" to "Muestra la barra lateral en las listas", "notif_ops" to "Notificaciones de operaciones", "notif_ops_sub" to "Avisa cuando una operaci\u00f3n larga termina en segundo plano", "notif_on" to "Notificaciones: activas \u2713", "notif_off" to "Notificaciones: sin conceder", "install_perm_on" to "Instalar apps: permiso concedido \u2713", "install_perm_off" to "Instalar apps: permiso necesario", "install_perm_sub" to "Necesario para instalar APK y APKS desde Krylo Manager", "perm_already" to "Permiso ya concedido", "op_done_notif" to "Operaci\u00f3n completada", "root_ops_sub" to "Si una copia normal falla, reintenta como root", "root_data_sub" to "Permite operaciones root tambi\u00e9n en Android/data y obb"),
            "fr" to mapOf("fast_scroll" to "Barre de d\u00e9filement", "fast_scroll_sub" to "Affiche la barre lat\u00e9rale dans les listes", "notif_ops" to "Notifications d'op\u00e9rations", "notif_ops_sub" to "Pr\u00e9vient quand une longue op\u00e9ration se termine en arri\u00e8re-plan", "notif_on" to "Notifications : actives \u2713", "notif_off" to "Notifications : non accord\u00e9es", "install_perm_on" to "Installer des apps : autoris\u00e9 \u2713", "install_perm_off" to "Installer des apps : autorisation requise", "install_perm_sub" to "N\u00e9cessaire pour installer APK et APKS depuis Krylo Manager", "perm_already" to "Autorisation d\u00e9j\u00e0 accord\u00e9e", "op_done_notif" to "Op\u00e9ration termin\u00e9e", "root_ops_sub" to "Si une copie normale \u00e9choue, r\u00e9essayer en root", "root_data_sub" to "Autoriser aussi Android/data et Android/obb en root"),
            "de" to mapOf("fast_scroll" to "Bildlaufleiste", "fast_scroll_sub" to "Seitliche Bildlaufleiste in Listen anzeigen", "notif_ops" to "Vorgangs-Benachrichtigungen", "notif_ops_sub" to "Meldet, wenn ein langer Vorgang im Hintergrund endet", "notif_on" to "Benachrichtigungen: aktiv \u2713", "notif_off" to "Benachrichtigungen: nicht erteilt", "install_perm_on" to "Apps installieren: erlaubt \u2713", "install_perm_off" to "Apps installieren: Erlaubnis n\u00f6tig", "install_perm_sub" to "N\u00f6tig zum Installieren von APK und APKS aus Krylo Manager", "perm_already" to "Erlaubnis bereits erteilt", "op_done_notif" to "Vorgang abgeschlossen", "root_ops_sub" to "Wenn Kopieren normal fehlschl\u00e4gt, als Root wiederholen", "root_data_sub" to "Root-Vorg\u00e4nge auch in Android/data und obb erlauben"),
            "pt" to mapOf("fast_scroll" to "Barra de deslocamento", "fast_scroll_sub" to "Mostra a barra lateral nas listas", "notif_ops" to "Notifica\u00e7\u00f5es de opera\u00e7\u00f5es", "notif_ops_sub" to "Avisa quando uma opera\u00e7\u00e3o longa termina em segundo plano", "notif_on" to "Notifica\u00e7\u00f5es: ativas \u2713", "notif_off" to "Notifica\u00e7\u00f5es: n\u00e3o concedidas", "install_perm_on" to "Instalar apps: permiss\u00e3o concedida \u2713", "install_perm_off" to "Instalar apps: permiss\u00e3o necess\u00e1ria", "install_perm_sub" to "Necess\u00e1rio para instalar APK e APKS pelo Krylo Manager", "perm_already" to "Permiss\u00e3o j\u00e1 concedida", "op_done_notif" to "Opera\u00e7\u00e3o conclu\u00edda", "root_ops_sub" to "Se uma c\u00f3pia normal falhar, tentar como root", "root_data_sub" to "Permitir opera\u00e7\u00f5es root tamb\u00e9m em Android/data e obb")
        )
        private val STRINGS19: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("open_folder" to "Apri cartella","go_to_folder" to "Vai alla cartella","select_item" to "Seleziona","deselect_item" to "Deseleziona","open_with" to "Apri con\u2026","restore_item" to "Ripristina in Download","delete_forever" to "Elimina per sempre","view_contents" to "Visualizza contenuto","extract_menu" to "Estrai\u2026"),
            "en" to mapOf("open_folder" to "Open folder","go_to_folder" to "Go to folder","select_item" to "Select","deselect_item" to "Deselect","open_with" to "Open with\u2026","restore_item" to "Restore to Download","delete_forever" to "Delete forever","view_contents" to "View contents","extract_menu" to "Extract\u2026"),
            "es" to mapOf("open_folder" to "Abrir carpeta","go_to_folder" to "Ir a la carpeta","select_item" to "Seleccionar","deselect_item" to "Deseleccionar","open_with" to "Abrir con\u2026","restore_item" to "Restaurar en Descargas","delete_forever" to "Eliminar para siempre","view_contents" to "Ver contenido","extract_menu" to "Extraer\u2026"),
            "fr" to mapOf("open_folder" to "Ouvrir le dossier","go_to_folder" to "Aller au dossier","select_item" to "Sélectionner","deselect_item" to "Désélectionner","open_with" to "Ouvrir avec\u2026","restore_item" to "Restaurer dans Téléchargements","delete_forever" to "Supprimer définitivement","view_contents" to "Voir le contenu","extract_menu" to "Extraire\u2026"),
            "de" to mapOf("open_folder" to "Ordner öffnen","go_to_folder" to "Zum Ordner","select_item" to "Auswählen","deselect_item" to "Auswahl aufheben","open_with" to "Öffnen mit\u2026","restore_item" to "In Download wiederherstellen","delete_forever" to "Endgültig löschen","view_contents" to "Inhalt ansehen","extract_menu" to "Entpacken\u2026"),
            "pt" to mapOf("open_folder" to "Abrir pasta","go_to_folder" to "Ir para a pasta","select_item" to "Selecionar","deselect_item" to "Desselecionar","open_with" to "Abrir com\u2026","restore_item" to "Restaurar em Downloads","delete_forever" to "Eliminar para sempre","view_contents" to "Ver conteúdo","extract_menu" to "Extrair\u2026")
        )
        private val STRINGS18: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("save_drive" to "Salva su Drive","open_drive" to "Apri da Drive","drive_saved" to "Salvato su Drive","drive_fail" to "Salvataggio su Drive non riuscito","pdf_sign" to "Firma","pdf_sign_draw" to "Disegna firma","pdf_sign_image" to "Firma da immagine","pdf_sign_last" to "Usa ultima firma","pdf_sign_hint" to "Disegna la firma nel riquadro","pdf_sign_clear" to "Pulisci","pdf_sign_empty" to "Firma vuota: disegna prima di confermare"),
            "en" to mapOf("save_drive" to "Save to Drive","open_drive" to "Open from Drive","drive_saved" to "Saved to Drive","drive_fail" to "Save to Drive failed","pdf_sign" to "Sign","pdf_sign_draw" to "Draw signature","pdf_sign_image" to "Signature from image","pdf_sign_last" to "Use last signature","pdf_sign_hint" to "Draw your signature in the box","pdf_sign_clear" to "Clear","pdf_sign_empty" to "Empty signature: draw before confirming"),
            "es" to mapOf("save_drive" to "Guardar en Drive","open_drive" to "Abrir desde Drive","drive_saved" to "Guardado en Drive","drive_fail" to "No se pudo guardar en Drive","pdf_sign" to "Firmar","pdf_sign_draw" to "Dibujar firma","pdf_sign_image" to "Firma desde imagen","pdf_sign_last" to "Usar ultima firma","pdf_sign_hint" to "Dibuja tu firma en el recuadro","pdf_sign_clear" to "Borrar","pdf_sign_empty" to "Firma vacia: dibuja antes"),
            "fr" to mapOf("save_drive" to "Enregistrer sur Drive","open_drive" to "Ouvrir depuis Drive","drive_saved" to "Enregistre sur Drive","drive_fail" to "Echec enregistrement Drive","pdf_sign" to "Signer","pdf_sign_draw" to "Dessiner signature","pdf_sign_image" to "Signature depuis image","pdf_sign_last" to "Utiliser derniere signature","pdf_sign_hint" to "Dessinez votre signature","pdf_sign_clear" to "Effacer","pdf_sign_empty" to "Signature vide : dessinez d'abord"),
            "de" to mapOf("save_drive" to "Auf Drive speichern","open_drive" to "Von Drive oeffnen","drive_saved" to "Auf Drive gespeichert","drive_fail" to "Drive-Speichern fehlgeschlagen","pdf_sign" to "Signieren","pdf_sign_draw" to "Unterschrift zeichnen","pdf_sign_image" to "Unterschrift aus Bild","pdf_sign_last" to "Letzte Unterschrift","pdf_sign_hint" to "Unterschrift ins Feld zeichnen","pdf_sign_clear" to "Loeschen","pdf_sign_empty" to "Leere Unterschrift: erst zeichnen"),
            "pt" to mapOf("save_drive" to "Guardar no Drive","open_drive" to "Abrir do Drive","drive_saved" to "Guardado no Drive","drive_fail" to "Falha ao guardar no Drive","pdf_sign" to "Assinar","pdf_sign_draw" to "Desenhar assinatura","pdf_sign_image" to "Assinatura de imagem","pdf_sign_last" to "Usar ultima assinatura","pdf_sign_hint" to "Desenhe a assinatura no quadro","pdf_sign_clear" to "Limpar","pdf_sign_empty" to "Assinatura vazia: desenhe primeiro")
        )
        private val STRINGS17: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("pdf_pages" to "Pagine","pdf_rotate" to "Ruota","pdf_delete_page" to "Elimina pagina","pdf_move_up" to "Sposta su","pdf_move_down" to "Sposta giu","pdf_merge" to "Unisci PDF","pdf_split" to "Dividi PDF","pdf_merge_pick" to "Scegli i PDF da unire in fondo","pdf_merge_none" to "Nessun altro PDF trovato qui","pdf_merged_note" to "PDF uniti in fondo alla copia","pdf_split_each" to "Una copia per pagina","pdf_split_at" to "Dividi dopo questa pagina","pdf_split_range" to "Estrai intervallo di pagine","pdf_split_range_hint" to "Esempio: 2-5","pdf_split_done" to "Copie create","pdf_page_ops_hint" to "Riordina, ruota o elimina. Si applica alla copia salvata, originale intatto.","pdf_last_page" to "Ultima pagina rimasta: non si elimina","pdf_no_changes" to "Nessuna modifica da salvare"),
            "en" to mapOf("pdf_pages" to "Pages","pdf_rotate" to "Rotate","pdf_delete_page" to "Delete page","pdf_move_up" to "Move up","pdf_move_down" to "Move down","pdf_merge" to "Merge PDF","pdf_split" to "Split PDF","pdf_merge_pick" to "Choose PDFs to append","pdf_merge_none" to "No other PDF found here","pdf_merged_note" to "PDFs appended to the copy","pdf_split_each" to "One copy per page","pdf_split_at" to "Split after this page","pdf_split_range" to "Extract page range","pdf_split_range_hint" to "Example: 2-5","pdf_split_done" to "Copies created","pdf_page_ops_hint" to "Reorder, rotate or delete. Applies to the saved copy, original untouched.","pdf_last_page" to "Last remaining page: cannot delete","pdf_no_changes" to "No changes to save"),
            "es" to mapOf("pdf_pages" to "Paginas","pdf_rotate" to "Girar","pdf_delete_page" to "Eliminar pagina","pdf_move_up" to "Subir","pdf_move_down" to "Bajar","pdf_merge" to "Unir PDF","pdf_split" to "Dividir PDF","pdf_merge_pick" to "Elige PDF para anadir","pdf_merge_none" to "Ningun otro PDF aqui","pdf_merged_note" to "PDF anadidos a la copia","pdf_split_each" to "Una copia por pagina","pdf_split_at" to "Dividir tras esta pagina","pdf_split_range" to "Extraer rango","pdf_split_range_hint" to "Ejemplo: 2-5","pdf_split_done" to "Copias creadas","pdf_page_ops_hint" to "Reordena, gira o elimina. Se aplica a la copia.","pdf_last_page" to "Ultima pagina: no se elimina","pdf_no_changes" to "Sin cambios"),
            "fr" to mapOf("pdf_pages" to "Pages","pdf_rotate" to "Pivoter","pdf_delete_page" to "Supprimer page","pdf_move_up" to "Monter","pdf_move_down" to "Descendre","pdf_merge" to "Fusionner PDF","pdf_split" to "Diviser PDF","pdf_merge_pick" to "Choisissez les PDF a ajouter","pdf_merge_none" to "Aucun autre PDF ici","pdf_merged_note" to "PDF ajoutes a la copie","pdf_split_each" to "Une copie par page","pdf_split_at" to "Diviser apres cette page","pdf_split_range" to "Extraire une plage","pdf_split_range_hint" to "Exemple : 2-5","pdf_split_done" to "Copies creees","pdf_page_ops_hint" to "Reordonnez, pivotez ou supprimez. Applique a la copie.","pdf_last_page" to "Derniere page : suppression impossible","pdf_no_changes" to "Aucune modification"),
            "de" to mapOf("pdf_pages" to "Seiten","pdf_rotate" to "Drehen","pdf_delete_page" to "Seite loeschen","pdf_move_up" to "Nach oben","pdf_move_down" to "Nach unten","pdf_merge" to "PDF verbinden","pdf_split" to "PDF teilen","pdf_merge_pick" to "PDFs zum Anhaengen waehlen","pdf_merge_none" to "Kein weiteres PDF hier","pdf_merged_note" to "PDFs an Kopie angehaengt","pdf_split_each" to "Eine Kopie pro Seite","pdf_split_at" to "Nach dieser Seite teilen","pdf_split_range" to "Seitenbereich extrahieren","pdf_split_range_hint" to "Beispiel: 2-5","pdf_split_done" to "Kopien erstellt","pdf_page_ops_hint" to "Sortieren, drehen oder loeschen. Gilt fuer die Kopie.","pdf_last_page" to "Letzte Seite: nicht loeschbar","pdf_no_changes" to "Keine Aenderungen"),
            "pt" to mapOf("pdf_pages" to "Paginas","pdf_rotate" to "Rodar","pdf_delete_page" to "Eliminar pagina","pdf_move_up" to "Mover cima","pdf_move_down" to "Mover baixo","pdf_merge" to "Unir PDF","pdf_split" to "Dividir PDF","pdf_merge_pick" to "Escolha PDF para juntar","pdf_merge_none" to "Nenhum outro PDF aqui","pdf_merged_note" to "PDF juntos na copia","pdf_split_each" to "Uma copia por pagina","pdf_split_at" to "Dividir apos esta pagina","pdf_split_range" to "Extrair intervalo","pdf_split_range_hint" to "Exemplo: 2-5","pdf_split_done" to "Copias criadas","pdf_page_ops_hint" to "Reordene, rode ou elimine. Aplica-se a copia.","pdf_last_page" to "Ultima pagina: nao elimina","pdf_no_changes" to "Sem alteracoes")
        )
        private val STRINGS16: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("pdf_edit" to "Modifica PDF","pdf_view" to "Vista","pdf_highlight" to "Evidenzia","pdf_underline" to "Sottolinea","pdf_draw" to "Disegna","pdf_text" to "Testo","pdf_note" to "Nota","pdf_undo" to "Annulla","pdf_redo" to "Ripeti","pdf_save_copy" to "Salva copia","pdf_color" to "Colore","pdf_add_text" to "Testo da inserire","pdf_add_note" to "Nota adesiva","pdf_save_name" to "Nome della copia","pdf_same_folder" to "Stessa cartella","pdf_saved" to "Copia salvata","pdf_save_fail" to "Salvataggio non riuscito","pdf_no_ann" to "Nessuna annotazione da salvare","pdf_discard" to "Annotazioni non salvate. Chiudere e perderle?","pdf_hint" to "Trascina sulla pagina per annotare. Vista: swipe pagine, pizzica per zoomare."),
            "en" to mapOf("pdf_edit" to "Edit PDF","pdf_view" to "View","pdf_highlight" to "Highlight","pdf_underline" to "Underline","pdf_draw" to "Draw","pdf_text" to "Text","pdf_note" to "Note","pdf_undo" to "Undo","pdf_redo" to "Redo","pdf_save_copy" to "Save copy","pdf_color" to "Color","pdf_add_text" to "Text to insert","pdf_add_note" to "Sticky note","pdf_save_name" to "Copy name","pdf_same_folder" to "Same folder","pdf_saved" to "Copy saved","pdf_save_fail" to "Save failed","pdf_no_ann" to "No annotations to save","pdf_discard" to "Unsaved annotations. Close and lose them?","pdf_hint" to "Drag on the page to annotate. View: swipe pages, pinch to zoom."),
            "es" to mapOf("pdf_edit" to "Editar PDF","pdf_view" to "Vista","pdf_highlight" to "Resaltar","pdf_underline" to "Subrayar","pdf_draw" to "Dibujar","pdf_text" to "Texto","pdf_note" to "Nota","pdf_undo" to "Deshacer","pdf_redo" to "Rehacer","pdf_save_copy" to "Guardar copia","pdf_color" to "Color","pdf_add_text" to "Texto a insertar","pdf_add_note" to "Nota adhesiva","pdf_save_name" to "Nombre de la copia","pdf_same_folder" to "Misma carpeta","pdf_saved" to "Copia guardada","pdf_save_fail" to "No se pudo guardar","pdf_no_ann" to "Sin anotaciones","pdf_discard" to "Anotaciones sin guardar. ¿Cerrar y perderlas?","pdf_hint" to "Arrastra en la pagina para anotar."),
            "fr" to mapOf("pdf_edit" to "Modifier PDF","pdf_view" to "Vue","pdf_highlight" to "Surligner","pdf_underline" to "Souligner","pdf_draw" to "Dessiner","pdf_text" to "Texte","pdf_note" to "Note","pdf_undo" to "Annuler","pdf_redo" to "Retablir","pdf_save_copy" to "Enregistrer copie","pdf_color" to "Couleur","pdf_add_text" to "Texte a inserer","pdf_add_note" to "Note adhesive","pdf_save_name" to "Nom de la copie","pdf_same_folder" to "Meme dossier","pdf_saved" to "Copie enregistree","pdf_save_fail" to "Echec enregistrement","pdf_no_ann" to "Aucune annotation","pdf_discard" to "Annotations non enregistrees. Fermer et les perdre ?","pdf_hint" to "Glissez sur la page pour annoter."),
            "de" to mapOf("pdf_edit" to "PDF bearbeiten","pdf_view" to "Ansicht","pdf_highlight" to "Markieren","pdf_underline" to "Unterstreichen","pdf_draw" to "Zeichnen","pdf_text" to "Text","pdf_note" to "Notiz","pdf_undo" to "Rueckgaengig","pdf_redo" to "Wiederholen","pdf_save_copy" to "Kopie speichern","pdf_color" to "Farbe","pdf_add_text" to "Text einfuegen","pdf_add_note" to "Haftnotiz","pdf_save_name" to "Name der Kopie","pdf_same_folder" to "Gleicher Ordner","pdf_saved" to "Kopie gespeichert","pdf_save_fail" to "Speichern fehlgeschlagen","pdf_no_ann" to "Keine Anmerkungen","pdf_discard" to "Ungespeicherte Anmerkungen. Schliessen und verlieren?","pdf_hint" to "Auf der Seite ziehen zum Anmerken."),
            "pt" to mapOf("pdf_edit" to "Editar PDF","pdf_view" to "Vista","pdf_highlight" to "Realcar","pdf_underline" to "Sublinhar","pdf_draw" to "Desenhar","pdf_text" to "Texto","pdf_note" to "Nota","pdf_undo" to "Anular","pdf_redo" to "Refazer","pdf_save_copy" to "Guardar copia","pdf_color" to "Cor","pdf_add_text" to "Texto a inserir","pdf_add_note" to "Nota adesiva","pdf_save_name" to "Nome da copia","pdf_same_folder" to "Mesma pasta","pdf_saved" to "Copia guardada","pdf_save_fail" to "Falha ao guardar","pdf_no_ann" to "Sem anotacoes","pdf_discard" to "Anotacoes nao guardadas. Fechar e perde-las?","pdf_hint" to "Arraste na pagina para anotar.")
        )
        private val STRINGS15: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("pull_refresh" to "Rilascia per aggiornare", "pull_refreshing" to "Aggiornamento\u2026"),
            "en" to mapOf("pull_refresh" to "Release to refresh", "pull_refreshing" to "Refreshing\u2026"),
            "es" to mapOf("pull_refresh" to "Suelta para actualizar", "pull_refreshing" to "Actualizando\u2026"),
            "fr" to mapOf("pull_refresh" to "Relachez pour actualiser", "pull_refreshing" to "Actualisation\u2026"),
            "de" to mapOf("pull_refresh" to "Loslassen zum Aktualisieren", "pull_refreshing" to "Aktualisieren\u2026"),
            "pt" to mapOf("pull_refresh" to "Solte para atualizar", "pull_refreshing" to "A atualizar\u2026")
        )
        private val STRINGS14: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("install_with" to "Installa con\u2026", "install_done" to "App installata", "install_failed" to "Installazione fallita", "install_denied" to "Permesso non concesso: non ho installato nulla", "pdf_page" to "Pagina", "clone_copy" to "Copia APK (non clone)", "clone_full" to "Clone APK completo", "clone_full_msg" to "Nuovo package del clone. Stessa lunghezza consigliata: correggo anche i riferimenti nel codice. Il clone viene rifirmato con chiave Krylo Manager: app con controlli firma, Play Integrity o split possono non installarsi o non partire."),
            "en" to mapOf("install_with" to "Install with\u2026", "install_done" to "App installed", "install_failed" to "Install failed", "install_denied" to "Permission not granted: nothing was installed", "pdf_page" to "Page", "clone_copy" to "Copy APK (not a clone)", "clone_full" to "Full APK clone", "clone_full_msg" to "New package for the clone. Same length recommended: code references are fixed too. The clone is re-signed with a Krylo Manager key: apps with signature checks, Play Integrity or splits may not install or start."),
            "es" to mapOf("install_with" to "Instalar con\u2026", "install_done" to "App instalada", "install_failed" to "Instalacion fallida", "install_denied" to "Permiso no concedido: no se instalo nada", "pdf_page" to "Pagina", "clone_copy" to "Copiar APK (no clon)", "clone_full" to "Clon APK completo", "clone_full_msg" to "Nuevo paquete del clon. Misma longitud recomendada. El clon se vuelve a firmar con clave Krylo Manager: apps con controles de firma o splits pueden no instalarse."),
            "fr" to mapOf("install_with" to "Installer avec\u2026", "install_done" to "App installee", "install_failed" to "Installation echouee", "install_denied" to "Autorisation refusee : rien n'a ete installe", "pdf_page" to "Page", "clone_copy" to "Copier l'APK (pas un clone)", "clone_full" to "Clone APK complet", "clone_full_msg" to "Nouveau package du clone. Meme longueur recommandee. Le clone est re-signe avec une cle Krylo Manager : les apps avec controles de signature ou splits peuvent echouer."),
            "de" to mapOf("install_with" to "Installieren mit\u2026", "install_done" to "App installiert", "install_failed" to "Installation fehlgeschlagen", "install_denied" to "Berechtigung nicht erteilt: nichts installiert", "pdf_page" to "Seite", "clone_copy" to "APK kopieren (kein Klon)", "clone_full" to "Vollstaendiger APK-Klon", "clone_full_msg" to "Neues Paket fuer den Klon. Gleiche Laenge empfohlen. Der Klon wird mit Krylo Manager-Schluessel neu signiert: Apps mit Signaturpruefung oder Splits koennen scheitern."),
            "pt" to mapOf("install_with" to "Instalar com\u2026", "install_done" to "App instalada", "install_failed" to "Instalacao falhou", "install_denied" to "Permissao nao concedida: nada foi instalado", "pdf_page" to "Pagina", "clone_copy" to "Copiar APK (nao e clone)", "clone_full" to "Clone APK completo", "clone_full_msg" to "Novo pacote do clone. Mesmo comprimento recomendado. O clone e assinado com chave Krylo Manager: apps com verificacao de assinatura ou splits podem falhar.")
        )
        private val STRINGS13: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("preview_swipe_hint" to "Scorri a sinistra/destra per cambiare immagine, pizzica per zoomare", "show_more" to "Mostra altri", "archive_back" to "Indietro", "archive_showing" to "Mostrati %1\$d di %2\$d", "archive_unsafe_skipped" to "%1\$d voci non sicure non mostrate", "preview_zoom_hint" to "Pizzica per zoomare, trascina per spostare", "preview_unavailable" to "Anteprima grande non disponibile per questo file"),
            "en" to mapOf("preview_swipe_hint" to "Swipe left/right to change image, pinch to zoom", "show_more" to "Show more", "archive_back" to "Back", "archive_showing" to "Showing %1\$d of %2\$d", "archive_unsafe_skipped" to "%1\$d unsafe entries not shown", "preview_zoom_hint" to "Pinch to zoom, drag to move", "preview_unavailable" to "Large preview not available for this file"),
            "es" to mapOf("preview_swipe_hint" to "Desliza a izquierda/derecha para cambiar de imagen, pellizca para ampliar", "show_more" to "Mostrar más", "archive_back" to "Atrás", "archive_showing" to "Mostrados %1\$d de %2\$d", "archive_unsafe_skipped" to "%1\$d entradas no seguras no mostradas", "preview_zoom_hint" to "Pellizca para ampliar, arrastra para mover", "preview_unavailable" to "Vista previa grande no disponible para este archivo"),
            "fr" to mapOf("preview_swipe_hint" to "Balayez à gauche/droite pour changer d'image, pincez pour zoomer", "show_more" to "Afficher plus", "archive_back" to "Retour", "archive_showing" to "%1\$d sur %2\$d affichés", "archive_unsafe_skipped" to "%1\$d entrées non sûres non affichées", "preview_zoom_hint" to "Pincez pour zoomer, glissez pour déplacer", "preview_unavailable" to "Grand aperçu non disponible pour ce fichier"),
            "de" to mapOf("preview_swipe_hint" to "Links/rechts wischen zum Wechseln, kneifen zum Zoomen", "show_more" to "Mehr anzeigen", "archive_back" to "Zurück", "archive_showing" to "%1\$d von %2\$d angezeigt", "archive_unsafe_skipped" to "%1\$d unsichere Einträge nicht angezeigt", "preview_zoom_hint" to "Zum Zoomen kneifen, zum Verschieben ziehen", "preview_unavailable" to "Große Vorschau für diese Datei nicht verfügbar"),
            "pt" to mapOf("preview_swipe_hint" to "Deslize para a esquerda/direita para mudar de imagem, belisque para ampliar", "show_more" to "Mostrar mais", "archive_back" to "Voltar", "archive_showing" to "Mostrados %1\$d de %2\$d", "archive_unsafe_skipped" to "%1\$d entradas não seguras não mostradas", "preview_zoom_hint" to "Belisque para ampliar, arraste para mover", "preview_unavailable" to "Pré-visualização grande indisponível para este ficheiro")
        )
        private val STRINGS12: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("set_as" to "Imposta come", "set_wallpaper" to "Imposta come sfondo", "wall_home" to "Schermata Home", "wall_lock" to "Schermata di blocco", "wall_both" to "Home e blocco", "wall_system" to "Ritaglia con il sistema\u2026", "wall_done" to "Sfondo impostato", "wall_fail" to "Impossibile impostare lo sfondo", "set_ringtone" to "Imposta come suoneria", "set_notification" to "Imposta come notifica", "set_alarm" to "Imposta come sveglia", "ring_done" to "Impostato", "ring_fail" to "Impossibile impostare", "write_settings_needed" to "Serve il permesso \"Modifica impostazioni di sistema\" per impostare suoneria/notifica/sveglia. Android lo chiede una volta sola: attivalo per Krylo Manager e torno qui, applico subito la scelta.", "write_settings_open" to "Apri impostazioni", "write_settings_denied" to "Permesso non concesso: non ho impostato nulla"),
            "en" to mapOf("set_as" to "Set as", "set_wallpaper" to "Set as wallpaper", "wall_home" to "Home screen", "wall_lock" to "Lock screen", "wall_both" to "Home and lock", "wall_system" to "Crop with system\u2026", "wall_done" to "Wallpaper set", "wall_fail" to "Cannot set wallpaper", "set_ringtone" to "Set as ringtone", "set_notification" to "Set as notification", "set_alarm" to "Set as alarm", "ring_done" to "Set", "ring_fail" to "Cannot set", "write_settings_needed" to "The \"Modify system settings\" permission is needed to set ringtone/notification/alarm. Android asks once: enable it for Krylo Manager and come back, I will apply your choice right away.", "write_settings_open" to "Open settings", "write_settings_denied" to "Permission not granted: nothing was set"),
            "es" to mapOf("set_as" to "Establecer como", "set_wallpaper" to "Establecer como fondo", "wall_home" to "Pantalla de inicio", "wall_lock" to "Pantalla de bloqueo", "wall_both" to "Inicio y bloqueo", "wall_system" to "Recortar con el sistema\u2026", "wall_done" to "Fondo establecido", "wall_fail" to "No se pudo establecer el fondo", "set_ringtone" to "Establecer como tono", "set_notification" to "Establecer como notificación", "set_alarm" to "Establecer como alarma", "ring_done" to "Establecido", "ring_fail" to "No se pudo establecer", "write_settings_needed" to "Se necesita el permiso \"Modificar ajustes del sistema\". Android lo pide una vez: actívalo para Krylo Manager y vuelve, aplicaré tu elección al instante.", "write_settings_open" to "Abrir ajustes", "write_settings_denied" to "Permiso no concedido: no se estableció nada"),
            "fr" to mapOf("set_as" to "Définir comme", "set_wallpaper" to "Définir comme fond d'écran", "wall_home" to "Écran d'accueil", "wall_lock" to "Écran de verrouillage", "wall_both" to "Accueil et verrouillage", "wall_system" to "Recadrer avec le système\u2026", "wall_done" to "Fond d'écran défini", "wall_fail" to "Impossible de définir le fond", "set_ringtone" to "Définir comme sonnerie", "set_notification" to "Définir comme notification", "set_alarm" to "Définir comme alarme", "ring_done" to "Défini", "ring_fail" to "Impossible de définir", "write_settings_needed" to "L'autorisation \"Modifier les paramètres système\" est nécessaire. Android la demande une fois : activez-la pour Krylo Manager et revenez, j'appliquerai votre choix aussitôt.", "write_settings_open" to "Ouvrir les paramètres", "write_settings_denied" to "Autorisation refusée : rien n'a été défini"),
            "de" to mapOf("set_as" to "Festlegen als", "set_wallpaper" to "Als Hintergrund festlegen", "wall_home" to "Startbildschirm", "wall_lock" to "Sperrbildschirm", "wall_both" to "Start und Sperre", "wall_system" to "Mit System zuschneiden\u2026", "wall_done" to "Hintergrund festgelegt", "wall_fail" to "Hintergrund kann nicht festgelegt werden", "set_ringtone" to "Als Klingelton festlegen", "set_notification" to "Als Benachrichtigung festlegen", "set_alarm" to "Als Wecker festlegen", "ring_done" to "Festgelegt", "ring_fail" to "Kann nicht festgelegt werden", "write_settings_needed" to "Die Berechtigung \"Systemeinstellungen ändern\" wird benötigt. Android fragt einmal: für Krylo Manager aktivieren und zurückkommen, ich wende die Wahl sofort an.", "write_settings_open" to "Einstellungen öffnen", "write_settings_denied" to "Berechtigung nicht erteilt: nichts festgelegt"),
            "pt" to mapOf("set_as" to "Definir como", "set_wallpaper" to "Definir como papel de parede", "wall_home" to "Ecrã principal", "wall_lock" to "Ecrã de bloqueio", "wall_both" to "Principal e bloqueio", "wall_system" to "Recortar com o sistema\u2026", "wall_done" to "Papel de parede definido", "wall_fail" to "Não foi possível definir o papel de parede", "set_ringtone" to "Definir como toque", "set_notification" to "Definir como notificação", "set_alarm" to "Definir como alarme", "ring_done" to "Definido", "ring_fail" to "Não foi possível definir", "write_settings_needed" to "É necessária a permissão \"Modificar definições do sistema\". O Android pede uma vez: ative para o Krylo Manager e volte, aplico a escolha de imediato.", "write_settings_open" to "Abrir definições", "write_settings_denied" to "Permissão não concedida: nada foi definido")
        )
        private val STRINGS11: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("qr_scanner" to "Scanner QR", "qr_from_image" to "QR da immagine", "qr_scan_sub" to "Fotocamera di sistema, decodifica locale ZXing: nessun permesso internet", "qr_not_found" to "Nessun QR trovato. Riprova più vicino, con più luce e il codice ben inquadrato.", "qr_result" to "Codice QR", "qr_copy" to "Copia testo", "qr_copied" to "Copiato negli appunti", "qr_open_link" to "Apri collegamento", "qr_save_txt" to "Salva in Download (.txt)", "qr_saved" to "Salvato in Download", "qr_camera_fail" to "Fotocamera non disponibile", "qr_read_image" to "Leggi QR da questa immagine", "qr_wifi" to "Rete Wi-Fi", "plugin_search" to "Cerca plugin", "plugin_none_sub" to "Nessun plugin Krylo Manager installato", "plugin_found_sub" to "plugin Krylo Manager installati: tocca per aprire", "plugin_none_msg" to "Nessun plugin Krylo Manager installato su questo telefono.\n\nUn plugin Krylo Manager è un'app che dichiara nel manifest un'activity con intent-filter:\n\naction: it.spaziolibero.app.action.PLUGIN\ncategory: android.intent.category.DEFAULT\n\nKrylo Manager la troverà qui e potrà aprirla, anche passandole un file dal menu \u22EE.", "plugin_open_fail" to "Impossibile aprire il plugin", "plugin_for_file" to "Apri con plugin Krylo Manager"),
            "en" to mapOf("qr_scanner" to "QR scanner", "qr_from_image" to "QR from image", "qr_scan_sub" to "System camera, local ZXing decoding: no internet permission", "qr_not_found" to "No QR found. Try closer, with more light and the code well framed.", "qr_result" to "QR code", "qr_copy" to "Copy text", "qr_copied" to "Copied to clipboard", "qr_open_link" to "Open link", "qr_save_txt" to "Save to Download (.txt)", "qr_saved" to "Saved to Download", "qr_camera_fail" to "Camera not available", "qr_read_image" to "Read QR from this image", "qr_wifi" to "Wi-Fi network", "plugin_search" to "Search plugins", "plugin_none_sub" to "No Krylo Manager plugin installed", "plugin_found_sub" to "Krylo Manager plugins installed: tap to open", "plugin_none_msg" to "No Krylo Manager plugin installed on this phone.\n\nA Krylo Manager plugin is an app declaring an activity with intent-filter:\n\naction: it.spaziolibero.app.action.PLUGIN\ncategory: android.intent.category.DEFAULT\n\nKrylo Manager will find it here and can open it, also passing it a file from the \u22EE menu.", "plugin_open_fail" to "Cannot open the plugin", "plugin_for_file" to "Open with Krylo Manager plugin"),
            "es" to mapOf("qr_scanner" to "Escáner QR", "qr_from_image" to "QR desde imagen", "qr_scan_sub" to "Cámara del sistema, decodificación local ZXing: sin permiso de internet", "qr_not_found" to "No se encontró ningún QR. Prueba más cerca, con más luz y el código bien encuadrado.", "qr_result" to "Código QR", "qr_copy" to "Copiar texto", "qr_copied" to "Copiado al portapapeles", "qr_open_link" to "Abrir enlace", "qr_save_txt" to "Guardar en Descargas (.txt)", "qr_saved" to "Guardado en Descargas", "qr_camera_fail" to "Cámara no disponible", "qr_read_image" to "Leer QR de esta imagen", "qr_wifi" to "Red Wi-Fi", "plugin_search" to "Buscar plugins", "plugin_none_sub" to "Ningún plugin Krylo Manager instalado", "plugin_found_sub" to "plugins Krylo Manager instalados: toca para abrir", "plugin_none_msg" to "Ningún plugin Krylo Manager instalado en este teléfono.\n\nUn plugin Krylo Manager es una app que declara una activity con intent-filter:\n\naction: it.spaziolibero.app.action.PLUGIN\ncategory: android.intent.category.DEFAULT\n\nKrylo Manager lo encontrará aquí y podrá abrirlo, también pasándole un archivo desde el menú \u22EE.", "plugin_open_fail" to "No se puede abrir el plugin", "plugin_for_file" to "Abrir con plugin Krylo Manager"),
            "fr" to mapOf("qr_scanner" to "Scanner QR", "qr_from_image" to "QR depuis une image", "qr_scan_sub" to "Appareil photo système, décodage local ZXing : aucune autorisation internet", "qr_not_found" to "Aucun QR trouvé. Réessayez de plus près, avec plus de lumière et le code bien cadré.", "qr_result" to "Code QR", "qr_copy" to "Copier le texte", "qr_copied" to "Copié dans le presse-papiers", "qr_open_link" to "Ouvrir le lien", "qr_save_txt" to "Enregistrer dans Téléchargements (.txt)", "qr_saved" to "Enregistré dans Téléchargements", "qr_camera_fail" to "Appareil photo indisponible", "qr_read_image" to "Lire le QR de cette image", "qr_wifi" to "Réseau Wi-Fi", "plugin_search" to "Chercher des plugins", "plugin_none_sub" to "Aucun plugin Krylo Manager installé", "plugin_found_sub" to "plugins Krylo Manager installés : touchez pour ouvrir", "plugin_none_msg" to "Aucun plugin Krylo Manager installé sur ce téléphone.\n\nUn plugin Krylo Manager est une app déclarant une activity avec intent-filter :\n\naction: it.spaziolibero.app.action.PLUGIN\ncategory: android.intent.category.DEFAULT\n\nKrylo Manager le trouvera ici et pourra l'ouvrir, aussi en lui passant un fichier depuis le menu \u22EE.", "plugin_open_fail" to "Impossible d'ouvrir le plugin", "plugin_for_file" to "Ouvrir avec un plugin Krylo Manager"),
            "de" to mapOf("qr_scanner" to "QR-Scanner", "qr_from_image" to "QR aus Bild", "qr_scan_sub" to "Systemkamera, lokale ZXing-Dekodierung: keine Internetberechtigung", "qr_not_found" to "Kein QR gefunden. Näher heran, mehr Licht und Code gut eingerahmt versuchen.", "qr_result" to "QR-Code", "qr_copy" to "Text kopieren", "qr_copied" to "In Zwischenablage kopiert", "qr_open_link" to "Link öffnen", "qr_save_txt" to "In Download speichern (.txt)", "qr_saved" to "In Download gespeichert", "qr_camera_fail" to "Kamera nicht verfügbar", "qr_read_image" to "QR aus diesem Bild lesen", "qr_wifi" to "WLAN-Netz", "plugin_search" to "Plugins suchen", "plugin_none_sub" to "Kein Krylo Manager-Plugin installiert", "plugin_found_sub" to "Krylo Manager-Plugins installiert: tippen zum Öffnen", "plugin_none_msg" to "Kein Krylo Manager-Plugin auf diesem Telefon installiert.\n\nEin Krylo Manager-Plugin ist eine App mit einer Activity mit intent-filter:\n\naction: it.spaziolibero.app.action.PLUGIN\ncategory: android.intent.category.DEFAULT\n\nKrylo Manager findet es hier und kann es öffnen, auch mit einer Datei aus dem \u22EE-Menü.", "plugin_open_fail" to "Plugin kann nicht geöffnet werden", "plugin_for_file" to "Mit Krylo Manager-Plugin öffnen"),
            "pt" to mapOf("qr_scanner" to "Scanner QR", "qr_from_image" to "QR de imagem", "qr_scan_sub" to "Câmara do sistema, descodificação local ZXing: sem permissão de internet", "qr_not_found" to "Nenhum QR encontrado. Tente mais perto, com mais luz e o código bem enquadrado.", "qr_result" to "Código QR", "qr_copy" to "Copiar texto", "qr_copied" to "Copiado para a área de transferência", "qr_open_link" to "Abrir ligação", "qr_save_txt" to "Guardar em Downloads (.txt)", "qr_saved" to "Guardado em Downloads", "qr_camera_fail" to "Câmara indisponível", "qr_read_image" to "Ler QR desta imagem", "qr_wifi" to "Rede Wi-Fi", "plugin_search" to "Procurar plugins", "plugin_none_sub" to "Nenhum plugin Krylo Manager instalado", "plugin_found_sub" to "plugins Krylo Manager instalados: toque para abrir", "plugin_none_msg" to "Nenhum plugin Krylo Manager instalado neste telefone.\n\nUm plugin Krylo Manager é uma app que declara uma activity com intent-filter:\n\naction: it.spaziolibero.app.action.PLUGIN\ncategory: android.intent.category.DEFAULT\n\nO Krylo Manager vai encontrá-lo aqui e pode abri-lo, também passando um ficheiro do menu \u22EE.", "plugin_open_fail" to "Não foi possível abrir o plugin", "plugin_for_file" to "Abrir com plugin Krylo Manager")
        )
        private val STRINGS10: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("places" to "Luoghi", "sort_name" to "nome", "sort_size" to "dimensione", "sort_date" to "data", "here_label" to "Qui", "extract_to" to "Estrai in…", "extract_here_folder" to "Qui, in cartella", "extract_here_plain" to "Qui, senza cartella", "choose_folder" to "Scegli cartella…", "folder_name_in" to "Nome cartella in", "files_exist_in" to "file esistono già in"),
            "en" to mapOf("places" to "Places", "sort_name" to "name", "sort_size" to "size", "sort_date" to "date", "here_label" to "Here", "extract_to" to "Extract to…", "extract_here_folder" to "Here, in folder", "extract_here_plain" to "Here, without folder", "choose_folder" to "Choose folder…", "folder_name_in" to "Folder name in", "files_exist_in" to "files already exist in"),
            "es" to mapOf("places" to "Lugares", "sort_name" to "nombre", "sort_size" to "tamaño", "sort_date" to "fecha", "here_label" to "Aquí", "extract_to" to "Extraer en…", "extract_here_folder" to "Aquí, en carpeta", "extract_here_plain" to "Aquí, sin carpeta", "choose_folder" to "Elegir carpeta…", "folder_name_in" to "Nombre de carpeta en", "files_exist_in" to "archivos ya existen en"),
            "fr" to mapOf("places" to "Lieux", "sort_name" to "nom", "sort_size" to "taille", "sort_date" to "date", "here_label" to "Ici", "extract_to" to "Extraire vers…", "extract_here_folder" to "Ici, dans un dossier", "extract_here_plain" to "Ici, sans dossier", "choose_folder" to "Choisir un dossier…", "folder_name_in" to "Nom du dossier dans", "files_exist_in" to "fichiers existent déjà dans"),
            "de" to mapOf("places" to "Orte", "sort_name" to "Name", "sort_size" to "Größe", "sort_date" to "Datum", "here_label" to "Hier", "extract_to" to "Entpacken nach…", "extract_here_folder" to "Hier, in Ordner", "extract_here_plain" to "Hier, ohne Ordner", "choose_folder" to "Ordner wählen…", "folder_name_in" to "Ordnername in", "files_exist_in" to "Dateien existieren bereits in"),
            "pt" to mapOf("places" to "Locais", "sort_name" to "nome", "sort_size" to "tamanho", "sort_date" to "data", "here_label" to "Aqui", "extract_to" to "Extrair para…", "extract_here_folder" to "Aqui, em pasta", "extract_here_plain" to "Aqui, sem pasta", "choose_folder" to "Escolher pasta…", "folder_name_in" to "Nome da pasta em", "files_exist_in" to "ficheiros já existem em")
        )
        private val STRINGS9: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("root_access_type" to "Tipo di accesso root", "root_access_type_sub" to "Come Krylo Manager chiede i permessi elevati", "root_su" to "SU (KernelSU/Magisk)", "root_shizuku_unavailable" to "Shizuku — non disponibile", "root_shizuku_msg" to "Shizuku non è integrato in Krylo Manager in questa versione: resta attivo SU. Non fingo un accesso che non c'è.", "root_status" to "Stato root", "root_status_unknown" to "Non ancora verificato — tocca per controllare", "root_status_active" to "✓ Root attivo", "root_status_denied" to "Root presente ma non concesso a Krylo Manager", "root_status_none" to "Nessun root su questo telefono", "root_ops_t" to "Operazioni file come root", "root_ops_sub" to "Esegui le operazioni sui file come utente root (KernelSU/Magisk)", "root_data_t" to "Usa per Android/data e obb", "root_data_sub" to "Accesso root alle cartelle protette delle app", "root_explore_data" to "Esplora Android/data come root", "root_explore_obb" to "Esplora Android/obb come root", "root_explore_sub" to "Elenca le cartelle protette (richiede root concesso)", "root_selinux" to "Risolvi contesto SELinux", "root_selinux_sub" to "Ripristina il contesto SELinux predefinito (restorecon) dopo la copia in /data, /system, /sys o Android/data-obb", "root_enable_first" to "Attiva prima le operazioni root qui sopra", "root_unavailable" to "Root non disponibile su questo telefono.", "root_empty" to "Cartella vuota o non accessibile.", "root_active_msg" to "✓ Root attivo", "root_denied_msg" to "Root non concesso. Se il telefono è rootato, approva la richiesta in KernelSU/Magisk e riprova.", "root_none_msg" to "Nessun root su questo telefono: normale sui telefoni non rootati. Krylo Manager funziona comunque sulla memoria interna."),
            "en" to mapOf("root_access_type" to "Root access type", "root_access_type_sub" to "How Krylo Manager requests elevated permissions", "root_su" to "SU (KernelSU/Magisk)", "root_shizuku_unavailable" to "Shizuku — not available", "root_shizuku_msg" to "Shizuku is not integrated in Krylo Manager in this version: SU stays active. I won't fake access that isn't there.", "root_status" to "Root status", "root_status_unknown" to "Not checked yet — tap to check", "root_status_active" to "✓ Root active", "root_status_denied" to "Root present but not granted to Krylo Manager", "root_status_none" to "No root on this phone", "root_ops_t" to "File operations as root", "root_ops_sub" to "Run file operations as root user (KernelSU/Magisk)", "root_data_t" to "Use for Android/data and obb", "root_data_sub" to "Root access to protected app folders", "root_explore_data" to "Explore Android/data as root", "root_explore_obb" to "Explore Android/obb as root", "root_explore_sub" to "List protected folders (requires granted root)", "root_selinux" to "Fix SELinux context", "root_selinux_sub" to "Restore the default SELinux context (restorecon) after copying to /data, /system, /sys or Android/data-obb", "root_enable_first" to "Enable root operations above first", "root_unavailable" to "Root not available on this phone.", "root_empty" to "Empty or inaccessible folder.", "root_active_msg" to "✓ Root active", "root_denied_msg" to "Root not granted. If the phone is rooted, approve the request in KernelSU/Magisk and try again.", "root_none_msg" to "No root on this phone: normal on non-rooted phones. Krylo Manager still works on internal storage."),
            "es" to mapOf("root_access_type" to "Tipo de acceso root", "root_access_type_sub" to "Cómo Krylo Manager pide permisos elevados", "root_su" to "SU (KernelSU/Magisk)", "root_shizuku_unavailable" to "Shizuku — no disponible", "root_shizuku_msg" to "Shizuku no está integrado en Krylo Manager en esta versión: SU sigue activo. No finjo un acceso que no existe.", "root_status" to "Estado root", "root_status_unknown" to "Sin comprobar — toca para comprobar", "root_status_active" to "✓ Root activo", "root_status_denied" to "Root presente pero no concedido a Krylo Manager", "root_status_none" to "Sin root en este teléfono", "root_ops_t" to "Operaciones de archivos como root", "root_ops_sub" to "Ejecuta operaciones como root (KernelSU/Magisk)", "root_data_t" to "Usar para Android/data y obb", "root_data_sub" to "Acceso root a carpetas protegidas de apps", "root_explore_data" to "Explorar Android/data como root", "root_explore_obb" to "Explorar Android/obb como root", "root_explore_sub" to "Lista carpetas protegidas (requiere root concedido)", "root_selinux" to "Corregir contexto SELinux", "root_selinux_sub" to "Restaura el contexto SELinux predeterminado (restorecon) tras copiar a /data, /system, /sys o Android/data-obb", "root_enable_first" to "Activa primero las operaciones root arriba", "root_unavailable" to "Root no disponible en este teléfono.", "root_empty" to "Carpeta vacía o inaccesible.", "root_active_msg" to "✓ Root activo", "root_denied_msg" to "Root no concedido. Si el teléfono está rooteado, aprueba la solicitud en KernelSU/Magisk y reintenta.", "root_none_msg" to "Sin root en este teléfono: normal en teléfonos no rooteados. Krylo Manager funciona igual en el almacenamiento interno."),
            "fr" to mapOf("root_access_type" to "Type d'accès root", "root_access_type_sub" to "Comment Krylo Manager demande les droits élevés", "root_su" to "SU (KernelSU/Magisk)", "root_shizuku_unavailable" to "Shizuku — non disponible", "root_shizuku_msg" to "Shizuku n'est pas intégré à Krylo Manager dans cette version : SU reste actif. Je ne simule pas un accès inexistant.", "root_status" to "État root", "root_status_unknown" to "Pas encore vérifié — touchez pour vérifier", "root_status_active" to "✓ Root actif", "root_status_denied" to "Root présent mais non accordé à Krylo Manager", "root_status_none" to "Aucun root sur ce téléphone", "root_ops_t" to "Opérations fichiers en root", "root_ops_sub" to "Exécuter les opérations en root (KernelSU/Magisk)", "root_data_t" to "Utiliser pour Android/data et obb", "root_data_sub" to "Accès root aux dossiers protégés des apps", "root_explore_data" to "Explorer Android/data en root", "root_explore_obb" to "Explorer Android/obb en root", "root_explore_sub" to "Lister les dossiers protégés (root accordé requis)", "root_selinux" to "Corriger le contexte SELinux", "root_selinux_sub" to "Restaurer le contexte SELinux par défaut (restorecon) après copie vers /data, /system, /sys ou Android/data-obb", "root_enable_first" to "Activez d'abord les opérations root ci-dessus", "root_unavailable" to "Root non disponible sur ce téléphone.", "root_empty" to "Dossier vide ou inaccessible.", "root_active_msg" to "✓ Root actif", "root_denied_msg" to "Root non accordé. Si le téléphone est rooté, approuvez la demande dans KernelSU/Magisk et réessayez.", "root_none_msg" to "Aucun root sur ce téléphone : normal sur les téléphones non rootés. Krylo Manager fonctionne quand même sur le stockage interne."),
            "de" to mapOf("root_access_type" to "Root-Zugriffsart", "root_access_type_sub" to "Wie Krylo Manager erhöhte Rechte anfordert", "root_su" to "SU (KernelSU/Magisk)", "root_shizuku_unavailable" to "Shizuku — nicht verfügbar", "root_shizuku_msg" to "Shizuku ist in dieser Version nicht in Krylo Manager integriert: SU bleibt aktiv. Ich täusche keinen Zugriff vor.", "root_status" to "Root-Status", "root_status_unknown" to "Noch nicht geprüft — tippen zum Prüfen", "root_status_active" to "✓ Root aktiv", "root_status_denied" to "Root vorhanden, aber Krylo Manager nicht gewährt", "root_status_none" to "Kein Root auf diesem Telefon", "root_ops_t" to "Dateioperationen als Root", "root_ops_sub" to "Operationen als Root ausführen (KernelSU/Magisk)", "root_data_t" to "Für Android/data und obb nutzen", "root_data_sub" to "Root-Zugriff auf geschützte App-Ordner", "root_explore_data" to "Android/data als Root erkunden", "root_explore_obb" to "Android/obb als Root erkunden", "root_explore_sub" to "Geschützte Ordner listen (gewährtes Root nötig)", "root_selinux" to "SELinux-Kontext korrigieren", "root_selinux_sub" to "Standard-SELinux-Kontext (restorecon) nach Kopie nach /data, /system, /sys oder Android/data-obb wiederherstellen", "root_enable_first" to "Zuerst Root-Operationen oben aktivieren", "root_unavailable" to "Root auf diesem Telefon nicht verfügbar.", "root_empty" to "Leerer oder unzugänglicher Ordner.", "root_active_msg" to "✓ Root aktiv", "root_denied_msg" to "Root nicht gewährt. Falls gerootet, Anfrage in KernelSU/Magisk genehmigen und erneut versuchen.", "root_none_msg" to "Kein Root auf diesem Telefon: normal bei nicht gerooteten Geräten. Krylo Manager funktioniert trotzdem im internen Speicher."),
            "pt" to mapOf("root_access_type" to "Tipo de acesso root", "root_access_type_sub" to "Como o Krylo Manager pede permissões elevadas", "root_su" to "SU (KernelSU/Magisk)", "root_shizuku_unavailable" to "Shizuku — não disponível", "root_shizuku_msg" to "O Shizuku não está integrado no Krylo Manager nesta versão: o SU continua ativo. Não finjo um acesso que não existe.", "root_status" to "Estado root", "root_status_unknown" to "Ainda não verificado — toque para verificar", "root_status_active" to "✓ Root ativo", "root_status_denied" to "Root presente mas não concedido ao Krylo Manager", "root_status_none" to "Sem root neste telefone", "root_ops_t" to "Operações de ficheiros como root", "root_ops_sub" to "Executar operações como root (KernelSU/Magisk)", "root_data_t" to "Usar para Android/data e obb", "root_data_sub" to "Acesso root a pastas protegidas de apps", "root_explore_data" to "Explorar Android/data como root", "root_explore_obb" to "Explorar Android/obb como root", "root_explore_sub" to "Listar pastas protegidas (requer root concedido)", "root_selinux" to "Corrigir contexto SELinux", "root_selinux_sub" to "Restaurar o contexto SELinux predefinido (restorecon) após copiar para /data, /system, /sys ou Android/data-obb", "root_enable_first" to "Ative primeiro as operações root acima", "root_unavailable" to "Root não disponível neste telefone.", "root_empty" to "Pasta vazia ou inacessível.", "root_active_msg" to "✓ Root ativo", "root_denied_msg" to "Root não concedido. Se o telefone tiver root, aprove o pedido no KernelSU/Magisk e tente de novo.", "root_none_msg" to "Sem root neste telefone: normal em telefones sem root. O Krylo Manager funciona na mesma no armazenamento interno.")
        )
        private val STRINGS8: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("add_bookmark_named" to "Aggiungi segnalibro", "remove_bookmark_named" to "Rimuovi segnalibro", "bookmarks_empty_hint" to "Segnalibri: salva qui le cartelle che usi spesso", "remove_bookmark_q" to "Rimuovere il segnalibro?", "zip_charset" to "Codifica caratteri ZIP", "zip_charset_sub" to "Per nomi file negli ZIP non UTF-8 (vecchi archivi Windows)", "pipe_targz" to "Estrai tar.gz in sequenza (pipe)", "pipe_targz_sub" to "Estrae .tar.gz/.tgz direttamente, senza file .tar intermedio"),
            "en" to mapOf("add_bookmark_named" to "Add bookmark", "remove_bookmark_named" to "Remove bookmark", "bookmarks_empty_hint" to "Bookmarks: save folders you use often here", "remove_bookmark_q" to "Remove bookmark?", "zip_charset" to "ZIP character encoding", "zip_charset_sub" to "For file names in non-UTF-8 ZIPs (old Windows archives)", "pipe_targz" to "Extract tar.gz in sequence (pipe)", "pipe_targz_sub" to "Extracts .tar.gz/.tgz directly, no intermediate .tar file"),
            "es" to mapOf("add_bookmark_named" to "Añadir marcador", "remove_bookmark_named" to "Quitar marcador", "bookmarks_empty_hint" to "Marcadores: guarda aquí tus carpetas frecuentes", "remove_bookmark_q" to "¿Quitar el marcador?", "zip_charset" to "Codificación ZIP", "zip_charset_sub" to "Para nombres en ZIP no UTF-8 (archivos Windows antiguos)", "pipe_targz" to "Extraer tar.gz en secuencia (pipe)", "pipe_targz_sub" to "Extrae .tar.gz/.tgz directamente, sin .tar intermedio"),
            "fr" to mapOf("add_bookmark_named" to "Ajouter un signet", "remove_bookmark_named" to "Retirer le signet", "bookmarks_empty_hint" to "Signets : enregistrez vos dossiers fréquents", "remove_bookmark_q" to "Retirer le signet ?", "zip_charset" to "Encodage ZIP", "zip_charset_sub" to "Pour les noms dans les ZIP non UTF-8 (anciens Windows)", "pipe_targz" to "Extraire tar.gz en séquence (pipe)", "pipe_targz_sub" to "Extrait .tar.gz/.tgz directement, sans .tar intermédiaire"),
            "de" to mapOf("add_bookmark_named" to "Lesezeichen hinzufügen", "remove_bookmark_named" to "Lesezeichen entfernen", "bookmarks_empty_hint" to "Lesezeichen: häufige Ordner hier speichern", "remove_bookmark_q" to "Lesezeichen entfernen?", "zip_charset" to "ZIP-Zeichenkodierung", "zip_charset_sub" to "Für Dateinamen in Nicht-UTF-8-ZIPs (alte Windows-Archive)", "pipe_targz" to "tar.gz nacheinander entpacken (Pipe)", "pipe_targz_sub" to "Entpackt .tar.gz/.tgz direkt, ohne .tar-Zwischendatei"),
            "pt" to mapOf("add_bookmark_named" to "Adicionar marcador", "remove_bookmark_named" to "Remover marcador", "bookmarks_empty_hint" to "Marcadores: guarde aqui as pastas frequentes", "remove_bookmark_q" to "Remover o marcador?", "zip_charset" to "Codificação ZIP", "zip_charset_sub" to "Para nomes em ZIP não UTF-8 (arquivos Windows antigos)", "pipe_targz" to "Extrair tar.gz em sequência (pipe)", "pipe_targz_sub" to "Extrai .tar.gz/.tgz diretamente, sem .tar intermédio")
        )
        private val STRINGS7: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("archive_thumbs" to "Miniature negli archivi", "archive_thumbs_sub" to "Mostra le miniature delle immagini dentro gli ZIP", "open_archive_external" to "Apri archivio con programma esterno", "open_archive_external_sub" to "Tocca un archivio per aprirlo con un'altra app invece del menu Krylo Manager", "open_external" to "Apri con programma esterno", "icon_theme" to "Tema icone filesystem", "icon_theme_sub" to "Stile e tinta delle icone di file e cartelle", "icon_flat" to "Piatto", "icon_minimal" to "Minimal", "no_external_app" to "Nessun programma esterno per questo archivio", "archive_unsupported" to "Questo archivio usa una compressione non supportata da Krylo Manager. Puoi aprirlo con un altro programma.", "archive_invalid" to "Archivio non leggibile o danneggiato.", "archive_encrypted" to "Archivio protetto da password: Krylo Manager non puo aprirlo."),
            "en" to mapOf("archive_thumbs" to "Thumbnails in archives", "archive_thumbs_sub" to "Show thumbnails of images inside ZIPs", "open_archive_external" to "Open archive with external app", "open_archive_external_sub" to "Tap an archive to open it with another app instead of the Krylo Manager menu", "open_external" to "Open with external app", "icon_theme" to "Filesystem icon theme", "icon_theme_sub" to "Style and tint of file and folder icons", "icon_flat" to "Flat", "icon_minimal" to "Minimal", "no_external_app" to "No external app for this archive", "archive_unsupported" to "This archive uses compression Krylo Manager does not support. You can open it with another app.", "archive_invalid" to "Archive unreadable or damaged.", "archive_encrypted" to "Password-protected archive: Krylo Manager cannot open it."),
            "es" to mapOf("archive_thumbs" to "Miniaturas en archivos", "archive_thumbs_sub" to "Muestra miniaturas de las imágenes dentro de los ZIP", "open_archive_external" to "Abrir archivo con app externa", "open_archive_external_sub" to "Toca un archivo para abrirlo con otra app en vez del menú de Krylo Manager", "open_external" to "Abrir con app externa", "icon_theme" to "Tema de iconos del sistema de archivos", "icon_theme_sub" to "Estilo y tinte de los iconos de archivos y carpetas", "icon_flat" to "Plano", "icon_minimal" to "Minimalista", "no_external_app" to "Sin app externa para este archivo", "archive_unsupported" to "Este archivo usa una compresion no compatible con Krylo Manager. Puedes abrirlo con otra app.", "archive_invalid" to "Archivo ilegible o danado.", "archive_encrypted" to "Archivo protegido con contrasena: Krylo Manager no puede abrirlo."),
            "fr" to mapOf("archive_thumbs" to "Vignettes dans les archives", "archive_thumbs_sub" to "Afficher les vignettes des images dans les ZIP", "open_archive_external" to "Ouvrir l'archive avec une app externe", "open_archive_external_sub" to "Touchez une archive pour l'ouvrir avec une autre app au lieu du menu Krylo Manager", "open_external" to "Ouvrir avec une app externe", "icon_theme" to "Thème d'icônes du système de fichiers", "icon_theme_sub" to "Style et teinte des icônes de fichiers et dossiers", "icon_flat" to "Plat", "icon_minimal" to "Minimal", "no_external_app" to "Aucune app externe pour cette archive", "archive_unsupported" to "Cette archive utilise une compression non prise en charge par Krylo Manager. Ouvrez-la avec une autre app.", "archive_invalid" to "Archive illisible ou endommagee.", "archive_encrypted" to "Archive protegee par mot de passe : Krylo Manager ne peut pas l ouvrir."),
            "de" to mapOf("archive_thumbs" to "Miniaturen in Archiven", "archive_thumbs_sub" to "Miniaturen der Bilder in ZIPs anzeigen", "open_archive_external" to "Archiv mit externer App öffnen", "open_archive_external_sub" to "Tippe auf ein Archiv, um es statt mit dem Krylo Manager-Menü mit einer anderen App zu öffnen", "open_external" to "Mit externer App öffnen", "icon_theme" to "Dateisystem-Symbolthema", "icon_theme_sub" to "Stil und Färbung der Datei- und Ordnersymbole", "icon_flat" to "Flach", "icon_minimal" to "Minimal", "no_external_app" to "Keine externe App für dieses Archiv", "archive_unsupported" to "Dieses Archiv nutzt eine von Krylo Manager nicht unterstutzte Kompression. Offne es mit einer anderen App.", "archive_invalid" to "Archiv unlesbar oder beschadigt.", "archive_encrypted" to "Passwortgeschutztes Archiv: Krylo Manager kann es nicht offnen."),
            "pt" to mapOf("archive_thumbs" to "Miniaturas nos arquivos", "archive_thumbs_sub" to "Mostrar miniaturas das imagens dentro dos ZIP", "open_archive_external" to "Abrir arquivo com app externa", "open_archive_external_sub" to "Toque num arquivo para o abrir com outra app em vez do menu Krylo Manager", "open_external" to "Abrir com app externa", "icon_theme" to "Tema de ícones do sistema de ficheiros", "icon_theme_sub" to "Estilo e tinta dos ícones de ficheiros e pastas", "icon_flat" to "Plano", "icon_minimal" to "Minimal", "no_external_app" to "Sem app externa para este arquivo", "archive_unsupported" to "Este arquivo usa compressao nao suportada pelo Krylo Manager. Abra-o com outra app.", "archive_invalid" to "Arquivo ilegivel ou danificado.", "archive_encrypted" to "Arquivo protegido por palavra-passe: o Krylo Manager nao consegue abri-lo."),
        )
        private val STRINGS6: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("square_thumbs" to "Miniature quadrate", "square_thumbs_sub" to "Miniature ritagliate a quadrato nelle liste e nella griglia", "view_mode" to "Modalità elenco", "view_mode_sub" to "Elenco o griglia nella lista file", "view_list" to "Elenco", "view_grid" to "Griglia", "bookmarks" to "Segnalibri", "bookmarks_panel" to "Pannello Segnalibri", "bookmarks_panel_sub" to "Mostra i segnalibri sopra la lista file", "add_bookmark" to "Aggiungi ai segnalibri", "remove_bookmark" to "Rimuovi dai segnalibri", "bookmark_added" to "Segnalibro aggiunto", "bookmark_removed" to "Segnalibro rimosso", "no_bookmarks" to "Nessun segnalibro: aggiungi la cartella corrente", "bg_color" to "Sfondo", "bg_color_sub" to "Colore di sfondo dell'app (Predefinito = Monet)", "bg_default" to "Predefinito", "color_pink" to "Rosa", "color_purple" to "Viola"),
            "en" to mapOf("square_thumbs" to "Square thumbnails", "square_thumbs_sub" to "Square-cropped thumbnails in lists and grid", "view_mode" to "List mode", "view_mode_sub" to "List or grid in the file list", "view_list" to "List", "view_grid" to "Grid", "bookmarks" to "Bookmarks", "bookmarks_panel" to "Bookmarks panel", "bookmarks_panel_sub" to "Show bookmarks above the file list", "add_bookmark" to "Add to bookmarks", "remove_bookmark" to "Remove from bookmarks", "bookmark_added" to "Bookmark added", "bookmark_removed" to "Bookmark removed", "no_bookmarks" to "No bookmarks yet: add the current folder", "bg_color" to "Background", "bg_color_sub" to "App background color (Default = Monet)", "bg_default" to "Default", "color_pink" to "Pink", "color_purple" to "Purple"),
            "es" to mapOf("square_thumbs" to "Miniaturas cuadradas", "square_thumbs_sub" to "Miniaturas recortadas en cuadrado en listas y cuadrícula", "view_mode" to "Modo de lista", "view_mode_sub" to "Lista o cuadrícula en la lista de archivos", "view_list" to "Lista", "view_grid" to "Cuadrícula", "bookmarks" to "Marcadores", "bookmarks_panel" to "Panel de marcadores", "bookmarks_panel_sub" to "Muestra los marcadores sobre la lista de archivos", "add_bookmark" to "Añadir a marcadores", "remove_bookmark" to "Quitar de marcadores", "bookmark_added" to "Marcador añadido", "bookmark_removed" to "Marcador eliminado", "no_bookmarks" to "Sin marcadores: añade la carpeta actual", "bg_color" to "Fondo", "bg_color_sub" to "Color de fondo de la app (Predeterminado = Monet)", "bg_default" to "Predeterminado", "color_pink" to "Rosa", "color_purple" to "Morado"),
            "fr" to mapOf("square_thumbs" to "Vignettes carrées", "square_thumbs_sub" to "Vignettes recadrées en carré dans les listes et la grille", "view_mode" to "Mode liste", "view_mode_sub" to "Liste ou grille dans la liste des fichiers", "view_list" to "Liste", "view_grid" to "Grille", "bookmarks" to "Signets", "bookmarks_panel" to "Panneau Signets", "bookmarks_panel_sub" to "Afficher les signets au-dessus de la liste des fichiers", "add_bookmark" to "Ajouter aux signets", "remove_bookmark" to "Retirer des signets", "bookmark_added" to "Signet ajouté", "bookmark_removed" to "Signet retiré", "no_bookmarks" to "Aucun signet : ajoutez le dossier actuel", "bg_color" to "Arrière-plan", "bg_color_sub" to "Couleur d'arrière-plan de l'app (Par défaut = Monet)", "bg_default" to "Par défaut", "color_pink" to "Rose", "color_purple" to "Violet"),
            "de" to mapOf("square_thumbs" to "Quadratische Miniaturen", "square_thumbs_sub" to "Quadratisch zugeschnittene Miniaturen in Listen und Raster", "view_mode" to "Listenmodus", "view_mode_sub" to "Liste oder Raster in der Dateiliste", "view_list" to "Liste", "view_grid" to "Raster", "bookmarks" to "Lesezeichen", "bookmarks_panel" to "Lesezeichen-Leiste", "bookmarks_panel_sub" to "Lesezeichen über der Dateiliste anzeigen", "add_bookmark" to "Zu Lesezeichen hinzufügen", "remove_bookmark" to "Aus Lesezeichen entfernen", "bookmark_added" to "Lesezeichen hinzugefügt", "bookmark_removed" to "Lesezeichen entfernt", "no_bookmarks" to "Keine Lesezeichen: aktuellen Ordner hinzufügen", "bg_color" to "Hintergrund", "bg_color_sub" to "Hintergrundfarbe der App (Standard = Monet)", "bg_default" to "Standard", "color_pink" to "Rosa", "color_purple" to "Violett"),
            "pt" to mapOf("square_thumbs" to "Miniaturas quadradas", "square_thumbs_sub" to "Miniaturas recortadas em quadrado nas listas e na grelha", "view_mode" to "Modo de lista", "view_mode_sub" to "Lista ou grelha na lista de ficheiros", "view_list" to "Lista", "view_grid" to "Grelha", "bookmarks" to "Marcadores", "bookmarks_panel" to "Painel de marcadores", "bookmarks_panel_sub" to "Mostrar os marcadores acima da lista de ficheiros", "add_bookmark" to "Adicionar aos marcadores", "remove_bookmark" to "Remover dos marcadores", "bookmark_added" to "Marcador adicionado", "bookmark_removed" to "Marcador removido", "no_bookmarks" to "Sem marcadores: adicione a pasta atual", "bg_color" to "Fundo", "bg_color_sub" to "Cor de fundo da app (Predefinição = Monet)", "bg_default" to "Predefinição", "color_pink" to "Rosa", "color_purple" to "Roxo"),
        )
        private val STRINGS5: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("confirm_overwrite_sub" to "Chiede conferma prima di sovrascrivere un file", "delete_after_zip" to "Elimina dopo la compressione", "delete_after_zip_sub" to "Cancella gli originali dopo aver creato lo ZIP", "paste_interactive" to "Incolla interattivo", "paste_interactive_sub" to "Scegli la cartella di destinazione quando incolli", "confirm_interrupt" to "Conferma interruzione", "confirm_interrupt_sub" to "Chiede conferma se esci durante un'operazione in corso", "back_action" to "Azione pulsante Indietro", "back_action_sub" to "Cosa fa Indietro mentre navighi nelle cartelle", "parent_folder" to "Cartella superiore", "back_home" to "Vai alla Home", "back_exit" to "Chiudi l'app", "archive_folder_dedicated" to "Cartella archivi dedicata", "archive_folder_dedicated_sub" to "I nuovi ZIP vanno nella cartella scelta qui sotto", "archive_folder_row" to "Cartella per gli archivi", "custom_path" to "Percorso personalizzato…", "archive_folder_path" to "Percorso cartella archivi", "animations_sub" to "Attiva o disattiva le animazioni", "fast_scroll_sub" to "Mostra il cursore di scorrimento rapido", "font_size" to "Dimensione carattere", "font_size_sub" to "Imposta la dimensione del carattere in tutta l'app", "size_small" to "Piccola", "size_normal" to "Normale", "size_large" to "Grande", "list_size" to "Dimensione lista voci", "list_size_sub" to "Imposta la dimensione delle voci nella lista file", "size_compact" to "Compatta", "fab_transparent" to "FAB semi-trasparente", "fab_transparent_sub" to "Bottone + semi-trasparente", "folder_color" to "Colore della cartella", "folder_color_sub" to "Colore delle icone cartella", "color_blue" to "Azzurro", "color_green" to "Verde", "color_orange" to "Arancio", "show_size_sub" to "Mostra la dimensione dei file", "show_date_sub" to "Mostra la data di ultima modifica", "previews_sub" to "Mostra le miniature di foto e video", "show_time" to "Mostra ora", "show_time_sub" to "Mostra l'ora di ultima modifica, separata dalla data", "pdf_preview" to "Anteprima PDF", "pdf_preview_sub" to "Mostra la prima pagina dei PDF nelle miniature", "music_covers" to "Copertine musicali", "music_covers_sub" to "Mostra la copertina dei file musicali", "dotdot_use" to "Usa la voce \"..\"", "dotdot_use_sub" to "Usa la voce \"..\" per salire di livello", "sort_desc_sub" to "Inverti l'ordine dei file", "open_from_archive" to "Apri file dall'archivio", "open_from_archive_sub" to "Tocca un file dentro lo ZIP per aprirlo senza estrarre tutto", "zip_level" to "ZIP - Livello di compressione", "zip_level_sub" to "Da 0 (nessuna) a 9 (massima)", "zip_level_title" to "Livello compressione ZIP", "enable_open_archive_toast" to "Attiva \"Apri file dall'archivio\" in Impostazioni → Compressione", "opening_archive" to "Apertura dall'archivio…", "interrupt_msg" to "Un'operazione è in corso. Uscire ora può lasciarla incompleta.", "interrupt_continue" to "Continua operazione", "interrupt_exit" to "Esci comunque"),
            "en" to mapOf("confirm_overwrite_sub" to "Asks before overwriting a file", "delete_after_zip" to "Delete after compression", "delete_after_zip_sub" to "Deletes originals after creating the ZIP", "paste_interactive" to "Interactive paste", "paste_interactive_sub" to "Choose the destination folder when pasting", "confirm_interrupt" to "Confirm interruption", "confirm_interrupt_sub" to "Asks for confirmation if you exit during an operation", "back_action" to "Back button action", "back_action_sub" to "What Back does while browsing folders", "parent_folder" to "Parent folder", "back_home" to "Go to Home", "back_exit" to "Close the app", "archive_folder_dedicated" to "Dedicated archive folder", "archive_folder_dedicated_sub" to "New ZIPs go to the folder chosen below", "archive_folder_row" to "Folder for archives", "custom_path" to "Custom path…", "archive_folder_path" to "Archive folder path", "animations_sub" to "Turn animations on or off", "fast_scroll_sub" to "Show the fast-scroll thumb", "font_size" to "Font size", "font_size_sub" to "Set the font size across the app", "size_small" to "Small", "size_normal" to "Normal", "size_large" to "Large", "list_size" to "List item size", "list_size_sub" to "Set the size of items in the file list", "size_compact" to "Compact", "fab_transparent" to "Semi-transparent FAB", "fab_transparent_sub" to "Semi-transparent + button", "folder_color" to "Folder color", "folder_color_sub" to "Color of folder icons", "color_blue" to "Light blue", "color_green" to "Green", "color_orange" to "Orange", "show_size_sub" to "Show file sizes", "show_date_sub" to "Show the last modified date", "previews_sub" to "Show photo and video thumbnails", "show_time" to "Show time", "show_time_sub" to "Show the last modified time, separate from the date", "pdf_preview" to "PDF preview", "pdf_preview_sub" to "Show the first PDF page in thumbnails", "music_covers" to "Music covers", "music_covers_sub" to "Show cover art for music files", "dotdot_use" to "Use the \"..\" entry", "dotdot_use_sub" to "Use the \"..\" entry to go up a level", "sort_desc_sub" to "Reverse the file order", "open_from_archive" to "Open files from archive", "open_from_archive_sub" to "Tap a file inside the ZIP to open it without extracting everything", "zip_level" to "ZIP - Compression level", "zip_level_sub" to "From 0 (none) to 9 (maximum)", "zip_level_title" to "ZIP compression level", "enable_open_archive_toast" to "Enable \"Open files from archive\" in Settings → Compression", "opening_archive" to "Opening from archive…", "interrupt_msg" to "An operation is in progress. Exiting now may leave it incomplete.", "interrupt_continue" to "Continue operation", "interrupt_exit" to "Exit anyway"),
            "es" to mapOf("confirm_overwrite_sub" to "Pide confirmación antes de sobrescribir un archivo", "delete_after_zip" to "Eliminar tras comprimir", "delete_after_zip_sub" to "Borra los originales tras crear el ZIP", "paste_interactive" to "Pegado interactivo", "paste_interactive_sub" to "Elige la carpeta de destino al pegar", "confirm_interrupt" to "Confirmar interrupción", "confirm_interrupt_sub" to "Pide confirmación si sales durante una operación", "back_action" to "Acción del botón Atrás", "back_action_sub" to "Qué hace Atrás al navegar por carpetas", "parent_folder" to "Carpeta superior", "back_home" to "Ir a Inicio", "back_exit" to "Cerrar la app", "archive_folder_dedicated" to "Carpeta dedicada para archivos", "archive_folder_dedicated_sub" to "Los ZIP nuevos van a la carpeta elegida abajo", "archive_folder_row" to "Carpeta para los archivos", "custom_path" to "Ruta personalizada…", "archive_folder_path" to "Ruta de la carpeta de archivos", "animations_sub" to "Activa o desactiva las animaciones", "fast_scroll_sub" to "Muestra el control de desplazamiento rápido", "font_size" to "Tamaño de letra", "font_size_sub" to "Ajusta el tamaño de letra en toda la app", "size_small" to "Pequeña", "size_normal" to "Normal", "size_large" to "Grande", "list_size" to "Tamaño de elementos de lista", "list_size_sub" to "Ajusta el tamaño de los elementos en la lista de archivos", "size_compact" to "Compacta", "fab_transparent" to "FAB semitransparente", "fab_transparent_sub" to "Botón + semitransparente", "folder_color" to "Color de la carpeta", "folder_color_sub" to "Color de los iconos de carpeta", "color_blue" to "Azul claro", "color_green" to "Verde", "color_orange" to "Naranja", "show_size_sub" to "Muestra el tamaño de los archivos", "show_date_sub" to "Muestra la fecha de última modificación", "previews_sub" to "Muestra miniaturas de fotos y vídeos", "show_time" to "Mostrar hora", "show_time_sub" to "Muestra la hora de última modificación, separada de la fecha", "pdf_preview" to "Vista previa de PDF", "pdf_preview_sub" to "Muestra la primera página de los PDF en miniaturas", "music_covers" to "Portadas musicales", "music_covers_sub" to "Muestra la portada de los archivos musicales", "dotdot_use" to "Usar la entrada \"..\"", "dotdot_use_sub" to "Usar la entrada \"..\" para subir un nivel", "sort_desc_sub" to "Invertir el orden de los archivos", "open_from_archive" to "Abrir archivos desde el ZIP", "open_from_archive_sub" to "Toca un archivo dentro del ZIP para abrirlo sin extraer todo", "zip_level" to "ZIP - Nivel de compresión", "zip_level_sub" to "De 0 (ninguna) a 9 (máxima)", "zip_level_title" to "Nivel de compresión ZIP", "enable_open_archive_toast" to "Activa \"Abrir archivos desde el ZIP\" en Ajustes → Compresión", "opening_archive" to "Abriendo desde el ZIP…", "interrupt_msg" to "Hay una operación en curso. Salir ahora puede dejarla incompleta.", "interrupt_continue" to "Seguir con la operación", "interrupt_exit" to "Salir de todos modos"),
            "fr" to mapOf("confirm_overwrite_sub" to "Demande confirmation avant d'écraser un fichier", "delete_after_zip" to "Supprimer après compression", "delete_after_zip_sub" to "Supprime les originaux après création du ZIP", "paste_interactive" to "Collage interactif", "paste_interactive_sub" to "Choisissez le dossier de destination lors du collage", "confirm_interrupt" to "Confirmer l'interruption", "confirm_interrupt_sub" to "Demande confirmation si vous quittez pendant une opération", "back_action" to "Action du bouton Retour", "back_action_sub" to "Ce que fait Retour dans les dossiers", "parent_folder" to "Dossier parent", "back_home" to "Aller à l'accueil", "back_exit" to "Fermer l'app", "archive_folder_dedicated" to "Dossier d'archives dédié", "archive_folder_dedicated_sub" to "Les nouveaux ZIP vont dans le dossier choisi ci-dessous", "archive_folder_row" to "Dossier pour les archives", "custom_path" to "Chemin personnalisé…", "archive_folder_path" to "Chemin du dossier d'archives", "animations_sub" to "Activer ou désactiver les animations", "fast_scroll_sub" to "Afficher le curseur de défilement rapide", "font_size" to "Taille de police", "font_size_sub" to "Définir la taille de police dans toute l'app", "size_small" to "Petite", "size_normal" to "Normale", "size_large" to "Grande", "list_size" to "Taille des éléments de liste", "list_size_sub" to "Définir la taille des éléments dans la liste des fichiers", "size_compact" to "Compacte", "fab_transparent" to "FAB semi-transparent", "fab_transparent_sub" to "Bouton + semi-transparent", "folder_color" to "Couleur du dossier", "folder_color_sub" to "Couleur des icônes de dossier", "color_blue" to "Bleu clair", "color_green" to "Vert", "color_orange" to "Orange", "show_size_sub" to "Afficher la taille des fichiers", "show_date_sub" to "Afficher la date de dernière modification", "previews_sub" to "Afficher les vignettes photo et vidéo", "show_time" to "Afficher l'heure", "show_time_sub" to "Afficher l'heure de dernière modification, séparée de la date", "pdf_preview" to "Aperçu PDF", "pdf_preview_sub" to "Afficher la première page des PDF en vignette", "music_covers" to "Pochettes musicales", "music_covers_sub" to "Afficher la pochette des fichiers musicaux", "dotdot_use" to "Utiliser l'entrée \"..\"", "dotdot_use_sub" to "Utiliser l'entrée \"..\" pour remonter d'un niveau", "sort_desc_sub" to "Inverser l'ordre des fichiers", "open_from_archive" to "Ouvrir les fichiers depuis l'archive", "open_from_archive_sub" to "Touchez un fichier dans le ZIP pour l'ouvrir sans tout extraire", "zip_level" to "ZIP - Niveau de compression", "zip_level_sub" to "De 0 (aucune) à 9 (maximum)", "zip_level_title" to "Niveau de compression ZIP", "enable_open_archive_toast" to "Activez \"Ouvrir les fichiers depuis l'archive\" dans Paramètres → Compression", "opening_archive" to "Ouverture depuis l'archive…", "interrupt_msg" to "Une opération est en cours. Quitter maintenant peut la laisser incomplète.", "interrupt_continue" to "Continuer l'opération", "interrupt_exit" to "Quitter quand même"),
            "de" to mapOf("confirm_overwrite_sub" to "Fragt vor dem Überschreiben einer Datei", "delete_after_zip" to "Nach Komprimierung löschen", "delete_after_zip_sub" to "Löscht die Originale nach Erstellen des ZIP", "paste_interactive" to "Interaktives Einfügen", "paste_interactive_sub" to "Zielordner beim Einfügen wählen", "confirm_interrupt" to "Unterbrechung bestätigen", "confirm_interrupt_sub" to "Fragt nach, wenn du während einer Operation beendest", "back_action" to "Aktion der Zurück-Taste", "back_action_sub" to "Was Zurück beim Durchsuchen von Ordnern tut", "parent_folder" to "Übergeordneter Ordner", "back_home" to "Zur Startseite", "back_exit" to "App schließen", "archive_folder_dedicated" to "Eigener Archivordner", "archive_folder_dedicated_sub" to "Neue ZIPs landen im unten gewählten Ordner", "archive_folder_row" to "Ordner für Archive", "custom_path" to "Benutzerdefinierter Pfad…", "archive_folder_path" to "Pfad des Archivordners", "animations_sub" to "Animationen ein- oder ausschalten", "fast_scroll_sub" to "Schnellscroll-Leiste anzeigen", "font_size" to "Schriftgröße", "font_size_sub" to "Schriftgröße in der ganzen App festlegen", "size_small" to "Klein", "size_normal" to "Normal", "size_large" to "Groß", "list_size" to "Größe der Listeneinträge", "list_size_sub" to "Größe der Einträge in der Dateiliste festlegen", "size_compact" to "Kompakt", "fab_transparent" to "Halbtransparenter FAB", "fab_transparent_sub" to "Halbtransparenter +-Button", "folder_color" to "Ordnerfarbe", "folder_color_sub" to "Farbe der Ordnersymbole", "color_blue" to "Hellblau", "color_green" to "Grün", "color_orange" to "Orange", "show_size_sub" to "Dateigrößen anzeigen", "show_date_sub" to "Datum der letzten Änderung anzeigen", "previews_sub" to "Foto- und Video-Miniaturansichten anzeigen", "show_time" to "Uhrzeit anzeigen", "show_time_sub" to "Uhrzeit der letzten Änderung anzeigen, getrennt vom Datum", "pdf_preview" to "PDF-Vorschau", "pdf_preview_sub" to "Erste PDF-Seite in Miniaturansichten anzeigen", "music_covers" to "Musikcover", "music_covers_sub" to "Cover von Musikdateien anzeigen", "dotdot_use" to "Eintrag \"..\" verwenden", "dotdot_use_sub" to "Mit dem Eintrag \"..\" eine Ebene höher gehen", "sort_desc_sub" to "Reihenfolge der Dateien umkehren", "open_from_archive" to "Dateien aus dem Archiv öffnen", "open_from_archive_sub" to "Tippe auf eine Datei im ZIP, um sie ohne vollständiges Entpacken zu öffnen", "zip_level" to "ZIP - Komprimierungsstufe", "zip_level_sub" to "Von 0 (keine) bis 9 (maximal)", "zip_level_title" to "ZIP-Komprimierungsstufe", "enable_open_archive_toast" to "Aktiviere \"Dateien aus dem Archiv öffnen\" in Einstellungen → Komprimierung", "opening_archive" to "Wird aus dem Archiv geöffnet…", "interrupt_msg" to "Eine Operation läuft. Beenden kann sie unvollständig lassen.", "interrupt_continue" to "Operation fortsetzen", "interrupt_exit" to "Trotzdem beenden"),
            "pt" to mapOf("confirm_overwrite_sub" to "Pede confirmação antes de substituir um ficheiro", "delete_after_zip" to "Eliminar após compressão", "delete_after_zip_sub" to "Apaga os originais após criar o ZIP", "paste_interactive" to "Colar interativo", "paste_interactive_sub" to "Escolha a pasta de destino ao colar", "confirm_interrupt" to "Confirmar interrupção", "confirm_interrupt_sub" to "Pede confirmação se sair durante uma operação", "back_action" to "Ação do botão Voltar", "back_action_sub" to "O que faz Voltar ao navegar nas pastas", "parent_folder" to "Pasta superior", "back_home" to "Ir para o Início", "back_exit" to "Fechar a app", "archive_folder_dedicated" to "Pasta dedicada de arquivos", "archive_folder_dedicated_sub" to "Os novos ZIP vão para a pasta escolhida abaixo", "archive_folder_row" to "Pasta para os arquivos", "custom_path" to "Caminho personalizado…", "archive_folder_path" to "Caminho da pasta de arquivos", "animations_sub" to "Ativar ou desativar as animações", "fast_scroll_sub" to "Mostrar o cursor de deslocamento rápido", "font_size" to "Tamanho da letra", "font_size_sub" to "Definir o tamanho da letra em toda a app", "size_small" to "Pequena", "size_normal" to "Normal", "size_large" to "Grande", "list_size" to "Tamanho dos itens da lista", "list_size_sub" to "Definir o tamanho dos itens na lista de ficheiros", "size_compact" to "Compacta", "fab_transparent" to "FAB semitransparente", "fab_transparent_sub" to "Botão + semitransparente", "folder_color" to "Cor da pasta", "folder_color_sub" to "Cor dos ícones de pasta", "color_blue" to "Azul claro", "color_green" to "Verde", "color_orange" to "Laranja", "show_size_sub" to "Mostrar o tamanho dos ficheiros", "show_date_sub" to "Mostrar a data da última modificação", "previews_sub" to "Mostrar miniaturas de fotos e vídeos", "show_time" to "Mostrar hora", "show_time_sub" to "Mostrar a hora da última modificação, separada da data", "pdf_preview" to "Pré-visualização de PDF", "pdf_preview_sub" to "Mostrar a primeira página dos PDF nas miniaturas", "music_covers" to "Capas musicais", "music_covers_sub" to "Mostrar a capa dos ficheiros musicais", "dotdot_use" to "Usar a entrada \"..\"", "dotdot_use_sub" to "Usar a entrada \"..\" para subir um nível", "sort_desc_sub" to "Inverter a ordem dos ficheiros", "open_from_archive" to "Abrir ficheiros do arquivo", "open_from_archive_sub" to "Toque num ficheiro dentro do ZIP para o abrir sem extrair tudo", "zip_level" to "ZIP - Nível de compressão", "zip_level_sub" to "De 0 (nenhuma) a 9 (máxima)", "zip_level_title" to "Nível de compressão ZIP", "enable_open_archive_toast" to "Ative \"Abrir ficheiros do arquivo\" em Definições → Compressão", "opening_archive" to "A abrir do arquivo…", "interrupt_msg" to "Uma operação está em curso. Sair agora pode deixá-la incompleta.", "interrupt_continue" to "Continuar operação", "interrupt_exit" to "Sair mesmo assim"),
        )
        private val STRINGS4: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("create" to "Crea", "new_text_file" to "Nuovo file di testo", "exists_already" to "Esiste già", "deselect_all" to "Deseleziona tutto", "paste_in" to "Incolla in…", "confirm_overwrite_t" to "Conferma sovrascrittura", "overwrite" to "Sovrascrivi", "rename_word" to "Rinomina", "clone_created" to "Clone creato", "preparing_apks" to "Preparazione installazione APKS…", "audio_player" to "Player audio", "play" to "Riproduci", "pause" to "Pausa", "close" to "Chiudi", "empty_file_days" to "File vuoto da", "days_word" to "giorni", "old_screenshot_days" to "Screenshot vecchio di", "forgotten_days" to "Download dimenticato da", "very_heavy" to "File molto pesante", "heavy_old" to "File pesante e vecchio", "heavy_image_days" to "Immagine pesante di", "heavy_video_days" to "Video pesante di", "certain_duplicate" to "Duplicato certo di", "identical_content" to "contenuto identico", "in_category" to "Nella categoria", "certain_duplicates" to "Duplicati certi", "other_files" to "Altri file", "tap_category" to "Tocca una categoria per vedere e selezionare i file.", "categories_word" to "Categorie", "move_to_trash" to "Sposta nel cestino", "selected_word" to "selezionati", "all_word" to "Tutti", "none_word" to "Nessuno", "general" to "Generale", "interface_word" to "Interfaccia", "file_management" to "Gestione file", "compression" to "Compressione", "animations" to "Animazioni", "fast_scroll" to "Scorrimento rapido", "show_size" to "Mostra dimensione", "show_date" to "Mostra data", "previews" to "Anteprime", "sort_desc" to "Ordinamento decrescente", "here_word" to "Qui", "clone_apk" to "Clona APK", "install_apks" to "Installa APKS"),
            "en" to mapOf("create" to "Create", "new_text_file" to "New text file", "exists_already" to "Already exists", "deselect_all" to "Deselect all", "paste_in" to "Paste into…", "confirm_overwrite_t" to "Confirm overwrite", "overwrite" to "Overwrite", "rename_word" to "Rename", "clone_created" to "Clone created", "preparing_apks" to "Preparing APKS install…", "audio_player" to "Audio player", "play" to "Play", "pause" to "Pause", "close" to "Close", "empty_file_days" to "Empty file for", "days_word" to "days", "old_screenshot_days" to "Screenshot old by", "forgotten_days" to "Forgotten download for", "very_heavy" to "Very large file", "heavy_old" to "Large old file", "heavy_image_days" to "Large image,", "heavy_video_days" to "Large video,", "certain_duplicate" to "Certain duplicate of", "identical_content" to "identical content", "in_category" to "In category", "certain_duplicates" to "Certain duplicates", "other_files" to "Other files", "tap_category" to "Tap a category to view and select files.", "categories_word" to "Categories", "move_to_trash" to "Move to trash", "selected_word" to "selected", "all_word" to "All", "none_word" to "None", "general" to "General", "interface_word" to "Interface", "file_management" to "File management", "compression" to "Compression", "animations" to "Animations", "fast_scroll" to "Fast scroll", "show_size" to "Show size", "show_date" to "Show date", "previews" to "Previews", "sort_desc" to "Descending order", "here_word" to "Here", "clone_apk" to "Clone APK", "install_apks" to "Install APKS"),
            "es" to mapOf("create" to "Crear", "new_text_file" to "Nuevo archivo de texto", "exists_already" to "Ya existe", "deselect_all" to "Deseleccionar todo", "paste_in" to "Pegar en…", "confirm_overwrite_t" to "Confirmar sobrescritura", "overwrite" to "Sobrescribir", "rename_word" to "Renombrar", "clone_created" to "Clon creado", "preparing_apks" to "Preparando instalación APKS…", "audio_player" to "Reproductor de audio", "play" to "Reproducir", "pause" to "Pausa", "close" to "Cerrar", "empty_file_days" to "Archivo vacío desde hace", "days_word" to "días", "old_screenshot_days" to "Captura antigua de", "forgotten_days" to "Descarga olvidada desde hace", "very_heavy" to "Archivo muy pesado", "heavy_old" to "Archivo pesado y antiguo", "heavy_image_days" to "Imagen pesada de", "heavy_video_days" to "Vídeo pesado de", "certain_duplicate" to "Duplicado seguro de", "identical_content" to "contenido idéntico", "in_category" to "En la categoría", "certain_duplicates" to "Duplicados seguros", "other_files" to "Otros archivos", "tap_category" to "Toca una categoría para ver y seleccionar archivos.", "categories_word" to "Categorías", "move_to_trash" to "Mover a la papelera", "selected_word" to "seleccionados", "all_word" to "Todos", "none_word" to "Ninguno", "general" to "General", "interface_word" to "Interfaz", "file_management" to "Gestión de archivos", "compression" to "Compresión", "animations" to "Animaciones", "fast_scroll" to "Desplazamiento rápido", "show_size" to "Mostrar tamaño", "show_date" to "Mostrar fecha", "previews" to "Vistas previas", "sort_desc" to "Orden descendente", "here_word" to "Aquí", "clone_apk" to "Clonar APK", "install_apks" to "Instalar APKS"),
            "fr" to mapOf("create" to "Créer", "new_text_file" to "Nouveau fichier texte", "exists_already" to "Existe déjà", "deselect_all" to "Tout désélectionner", "paste_in" to "Coller dans…", "confirm_overwrite_t" to "Confirmer l'écrasement", "overwrite" to "Écraser", "rename_word" to "Renommer", "clone_created" to "Clone créé", "preparing_apks" to "Préparation de l'installation APKS…", "audio_player" to "Lecteur audio", "play" to "Lecture", "pause" to "Pause", "close" to "Fermer", "empty_file_days" to "Fichier vide depuis", "days_word" to "jours", "old_screenshot_days" to "Capture ancienne de", "forgotten_days" to "Téléchargement oublié depuis", "very_heavy" to "Fichier très lourd", "heavy_old" to "Fichier lourd et ancien", "heavy_image_days" to "Image lourde de", "heavy_video_days" to "Vidéo lourde de", "certain_duplicate" to "Doublon certain de", "identical_content" to "contenu identique", "in_category" to "Dans la catégorie", "certain_duplicates" to "Doublons certains", "other_files" to "Autres fichiers", "tap_category" to "Touchez une catégorie pour voir et sélectionner les fichiers.", "categories_word" to "Catégories", "move_to_trash" to "Mettre à la corbeille", "selected_word" to "sélectionnés", "all_word" to "Tous", "none_word" to "Aucun", "general" to "Général", "interface_word" to "Interface", "file_management" to "Gestion des fichiers", "compression" to "Compression", "animations" to "Animations", "fast_scroll" to "Défilement rapide", "show_size" to "Afficher la taille", "show_date" to "Afficher la date", "previews" to "Aperçus", "sort_desc" to "Ordre décroissant", "here_word" to "Ici", "clone_apk" to "Cloner l'APK", "install_apks" to "Installer APKS"),
            "de" to mapOf("create" to "Erstellen", "new_text_file" to "Neue Textdatei", "exists_already" to "Existiert bereits", "deselect_all" to "Auswahl aufheben", "paste_in" to "Einfügen in…", "confirm_overwrite_t" to "Überschreiben bestätigen", "overwrite" to "Überschreiben", "rename_word" to "Umbenennen", "clone_created" to "Klon erstellt", "preparing_apks" to "APKS-Installation wird vorbereitet…", "audio_player" to "Audioplayer", "play" to "Abspielen", "pause" to "Pause", "close" to "Schließen", "empty_file_days" to "Leere Datei seit", "days_word" to "Tagen", "old_screenshot_days" to "Alter Screenshot,", "forgotten_days" to "Vergessener Download seit", "very_heavy" to "Sehr große Datei", "heavy_old" to "Große alte Datei", "heavy_image_days" to "Großes Bild,", "heavy_video_days" to "Großes Video,", "certain_duplicate" to "Sicheres Duplikat von", "identical_content" to "identischer Inhalt", "in_category" to "In Kategorie", "certain_duplicates" to "Sichere Duplikate", "other_files" to "Andere Dateien", "tap_category" to "Tippe auf eine Kategorie, um Dateien zu sehen und auszuwählen.", "categories_word" to "Kategorien", "move_to_trash" to "In Papierkorb", "selected_word" to "ausgewählt", "all_word" to "Alle", "none_word" to "Keine", "general" to "Allgemein", "interface_word" to "Oberfläche", "file_management" to "Dateiverwaltung", "compression" to "Komprimierung", "animations" to "Animationen", "fast_scroll" to "Schnelles Scrollen", "show_size" to "Größe anzeigen", "show_date" to "Datum anzeigen", "previews" to "Vorschauen", "sort_desc" to "Absteigende Reihenfolge", "here_word" to "Hier", "clone_apk" to "APK klonen", "install_apks" to "APKS installieren"),
            "pt" to mapOf("create" to "Criar", "new_text_file" to "Novo ficheiro de texto", "exists_already" to "Já existe", "deselect_all" to "Desmarcar tudo", "paste_in" to "Colar em…", "confirm_overwrite_t" to "Confirmar substituição", "overwrite" to "Substituir", "rename_word" to "Renomear", "clone_created" to "Clone criado", "preparing_apks" to "A preparar instalação APKS…", "audio_player" to "Leitor de áudio", "play" to "Reproduzir", "pause" to "Pausa", "close" to "Fechar", "empty_file_days" to "Ficheiro vazio há", "days_word" to "dias", "old_screenshot_days" to "Captura antiga de", "forgotten_days" to "Transferência esquecida há", "very_heavy" to "Ficheiro muito pesado", "heavy_old" to "Ficheiro pesado e antigo", "heavy_image_days" to "Imagem pesada de", "heavy_video_days" to "Vídeo pesado de", "certain_duplicate" to "Duplicado certo de", "identical_content" to "conteúdo idêntico", "in_category" to "Na categoria", "certain_duplicates" to "Duplicados certos", "other_files" to "Outros ficheiros", "tap_category" to "Toque numa categoria para ver e selecionar ficheiros.", "categories_word" to "Categorias", "move_to_trash" to "Mover para o lixo", "selected_word" to "selecionados", "all_word" to "Todos", "none_word" to "Nenhum", "general" to "Geral", "interface_word" to "Interface", "file_management" to "Gestão de ficheiros", "compression" to "Compressão", "animations" to "Animações", "fast_scroll" to "Deslocamento rápido", "show_size" to "Mostrar tamanho", "show_date" to "Mostrar data", "previews" to "Pré-visualizações", "sort_desc" to "Ordem decrescente", "here_word" to "Aqui", "clone_apk" to "Clonar APK", "install_apks" to "Instalar APKS"),
        )
        private val STRINGS: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "home" to "Home", "file" to "File", "clean" to "Pulizia", "trash" to "Cestino",
                "settings" to "Impostazioni", "images" to "Immagini", "videos" to "Video",
                "audio" to "Audio", "documents" to "Documenti", "archives" to "Archivi", "apks" to "App APK",
                "internal" to "Memoria interna", "free" to "liberi", "of" to "su", "used" to "occupata",
                "search_hint" to "Cerca file per nome…", "search_folder_hint" to "Cerca in questa cartella e sottocartelle…", "go_path" to "Vai", "go_path_menu" to "Vai a percorso…", "path_hint" to "Percorso, es. /storage/emulated/0/Download", "path_not_found" to "Percorso non trovato: ", "search" to "Cerca", "categories" to "Categorie",
                "quick_clean" to "Pulizia rapida", "recent" to "Recenti", "analyze" to "Analizza il telefono",
                "theme" to "Tema", "theme_system" to "Sistema (Monet)", "theme_light" to "Chiaro", "theme_dark" to "Scuro",
                "appearance" to "Aspetto", "permissions" to "Permessi", "about" to "Informazioni"
            ),
            "en" to mapOf(
                "home" to "Home", "file" to "Files", "clean" to "Clean", "trash" to "Trash",
                "settings" to "Settings", "images" to "Images", "videos" to "Videos",
                "audio" to "Audio", "documents" to "Documents", "archives" to "Archives", "apks" to "APK apps",
                "internal" to "Internal storage", "free" to "free", "of" to "of", "used" to "used",
                "search_hint" to "Search files by name…", "search_folder_hint" to "Search in this folder and subfolders…", "go_path" to "Go", "go_path_menu" to "Go to path…", "path_hint" to "Path, e.g. /storage/emulated/0/Download", "path_not_found" to "Path not found: ", "search" to "Search", "categories" to "Categories",
                "quick_clean" to "Quick clean", "recent" to "Recent", "analyze" to "Analyze phone",
                "theme" to "Theme", "theme_system" to "System (Monet)", "theme_light" to "Light", "theme_dark" to "Dark",
                "appearance" to "Appearance", "permissions" to "Permissions", "about" to "About"
            ),
            "es" to mapOf(
                "home" to "Inicio", "file" to "Archivos", "clean" to "Limpieza", "trash" to "Papelera",
                "settings" to "Ajustes", "images" to "Imágenes", "videos" to "Vídeos",
                "audio" to "Audio", "documents" to "Documentos", "archives" to "Archivos zip", "apks" to "Apps APK",
                "internal" to "Almacenamiento interno", "free" to "libres", "of" to "de", "used" to "ocupado",
                "search_hint" to "Buscar archivos por nombre…", "search_folder_hint" to "Buscar en esta carpeta y subcarpetas…", "go_path" to "Ir", "go_path_menu" to "Ir a la ruta…", "path_hint" to "Ruta, ej. /storage/emulated/0/Download", "path_not_found" to "Ruta no encontrada: ", "search" to "Buscar", "categories" to "Categorías",
                "quick_clean" to "Limpieza rápida", "recent" to "Recientes", "analyze" to "Analizar el teléfono",
                "theme" to "Tema", "theme_system" to "Sistema (Monet)", "theme_light" to "Claro", "theme_dark" to "Oscuro",
                "appearance" to "Apariencia", "permissions" to "Permisos", "about" to "Información"
            ),
            "fr" to mapOf(
                "home" to "Accueil", "file" to "Fichiers", "clean" to "Nettoyage", "trash" to "Corbeille",
                "settings" to "Paramètres", "images" to "Images", "videos" to "Vidéos",
                "audio" to "Audio", "documents" to "Documents", "archives" to "Archives", "apks" to "Apps APK",
                "internal" to "Stockage interne", "free" to "libres", "of" to "sur", "used" to "utilisé",
                "search_hint" to "Rechercher un fichier…", "search_folder_hint" to "Rechercher dans ce dossier et sous-dossiers…", "go_path" to "Aller", "go_path_menu" to "Aller au chemin…", "path_hint" to "Chemin, ex. /storage/emulated/0/Download", "path_not_found" to "Chemin introuvable : ", "search" to "Chercher", "categories" to "Catégories",
                "quick_clean" to "Nettoyage rapide", "recent" to "Récents", "analyze" to "Analyser le téléphone",
                "theme" to "Thème", "theme_system" to "Système (Monet)", "theme_light" to "Clair", "theme_dark" to "Sombre",
                "appearance" to "Apparence", "permissions" to "Autorisations", "about" to "À propos"
            ),
            "de" to mapOf(
                "home" to "Start", "file" to "Dateien", "clean" to "Reinigen", "trash" to "Papierkorb",
                "settings" to "Einstellungen", "images" to "Bilder", "videos" to "Videos",
                "audio" to "Audio", "documents" to "Dokumente", "archives" to "Archive", "apks" to "APK-Apps",
                "internal" to "Interner Speicher", "free" to "frei", "of" to "von", "used" to "belegt",
                "search_hint" to "Dateien nach Name suchen…", "search_folder_hint" to "In diesem Ordner und Unterordnern suchen…", "go_path" to "Los", "go_path_menu" to "Zu Pfad gehen…", "path_hint" to "Pfad, z. B. /storage/emulated/0/Download", "path_not_found" to "Pfad nicht gefunden: ", "search" to "Suchen", "categories" to "Kategorien",
                "quick_clean" to "Schnellreinigung", "recent" to "Zuletzt", "analyze" to "Telefon analysieren",
                "theme" to "Design", "theme_system" to "System (Monet)", "theme_light" to "Hell", "theme_dark" to "Dunkel",
                "appearance" to "Darstellung", "permissions" to "Berechtigungen", "about" to "Info"
            ),
            "pt" to mapOf(
                "home" to "Início", "file" to "Ficheiros", "clean" to "Limpeza", "trash" to "Lixo",
                "settings" to "Definições", "images" to "Imagens", "videos" to "Vídeos",
                "audio" to "Áudio", "documents" to "Documentos", "archives" to "Arquivos", "apks" to "Apps APK",
                "internal" to "Armazenamento interno", "free" to "livres", "of" to "de", "used" to "ocupado",
                "search_hint" to "Procurar ficheiros pelo nome…", "search_folder_hint" to "Procurar nesta pasta e subpastas…", "go_path" to "Ir", "go_path_menu" to "Ir para o caminho…", "path_hint" to "Caminho, ex. /storage/emulated/0/Download", "path_not_found" to "Caminho não encontrado: ", "search" to "Procurar", "categories" to "Categorias",
                "quick_clean" to "Limpeza rápida", "recent" to "Recentes", "analyze" to "Analisar o telemóvel",
                "theme" to "Tema", "theme_system" to "Sistema (Monet)", "theme_light" to "Claro", "theme_dark" to "Escuro",
                "appearance" to "Aspeto", "permissions" to "Permissões", "about" to "Sobre"
            )
        )

        private val STRINGS3: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("donate" to "Dona", "donate_sub" to "Sezione in arrivo, per ora chiusa. Grazie per il pensiero!", "support" to "Supporto", "support_sub" to "Aiuto e contatti", "bug" to "Segnala un bug", "bug_sub" to "Invia una segnalazione con i dati tecnici del telefono", "select_all" to "Seleziona tutto", "move_to" to "Sposta", "compress" to "Comprimi ZIP", "extract" to "Estrai ZIP", "hidden_files" to "File nascosti", "show" to "Mostra", "hide" to "Nascondi", "here" to "qui", "verify_zip" to "Verifica archivio", "install" to "Installa", "view" to "Visualizza", "open" to "Apri", "install_perm" to "Consenti a Krylo Manager di installare app"),
            "en" to mapOf("donate" to "Donate", "donate_sub" to "Coming soon, closed for now. Thanks for thinking of it!", "support" to "Support", "support_sub" to "Help and contacts", "bug" to "Report a bug", "bug_sub" to "Send a report with device technical info", "select_all" to "Select all", "move_to" to "Move", "compress" to "Compress ZIP", "extract" to "Extract ZIP", "hidden_files" to "Hidden files", "show" to "Show", "hide" to "Hide", "here" to "here", "verify_zip" to "Verify archive", "install" to "Install", "view" to "View", "open" to "Open", "install_perm" to "Allow Krylo Manager to install apps"),
            "es" to mapOf("donate" to "Donar", "donate_sub" to "Próximamente, cerrado por ahora. ¡Gracias!", "support" to "Soporte", "support_sub" to "Ayuda y contactos", "bug" to "Reportar un error", "bug_sub" to "Enviar un informe con datos técnicos", "select_all" to "Seleccionar todo", "move_to" to "Mover", "compress" to "Comprimir ZIP", "extract" to "Extraer ZIP", "hidden_files" to "Archivos ocultos", "show" to "Mostrar", "hide" to "Ocultar", "here" to "aquí", "verify_zip" to "Verificar archivo", "install" to "Instalar", "view" to "Ver", "open" to "Abrir", "install_perm" to "Permite a Krylo Manager instalar apps"),
            "fr" to mapOf("donate" to "Faire un don", "donate_sub" to "Bientôt, fermé pour le moment. Merci !", "support" to "Assistance", "support_sub" to "Aide et contacts", "bug" to "Signaler un bug", "bug_sub" to "Envoyer un rapport avec les infos techniques", "select_all" to "Tout sélectionner", "move_to" to "Déplacer", "compress" to "Compresser ZIP", "extract" to "Extraire ZIP", "hidden_files" to "Fichiers cachés", "show" to "Afficher", "hide" to "Masquer", "here" to "ici", "verify_zip" to "Vérifier l'archive", "install" to "Installer", "view" to "Afficher", "open" to "Ouvrir", "install_perm" to "Autorisez Krylo Manager à installer des apps"),
            "de" to mapOf("donate" to "Spenden", "donate_sub" to "Kommt bald, noch geschlossen. Danke!", "support" to "Support", "support_sub" to "Hilfe und Kontakt", "bug" to "Bug melden", "bug_sub" to "Bericht mit technischen Gerätedaten senden", "select_all" to "Alles auswählen", "move_to" to "Verschieben", "compress" to "ZIP komprimieren", "extract" to "ZIP entpacken", "hidden_files" to "Versteckte Dateien", "show" to "Anzeigen", "hide" to "Ausblenden", "here" to "hier", "verify_zip" to "Archiv prüfen", "install" to "Installieren", "view" to "Ansehen", "open" to "Öffnen", "install_perm" to "Krylo Manager das Installieren von Apps erlauben"),
            "pt" to mapOf("donate" to "Doar", "donate_sub" to "Em breve, fechado por agora. Obrigado!", "support" to "Suporte", "support_sub" to "Ajuda e contactos", "bug" to "Reportar um erro", "bug_sub" to "Enviar relatório com dados técnicos", "select_all" to "Selecionar tudo", "move_to" to "Mover", "compress" to "Comprimir ZIP", "extract" to "Extrair ZIP", "hidden_files" to "Ficheiros ocultos", "show" to "Mostrar", "hide" to "Ocultar", "here" to "aqui", "verify_zip" to "Verificar arquivo", "install" to "Instalar", "view" to "Ver", "open" to "Abrir", "install_perm" to "Permita ao Krylo Manager instalar apps")
        )
        private val STRINGS2: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "cancel" to "Annulla",
                "grant" to "Concedi permesso",
                "perm_needed" to "Permesso necessario",
                "perm_msg" to "Per leggere e gestire i file serve l'accesso alla memoria. Nessun dato lascia il telefono: tutto è locale, l'app non ha nemmeno il permesso internet.",
                "perm_card" to "Serve il permesso di accesso ai file",
                "perm_card_sub" to "Senza, Krylo Manager non può vedere la memoria interna.",
                "quick_desc" to "File grandi, duplicati, screenshot vecchi e download dimenticati. Solo numeri veri, cestino ripristinabile.",
                "analyze_clean" to "Analizza e pulisci",
                "loading" to "carico…",
                "calculating" to "calcolo…",
                "files_word" to "file",
                "no_recent" to "Nessun file recente.",
                "results_for" to "risultati per",
                "searching" to "cerco in tutta la memoria…",
                "no_results" to "Nessun file trovato.",
                "up" to "⬆ Su",
                "new_folder_btn" to "＋ Cartella",
                "sort" to "Ordina",
                "empty_folder" to "Cartella vuota.",
                "hint_tap" to "Tocca per aprire • Tieni premuto per selezionare più file.",
                "items" to "elementi",
                "selected" to "selezionati",
                "copy" to "Copia",
                "cut" to "Taglia",
                "share" to "Condividi",
                "rename" to "Rinomina",
                "details" to "Dettagli",
                "copied_msg" to "Copiati: vai nella cartella di destinazione e incolla",
                "cut_msg" to "Tagliati: vai nella cartella di destinazione e incolla",
                "paste" to "Incolla",
                "to_move" to "file da spostare qui",
                "to_copy" to "file da copiare qui",
                "done" to "Fatto",
                "moved_word" to "spostati",
                "copied_word" to "copiati",
                "folders_no_trash" to "Le cartelle non vanno nel cestino: seleziona file",
                "move_trash_q" to "Spostare nel cestino?",
                "restore_note" to "Potrai ripristinarli dal Cestino.",
                "move" to "Sposta",
                "moved_trash" to "file nel cestino",
                "select_one" to "Seleziona almeno un file",
                "share_with" to "Condividi con",
                "share_fail" to "Condivisione non riuscita",
                "no_app_open" to "Nessuna app può aprire questo file",
                "exists_name" to "Esiste già un file con questo nome",
                "renamed" to "Rinominato",
                "rename_fail" to "Rinomina non riuscita",
                "path" to "Percorso",
                "size" to "Dimensione",
                "modified" to "Modificato",
                "folder_word" to "cartella",
                "new_folder" to "Nuova cartella",
                "folder_name" to "Nome cartella",
                "create" to "Crea",
                "folder_created" to "Cartella creata",
                "create_fail" to "Creazione non riuscita",
                "honest_analysis" to "Analisi onesta",
                "analyzing" to "Analisi in corso…",
                "analyzing_sub" to "Leggo le cartelle vere, ci vuole qualche secondo.",
                "nothing_clean" to "Niente da pulire",
                "nothing_clean_sub" to "Nessun file grande dimenticato, duplicato o vecchio screenshot. Il telefono è già in ordine.",
                "recoverable" to "recuperabili",
                "select_trash_note" to "Seleziona quelli da spostare nel cestino: nulla viene cancellato subito.",
                "move_selected_trash" to "Sposta i selezionati nel cestino",
                "empty_trash_title" to "Cestino vuoto",
                "empty_trash_sub" to "I file spostati da Pulizia o da File finiscono qui e puoi ripristinarli.",
                "trash_hint" to "Tocca per ripristinare in Download, tieni premuto per eliminare definitivamente.",
                "restored" to "Ripristinato in Download",
                "restore_fail" to "Ripristino non riuscito",
                "delete_forever_q" to "Eliminare definitivamente?",
                "delete" to "Elimina",
                "empty_trash_btn" to "Svuota il cestino",
                "empty_trash_q" to "Svuotare il cestino?",
                "empty_btn" to "Svuota",
                "deleted_forever" to "cancellati definitivamente",
                "access_ok" to "✓ Accesso a tutti i file concesso",
                "access_no" to "Accesso a tutti i file non concesso",
                "access_sub" to "Serve per analizzare e gestire la memoria interna",
                "root_title" to "Accesso superuser (root)",
                "root_sub" to "Verifica root e richiedi permessi a KernelSU/Magisk",
                "big_threshold" to "Soglia file molto grandi",
                "tap_change" to "Tocca per cambiarla",
                "old_downloads" to "Download dimenticati dopo",
                "days" to "giorni",
                "hidden_on" to "✓ File nascosti visibili",
                "hidden_off" to "File nascosti non visibili",
                "tap_hide" to "Tocca per nasconderli",
                "tap_show" to "Tocca per mostrarli",
                "about_desc" to "File manager e pulizia onesta. Nessuna pubblicità, nessun permesso internet, nessun dato lascia il telefono.",
                "empty_file" to "File vuoto da",
                "old_screenshot" to "Screenshot vecchio di",
                "forgotten_download" to "Download dimenticato da",
                "very_big" to "File molto grande",
                "big_old" to "Grande e non toccato da oltre un anno",
                "duplicate" to "Possibile duplicato"
            ),
            "en" to mapOf(
                "cancel" to "Cancel",
                "grant" to "Grant permission",
                "perm_needed" to "Permission needed",
                "perm_msg" to "File access is needed to read and manage files. No data leaves the phone: everything is local, the app does not even have internet permission.",
                "perm_card" to "File access permission needed",
                "perm_card_sub" to "Without it, Krylo Manager cannot see internal storage.",
                "quick_desc" to "Large files, duplicates, old screenshots and forgotten downloads. Real numbers only, restorable trash.",
                "analyze_clean" to "Analyze and clean",
                "loading" to "loading…",
                "calculating" to "calculating…",
                "files_word" to "files",
                "no_recent" to "No recent files.",
                "results_for" to "results for",
                "searching" to "searching all storage…",
                "no_results" to "No files found.",
                "up" to "⬆ Up",
                "new_folder_btn" to "＋ Folder",
                "sort" to "Sort",
                "empty_folder" to "Empty folder.",
                "hint_tap" to "Tap to open • Long-press to select multiple files.",
                "items" to "items",
                "selected" to "selected",
                "copy" to "Copy",
                "cut" to "Cut",
                "share" to "Share",
                "rename" to "Rename",
                "details" to "Details",
                "copied_msg" to "Copied: go to the destination folder and paste",
                "cut_msg" to "Cut: go to the destination folder and paste",
                "paste" to "Paste",
                "to_move" to "files to move here",
                "to_copy" to "files to copy here",
                "done" to "Done",
                "moved_word" to "moved",
                "copied_word" to "copied",
                "folders_no_trash" to "Folders cannot go to trash: select files",
                "move_trash_q" to "Move to trash?",
                "restore_note" to "You can restore them from Trash.",
                "move" to "Move",
                "moved_trash" to "files to trash",
                "select_one" to "Select at least one file",
                "share_with" to "Share with",
                "share_fail" to "Sharing failed",
                "no_app_open" to "No app can open this file",
                "exists_name" to "A file with this name already exists",
                "renamed" to "Renamed",
                "rename_fail" to "Rename failed",
                "path" to "Path",
                "size" to "Size",
                "modified" to "Modified",
                "folder_word" to "folder",
                "new_folder" to "New folder",
                "folder_name" to "Folder name",
                "create" to "Create",
                "folder_created" to "Folder created",
                "create_fail" to "Creation failed",
                "honest_analysis" to "Honest analysis",
                "analyzing" to "Analyzing…",
                "analyzing_sub" to "Reading real folders, this takes a few seconds.",
                "nothing_clean" to "Nothing to clean",
                "nothing_clean_sub" to "No forgotten large files, duplicates or old screenshots. Your phone is already tidy.",
                "recoverable" to "recoverable",
                "select_trash_note" to "Select files to move to trash: nothing is deleted right away.",
                "move_selected_trash" to "Move selected to trash",
                "empty_trash_title" to "Trash is empty",
                "empty_trash_sub" to "Files moved from Clean or Files end up here and can be restored.",
                "trash_hint" to "Tap to restore to Download, long-press to delete forever.",
                "restored" to "Restored to Download",
                "restore_fail" to "Restore failed",
                "delete_forever_q" to "Delete forever?",
                "delete" to "Delete",
                "empty_trash_btn" to "Empty trash",
                "empty_trash_q" to "Empty the trash?",
                "empty_btn" to "Empty",
                "deleted_forever" to "deleted forever",
                "access_ok" to "✓ All-files access granted",
                "access_no" to "All-files access not granted",
                "access_sub" to "Needed to analyze and manage internal storage",
                "root_title" to "Superuser access (root)",
                "root_sub" to "Check root and request permission from KernelSU/Magisk",
                "big_threshold" to "Very large file threshold",
                "tap_change" to "Tap to change",
                "old_downloads" to "Forgotten downloads after",
                "days" to "days",
                "hidden_on" to "✓ Hidden files visible",
                "hidden_off" to "Hidden files not visible",
                "tap_hide" to "Tap to hide them",
                "tap_show" to "Tap to show them",
                "about_desc" to "File manager and honest cleaning. No ads, no internet permission, no data leaves the phone.",
                "empty_file" to "Empty file for",
                "old_screenshot" to "Screenshot old by",
                "forgotten_download" to "Download forgotten for",
                "very_big" to "Very large file",
                "big_old" to "Large and untouched for over a year",
                "duplicate" to "Possible duplicate"
            ),
            "es" to mapOf(
                "cancel" to "Cancelar",
                "grant" to "Conceder permiso",
                "perm_needed" to "Permiso necesario",
                "perm_msg" to "Se necesita acceso al almacenamiento para leer y gestionar archivos. Ningún dato sale del teléfono: todo es local, la app ni siquiera tiene permiso de internet.",
                "perm_card" to "Se necesita permiso de acceso a archivos",
                "perm_card_sub" to "Sin él, Krylo Manager no puede ver el almacenamiento interno.",
                "quick_desc" to "Archivos grandes, duplicados, capturas viejas y descargas olvidadas. Solo números reales, papelera restaurable.",
                "analyze_clean" to "Analizar y limpiar",
                "loading" to "cargando…",
                "calculating" to "calculando…",
                "files_word" to "archivos",
                "no_recent" to "Sin archivos recientes.",
                "results_for" to "resultados para",
                "searching" to "buscando en todo el almacenamiento…",
                "no_results" to "Ningún archivo encontrado.",
                "up" to "⬆ Arriba",
                "new_folder_btn" to "＋ Carpeta",
                "sort" to "Ordenar",
                "empty_folder" to "Carpeta vacía.",
                "hint_tap" to "Toca para abrir • Mantén pulsado para seleccionar varios archivos.",
                "items" to "elementos",
                "selected" to "seleccionados",
                "copy" to "Copiar",
                "cut" to "Cortar",
                "share" to "Compartir",
                "rename" to "Renombrar",
                "details" to "Detalles",
                "copied_msg" to "Copiados: ve a la carpeta de destino y pega",
                "cut_msg" to "Cortados: ve a la carpeta de destino y pega",
                "paste" to "Pegar",
                "to_move" to "archivos para mover aquí",
                "to_copy" to "archivos para copiar aquí",
                "done" to "Hecho",
                "moved_word" to "movidos",
                "copied_word" to "copiados",
                "folders_no_trash" to "Las carpetas no van a la papelera: selecciona archivos",
                "move_trash_q" to "¿Mover a la papelera?",
                "restore_note" to "Podrás restaurarlos desde la Papelera.",
                "move" to "Mover",
                "moved_trash" to "archivos a la papelera",
                "select_one" to "Selecciona al menos un archivo",
                "share_with" to "Compartir con",
                "share_fail" to "Error al compartir",
                "no_app_open" to "Ninguna app puede abrir este archivo",
                "exists_name" to "Ya existe un archivo con este nombre",
                "renamed" to "Renombrado",
                "rename_fail" to "Error al renombrar",
                "path" to "Ruta",
                "size" to "Tamaño",
                "modified" to "Modificado",
                "folder_word" to "carpeta",
                "new_folder" to "Nueva carpeta",
                "folder_name" to "Nombre de carpeta",
                "create" to "Crear",
                "folder_created" to "Carpeta creada",
                "create_fail" to "Error al crear",
                "honest_analysis" to "Análisis honesto",
                "analyzing" to "Analizando…",
                "analyzing_sub" to "Leyendo carpetas reales, tarda unos segundos.",
                "nothing_clean" to "Nada que limpiar",
                "nothing_clean_sub" to "Sin archivos grandes olvidados, duplicados ni capturas viejas. Tu teléfono ya está en orden.",
                "recoverable" to "recuperables",
                "select_trash_note" to "Selecciona los que mover a la papelera: nada se borra al instante.",
                "move_selected_trash" to "Mover seleccionados a la papelera",
                "empty_trash_title" to "Papelera vacía",
                "empty_trash_sub" to "Los archivos movidos desde Limpieza o Archivos acaban aquí y puedes restaurarlos.",
                "trash_hint" to "Toca para restaurar en Descargas, mantén pulsado para eliminar definitivamente.",
                "restored" to "Restaurado en Descargas",
                "restore_fail" to "Error al restaurar",
                "delete_forever_q" to "¿Eliminar definitivamente?",
                "delete" to "Eliminar",
                "empty_trash_btn" to "Vaciar la papelera",
                "empty_trash_q" to "¿Vaciar la papelera?",
                "empty_btn" to "Vaciar",
                "deleted_forever" to "eliminados definitivamente",
                "access_ok" to "✓ Acceso a todos los archivos concedido",
                "access_no" to "Acceso a todos los archivos no concedido",
                "access_sub" to "Necesario para analizar y gestionar el almacenamiento interno",
                "root_title" to "Acceso superusuario (root)",
                "root_sub" to "Verifica root y solicita permiso a KernelSU/Magisk",
                "big_threshold" to "Umbral de archivos muy grandes",
                "tap_change" to "Toca para cambiar",
                "old_downloads" to "Descargas olvidadas después de",
                "days" to "días",
                "hidden_on" to "✓ Archivos ocultos visibles",
                "hidden_off" to "Archivos ocultos no visibles",
                "tap_hide" to "Toca para ocultarlos",
                "tap_show" to "Toca para mostrarlos",
                "about_desc" to "Gestor de archivos y limpieza honesta. Sin publicidad, sin permiso de internet, ningún dato sale del teléfono.",
                "empty_file" to "Archivo vacío desde hace",
                "old_screenshot" to "Captura de hace",
                "forgotten_download" to "Descarga olvidada desde hace",
                "very_big" to "Archivo muy grande",
                "big_old" to "Grande y sin tocar desde hace más de un año",
                "duplicate" to "Posible duplicado"
            ),
            "fr" to mapOf(
                "cancel" to "Annuler",
                "grant" to "Accorder l'autorisation",
                "perm_needed" to "Autorisation requise",
                "perm_msg" to "L'accès au stockage est nécessaire pour lire et gérer les fichiers. Aucune donnée ne quitte le téléphone : tout est local, l'app n'a même pas l'autorisation internet.",
                "perm_card" to "Autorisation d'accès aux fichiers requise",
                "perm_card_sub" to "Sans elle, Krylo Manager ne peut pas voir le stockage interne.",
                "quick_desc" to "Gros fichiers, doublons, vieilles captures et téléchargements oubliés. Que des chiffres réels, corbeille restaurable.",
                "analyze_clean" to "Analyser et nettoyer",
                "loading" to "chargement…",
                "calculating" to "calcul…",
                "files_word" to "fichiers",
                "no_recent" to "Aucun fichier récent.",
                "results_for" to "résultats pour",
                "searching" to "recherche dans tout le stockage…",
                "no_results" to "Aucun fichier trouvé.",
                "up" to "⬆ Haut",
                "new_folder_btn" to "＋ Dossier",
                "sort" to "Trier",
                "empty_folder" to "Dossier vide.",
                "hint_tap" to "Touchez pour ouvrir • Appui long pour sélectionner plusieurs fichiers.",
                "items" to "éléments",
                "selected" to "sélectionnés",
                "copy" to "Copier",
                "cut" to "Couper",
                "share" to "Partager",
                "rename" to "Renommer",
                "details" to "Détails",
                "copied_msg" to "Copiés : allez dans le dossier de destination et collez",
                "cut_msg" to "Coupés : allez dans le dossier de destination et collez",
                "paste" to "Coller",
                "to_move" to "fichiers à déplacer ici",
                "to_copy" to "fichiers à copier ici",
                "done" to "Terminé",
                "moved_word" to "déplacés",
                "copied_word" to "copiés",
                "folders_no_trash" to "Les dossiers ne vont pas à la corbeille : sélectionnez des fichiers",
                "move_trash_q" to "Déplacer vers la corbeille ?",
                "restore_note" to "Vous pourrez les restaurer depuis la Corbeille.",
                "move" to "Déplacer",
                "moved_trash" to "fichiers à la corbeille",
                "select_one" to "Sélectionnez au moins un fichier",
                "share_with" to "Partager avec",
                "share_fail" to "Partage échoué",
                "no_app_open" to "Aucune app ne peut ouvrir ce fichier",
                "exists_name" to "Un fichier avec ce nom existe déjà",
                "renamed" to "Renommé",
                "rename_fail" to "Renommage échoué",
                "path" to "Chemin",
                "size" to "Taille",
                "modified" to "Modifié",
                "folder_word" to "dossier",
                "new_folder" to "Nouveau dossier",
                "folder_name" to "Nom du dossier",
                "create" to "Créer",
                "folder_created" to "Dossier créé",
                "create_fail" to "Création échouée",
                "honest_analysis" to "Analyse honnête",
                "analyzing" to "Analyse en cours…",
                "analyzing_sub" to "Lecture des vrais dossiers, quelques secondes.",
                "nothing_clean" to "Rien à nettoyer",
                "nothing_clean_sub" to "Aucun gros fichier oublié, doublon ou vieille capture. Votre téléphone est déjà en ordre.",
                "recoverable" to "récupérables",
                "select_trash_note" to "Sélectionnez ceux à déplacer vers la corbeille : rien n'est supprimé immédiatement.",
                "move_selected_trash" to "Déplacer la sélection vers la corbeille",
                "empty_trash_title" to "Corbeille vide",
                "empty_trash_sub" to "Les fichiers déplacés depuis Nettoyage ou Fichiers arrivent ici et peuvent être restaurés.",
                "trash_hint" to "Touchez pour restaurer dans Téléchargements, appui long pour supprimer définitivement.",
                "restored" to "Restauré dans Téléchargements",
                "restore_fail" to "Restauration échouée",
                "delete_forever_q" to "Supprimer définitivement ?",
                "delete" to "Supprimer",
                "empty_trash_btn" to "Vider la corbeille",
                "empty_trash_q" to "Vider la corbeille ?",
                "empty_btn" to "Vider",
                "deleted_forever" to "supprimés définitivement",
                "access_ok" to "✓ Accès à tous les fichiers accordé",
                "access_no" to "Accès à tous les fichiers non accordé",
                "access_sub" to "Nécessaire pour analyser et gérer le stockage interne",
                "root_title" to "Accès superutilisateur (root)",
                "root_sub" to "Vérifier le root et demander l'autorisation à KernelSU/Magisk",
                "big_threshold" to "Seuil des très gros fichiers",
                "tap_change" to "Touchez pour changer",
                "old_downloads" to "Téléchargements oubliés après",
                "days" to "jours",
                "hidden_on" to "✓ Fichiers cachés visibles",
                "hidden_off" to "Fichiers cachés non visibles",
                "tap_hide" to "Touchez pour les masquer",
                "tap_show" to "Touchez pour les afficher",
                "about_desc" to "Gestionnaire de fichiers et nettoyage honnête. Aucune pub, aucune autorisation internet, aucune donnée ne quitte le téléphone.",
                "empty_file" to "Fichier vide depuis",
                "old_screenshot" to "Capture vieille de",
                "forgotten_download" to "Téléchargement oublié depuis",
                "very_big" to "Très gros fichier",
                "big_old" to "Gros et intact depuis plus d'un an",
                "duplicate" to "Doublon possible"
            ),
            "de" to mapOf(
                "cancel" to "Abbrechen",
                "grant" to "Berechtigung erteilen",
                "perm_needed" to "Berechtigung nötig",
                "perm_msg" to "Für Dateien ist Speicherzugriff nötig. Keine Daten verlassen das Handy: alles lokal, die App hat nicht einmal Internetberechtigung.",
                "perm_card" to "Dateizugriff nötig",
                "perm_card_sub" to "Ohne ihn kann Krylo Manager den internen Speicher nicht sehen.",
                "quick_desc" to "Große Dateien, Duplikate, alte Screenshots und vergessene Downloads. Nur echte Zahlen, wiederherstellbarer Papierkorb.",
                "analyze_clean" to "Analysieren und reinigen",
                "loading" to "lädt…",
                "calculating" to "berechne…",
                "files_word" to "Dateien",
                "no_recent" to "Keine aktuellen Dateien.",
                "results_for" to "Ergebnisse für",
                "searching" to "durchsuche den gesamten Speicher…",
                "no_results" to "Keine Dateien gefunden.",
                "up" to "⬆ Hoch",
                "new_folder_btn" to "＋ Ordner",
                "sort" to "Sortieren",
                "empty_folder" to "Leerer Ordner.",
                "hint_tap" to "Tippen zum Öffnen • Lange drücken für Mehrfachauswahl.",
                "items" to "Elemente",
                "selected" to "ausgewählt",
                "copy" to "Kopieren",
                "cut" to "Ausschneiden",
                "share" to "Teilen",
                "rename" to "Umbenennen",
                "details" to "Details",
                "copied_msg" to "Kopiert: Zielordner öffnen und einfügen",
                "cut_msg" to "Ausgeschnitten: Zielordner öffnen und einfügen",
                "paste" to "Einfügen",
                "to_move" to "Dateien hierher verschieben",
                "to_copy" to "Dateien hierher kopieren",
                "done" to "Fertig",
                "moved_word" to "verschoben",
                "copied_word" to "kopiert",
                "folders_no_trash" to "Ordner können nicht in den Papierkorb: Dateien auswählen",
                "move_trash_q" to "In den Papierkorb verschieben?",
                "restore_note" to "Wiederherstellung aus dem Papierkorb möglich.",
                "move" to "Verschieben",
                "moved_trash" to "Dateien in den Papierkorb",
                "select_one" to "Mindestens eine Datei auswählen",
                "share_with" to "Teilen mit",
                "share_fail" to "Teilen fehlgeschlagen",
                "no_app_open" to "Keine App kann diese Datei öffnen",
                "exists_name" to "Eine Datei mit diesem Namen existiert bereits",
                "renamed" to "Umbenannt",
                "rename_fail" to "Umbenennen fehlgeschlagen",
                "path" to "Pfad",
                "size" to "Größe",
                "modified" to "Geändert",
                "folder_word" to "Ordner",
                "new_folder" to "Neuer Ordner",
                "folder_name" to "Ordnername",
                "create" to "Erstellen",
                "folder_created" to "Ordner erstellt",
                "create_fail" to "Erstellen fehlgeschlagen",
                "honest_analysis" to "Ehrliche Analyse",
                "analyzing" to "Analyse läuft…",
                "analyzing_sub" to "Echte Ordner werden gelesen, wenige Sekunden.",
                "nothing_clean" to "Nichts zu reinigen",
                "nothing_clean_sub" to "Keine vergessenen großen Dateien, Duplikate oder alten Screenshots. Ihr Handy ist bereits ordentlich.",
                "recoverable" to "wiederherstellbar",
                "select_trash_note" to "Dateien für den Papierkorb auswählen: nichts wird sofort gelöscht.",
                "move_selected_trash" to "Ausgewählte in den Papierkorb",
                "empty_trash_title" to "Papierkorb leer",
                "empty_trash_sub" to "Dateien aus Reinigen oder Dateien landen hier und können wiederhergestellt werden.",
                "trash_hint" to "Tippen zum Wiederherstellen in Downloads, lange drücken zum endgültigen Löschen.",
                "restored" to "In Downloads wiederhergestellt",
                "restore_fail" to "Wiederherstellen fehlgeschlagen",
                "delete_forever_q" to "Endgültig löschen?",
                "delete" to "Löschen",
                "empty_trash_btn" to "Papierkorb leeren",
                "empty_trash_q" to "Papierkorb leeren?",
                "empty_btn" to "Leeren",
                "deleted_forever" to "endgültig gelöscht",
                "access_ok" to "✓ Zugriff auf alle Dateien erteilt",
                "access_no" to "Zugriff auf alle Dateien nicht erteilt",
                "access_sub" to "Nötig zum Analysieren und Verwalten des internen Speichers",
                "root_title" to "Superuser-Zugriff (root)",
                "root_sub" to "Root prüfen und Berechtigung bei KernelSU/Magisk anfragen",
                "big_threshold" to "Schwelle für sehr große Dateien",
                "tap_change" to "Tippen zum Ändern",
                "old_downloads" to "Vergessene Downloads nach",
                "days" to "Tagen",
                "hidden_on" to "✓ Versteckte Dateien sichtbar",
                "hidden_off" to "Versteckte Dateien nicht sichtbar",
                "tap_hide" to "Tippen zum Ausblenden",
                "tap_show" to "Tippen zum Anzeigen",
                "about_desc" to "Dateimanager und ehrliche Reinigung. Keine Werbung, keine Internetberechtigung, keine Daten verlassen das Handy.",
                "empty_file" to "Leere Datei seit",
                "old_screenshot" to "Screenshot alt",
                "forgotten_download" to "Download vergessen seit",
                "very_big" to "Sehr große Datei",
                "big_old" to "Groß und seit über einem Jahr unberührt",
                "duplicate" to "Mögliches Duplikat"
            ),
            "pt" to mapOf(
                "cancel" to "Cancelar",
                "grant" to "Conceder permissão",
                "perm_needed" to "Permissão necessária",
                "perm_msg" to "É necessário acesso ao armazenamento para ler e gerir ficheiros. Nenhum dado sai do telemóvel: tudo é local, a app nem tem permissão de internet.",
                "perm_card" to "Permissão de acesso a ficheiros necessária",
                "perm_card_sub" to "Sem ela, o Krylo Manager não consegue ver o armazenamento interno.",
                "quick_desc" to "Ficheiros grandes, duplicados, capturas antigas e downloads esquecidos. Só números reais, lixo restaurável.",
                "analyze_clean" to "Analisar e limpar",
                "loading" to "a carregar…",
                "calculating" to "a calcular…",
                "files_word" to "ficheiros",
                "no_recent" to "Sem ficheiros recentes.",
                "results_for" to "resultados para",
                "searching" to "a procurar em todo o armazenamento…",
                "no_results" to "Nenhum ficheiro encontrado.",
                "up" to "⬆ Cima",
                "new_folder_btn" to "＋ Pasta",
                "sort" to "Ordenar",
                "empty_folder" to "Pasta vazia.",
                "hint_tap" to "Toque para abrir • Pressione longamente para selecionar vários ficheiros.",
                "items" to "itens",
                "selected" to "selecionados",
                "copy" to "Copiar",
                "cut" to "Cortar",
                "share" to "Partilhar",
                "rename" to "Renomear",
                "details" to "Detalhes",
                "copied_msg" to "Copiados: vá à pasta de destino e cole",
                "cut_msg" to "Cortados: vá à pasta de destino e cole",
                "paste" to "Colar",
                "to_move" to "ficheiros para mover para aqui",
                "to_copy" to "ficheiros para copiar para aqui",
                "done" to "Feito",
                "moved_word" to "movidos",
                "copied_word" to "copiados",
                "folders_no_trash" to "As pastas não vão para o lixo: selecione ficheiros",
                "move_trash_q" to "Mover para o lixo?",
                "restore_note" to "Poderá restaurá-los do Lixo.",
                "move" to "Mover",
                "moved_trash" to "ficheiros para o lixo",
                "select_one" to "Selecione pelo menos um ficheiro",
                "share_with" to "Partilhar com",
                "share_fail" to "Partilha falhou",
                "no_app_open" to "Nenhuma app consegue abrir este ficheiro",
                "exists_name" to "Já existe um ficheiro com este nome",
                "renamed" to "Renomeado",
                "rename_fail" to "Renomear falhou",
                "path" to "Caminho",
                "size" to "Tamanho",
                "modified" to "Modificado",
                "folder_word" to "pasta",
                "new_folder" to "Nova pasta",
                "folder_name" to "Nome da pasta",
                "create" to "Criar",
                "folder_created" to "Pasta criada",
                "create_fail" to "Criação falhou",
                "honest_analysis" to "Análise honesta",
                "analyzing" to "A analisar…",
                "analyzing_sub" to "A ler pastas reais, demora alguns segundos.",
                "nothing_clean" to "Nada para limpar",
                "nothing_clean_sub" to "Sem ficheiros grandes esquecidos, duplicados ou capturas antigas. O telemóvel já está em ordem.",
                "recoverable" to "recuperáveis",
                "select_trash_note" to "Selecione os que mover para o lixo: nada é apagado de imediato.",
                "move_selected_trash" to "Mover selecionados para o lixo",
                "empty_trash_title" to "Lixo vazio",
                "empty_trash_sub" to "Os ficheiros movidos de Limpeza ou Ficheiros vêm para aqui e podem ser restaurados.",
                "trash_hint" to "Toque para restaurar em Downloads, pressione longamente para apagar definitivamente.",
                "restored" to "Restaurado em Downloads",
                "restore_fail" to "Restauro falhou",
                "delete_forever_q" to "Apagar definitivamente?",
                "delete" to "Apagar",
                "empty_trash_btn" to "Esvaziar o lixo",
                "empty_trash_q" to "Esvaziar o lixo?",
                "empty_btn" to "Esvaziar",
                "deleted_forever" to "apagados definitivamente",
                "access_ok" to "✓ Acesso a todos os ficheiros concedido",
                "access_no" to "Acesso a todos os ficheiros não concedido",
                "access_sub" to "Necessário para analisar e gerir o armazenamento interno",
                "root_title" to "Acesso superutilizador (root)",
                "root_sub" to "Verificar root e pedir permissão ao KernelSU/Magisk",
                "big_threshold" to "Limite de ficheiros muito grandes",
                "tap_change" to "Toque para alterar",
                "old_downloads" to "Downloads esquecidos após",
                "days" to "dias",
                "hidden_on" to "✓ Ficheiros ocultos visíveis",
                "hidden_off" to "Ficheiros ocultos não visíveis",
                "tap_hide" to "Toque para os ocultar",
                "tap_show" to "Toque para os mostrar",
                "about_desc" to "Gestor de ficheiros e limpeza honesta. Sem publicidade, sem permissão de internet, nenhum dado sai do telemóvel.",
                "empty_file" to "Ficheiro vazio há",
                "old_screenshot" to "Captura antiga de",
                "forgotten_download" to "Download esquecido há",
                "very_big" to "Ficheiro muito grande",
                "big_old" to "Grande e intocado há mais de um ano",
                "duplicate" to "Possível duplicado"
            )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        android.util.Log.i("Krylo", CHANNEL_MARKER)
        initPrivileged()
        applyTheme()
        buildUi()
        settingsScrollY = savedInstanceState?.getInt("settings_scroll", 0) ?: 0
        val restoreTab = savedInstanceState?.getString("tab") ?: "home"
        savedInstanceState?.getString("dir")?.let { currentDir = File(it) }
        val restoreSearch = savedInstanceState?.getString("search_query")
        val restoreSearchRoot = savedInstanceState?.getString("search_root")
        showTab(restoreTab)
        // dopo showTab (che azzera la selezione): ripristina da recreate
        // SENZA exists() sul thread UI (percorsi stantii filtrati dalle
        // operazioni che li usano), con tetti anti-Bundle enorme.
        savedInstanceState?.getStringArrayList("selected")?.let {
            selected.addAll(it.take(500))
        }
        savedInstanceState?.getStringArrayList("clean_selected")?.let {
            cleanSelectedPaths.addAll(it.take(500))
        }
        savedInstanceState?.getStringArrayList("clipboard")?.takeIf { it.isNotEmpty() }?.let {
            clipboard = it.take(500).map { path -> File(path) } to
                (savedInstanceState.getBoolean("clipboard_cut", false))
        }
        savedInstanceState?.getStringArrayList("nav_back")?.let {
            navBackStack.addAll(it.takeLast(50))
        }
        savedInstanceState?.getStringArrayList("nav_forward")?.let {
            navForwardStack.addAll(it.takeLast(50))
        }
        cleanGroup = savedInstanceState?.getString("clean_group")
        savedInstanceState?.getString("category")?.let { cat ->
            categories.firstOrNull { it.first == cat }?.let { categoryFilter = it.first to it.third }
        }
        if (savedInstanceState != null && restoreTab == "file") {
            if (!restoreSearch.isNullOrEmpty())
                searchFiles(restoreSearch, restoreSearchRoot?.let { File(it) })
            else showFiles()
        }
        if (savedInstanceState != null && restoreTab == "pulizia") showCleanHome()
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
        val startAction = intent.action
        // P0: INSTALL_RESULT va solo al receiver non esportato.
        // MainActivity è esportata: un intent esterno con questa azione
        // (e un EXTRA_INTENT annidato) viene ignorato, mai lanciato.
        // P2: solo al primo avvio. recreate() (tema/lingua/font/sfondo in
        // Impostazioni) ricrea l'activity con l'intent ORIGINALE: senza
        // guard, un file aperto con Krylo veniva ricopiato in Download e
        // un APK reinstallato a ogni cambio impostazione. I nuovi intent
        // a caldo arrivano da onNewIntent.
        if (savedInstanceState == null &&
            intent.action != InstallResultReceiver.ACTION_INSTALL_RESULT)
            handleIncomingIntent(intent)
        intent = Intent()
        // Update checker canary 1.4.6: controllo automatico solo ad
        // avvio normale (mai sopra installazioni/file in arrivo),
        // con throttle 24h e toggle; silenzioso se offline/aggiornato.
        if (!STABLE_CHANNEL && savedInstanceState == null &&
            (startAction == Intent.ACTION_MAIN || startAction == null))
            window.decorView.postDelayed({ checkForUpdates(false) }, 1500)
        cleanupStaleMediaStoreOnce()
        cleanupInstalledUpdateApk()
        cleanupInstallCacheStale()
        if (savedInstanceState == null) sweepResiduesAtStartup()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab)
        outState.putInt("settings_scroll", if (tab == "impostazioni" && ::scrollView.isInitialized) scrollView.scrollY else settingsScrollY)
        outState.putString("dir", currentDir.absolutePath)
        outState.putStringArrayList("selected", ArrayList(selected.take(500)))
        outState.putStringArrayList("clean_selected",
            ArrayList(cleanSelectedPaths.take(500)))
        clipboard?.let { (files, isCut) ->
            outState.putStringArrayList("clipboard",
                ArrayList(files.take(500).map { it.absolutePath }))
            outState.putBoolean("clipboard_cut", isCut)
        }
        outState.putStringArrayList("nav_back", ArrayList(navBackStack.takeLast(50)))
        outState.putStringArrayList("nav_forward",
            ArrayList(navForwardStack.takeLast(50)))
        if (searchActive) {
            lastSearchQuery?.let { outState.putString("search_query", it) }
            searchRoot?.let { outState.putString("search_root", it.absolutePath) }
        }
        cleanGroup?.let { outState.putString("clean_group", it) }
        categoryFilter?.let { outState.putString("category", it.first) }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action != InstallResultReceiver.ACTION_INSTALL_RESULT) handleIncomingIntent(intent)
    }
    private fun requestInstallPermission(pending: File?) {
        prefs.edit().putBoolean("pending_install_awaiting", true)
            .putString("pending_install_path", pending?.absolutePath).apply()
        toast(t("install_perm"))
        startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
    }
    private fun canInstall() = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()
    // Sicurezza 1.4.5: nome file da altre app mai fidato. DISPLAY_NAME puo'
    // contenere ../../ e scrivere fuori da Download/cache (path traversal):
    // resta solo il nome base ripulito, mai separatori ne' nomi riservati.
    private fun safeIncomingName(raw: String?, fallback: String = "file"): String {
        var n = (raw ?: "").replace('\\', '/').substringAfterLast('/').trim()
        n = n.replace(Regex("[\\u0000-\\u001f]"), "").trim('.', ' ')
        if (n.isEmpty() || n == "." || n == "..") n = fallback
        if (n.length > 180) {
            val ext = n.substringAfterLast('.', "")
            n = if (ext.isNotEmpty() && ext.length <= 10) n.take(180 - ext.length - 1) + "." + ext else n.take(180)
        }
        return n
    }
    // P1: dati privati mai in ingresso. Il manifest accetta scheme=file e
    // content: un'altra app poteva far copiare in Download (o installare)
    // file dai dati privati di Krylo (filesDir/clonekey, shared_prefs...)
    // con un URI artefatto, aggirando la protezione di FileShareProvider.
    // Qui si scarta ogni URI che RISOLVE dentro filesDir.parentFile (e
    // l'equivalente device-protected), cache esclusa come in
    // FileShareProvider: nella cache non ci sono segreti e ci passano
    // update/plugin verificati e anteprime archivio che Krylo stessa
    // condivide all'installer/chooser. I content legittimi (MediaStore,
    // DocumentsProvider, provider di altre app con grant) non risolvono
    // in quel percorso e passano invariati; file:// fuori dai dati
    // privati resta accettato come prima.
    private fun privateAppRoots(): List<String> {
        val roots = mutableListOf<File>()
        filesDir.parentFile?.let { roots.add(it) }
        if (Build.VERSION.SDK_INT >= 24) try {
            createDeviceProtectedStorageContext().filesDir.parentFile?.let { roots.add(it) }
        } catch (e: Exception) { }
        return roots.map { try { it.canonicalPath } catch (e: Exception) { it.absolutePath } }
            .distinct()
    }
    private fun isInPrivateAppData(path: String): Boolean {
        if (path.isBlank()) return false
        val canon = try { File(path).canonicalPath } catch (e: Exception) { return true }
        val caches = mutableListOf(cacheDir)
        if (Build.VERSION.SDK_INT >= 24) try {
            caches.add(createDeviceProtectedStorageContext().cacheDir)
        } catch (e: Exception) { }
        val inCache = caches.any {
            val c = try { it.canonicalPath } catch (e: Exception) { it.absolutePath }
            canon == c || canon.startsWith(c + "/")
        }
        if (inCache) return false
        return privateAppRoots().any { canon == it || canon.startsWith(it + "/") }
    }
    private fun incomingUriBlocked(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val candidates = mutableListOf<String>()
        when (scheme) {
            // file:// non e' piu' dichiarato nel manifest e non viene
            // mai aperto: i mittenti moderni usano content:// con grant.
            "file" -> return true
            // Risorse di altre app: non risolvono in file privati nostri.
            "android.resource" -> return false
            "content" -> {
                val authority = uri.authority ?: ""
                val path = uri.path ?: ""
                when {
                    authority == "$packageName.fileprovider" -> {
                        // Provider proprio: mai accettato da intent esterni
                        // (un'altra app non deve farci aprire/condividere
                        // file tramite il nostro FileShareProvider).
                        return true
                    }
                    authority == "com.android.externalstorage.documents" -> {
                        // Document id "primary:Download/x" (o tree/.../document/...)
                        val docId = uri.lastPathSegment ?: ""
                        if (docId.startsWith("primary:"))
                            candidates.add(Environment.getExternalStorageDirectory()
                                .absolutePath + "/" + docId.removePrefix("primary:"))
                        else if (path.startsWith("/")) candidates.add(path)
                    }
                    // Altri provider: se il path sembra un percorso file
                    // assoluto lo si controlla; gli id opachi (MediaStore
                    // /external/file/123, /document/...) non cadono nei
                    // dati privati e passano.
                    path.startsWith("/") -> candidates.add(path)
                }
                // Provider con percorso annidato nel document id, es.
                // downloads "raw:/data/..." o segmenti assoluti codificati.
                for (segment in uri.pathSegments) {
                    if (segment.startsWith("/")) candidates.add(segment)
                    if (segment.contains(":/"))
                        candidates.add(segment.substringAfter(':'))
                }
            }
            // Scheme non previsti (http, intent, ...): mai aprire stream.
            else -> return true
        }
        return candidates.any { isInPrivateAppData(it) }
    }
    // P1: cache/install non deve accumulare APK aperti da altre app.
    // Pulizia sicura: solo file regolari diretti nella cartella, piu'
    // vecchi di 24h, mai quello in attesa di permesso installazione e
    // mai symlink seguiti (deleteTree scollega senza seguire).
    private fun cleanupInstallCacheStale() {
        thread {
            try {
                val pending = setOfNotNull(
                    prefs.getString("pending_install_path", null),
                    prefs.getString("pending_update_apk", null))
                val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
                for (name in listOf("install", "update", "plugins", "incoming-view")) {
                    File(cacheDir, name).listFiles()?.forEach { f ->
                        if (f.absolutePath in pending) return@forEach
                        if (f.lastModified() in 1 until cutoff)
                            SafeFileOps.deleteTree(f)
                    }
                }
            } catch (e: Exception) { }
        }
    }
    // Residui .krylo-*.part/.tmp e backup orfani (crash a meta'
    // operazione): sweeper SafeFileOps sulle cartelle note, in
    // background al primo avvio. Ripristini segnalati, rimozioni no.
    private fun sweepResiduesAtStartup() {
        thread {
            try {
                val dirs = listOfNotNull(
                    Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS),
                    Environment.getExternalStorageDirectory(),
                    cacheDir, externalCacheDir)
                var restored = 0
                for (dir in dirs) {
                    val report = SafeFileOps.sweepResidues(dir, maxDepth = 1)
                    restored += report.restored.size
                    if (report.restored.isNotEmpty() || report.keptAmbiguous.isNotEmpty())
                        android.util.Log.i("Krylo Manager",
                            "sweep ${dir.absolutePath}: restored=${report.restored.size} " +
                                "kept=${report.keptAmbiguous.size} removed=${report.removed.size}")
                }
                if (restored > 0) runOnUiThread {
                    toast(String.format(Locale.ROOT, t("residue_restored"), restored), true)
                    refresh(true)
                }
            } catch (e: Exception) { }
        }
    }
    // Dopo il commit PackageInstaller il sistema ha la sua copia: la
    // copia in cache/install si puo' eliminare subito (successo o
    // errore). I file dell'utente fuori dalla cache non si toccano.
    private fun deleteInstallCacheCopy(f: File) {
        try {
            val dir = File(cacheDir, "install").canonicalPath
            val canon = f.canonicalPath
            val pending = prefs.getString("pending_install_path", null)
            if (canon.startsWith(dir + "/") && f.absolutePath != pending)
                SafeFileOps.deleteTree(f)
        } catch (e: Exception) { }
    }

    private data class IncomingMeta(val displayName: String?, val size: Long?)

    private fun queryIncomingMeta(uri: Uri): IncomingMeta {
        var displayName: String? = null
        var size: Long? = null
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val iName = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (iName >= 0 && !c.isNull(iName)) displayName = c.getString(iName)
                    val iSize = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (iSize >= 0 && !c.isNull(iSize)) size = c.getLong(iSize)
                }
            }
        } catch (e: Exception) { }
        return IncomingMeta(displayName, size)
    }

    private fun queryUriColumn(uri: Uri, column: String): String? {
        return try {
            contentResolver.query(uri, arrayOf(column), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(column)
                if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) c.getString(idx) else null
            }
        } catch (e: Exception) { null }
    }

    private fun queryMediaStoreData(collection: Uri, id: Long): String? {
        return try {
            contentResolver.query(collection,
                arrayOf(android.provider.MediaStore.MediaColumns.DATA),
                android.provider.MediaStore.MediaColumns._ID + "=?",
                arrayOf(id.toString()), null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.MediaStore.MediaColumns.DATA)
                if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) c.getString(idx) else null
            }
        } catch (e: Exception) { null }
    }

    // Un percorso candidato diventa "originale" solo se esiste, e' un
    // file leggibile, non sta nei dati privati Krylo e concorda con
    // nome/dimensione dichiarati dal provider. Se qualcosa non torna,
    // niente fiducia: si passa alla cache privata temporanea.
    private fun validResolvedOriginal(path: String?, meta: IncomingMeta): File? {
        if (path.isNullOrBlank() || isInPrivateAppData(path)) return null
        val file = try { File(path).canonicalFile } catch (e: Exception) { return null }
        if (isInPrivateAppData(file.absolutePath)) return null
        if (!file.isFile || !file.canRead()) return null
        val expectedName = meta.displayName?.let { safeIncomingName(it, "") }
        if (!expectedName.isNullOrEmpty() && !file.name.equals(expectedName, ignoreCase = true))
            return null
        if (meta.size != null && meta.size >= 0 && file.length() != meta.size) return null
        return file
    }

    private fun documentIdOf(uri: Uri): String? {
        return try {
            when {
                android.provider.DocumentsContract.isDocumentUri(this, uri) ->
                    android.provider.DocumentsContract.getDocumentId(uri)
                uri.pathSegments.contains("tree") ->
                    android.provider.DocumentsContract.getTreeDocumentId(uri)
                else -> uri.lastPathSegment
            }
        } catch (e: Exception) { uri.lastPathSegment }
    }

    // ACTION_VIEW = Apri con: si apre l'ORIGINALE. Mai copia in
    // Download (era il bug "nome (1)" sui file gia' scaricati).
    // Risoluzione sicura per provider noti; gli URI opachi non
    // risolvibili finiscono in cache privata temporanea, invisibile.
    private fun resolveViewOriginal(uri: Uri, meta: IncomingMeta): File? {
        val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
        val authority = uri.authority ?: ""
        val candidates = mutableListOf<String?>()
        when (authority) {
            "$packageName.fileprovider" ->
                candidates.addAll(IncomingUriPaths.ownProviderCandidates(uri.path, primaryRoot))
            "com.android.externalstorage.documents" -> {
                documentIdOf(uri)?.let {
                    candidates.add(IncomingUriPaths.externalStorageDocumentPath(it, primaryRoot))
                }
            }
            "com.android.providers.downloads.documents" -> {
                val docId = documentIdOf(uri).orEmpty()
                candidates.add(IncomingUriPaths.downloadsDocumentPath(docId))
                IncomingUriPaths.numericDocumentId(docId)?.let { id ->
                    if (Build.VERSION.SDK_INT >= 29) {
                        candidates.add(queryMediaStoreData(
                            android.provider.MediaStore.Downloads.getContentUri(
                                android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY), id))
                    }
                    candidates.add(queryMediaStoreData(
                        Uri.parse("content://downloads/public_downloads"), id))
                    candidates.add(queryMediaStoreData(
                        android.provider.MediaStore.Files.getContentUri("external"), id))
                }
            }
            "com.android.providers.media.documents" -> {
                documentIdOf(uri)?.let { docId ->
                    IncomingUriPaths.mediaDocument(docId)?.let { (type, id) ->
                        val collection = when (type) {
                            "image" -> android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                            "video" -> android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                            "audio" -> android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                            else -> android.provider.MediaStore.Files.getContentUri("external")
                        }
                        candidates.add(queryMediaStoreData(collection, id))
                    }
                }
            }
        }
        // MediaStore diretto (content://media/external/.../id) e altri
        // provider di sistema: DATA e RELATIVE_PATH+DISPLAY_NAME.
        // validResolvedOriginal impone nome/dimensione coerenti.
        candidates.add(queryUriColumn(uri, android.provider.MediaStore.MediaColumns.DATA))
        if (Build.VERSION.SDK_INT >= 29) {
            val relative = queryUriColumn(uri, android.provider.MediaStore.MediaColumns.RELATIVE_PATH)
            candidates.add(IncomingUriPaths.relativeMediaPath(
                relative, meta.displayName, primaryRoot))
        }
        for (candidate in candidates) {
            validResolvedOriginal(candidate, meta)?.let { return it }
        }
        return null
    }

    private fun isInternallyHandledView(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in videoExts || ext in setOf(
            "pdf", "mp3", "wav", "ogg", "flac", "m4a", "aac", "opus",
            "zip", "rar", "7z", "tar", "gz", "tgz", "xz", "txt", "log", "md",
            "json", "xml", "csv", "ini", "sh", "kt", "java", "py", "html",
            "css", "js", "php", "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    }

    private fun showOriginalInFiles(file: File) {
        file.parentFile?.let { currentDir = it }
        categoryFilter = null
        selected.clear(); selected.add(file.absolutePath)
        tab = "file"; buildBottomNav(); showFiles()
        scrollView.post {
            rowViews[file.absolutePath]?.first?.let { row ->
                if (animationsOn()) scrollView.smoothScrollTo(0, (row.parent as View).top)
                else scrollView.scrollTo(0, (row.parent as View).top)
            }
        }
    }

    private fun handleViewIncoming(uri: Uri, displayName: String) {
        thread {
            val meta = queryIncomingMeta(uri)
            val name = safeIncomingName(meta.displayName ?: displayName)
            val original = resolveViewOriginal(uri, meta)
            if (original != null) {
                runOnUiThread {
                    showOriginalInFiles(original)
                    if (isInternallyHandledView(original.name)) {
                        openFile(original, externalPreview = true)
                    } else {
                        // Tipo non gestito: originale selezionato nella
                        // sua cartella, nessuna copia e nessun nuovo
                        // selettore che rimanda a Krylo in loop.
                        toast(t("no_app_open"), true)
                    }
                }
                return@thread
            }
            if (!isInternallyHandledView(name)) {
                runOnUiThread { toast(t("no_app_open"), true) }
                return@thread
            }
            // URI opaco non risolvibile: copia temporanea SOLO in
            // cache privata per anteprima. Mai Download, mai "(1)"
            // visibile all'utente; pulizia stale esistente.
            try {
                val dir = File(cacheDir, "incoming-view").apply { mkdirs() }
                val stream = try { contentResolver.openInputStream(uri) }
                    catch (e: SecurityException) { null }
                    catch (e: java.io.FileNotFoundException) { null }
                if (stream == null) throw Exception(t("incoming_unreadable"))
                val cached = stream.use { input ->
                    SafeFileOps.writeStreamToUnique(input, dir, name,
                        32L * 1024 * 1024 * 1024)
                } ?: throw Exception(t("incoming_too_big"))
                if (isInPrivateAppData(cached.absolutePath) &&
                    !cached.absolutePath.startsWith(cacheDir.canonicalPath + "/")) {
                    SafeFileOps.deleteTree(cached)
                    throw Exception(t("incoming_private_blocked"))
                }
                runOnUiThread { openFile(cached, externalPreview = true) }
            } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: t("incoming_unreadable"), true) }
            }
        }
    }


    private fun saveSharedText(sharedText: String, preview: Boolean) {
        thread {
            try {
                val dir = if (preview) File(cacheDir, "incoming-view").apply { mkdirs() }
                    else Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS)
                val name = "krylo-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)
                    .format(Date()) + ".txt"
                val bytes = sharedText.toByteArray(Charsets.UTF_8)
                val dest = SafeFileOps.writeStreamToUnique(
                    bytes.inputStream(), dir, name, 10L * 1024 * 1024)
                    ?: throw Exception("write failed")
                runOnUiThread {
                    if (preview) {
                        openFile(dest, externalPreview = true)
                    } else {
                        notifyMediaAdded(listOf(dest.absolutePath))
                        currentDir = dir; categoryFilter = null
                        tab = "file"; buildBottomNav(); showFiles()
                        toast("1 ${t("files_word")} → Download")
                    }
                }
            } catch (e: Exception) { runOnUiThread { toast(t("share_fail")) } }
        }
    }

    private fun installIncomingApk(uri: Uri, firstName: String) {
        // Installazione sempre da cache privata: nessuna copia in
        // Download e nessun "(1)" visibile, da VIEW come da SEND.
        thread {
            try {
                val dir = File(cacheDir, "install").apply { mkdirs() }
                val stream = try { contentResolver.openInputStream(uri) }
                    catch (e: SecurityException) { null }
                if (stream == null) throw Exception(t("incoming_unreadable"))
                val dest = stream.use { input ->
                    SafeFileOps.writeStreamToUnique(input, dir,
                        firstName.ifEmpty { "app.apk" }, 8L * 1024 * 1024 * 1024)
                } ?: throw Exception(t("incoming_too_big"))
                runOnUiThread {
                    val ln = dest.name.lowercase(Locale.ROOT)
                    if (ln.endsWith(".apks") || ln.endsWith(".xapk") || ln.endsWith(".apkm"))
                        installApks(dest) else installApkDirect(dest)
                }
            } catch (e: Exception) {
                runOnUiThread { toast(t("install_failed") + ": " + (e.message ?: "")) }
            }
        }
    }

    private fun saveIncomingToDownload(uris: List<Uri>) {
        thread {
            val destDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS)
            val saved = mutableListOf<File>()
            var failedTooBig = 0
            var failedUnreadable = 0
            var failedOther = 0
            for (uri in uris) {
                try {
                    var name = "file"
                    contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
                    }
                    if (name == "file") {
                        val mime = try { contentResolver.getType(uri) ?: "" }
                            catch (e: Exception) { "" }
                        val ext = MimeTypeMap.getSingleton()
                            .getExtensionFromMimeType(mime.substringBefore(';').trim())
                        if (!ext.isNullOrEmpty()) name = "file.$ext"
                    }
                    name = safeIncomingName(name)
                    val probe = File(destDir, name)
                    if (!isInsideDir(destDir, probe)) throw Exception("nome non sicuro")
                    val stream = try { contentResolver.openInputStream(uri) }
                        catch (e: SecurityException) { null }
                        catch (e: java.io.FileNotFoundException) { null }
                    if (stream == null) { failedUnreadable++; continue }
                    val dest = stream.use { input ->
                        SafeFileOps.writeStreamToUnique(input, destDir, name,
                            32L * 1024 * 1024 * 1024)
                    }
                    if (dest != null) saved.add(dest) else failedTooBig++
                } catch (e: SecurityException) { failedUnreadable++ }
                catch (e: java.io.FileNotFoundException) { failedUnreadable++ }
                catch (e: Exception) { failedOther++ }
            }
            val failed = failedTooBig + failedUnreadable + failedOther
            val failMessage = when {
                failedTooBig > 0 -> t("incoming_too_big")
                failedUnreadable > 0 -> t("incoming_unreadable")
                else -> t("incoming_failed")
            }
            runOnUiThread {
                if (saved.isNotEmpty()) {
                    currentDir = destDir; categoryFilter = null
                    selected.clear(); selected.addAll(saved.map { it.absolutePath })
                    tab = "file"; buildBottomNav(); showFiles()
                    scrollView.post {
                        rowViews[saved.first().absolutePath]?.first?.let { row ->
                            if (animationsOn()) scrollView.smoothScrollTo(0, (row.parent as View).top)
                else scrollView.scrollTo(0, (row.parent as View).top)
                        }
                    }
                    notifyMediaAdded(saved.map { it.absolutePath })
                    toast("${saved.size} ${t("files_word")} → Download")
                    if (failed > 0) toast(failMessage, true)
                } else if (failed > 0) toast(failMessage, true)
            }
        }
    }

    // Decisione Stefano: Condividi verso Krylo non salva in automatico.
    // Singolo: Salva in Download / Apri anteprima / Annulla.
    // Multiplo: Salva tutti / Anteprima del primo / Annulla.
    // APK: Installa (cache privata) / Salva / Annulla.
    private fun showShareChoice(uris: List<Uri>, firstName: String, isApk: Boolean) {
        val multiple = uris.size > 1
        val items = mutableListOf<String>()
        if (isApk) items.add(t("install"))
        items.add(t(if (multiple) "share_save_all_download" else "share_save_download"))
        if (!isApk) {
            items.add(t(if (multiple) "share_preview_first" else "share_open_preview"))
        }
        items.add(t("cancel"))
        val title = if (multiple) "${t("share_choice_title")} (${uris.size})"
            else firstName
        sheetMenu(title, items, rowMaxLines = 3) { pick ->
            val label = items[pick]
            when {
                isApk && pick == 0 -> installIncomingApk(uris[0], firstName)
                label == t("share_save_download") ||
                    label == t("share_save_all_download") ->
                    saveIncomingToDownload(uris)
                label == t("share_open_preview") ||
                    label == t("share_preview_first") ->
                    handleViewIncoming(uris[0], firstName)
                else -> { /* Annulla: nessuna copia, nessuna anteprima. */ }
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uris.add(it) }
            Intent.ACTION_SEND -> @Suppress("DEPRECATION")
                (intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { uris.add(it) }
            Intent.ACTION_SEND_MULTIPLE -> @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
        }
        // Alcune app condividono solo tramite ClipData: raccogli anche
        // quegli URI, senza duplicare EXTRA_STREAM/data.
        if (intent.action == Intent.ACTION_SEND ||
            intent.action == Intent.ACTION_SEND_MULTIPLE) {
            try {
                val clip = intent.clipData
                if (clip != null) {
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i).uri?.let { if (it !in uris) uris.add(it) }
                    }
                }
            } catch (e: Exception) { }
        }
        val blockedCount = uris.count { incomingUriBlocked(it) }
        if (blockedCount > 0) {
            uris.removeAll { incomingUriBlocked(it) }
            toast(t("incoming_private_blocked"), true)
            if (uris.isEmpty()) return
        }
        if (uris.isEmpty()) {
            // Testo condiviso: stessa scelta dei file, mai salvataggio
            // automatico. Anteprima da cache privata temporanea.
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (intent.action == Intent.ACTION_SEND && !sharedText.isNullOrBlank()) {
                sheetMenu(t("share_text_title"), listOf(
                    t("share_save_download"), t("share_open_preview"), t("cancel")),
                    rowMaxLines = 3) { pick ->
                    when (pick) {
                        0 -> saveSharedText(sharedText, preview = false)
                        1 -> saveSharedText(sharedText, preview = true)
                    }
                }
            }
            return
        }
        // APK aperto con Krylo Manager: installa diretto, niente copia "file"
        val mimeIn = try { contentResolver.getType(uris[0]) ?: intent.type ?: "" }
            catch (e: Exception) { intent.type ?: "" }
        val firstName = try {
            var n = ""
            contentResolver.query(uris[0], null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) n = c.getString(idx) ?: ""
            }
            if (n.isEmpty()) n = Uri.decode(uris[0].lastPathSegment ?: "")
                .substringAfterLast('/')
            // Nome mancante: "file" neutro + estensione dal MIME,
            // mai un nome inventato tipo app.apk per un non-APK.
            val ext = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mimeIn.substringBefore(';').trim())
            val fallback = if (!ext.isNullOrEmpty()) "file.$ext" else "file"
            val cleaned = safeIncomingName(n, fallback)
            if (cleaned == fallback || cleaned.contains('.')) cleaned
            else if (!ext.isNullOrEmpty()) "$cleaned.$ext" else cleaned
        } catch (e: Exception) {
            val ext = MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mimeIn.substringBefore(';').trim())
            safeIncomingName(Uri.decode(uris[0].lastPathSegment ?: "")
                .substringAfterLast('/'),
                if (!ext.isNullOrEmpty()) "file.$ext" else "file")
        }
        if (firstName.lowercase(Locale.ROOT).let {
                it.endsWith(".apk") || it.endsWith(".apks") ||
                it.endsWith(".xapk") || it.endsWith(".apkm") } ||
            mimeIn == "application/vnd.android.package-archive" || intent.type == "application/vnd.android.package-archive") {
            // VIEW: installa diretto da cache privata.
            // SEND: scelta Installa / Salva in Download / Annulla.
            if (intent.action == Intent.ACTION_VIEW) {
                installIncomingApk(uris[0], firstName)
            } else {
                showShareChoice(uris, firstName, isApk = true)
            }
            return
        }
        // Apri con (VIEW): originale o cache privata, MAI Download.
        // Condividi chiede prima Salva oppure Apri anteprima.
        if (intent.action == Intent.ACTION_VIEW) {
            handleViewIncoming(uris[0], firstName)
            return
        }
        // Condividi: scelta esplicita, mai salvataggio automatico.
        showShareChoice(uris, firstName, isApk = false)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Pulizia: Back pulisce prima la selezione Pulizia.
        if (tab == "pulizia" && cleanSelectedPaths.isNotEmpty()) {
            cleanSelectedPaths.clear()
            val scan = lastScan
            if (scan != null) showResults(scan, cleanGroup, preserveSelection = true)
            else showCleanHome()
            return
        }
        if (selected.isNotEmpty()) { selected.clear(); refresh(); return }
        if (operationInProgress && prefBool("confirm_interrupt", true)) {
            dialog().setTitle(t("confirm_interrupt"))
                .setMessage(t("interrupt_msg"))
                .setPositiveButton(t("interrupt_continue"), null)
                .setNegativeButton(t("interrupt_exit")) { _, _ -> finish() }.show()
            return
        }
        val backAction = prefs.getString("back_action", "up")
        if (backAction == "exit") { finish(); return }
        if (backAction == "home" && tab != "home") { showTab("home"); return }
        when {
            selected.isNotEmpty() -> { selected.clear(); refresh() }
            tab == "file" && categoryFilter != null -> { categoryFilter = null; showTab("home") }
            tab == "file" && searchActive -> { searchActive = false; showFiles() }
            tab == "file" && parentFolder(currentDir) != null -> navigateTo(parentFolder(currentDir)!!)
            tab == "pulizia" && cleanGroup != null && lastScan != null -> showResults(lastScan!!)
            tab == "pulizia" && lastScan != null -> { lastScan = null; showCleanHome() }
            tab != "home" -> showTab("home")
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    // Sistema unico animazioni/aptico (stile Pixel): durate brevi,
    // decelerazione, niente replay quando una barra viene solo
    // aggiornata (selezione/Pulizia la ricostruiscono a ogni tocco).
    private fun animationsOn() = prefBool("animations", true)
    // Transizione schermata pulita (video Stefano 25 dic: vecchia/nuova
    // si sovrapponevano in dissolvenza e l'header garbugliava). Mai alpha
    // sul contenitore: la schermata nuova resta opaca, niente vecchia
    // sotto. Reset a ogni navigazione cosi' un'animazione in corso del
    // tab precedente non viene ereditata da categoria/cartella nuova.
    private fun resetContentTransition() {
        if (!::content.isInitialized) return
        content.animate().cancel()
        content.alpha = 1f; content.translationY = 0f; content.translationX = 0f
        content.scaleX = 1f; content.scaleY = 1f
    }
    private fun animateContentIn() {
        // Transizione fluida DOPO la ricostruzione: vecchia schermata
        // gia' rimossa (niente overlap/doppio header), fondo opaco
        // crema sotto, fade+salita breve con decelerazione. Mai alpha
        // impostata prima di ricostruire, mai animazione residua del
        // tab precedente (cancel+reset in testa). Toggle spento:
        // istantaneo per scelta utente.
        resetContentTransition()
        if (!animationsOn()) return
        content.alpha = 0f; content.translationY = dp(14).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
            .withEndAction { resetContentTransition() }.start()
    }
    private fun haptic(view: View, constant: Int =
        android.view.HapticFeedbackConstants.KEYBOARD_TAP) {
        try { view.performHapticFeedback(constant) } catch (e: Exception) { }
    }
    private fun pressFeedback(view: View) {
        // Pressione fluida e sottile (0.985, non 0.97: le righe larghe
        // non "saltano" ai bordi), ritorno decelerato, cancel a ogni
        // nuovo tocco cosi' nessuna scala residua resta appesa durante
        // scroll/selezione. Toggle spento: nessuna scala.
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> if (animationsOn()) {
                    v.animate().cancel()
                    v.animate().scaleX(0.985f).scaleY(0.985f).setDuration(120)
                        .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    if (animationsOn()) v.animate().scaleX(1f).scaleY(1f).setDuration(200)
                        .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
                    else { v.scaleX = 1f; v.scaleY = 1f }
                }
            }
            false
        }
    }
    private var overlayKind: String? = null
    private fun animateOverlay(kind: String, view: View) {
        // La progress card (Annulla) sopravvive ai removeAllViews
        // dell'overlay durante un'operazione.
        if (operationInProgress) showProgressCard()
        val fresh = overlayKind != kind
        overlayKind = kind
        view.animate().cancel()
        // Salita fluida solo alla prima comparsa della barra: i
        // re-render a ogni selezione non la rigiocano (niente salto),
        // fondo opaco, fine animazione = stato pulito.
        if (fresh && animationsOn()) {
            view.alpha = 0f; view.translationY = dp(18).toFloat()
            view.animate().alpha(1f).translationY(0f).setDuration(240)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .withEndAction { view.alpha = 1f; view.translationY = 0f }.start()
        } else { view.alpha = 1f; view.translationY = 0f }
        view.translationX = 0f; view.scaleX = 1f; view.scaleY = 1f
    }
    private fun rounded(bg: Int, r: Int = 18) = GradientDrawable().apply {
        setColor(bg); cornerRadius = dp(r).toFloat()
        setStroke(dp(1), line)
    }
    private fun label(t: String, s: Float, c: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = s * fontScale(); setTextColor(c)
        // Ellissi sempre: con maxLines il testo non viene piu' tagliato
        // di netto (nomi file, percorsi, nav, barre, dialoghi).
        ellipsize = android.text.TextUtils.TruncateAt.END
        typeface = Typeface.create("sans-serif-medium", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun btn(t: String, bg: Int, fg: Int, click: () -> Unit) = Button(this).apply {
        text = t; textSize = 14f * fontScale(); setTextColor(fg); isAllCaps = false
        ellipsize = android.text.TextUtils.TruncateAt.END
        minWidth = 0; minimumWidth = 0
        background = rounded(bg, 12); setPadding(dp(14), dp(10), dp(14), dp(10)); minHeight = dp(48)
        pressFeedback(this)
        setOnClickListener { haptic(this); click() }
    }
    private fun fmt(b: Long): String = when {
        b >= 1_000_000_000 -> String.format(appLocale(), "%.1f GB", b / 1e9)
        b >= 1_000_000 -> String.format(appLocale(), "%.1f MB", b / 1e6)
        b >= 1_000 -> String.format(appLocale(), "%.0f KB", b / 1e3)
        else -> "$b B"
    }
    private val onGold: Int
        get() {
            // Scelta per contrasto reale (luminanza relativa WCAG):
            // il vecchio taglio 0.6 metteva testo bianco su accent
            // Monet medi, poco leggibile in tema chiaro.
            fun lin(c: Int): Double {
                val v = c / 255.0
                return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
            }
            val lum = 0.2126 * lin(Color.red(gold)) + 0.7152 * lin(Color.green(gold)) +
                0.0722 * lin(Color.blue(gold))
            val contrastWhite = 1.05 / (lum + 0.05)
            val contrastDark = (lum + 0.05) / 0.055
            return if (contrastDark >= contrastWhite) Color.parseColor("#1C1917") else Color.WHITE
        }
    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(w, h)

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(cream)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(2))
        }
        header.addView(label("Krylo", 20f, ink, true))
        header.addView(label(" Manager", 20f, gold, true))
        header.addView(View(this), lp(0, 1).apply { weight = 1f })
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_settings); setColorFilter(muted)
            contentDescription = t("settings")
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setPadding(dp(11), dp(11), dp(11), dp(11))
            pressFeedback(this)
            setOnClickListener { haptic(this); showTab("impostazioni") }
        })
        root.addView(header)

        scrollView = ScrollView(this).apply { isVerticalScrollBarEnabled = prefBool("fast_scroll", true); scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY;
            setOnScrollChangeListener { _, _, scrollY, _, _ ->
                if (tab == "impostazioni" && !rebuildingSettings) settingsScrollY = scrollY
                pumpThumbs()
            }
            setOnTouchListener { _, ev -> handlePullRefresh(ev) } }
        val scroll = scrollView
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cream)
            setPadding(dp(16), dp(6), dp(16), dp(196))
        }
        scroll.addView(content)
        root.addView(scroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f })

        bottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(cardBg); setPadding(dp(8), dp(4), dp(8), dp(6))
            elevation = dp(8).toFloat()
        }
        root.addView(bottomNav)
        val frame = FrameLayout(this).apply { setBackgroundColor(cream) }
        frame.addView(root)
        overlay = FrameLayout(this)
        frame.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // FAB + persistente, creato UNA volta e ancorato in basso a
        // destra sopra la bottom nav. Prima veniva ricreato a ogni
        // operazione dentro overlay (removeAllViews + addView) con
        // bottomMargin calcolato in quel momento: se in quel momento
        // l'inset inferiore includeva la tastiera, restava incollato
        // a mezz'aria anche a tastiera chiusa ("si sposta dove gli
        // pare"). Ora cambia solo la visibilita', mai la posizione.
        fabView = label("+", 30f, onGold, true).apply {
            gravity = Gravity.CENTER
            elevation = dp(12).toFloat()
            visibility = View.GONE
            pressFeedback(this)
            setOnClickListener {
                haptic(this)
                sheetMenu(t("create"), listOf(t("new_folder"), t("new_text_file"), t("open_drive") + "\u2026")) { w ->
                    when (w) { 0 -> createFolder(); 1 -> createTextFile(); else -> openFromDrive() }
                }
            }
        }
        frame.addView(fabView, FrameLayout.LayoutParams(dp(58), dp(58), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(18); bottomMargin = barBottomMargin(78)
        })
        // Indicatore pull-to-refresh: pillola piccola in alto, solo su gesto.
        pullIndicator = label("", 13f, onGold, true).apply {
            maxLines = 1
            background = rounded(gold, 16); gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8)); visibility = View.GONE
        }
        frame.addView(pullIndicator, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(52) })
        // Edge-to-edge: contenuto sotto le barre trasparenti, ma header e
        // bottom nav restano fuori dalle zone di sistema (padding sicuro
        // dagli insets reali: gesture bar o pulsanti, notch/fotocamera).
        frame.setOnApplyWindowInsetsListener { _, insets ->
            val top = insets.systemWindowInsetTop
            // stableInsetBottom = solo barra di navigazione/gesture,
            // MAI la tastiera: systemWindowInsetBottom con tastiera
            // aperta vale l'altezza della tastiera e avvelenava i
            // margini di FAB/barre ricreati in quel momento.
            val bottom = insets.stableInsetBottom
            sysInsetBottom = bottom
            // Insets laterali (notch/fotocamera in landscape): tutto il
            // contenuto, barre overlay incluse, resta fuori dalla tacca.
            frame.setPadding(insets.systemWindowInsetLeft, 0,
                insets.systemWindowInsetRight, 0)
            header.setPadding(dp(16), dp(8) + top, dp(16), dp(2))
            bottomNav.setPadding(dp(8), dp(4), dp(8), dp(6) + bottom)
            (pullIndicator.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.topMargin = dp(52) + top; pullIndicator.layoutParams = it
            }
            // Margine FAB sempre riallineato all'inset reale: ancorato
            // in basso a destra sopra la nav, niente salti.
            fabView?.let { fab ->
                (fab.layoutParams as? FrameLayout.LayoutParams)?.let {
                    it.bottomMargin = barBottomMargin(78); fab.layoutParams = it
                }
            }
            insets
        }
        setContentView(frame)
        buildBottomNav()
    }

    private fun buildBottomNav() {
        bottomNav.removeAllViews()
        val navItems = mutableListOf(
            Triple("home", R.drawable.ic_home, t("home")), Triple("file", R.drawable.ic_folder, t("file")),
            Triple("pulizia", R.drawable.ic_clean, t("clean")), Triple("cestino", R.drawable.ic_trash, t("trash")),
            Triple("impostazioni", R.drawable.ic_settings, t("settings"))
        )
        // "Plug-in" accanto a Cestino, solo se ci sono plugin
        // installati (le loro icone non stanno piu' nel launcher):
        // tocco = selezione del plugin installato da aprire.
        if (kryloPlugins().isNotEmpty())
            navItems.add(4, Triple("plugin", R.drawable.ic_plugin, t("plugin_nav")))
        for ((key, icon, title) in navItems) {
            val active = tab == key
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(2), dp(6), dp(2), dp(4)); minimumHeight = dp(56)
                contentDescription = title
                isSelected = active; isClickable = true; isFocusable = true
                if (active) background = rounded(accentSoft, 14)
                pressFeedback(this)
                setOnClickListener {
                    haptic(this)
                    if (key == "plugin") showPlugins() else showTab(key)
                }
            }
            item.addView(ImageView(this).apply {
                setImageResource(icon); setColorFilter(if (active) gold else muted)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            })
            item.addView(label(title, 11f, if (active) ink else muted, active).apply {
                gravity = Gravity.CENTER; maxLines = 1
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            bottomNav.addView(item, lp(0, dp(56)).apply { weight = 1f })
        }
    }

    // Pull-to-refresh Home: gesto deliberato in basso, solo se il tocco
    // parte gia' in cima alla pagina. Soglie alte e direzione chiara:
    // uno swipe in alto, laterale o che arriva in cima scorrendo non deve
    // mai farlo scattare (bug segnalato: troppo delicato).
    private var pullStartX = 0f
    private var pullStartY = 0f
    private var pullLastY = 0f
    private var pullPointerId = -1
    private var pullArmed = false    // tocco partito in cima: puo' diventare pull
    private var pulling = false
    private var pullCancelled = false // direzione sbagliata: morto per questo gesto
    private var pullHapticDone = false
    private fun resetPull() {
        pulling = false; pullArmed = false; pullCancelled = false; pullPointerId = -1
        pullHapticDone = false
        if (content.translationY != 0f) {
            content.animate().cancel()
            if (animationsOn()) content.animate().translationY(0f).setDuration(260)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            else content.translationY = 0f
        }
        pullIndicator.visibility = View.GONE
    }
    private fun handlePullRefresh(ev: android.view.MotionEvent): Boolean {
        if (tab != "home" || homeRefreshing) {
            if (pulling || pullArmed) resetPull()
            return false
        }
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                pullStartX = ev.x; pullStartY = ev.y; pullLastY = ev.y
                pullPointerId = ev.getPointerId(0)
                // Solo se si parte gia' in cima: arrivare in cima scorrendo
                // (dito in basso da meta' pagina) non arma il refresh.
                pullArmed = scrollView.scrollY == 0
                pulling = false; pullCancelled = false; pullHapticDone = false
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                // Secondo dito: gesto ambiguo, niente refresh.
                if (pulling || pullArmed) { resetPull(); pullCancelled = true }
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (!pullArmed || pullCancelled) return false
                val idx = ev.findPointerIndex(pullPointerId)
                if (idx < 0) { resetPull(); return false }
                val dx = ev.getX(idx) - pullStartX
                val dy = ev.getY(idx) - pullStartY
                val stepY = ev.getY(idx) - pullLastY
                pullLastY = ev.getY(idx)
                if (!pulling) {
                    // Direzione sbagliata prima di agganciare: swipe in
                    // alto o laterale annulla il pull per tutto il gesto.
                    if (dy < -dp(16) || (kotlin.math.abs(dx) > dp(28) && kotlin.math.abs(dx) > dy)) {
                        pullCancelled = true; pullArmed = false; return false
                    }
                    // Aggancio solo con tiro lungo, verticale e verso il basso.
                    if (scrollView.scrollY == 0 && dy > dp(56) && dy > kotlin.math.abs(dx) * 1.6f)
                        pulling = true
                    else return false
                }
                // Gia' agganciato: se il dito risale in modo chiaro o torna
                // quasi al punto di partenza, il pull si annulla e lo
                // scorrimento normale riprende.
                if (dy < dp(28) || stepY < -dp(36)) {
                    resetPull(); pullCancelled = true; return false
                }
                val pull = (dy - dp(56)).coerceIn(0f, dp(150).toFloat())
                // Il contenuto segue il dito con resistenza (fluido,
                // non a scatti) e torna decelerato al rilascio.
                content.animate().cancel()
                content.translationY = pull * 0.5f
                pullIndicator.text = t("pull_refresh")
                pullIndicator.visibility = if (pull > dp(28)) View.VISIBLE else View.GONE
                if (!pullHapticDone && content.translationY > dp(56)) {
                    pullHapticDone = true; haptic(content)
                }
                return true
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                val wasPulling = pulling
                // Soglia di rilascio alta: tiro totale di circa 170dp.
                val trigger = wasPulling && content.translationY > dp(56) &&
                    ev.actionMasked == android.view.MotionEvent.ACTION_UP
                resetPull()
                if (trigger) {
                    pullIndicator.text = t("pull_refreshing"); pullIndicator.visibility = View.VISIBLE
                    refreshHomeData(manual = true) { pullIndicator.visibility = View.GONE }
                }
                return wasPulling
            }
        }
        return false
    }

    // Aggiornamento silenzioso Home (rientro app / pull / dati stale):
    // scansione in background, pagina mai svuotata, righe sostituite in
    // posto solo se l'elenco e' cambiato davvero. Niente "carico...".
    private fun refreshHomeData(manual: Boolean = false, onDone: (() -> Unit)? = null) {
        if (homeRefreshing) { onDone?.invoke(); return }
        if (!manual && !recentStale && !statsStale && recentCache != null) { onDone?.invoke(); return }
        homeRefreshing = true
        if (manual) { recentStale = true; statsStale = true }
        val token = ++homeLoadToken
        thread {
            val stats = categoryStats()
            val recent = recentFiles(8).filter { it.exists() }
            runOnUiThread {
                homeRefreshing = false
                if (token == homeLoadToken) {
                    for ((name, pair) in stats) homeTileLabels[name]?.text =
                        "${pair.first} ${t("files_word")} \u2022 ${fmt(pair.second)}"
                    val box = homeRecentBox
                    val paths = recent.map { it.absolutePath }
                    if (tab == "home" && box != null && box.parent != null && paths != homeRecentShown) {
                        // P0: le righe Recenti vecchie non sono più visibili:
                        // fuori da rowViews, o "Seleziona tutto" le includerebbe.
                        for (oldPath in homeRecentShown) rowViews.remove(oldPath)
                        box.removeAllViews()
                        if (recent.isEmpty()) box.addView(label(t("no_recent"), 14f, muted))
                        displayedFiles = recent; homeRecentShown = paths
                        for (f in recent) box.addView(fileRow(f, showPath = true))
                    }
                }
                onDone?.invoke()
            }
        }
    }

    private fun showTab(key: String) {
        tab = key; searchActive = false; selected.clear(); overlay.removeAllViews(); hideFab(); overlayKind = null; if (key != "pulizia") cleanReveal = null
        resetContentTransition()
        // Schermata nuova dall'alto: senza reset ereditava lo scroll del
        // tab precedente, clampato a meta' pagina = salto. Impostazioni
        // ripristina la sua posizione in showSettings.
        if (key != "impostazioni" && ::scrollView.isInitialized) scrollView.scrollTo(0, 0)
        // Tap su File (come ogni cambio tab) azzera il filtro categoria:
        // la categoria si entra solo dalla Home.
        categoryFilter = null
        buildBottomNav()
        when (key) {
            "home" -> showHome()
            "file" -> showFiles()
            "pulizia" -> showCleanHome()
            "cestino" -> showTrash()
            "impostazioni" -> showSettings()
        }
        animateContentIn()
        if (operationInProgress) showProgressCard()
    }
    private fun refresh(invalidate: Boolean = false) {
        if (invalidate) invalidateCache()
        // NON azzerare la selezione: serve per copia/sposta/comprimi multifile
        savedScrollY = scrollView.scrollY; restoreScroll = true
        buildBottomNav()
        if (tab == "file" && searchActive && lastSearchQuery != null) { searchFiles(lastSearchQuery!!, searchRoot); return }
        when (tab) {
            "home" -> showHome()
            "file" -> showFiles()
            "pulizia" -> showCleanHome()
            "cestino" -> showTrash()
            "impostazioni" -> showSettings()
        }
    }

    override fun onResume() {
        super.onResume()
        inForeground = true
        // Rientro nell'app (es. dopo installazione/disinstallazione
        // di un plugin): la voce Plug-in in bottom bar si aggiorna.
        if (::content.isInitialized) buildBottomNav()
        val now = hasAccess()
        val before = lastKnownAccess
        lastKnownAccess = now
        // Ritorno dalle Impostazioni di sistema dopo aver concesso/negato
        // l'accesso a tutti i file: ricarica la pagina corrente da sola,
        // senza costringere a chiudere e riaprire l'app.
        if (::content.isInitialized && tab == "impostazioni") {
            silentRootRecheck(); refresh()
        } else if (before != null && before != now && ::content.isInitialized) {
            invalidateCache()
            refresh()
        } else if (before != null && ::content.isInitialized) {
            // Rientro nell'app: aggiornamento silenzioso in background,
            // senza ricaricare la pagina a vista. Throttle 10s.
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastSilentRefreshAt > 10_000) {
                lastSilentRefreshAt = nowMs
                // Home ricalcola solo se stale (refreshHomeData lo
                // verifica); la lista corrente invece si aggiorna al
                // rientro in background, preservando selezione/scroll.
                refreshHomeData()
                when (tab) {
                    "file" -> if (!searchActive && categoryFilter == null) {
                        synchronized(shellListCache) {
                            shellListCache.remove(currentDir.absolutePath)
                        }
                        rootListCache.remove(currentDir.absolutePath)
                        preserveScroll(); showFiles()
                    }
                    "cestino" -> showTrash()
                }
            }
        }
        if (prefs.getBoolean("pending_install_awaiting", false)) {
            val path = prefs.getString("pending_install_path", null)
            prefs.edit().remove("pending_install_awaiting").remove("pending_install_path").apply()
            if (path != null && File(path).exists()) {
                if (canInstall()) {
                    if (path.lowercase(Locale.ROOT).endsWith(".apk")) installApkDirect(File(path)) else installApks(File(path))
                } else toast(t("install_denied"))
            }
        }
        // Ritorno da "Modifica impostazioni di sistema" (anche dopo morte
        // del processo: la scelta pendente e' salvata nelle preferenze)
        if (pendingRingtone == null && prefs.getBoolean("pending_ring_awaiting", false)) {
            val path = prefs.getString("pending_ring_path", null)
            val type = prefs.getInt("pending_ring_type", -1)
            val lbl = prefs.getString("pending_ring_label", "") ?: ""
            if (path != null && type >= 0) {
                pendingRingtone = Triple(File(path), type, lbl)
                pendingRingtoneAwaiting = true
            }
        }
        if (pendingRingtoneAwaiting) {
            pendingRingtoneAwaiting = false
            prefs.edit().remove("pending_ring_awaiting").remove("pending_ring_path")
                .remove("pending_ring_type").remove("pending_ring_label").apply()
            val pending = pendingRingtone
            pendingRingtone = null
            if (pending != null) {
                if (Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this)) {
                    applyRingtone(pending.first, pending.second, pending.third)
                } else {
                    // Permesso non concesso: dillo, non restare in attesa per sempre
                    toast(t("write_settings_denied"))
                }
            }
        }
    }
    // Lettore video attivo: pausa quando l'app va in background e
    // riadattamento quando ruota (schermo intero senza ricreare tutto).
    private var videoPauseHook: (() -> Unit)? = null
    private var videoConfigHook: (() -> Unit)? = null
    override fun onPause() {
        inForeground = false
        videoPauseHook?.invoke()
        super.onPause()
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        videoConfigHook?.invoke()
    }
    private fun hasAccess(): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Environment.isExternalStorageManager()
        Build.VERSION.SDK_INT >= 23 -> checkSelfPermission(
            android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        else -> true
    }
    private fun requestAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && Build.VERSION.SDK_INT >= 23) {
            val perms = arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            requestPermissions(perms, 43)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }
    private fun ensureAccess(action: () -> Unit) {
        if (hasAccess()) action() else dialog()
            .setTitle(t("perm_needed"))
            .setMessage(t("perm_msg"))
            .setPositiveButton(t("grant")) { _, _ -> requestAccess() }
            .setNegativeButton(t("cancel"), null).show()
    }
    private fun permissionCard() {
        val card = card()
        card.addView(label(t("perm_card"), 17f, ink, true))
        card.addView(label(t("perm_card_sub"), 14f, muted)
            .apply { setPadding(0, dp(4), 0, dp(12)) })
        card.addView(btn(t("grant"), gold, onGold) { requestAccess() }, lp())
        content.addView(card, lp().apply { bottomMargin = dp(12) })
    }
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardBg, 20); setPadding(dp(18), dp(16), dp(18), dp(16))
    }
    private fun sectionTitle(t: String) {
        content.addView(label(t, 18f, ink, true).apply { setPadding(dp(2), dp(16), 0, dp(10)) })
    }

    // ---------- HOME ----------
    private fun showHome() {
        searchActive = false
        // P0: entrando in Home le righe della cartella precedente non
        // esistono più a schermo. Senza questo azzeramento "Seleziona
        // tutto" selezionava file invisibili di un'altra cartella.
        rowViews.clear()
        displayedFiles = emptyList()
        homeRecentShown = emptyList()
        // FAB solo nelle cartelle reali (File): in Home/Recenti mai,
        // anche con selezione attiva o dopo un'operazione async.
        hideFab()
        if (selected.isNotEmpty()) selectionBar()
        else { overlay.removeAllViews(); hideFab(); if (clipboard != null) pasteBar() }
        content.removeAllViews()
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes; val free = stat.availableBytes
        val usedPct = if (total > 0) ((total - free) * 100 / total).toInt() else 0

        val storage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cardBg); cornerRadius = dp(22).toFloat()
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        storage.addView(label(t("internal"), 14f, muted))
        storage.addView(label("${fmt(free)} ${t("free")}", 30f, ink, true).apply { maxLines = 1; setPadding(0, dp(2), 0, 0) })
        storage.addView(label("${t("of")} ${fmt(total)} • $usedPct% ${t("used")}", 14f, muted).apply { maxLines = 2 })
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = usedPct
            progressDrawable = GradientDrawable().apply { setColor(gold); cornerRadius = dp(6).toFloat() }
            background = GradientDrawable().apply { setColor(line); cornerRadius = dp(6).toFloat() }
        }
        storage.addView(bar, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)).apply { topMargin = dp(14) })
        content.addView(storage, lp().apply { bottomMargin = dp(14) })

        if (!hasAccess()) { permissionCard(); return }

        // Ricerca
        val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val searchInput = EditText(this).apply {
            hint = t("search_hint"); textSize = 15f
            setTextColor(ink); setHintTextColor(muted)
            background = rounded(cardBg, 14); setPadding(dp(16), dp(12), dp(16), dp(12))
            inputType = InputType.TYPE_CLASS_TEXT; isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        searchRow.addView(searchInput, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; rightMargin = dp(10) })
        searchRow.addView(btn(t("search"), gold, onGold) {
            val q = searchInput.text.toString().trim()
            if (q.isNotEmpty()) searchFiles(q)
        }.apply { maxLines = 1 })
        content.addView(searchRow, lp().apply { bottomMargin = dp(6) })

        // Scanner QR: fotocamera di sistema + decodifica locale ZXing, o da immagine
        val qrRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        qrRow.addView(btn("\u25A6 " + t("qr_scanner"), cardBg, ink) { scanQrCamera() }
            .apply { maxLines = 1 },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; rightMargin = dp(10) })
        qrRow.addView(btn("\u25A6 " + t("qr_from_image"), cardBg, ink) { scanQrImage() }
            .apply { maxLines = 1 },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        content.addView(qrRow, lp().apply { bottomMargin = dp(6) })

        sectionTitle(t("categories"))
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(grid)
        val tileLabels = mutableMapOf<String, TextView>()
        for (row in categories.chunked(2)) {
            val rowLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((tileIdx, tileTriple) in row.withIndex()) {
                val (name, icon, exts) = tileTriple
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(cardBg, 18); setPadding(dp(16), dp(14), dp(16), dp(14))
                    pressFeedback(this)
                    setOnClickListener {
                        haptic(this)
                        resetContentTransition(); categoryFilter = name to exts; tab = "file"; buildBottomNav(); showFiles(); animateContentIn()
                    }
                }
                tile.addView(ImageView(this).apply {
                    setImageResource(icon); setColorFilter(if (prefs.getString("icon_theme", "piatto") == "minimal") ink else gold)
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                })
                tile.addView(label(t(name), 16f, ink, true).apply { maxLines = 1; setPadding(0, dp(6), 0, 0) })
                val cachedStat = statsCache?.get(name)
                val sizeLabel = label(
                    if (cachedStat != null) "${cachedStat.first} ${t("files_word")} \u2022 ${fmt(cachedStat.second)}"
                    else t("calculating"), 13f, muted).apply { maxLines = 2 }
                tileLabels[name] = sizeLabel
                tile.addView(sizeLabel)
                // Altezze uguali nella riga e niente margine dopo
                // l'ultima tile (prima griglia asimmetrica a destra).
                rowLayout.addView(tile, lp(0, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    weight = 1f; if (tileIdx == 0 && row.size > 1) rightMargin = dp(10)
                    bottomMargin = dp(10)
                })
            }
            if (row.size == 1) rowLayout.addView(View(this), lp(0, 1).apply { weight = 1f })
            grid.addView(rowLayout)
        }

        sectionTitle(t("quick_clean"))
        val quick = card()
        quick.addView(label(t("quick_desc"), 14f, muted)
            .apply { setPadding(0, 0, 0, dp(12)) })
        quick.addView(btn(t("analyze_clean"), gold, onGold) { showTab("pulizia"); startScan() }, lp())
        content.addView(quick, lp().apply { bottomMargin = dp(6) })

        sectionTitle(t("recent"))
        val recentBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(recentBox)
        homeRecentBox = recentBox; homeTileLabels = tileLabels
        // Cache pagine: se i Recenti ci sono gia', si mostrano subito,
        // senza "carico..." e senza nuova scansione a ogni passaggio.
        val cached = recentCache?.take(8)?.filter { it.exists() }
        if (cached != null) {
            if (cached.isEmpty()) recentBox.addView(label(t("no_recent"), 14f, muted))
            displayedFiles = cached; homeRecentShown = cached.map { it.absolutePath }
            for (f in cached) recentBox.addView(fileRow(f, showPath = true))
        } else {
            homeRecentShown = emptyList()
            recentBox.addView(label(t("loading"), 14f, muted))
        }
        // Solo se i dati sono stale (primo avvio, rientro app, operazione
        // sui file): aggiornamento silenzioso in posto, non visibile.
        if (cached == null || recentStale || statsStale) refreshHomeData()
        if (selected.isNotEmpty()) selectionBar()
    }

    // Profondita' 12 (prima 6): i file oltre il sesto livello di
    // cartelle mancavano da conteggi e liste categoria Home e dalla
    // ricerca globale. Dedup per percorso canonico in SafeFileOps:
    // un symlink non fa contare gli stessi file due volte ne' crea cicli.
    private fun walkFiles(maxDepth: Int = 12, visit: (File) -> Unit) {
        SafeFileOps.walkFiles(
            Environment.getExternalStorageDirectory(), maxDepth, showHidden,
            setOf("Android", ".KryloManagerTrash", ".KryloTrash", ".SpazioLiberoTrash"),
            visit)
    }
    private fun categoryStats(): Map<String, Pair<Int, Long>> {
        if (!statsStale) statsCache?.let { return it }
        val map = categories.associate { it.first to (0 to 0L) }.toMutableMap()
        walkFiles { f ->
            val ext = f.extension.lowercase(Locale.ROOT)
            for ((name, _, exts) in categories) if (ext in exts) {
                val cur = map[name]!!; map[name] = (cur.first + 1) to (cur.second + f.length())
            }
        }
        statsCache = map; statsStale = false
        return map
    }
    private fun recentFiles(n: Int): List<File> {
        // BUG 1.2.5: solo walk del filesystem ordinato per lastModified.
        // Problemi veri: (1) file copiati/scaricati conservano la data di
        // modifica vecchia, quindi un file appena arrivato non era
        // "recente"; (2) cache/log di altre app con mtime nuovissimo
        // occupavano la lista e DCIM/Camera non si vedeva; (3) file con
        // data nel futuro restavano in cima per sempre.
        // Ora: MediaStore (DATE_ADDED + DATE_MODIFIED, copre DCIM/Camera,
        // Pictures, Download, Movies...) unito a scansione filesystem
        // prioritaria delle cartelle utente, dedup per percorso.
        if (!recentStale) recentCache?.let { return it.take(n) }
        val now = System.currentTimeMillis()
        val score = mutableMapOf<String, Long>()
        fun consider(f: File, ts: Long) {
            if (!f.isFile || f.length() == 0L) return
            val path = f.absolutePath
            val low = path.lowercase(Locale.ROOT)
            if ("/android/" in low || "/.krylomanagertrash/" in low || "/.krylotrash/" in low || "/.spazioliberotrash/" in low ||
                "/.thumbnails/" in low || "/cache/" in low || "/.cache/" in low) return
            if (f.name.startsWith(".") || f.name.equals(".nomedia", true)) return
            // Data nel futuro (>1h): non e' un recente vero, fuori.
            if (ts > now + 3_600_000L) return
            val prev = score[path] ?: 0L
            if (ts > prev) score[path] = ts
        }
        // 1) MediaStore: data di aggiunta reale, DCIM incluso.
        try {
            val uri = android.provider.MediaStore.Files.getContentUri("external")
            val proj = arrayOf(
                android.provider.MediaStore.MediaColumns.DATA,
                android.provider.MediaStore.MediaColumns.DATE_MODIFIED,
                android.provider.MediaStore.MediaColumns.DATE_ADDED,
                android.provider.MediaStore.MediaColumns.SIZE)
            contentResolver.query(uri, proj,
                "${android.provider.MediaStore.MediaColumns.SIZE} > 0", null,
                "${android.provider.MediaStore.MediaColumns.DATE_ADDED} DESC LIMIT 300")
                ?.use { c ->
                    val iData = c.getColumnIndex(android.provider.MediaStore.MediaColumns.DATA)
                    val iMod = c.getColumnIndex(android.provider.MediaStore.MediaColumns.DATE_MODIFIED)
                    val iAdd = c.getColumnIndex(android.provider.MediaStore.MediaColumns.DATE_ADDED)
                    while (c.moveToNext()) {
                        val path = if (iData >= 0) c.getString(iData) else null ?: continue
                        val f = File(path)
                        val ts = maxOf(
                            if (iMod >= 0) c.getLong(iMod) * 1000L else 0L,
                            if (iAdd >= 0) c.getLong(iAdd) * 1000L else 0L,
                            f.lastModified())
                        consider(f, ts)
                    }
                }
        } catch (e: Exception) { android.util.Log.e("Krylo Manager", "recent MediaStore", e) }
        // 2) Filesystem: prima le cartelle utente vere (DCIM/Camera in
        // testa), poi il resto. Cosi' anche file non indicizzati entrano.
        val root = Environment.getExternalStorageDirectory()
        val priority = listOf("DCIM", "Pictures", "Download", "Movies", "Music",
            "Documents", "Recordings", "Screenshots")
        fun scanDir(dir: File, depth: Int) {
            // Profondita' 10 (prima 6): recenti annidati oltre il
            // sesto livello nelle cartelle utente non si perdevano
            // solo perche' troppo in fondo.
            if (depth > 10) return
            val children = try { dir.listFiles() } catch (e: Exception) { null } ?: return
            for (f in children) {
                if (f.isDirectory) {
                    if (f.name != "Android" && (showHidden || !f.name.startsWith(".")))
                        scanDir(f, depth + 1)
                } else consider(f, f.lastModified())
            }
        }
        for (name in priority) scanDir(File(root, name), 0)
        // File sciolti in radice e altre cartelle non prioritarie (depth 6/10)
        try {
            root.listFiles()?.forEach { f ->
                if (f.isFile) consider(f, f.lastModified())
                else if (f.name !in priority && f.name != "Android" &&
                    (showHidden || !f.name.startsWith("."))) scanDir(f, 6)
            }
        } catch (e: Exception) { }
        val sorted = score.entries
            .map { File(it.key) to it.value }
            .filter { it.first.exists() }
            .sortedWith(compareByDescending<Pair<File, Long>> { it.second }
                .thenBy { it.first.name.lowercase(Locale.ROOT) })
            .take(50).map { it.first }
        recentCache = sorted
        recentCacheAt = System.currentTimeMillis(); recentStale = false
        return sorted.take(n)
    }
    private fun searchFiles(query: String, root: File? = null) {
        tab = "file"; categoryFilter = null; searchActive = true; lastSearchQuery = query; searchRoot = root
        hideFab() // ricerca: non e' una cartella reale, niente FAB
        val token = ++searchToken
        buildBottomNav()
        if (selected.isEmpty()) { overlay.removeAllViews(); hideFab(); if (clipboard != null) pasteBar() }
        content.removeAllViews()
        content.addView(label("${t("results_for")} \"$query\"" + (root?.let { " — " + it.absolutePath } ?: ""), 18f, ink, true).apply { setPadding(0, 0, 0, dp(4)) })
        content.addView(label(t("searching"), 14f, muted))
        thread {
            val results = mutableListOf<File>()
            if (root == null) {
                walkFiles { if (PathNav.matches(it.name, it.absolutePath, query)) results.add(it) }
            } else {
                // Ricerca nella cartella corrente e sottocartelle: include
                // cartelle, niente cicli da link, niente proc/sys/dev da /.
                val visited = HashSet<String>()
                fun scan(dir: File, depth: Int) {
                    if (depth > 10 || results.size >= 500) return
                    val key = try { dir.canonicalPath } catch (e: Exception) { dir.absolutePath }
                    if (!visited.add(key)) return
                    val children = try { dir.listFiles() } catch (e: Exception) { null } ?: return
                    for (f in children) {
                        if (!showHidden && f.name.startsWith(".")) continue
                        if (f.name in setOf(".KryloManagerTrash", ".KryloTrash", ".SpazioLiberoTrash")) continue
                        if (PathNav.matches(f.name, f.absolutePath, query)) results.add(f)
                        if (f.isDirectory) {
                            if (dir.absolutePath == "/" && f.name in setOf("proc", "sys", "dev")) continue
                            scan(f, depth + 1)
                        }
                    }
                }
                scan(root, 0)
            }
            val sorted = results.sortedWith(compareByDescending<File> { it.isDirectory }
                .thenByDescending { it.lastModified() }).take(500)
            runOnUiThread {
                if (tab != "file" || !searchActive || token != searchToken) return@runOnUiThread
                var userSorted = false
                fun render() {
                    content.removeAllViews(); rowViews.clear()
                    if (selected.isNotEmpty()) selectionBar()
                    else { overlay.removeAllViews(); hideFab(); if (clipboard != null) pasteBar() }
                    content.addView(label("${sorted.size} ${t("results_for")} \"$query\"", 18f, ink, true)
                        .apply { setPadding(0, 0, 0, dp(8)) })
                    val shown = if (userSorted) sortFiles(sorted) else sorted
                    listActionsRow({ shown }, { userSorted = true; render() }, { render() })
                    if (shown.isEmpty()) content.addView(label(t("no_results"), 15f, muted))
                    addFiles(shown, showPath = true)
                    if (restoreScroll) { restoreScroll = false; scrollView.post { scrollView.scrollTo(0, savedScrollY) } }
                }
                render()
            }
        }
    }

    // ---------- FILE ----------
    private fun iconFor(f: File): Int = when {
        f.isDirectory -> R.drawable.ic_folder
        else -> categories.firstOrNull { f.extension.lowercase(Locale.ROOT) in it.third }?.second ?: R.drawable.ic_file
    }
    // Miniature a prova di telefoni deboli (crash OOM in Pulizia):
    // cache LRU limitata in byte, al massimo 2 decode in parallelo con coda
    // limitata, decode sempre campionata a ~112px, caricamento solo per le
    // righe vicine allo schermo e scarico delle bitmap lontane, cosi' anche
    // con migliaia di file la memoria delle miniature resta piccola e fissa.
    private val thumbCache = object : android.util.LruCache<String, android.graphics.Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16).toInt().coerceIn(2 * 1024 * 1024, 8 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount.coerceAtLeast(1)
    }
    private fun cacheThumb(key: String, bmp: android.graphics.Bitmap) {
        try { thumbCache.put(key, bmp) } catch (e: Throwable) { thumbCache.evictAll() }
    }
    private fun thumbKey(f: File) = f.absolutePath + "|" + f.lastModified() + "|" + f.length()
    private val thumbExecutor = java.util.concurrent.ThreadPoolExecutor(
        2, 2, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue(64),
        java.util.concurrent.ThreadPoolExecutor.DiscardPolicy())
    private val thumbInFlight = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private class ThumbReq(val file: File, val iconRef: java.lang.ref.WeakReference<ImageView>,
        val key: String, val placeholder: Int, val tint: Int) {
        var seenAttached = false; var loaded = false; var loading = false
    }
    private val thumbReqs = mutableListOf<ThumbReq>()
    private var lastThumbPump = 0L
    private var thumbPumpScheduled = false
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) thumbCache.evictAll()
    }
    override fun onLowMemory() { super.onLowMemory(); thumbCache.evictAll() }
    private fun applyThumb(icon: ImageView, bmp: android.graphics.Bitmap) {
        // Niente copia ritagliata: CENTER_CROP ritaglia in fase di disegno,
        // la bitmap in cache resta l'unica in memoria.
        icon.scaleType = if (squareThumbs()) ImageView.ScaleType.CENTER_CROP
            else ImageView.ScaleType.FIT_CENTER
        icon.setImageBitmap(bmp)
        icon.clearColorFilter()
    }
    private fun sampleFor(w: Int, h: Int, target: Int): Int {
        var sample = 1
        while (maxOf(w, h) / (sample * 2) >= target) sample *= 2
        return sample
    }
    private fun scaleDownThumb(bmp: android.graphics.Bitmap, target: Int): android.graphics.Bitmap? {
        if (maxOf(bmp.width, bmp.height) <= target) return bmp
        return try {
            val scale = target.toFloat() / maxOf(bmp.width, bmp.height)
            val small = android.graphics.Bitmap.createScaledBitmap(bmp,
                maxOf(1, (bmp.width * scale).toInt()), maxOf(1, (bmp.height * scale).toInt()), true)
            if (small !== bmp) bmp.recycle()
            small
        } catch (e: Throwable) {
            try { bmp.recycle() } catch (ignored: Throwable) {}
            if (e is OutOfMemoryError) thumbCache.evictAll()
            null
        }
    }
    private fun decodeThumb(f: File): android.graphics.Bitmap? {
        val ext = f.extension.lowercase(Locale.ROOT)
        return try {
            when {
                ext == "apk" -> {
                    val info = packageManager.getPackageArchiveInfo(f.absolutePath, 0)
                    info?.applicationInfo?.let { ai ->
                        ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath
                        val d = ai.loadIcon(packageManager)
                        val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                        val canvas = android.graphics.Canvas(b)
                        d.setBounds(0, 0, 96, 96); d.draw(canvas); b
                    }
                }
                ext in setOf("jpg","jpeg","png","webp","gif","bmp","heic") -> {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                        val opts = android.graphics.BitmapFactory.Options().apply {
                            inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, 112)
                            if (ext == "jpg" || ext == "jpeg")
                                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                        }
                        android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts)
                            ?.let { scaleDownThumb(it, 112) }
                    }
                }
                ext == "pdf" -> {
                    val fd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = android.graphics.pdf.PdfRenderer(fd)
                    try {
                        val page = renderer.openPage(0)
                        try {
                            val b = android.graphics.Bitmap.createBitmap(84, 112, android.graphics.Bitmap.Config.ARGB_8888)
                            b.eraseColor(android.graphics.Color.WHITE)
                            page.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        } finally { page.close() }
                    } finally { renderer.close(); fd.close() }
                }
                ext in setOf("mp3","m4a","flac","ogg","wav","aac") -> {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(f.absolutePath)
                        val pic = r.embeddedPicture
                        if (pic == null || pic.size > 16_000_000) null else {
                            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.size, bounds)
                            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                                val opts = android.graphics.BitmapFactory.Options().apply {
                                    inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, 112)
                                }
                                android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.size, opts)
                                    ?.let { scaleDownThumb(it, 112) }
                            }
                        }
                    } finally { r.release() }
                }
                else -> { // video: fotogramma gia' ridotto dal sistema quando possibile
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(f.absolutePath)
                        val frame = if (Build.VERSION.SDK_INT >= 27)
                            r.getScaledFrameAtTime(1000000,
                                android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 112, 112)
                        else r.getFrameAtTime(1000000)
                        frame?.let { scaleDownThumb(it, 112) }
                    } finally { r.release() }
                }
            }
        } catch (e: OutOfMemoryError) { thumbCache.evictAll(); null }
        catch (e: Exception) { null }
    }
    private fun loadThumb(f: File, icon: ImageView) {
        if (!f.isFile) return
        val ext = f.extension.lowercase(Locale.ROOT)
        val previewsOn = prefBool("previews", true)
        val eligible = ext == "apk" ||
            (previewsOn && ext in setOf("jpg","jpeg","png","webp","gif","bmp")) ||
            (previewsOn && ext in videoExts) ||
            (ext == "pdf" && prefBool("pdf_preview", true)) ||
            (ext in setOf("mp3","m4a","flac","ogg","wav","aac") && prefBool("music_covers", true))
        if (!eligible) return
        val key = thumbKey(f)
        icon.tag = key
        thumbReqs.removeAll { it.iconRef.get() === icon }
        val req = ThumbReq(f, java.lang.ref.WeakReference(icon), key, iconFor(f), folderTint(f))
        thumbReqs.add(req)
        icon.post { pumpThumbs() }
    }
    private fun pumpThumbs(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastThumbPump < 100) {
            if (!thumbPumpScheduled && ::scrollView.isInitialized) {
                thumbPumpScheduled = true
                scrollView.postDelayed({ thumbPumpScheduled = false; pumpThumbs(true) }, 120)
            }
            return
        }
        lastThumbPump = now
        val screenH = resources.displayMetrics.heightPixels
        val loc = IntArray(2)
        val it = thumbReqs.iterator()
        while (it.hasNext()) {
            val req = it.next()
            val icon = req.iconRef.get()
            if (icon == null) { it.remove(); continue }
            if (icon.isAttachedToWindow) req.seenAttached = true
            else if (req.seenAttached) { it.remove(); continue }
            else continue
            if (icon.tag != req.key) { it.remove(); continue }
            if (req.file.absolutePath in selected) continue // icona spunta: non toccare
            icon.getLocationOnScreen(loc)
            val near = loc[1] > -screenH && loc[1] < screenH * 2
            if (near && !req.loaded && !req.loading) {
                val cached = thumbCache.get(req.key)
                if (cached != null && !cached.isRecycled) {
                    applyThumb(icon, cached); req.loaded = true
                } else if (req.key !in thumbInFlight && thumbExecutor.queue.remainingCapacity() > 0) {
                    req.loading = true; thumbInFlight.add(req.key)
                    thumbExecutor.execute {
                        val bmp = decodeThumb(req.file)
                        thumbInFlight.remove(req.key)
                        runOnUiThread {
                            req.loading = false
                            if (bmp != null) {
                                cacheThumb(req.key, bmp)
                                val iv = req.iconRef.get()
                                if (iv != null && iv.isAttachedToWindow && iv.tag == req.key &&
                                    req.file.absolutePath !in selected) {
                                    applyThumb(iv, bmp); req.loaded = true
                                }
                            }
                            pumpThumbs()
                        }
                    }
                }
            } else if (!near && req.loaded) {
                // Lontana dallo schermo: libera la bitmap, resta l'icona.
                // Al ritorno si ricarica dalla cache LRU o si ridecodifica.
                icon.setImageResource(req.placeholder)
                icon.setColorFilter(req.tint)
                icon.scaleType = ImageView.ScaleType.FIT_CENTER
                req.loaded = false
            }
        }
    }
    // Pulsante ⋮ con area di tocco minima Material 48x48dp: il glifo resta piccolo,
    // ma tutta l'area intorno risponde al dito (liste, griglia, pulizia).
    private fun dotsButton(f: File, menuContext: String = "file") = label("\u22EE", 22f, muted).apply {
        gravity = Gravity.CENTER
        minWidth = dp(48); minHeight = dp(48)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        contentDescription = t("options") + ": " + f.name
        isClickable = true; isFocusable = true
        pressFeedback(this)
        setOnClickListener { haptic(this); showFileMenu(f, menuContext) }
    }
    private fun fileRow(f: File, showPath: Boolean = false, menuContext: String = "file"): LinearLayout {
        val isSel = f.absolutePath in selected
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            background = rounded(if (isSel) accentSoft else cardBg, 16)
            if (compactList()) setPadding(dp(12), dp(7), dp(12), dp(7))
            else setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val icon = ImageView(this).apply {
            setImageResource(if (isSel) R.drawable.ic_check else iconFor(f))
            setColorFilter(if (isSel) gold else folderTint(f))
            val iconDp = if (squareThumbs() && f.isFile) 42 else if (compactList()) 22 else 26
            layoutParams = LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)).apply { rightMargin = dp(12) }
        }
        row.addView(icon)
        if (!isSel) loadThumb(f, icon)
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(f.name, 15f, ink).apply { maxLines = 2 })
        val isDirRow = f.isDirectory || isKnownSystemDir(f)
        var countSuffix = ""
        val sub = if (isDirRow) {
            val parts = mutableListOf<String>()
            if (prefBool("show_date", true)) parts.add(dateFmt().format(Date(f.lastModified())))
            if (prefBool("show_time", false)) parts.add(timeFmt().format(Date(f.lastModified())))
            countSuffix = if (parts.isEmpty()) "" else " • " + parts.joinToString(" • ")
            "… ${t("items")}$countSuffix"
        } else {
            val parts = mutableListOf<String>()
            if (prefBool("show_size", true)) parts.add(fmt(f.length()))
            if (prefBool("show_date", true)) parts.add(dateFmt().format(Date(f.lastModified())))
            if (prefBool("show_time", false)) parts.add(timeFmt().format(Date(f.lastModified())))
            parts.joinToString(" • ")
        }
        val subView = label(sub, 13f, muted).apply { maxLines = 1 }
        texts.addView(subView)
        if (isDirRow) bindFolderCount(f, subView, countSuffix)
        if (showPath) texts.addView(label(f.parent ?: "", 12f, muted).apply { maxLines = 1 })
        row.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        row.addView(dotsButton(f, menuContext))
        row.contentDescription = f.name + ", " + sub +
            if (isSel) ", " + t("selected_word") else ""
        row.isSelected = isSel; row.isClickable = true; row.isFocusable = true
        pressFeedback(row)
        row.setOnClickListener {
            // Gesti: tap = apri/entra; con selezione attiva tap su file
            // aggiunge/toglie, tap su cartella ENTRA preservando la
            // selezione (la cartella si seleziona con pressione lunga).
            val isDirTap = f.isDirectory || isKnownSystemDir(f)
            if (selected.isNotEmpty() && !isDirTap) toggleSelect(f, withHaptic = true)
            else {
                haptic(row)
                if (isDirTap) navigateTo(f, preserveSelection = selected.isNotEmpty())
                else openFile(f)
            }
        }
        // Pressione lunga = selezione (come prima), opzioni solo da \u22ee.
        // Nel Cestino non c'e' selezione: showTrash() sostituisce questo
        // listener con la conferma di eliminazione definitiva.
        row.setOnLongClickListener {
            haptic(row, android.view.HapticFeedbackConstants.LONG_PRESS)
            if (menuContext != "trash") toggleSelect(f)
            true
        }
        rowViews[f.absolutePath] = row to icon
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(row, lp().apply { bottomMargin = dp(if (compactList()) 4 else 8) })
        return wrap
    }
    private fun fileCell(f: File, showPath: Boolean = false, menuContext: String = "file"): LinearLayout {
        val isSel = f.absolutePath in selected
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            minimumHeight = dp(48)
            background = rounded(if (isSel) accentSoft else cardBg, 16)
            if (compactList()) setPadding(dp(6), dp(7), dp(6), dp(6)) else setPadding(dp(8), dp(12), dp(8), dp(10))
        }
        val icon = ImageView(this).apply {
            setImageResource(if (isSel) R.drawable.ic_check else iconFor(f))
            setColorFilter(if (isSel) gold else folderTint(f))
            val h = if (squareThumbs()) 64 else 52
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(h))
        }
        val iconWrap = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (squareThumbs()) 64 else 52))
        }
        icon.layoutParams = android.widget.FrameLayout.LayoutParams(dp(64), dp(if (squareThumbs()) 64 else 52), Gravity.CENTER)
        iconWrap.addView(icon)
        iconWrap.addView(dotsButton(f, menuContext).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END)
        })
        cell.addView(iconWrap)
        if (!isSel) loadThumb(f, icon)
        cell.addView(label(f.name, 13f, ink).apply {
            gravity = Gravity.CENTER; maxLines = 2; setPadding(0, dp(6), 0, 0)
        })
        val isDirCell = f.isDirectory || isKnownSystemDir(f)
        val subParts = mutableListOf<String>()
        if (!isDirCell && prefBool("show_size", true)) subParts.add(fmt(f.length()))
        if (prefBool("show_date", true)) subParts.add(dateFmt().format(Date(f.lastModified())))
        if (prefBool("show_time", false)) subParts.add(timeFmt().format(Date(f.lastModified())))
        val countSuffixCell = if (subParts.isEmpty()) "" else " • " + subParts.joinToString(" • ")
        val sub = if (isDirCell) "… ${t("items")}$countSuffixCell" else subParts.joinToString(" • ")
        if (sub.isNotEmpty()) {
            val subView = label(sub, 11f, muted).apply { gravity = Gravity.CENTER; maxLines = 1 }
            cell.addView(subView)
            if (isDirCell) bindFolderCount(f, subView, countSuffixCell)
        }
        if (showPath) cell.addView(label(f.parent ?: "", 10f, muted).apply { gravity = Gravity.CENTER; maxLines = 1 })
        cell.contentDescription = f.name +
            (if (sub.isNotEmpty()) ", " + sub else "") +
            (if (isSel) ", " + t("selected_word") else "")
        cell.isSelected = isSel; cell.isClickable = true; cell.isFocusable = true
        pressFeedback(cell)
        cell.setOnClickListener {
            val isDirTap = f.isDirectory || isKnownSystemDir(f)
            if (selected.isNotEmpty() && !isDirTap) toggleSelect(f, withHaptic = true)
            else {
                haptic(cell)
                if (isDirTap) navigateTo(f, preserveSelection = selected.isNotEmpty())
                else openFile(f)
            }
        }
        // Pressione lunga = selezione anche in griglia, opzioni da \u22ee.
        cell.setOnLongClickListener {
            haptic(cell, android.view.HapticFeedbackConstants.LONG_PRESS)
            if (menuContext != "trash") toggleSelect(f)
            true
        }
        rowViews[f.absolutePath] = cell to icon
        return cell
    }
    private fun addFiles(files: List<File>, showPath: Boolean = false) {
        // Paginazione display 100 + "Mostra altro": displayedFiles resta
        // l'INTERA lista (seleziona tutto, viewer), le righe create sono
        // solo quelle mostrate.
        displayedFiles = files
        var shownCount = 0
        lateinit var moreBtn: Button
        fun addChunk() {
            val end = minOf(shownCount + 100, files.size)
            val chunk = files.subList(shownCount, end)
            if (!gridMode()) {
                for (f in chunk) content.addView(fileRow(f, showPath))
            } else {
                for (cells in chunk.chunked(3)) {
                    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    for ((cellIdx, f) in cells.withIndex()) {
                        row.addView(fileCell(f, showPath), lp(0, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                            weight = 1f; if (cellIdx < 2) rightMargin = dp(8)
                        })
                    }
                    for (i in cells.size until 3) row.addView(View(this), lp(0, 1).apply {
                        weight = 1f; if (i < 2) rightMargin = dp(8)
                    })
                    content.addView(row, lp().apply { bottomMargin = dp(8) })
                }
            }
            shownCount = end
            if (shownCount < files.size) {
                moreBtn.text = t("show_more") + " (${files.size - shownCount})"
                content.addView(moreBtn, lp().apply { bottomMargin = dp(8) })
            }
            content.post { pumpThumbs(true) }
        }
        moreBtn = btn("", cardBg, ink) { content.removeView(moreBtn); addChunk() }
            .apply { minHeight = dp(48); minimumHeight = dp(48) }
        addChunk()
    }
    private fun toggleSelect(f: File, withHaptic: Boolean = false) {
        if (withHaptic) haptic(content)
        if (f.absolutePath in selected) selected.remove(f.absolutePath) else selected.add(f.absolutePath)
        // aggiorna SOLO la riga toccata e la barra sovrapposta: la lista non si muove
        rowViews[f.absolutePath]?.let { (row, icon) ->
            val sel = f.absolutePath in selected
            row.background = rounded(if (sel) accentSoft else cardBg, 16)
            if (sel) { icon.setImageResource(R.drawable.ic_check); icon.setColorFilter(gold) }
            else { icon.scaleType = ImageView.ScaleType.FIT_CENTER; icon.setImageResource(iconFor(f)); icon.setColorFilter(folderTint(f)); loadThumb(f, icon) }
        }
        if (selected.isEmpty()) restoreContextBar() else selectionBar()
        updateHeaderSelectBtn()
    }

    private fun inRealFolder() = tab == "file" && categoryFilter == null && !searchActive
    private fun hideFab() { fabView?.visibility = View.GONE }
    private fun showFab() {
        val fab = fabView ?: return
        if (selected.isNotEmpty() || clipboard != null || !inRealFolder()) {
            fab.visibility = View.GONE; return
        }
        // Posizione fissa ancorata in buildUi; ingresso fluido
        // fade+scala solo se era nascosto, mai replay a ogni render.
        val wasGone = fab.visibility != View.VISIBLE
        fab.background = rounded(gold, 28)
        fab.setTextColor(onGold)
        val targetAlpha = if (prefBool("fab_transparent", false)) 0.55f else 1f
        fab.translationY = 0f; fab.translationX = 0f
        fab.visibility = View.VISIBLE
        fab.animate().cancel()
        if (wasGone && animationsOn()) {
            fab.alpha = 0f; fab.scaleX = 0.8f; fab.scaleY = 0.8f
            fab.animate().alpha(targetAlpha).scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        } else { fab.alpha = targetAlpha; fab.scaleX = 1f; fab.scaleY = 1f }
    }
    private fun createTextFile() {
        if (!inRealFolder()) return
        val input = styleInput(EditText(this).apply { hint = "file.txt" })
        dialog().setTitle(t("new_text_file")).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "file.txt" }
                if (!SafeFileOps.isValidEntryName(name)) {
                    toast(t("invalid_name"), true); return@setPositiveButton
                }
                val f = File(currentDir, if (name.contains(".")) name else "$name.txt")
                try {
                    if (f.createNewFile()) {
                        invalidateCache(); selected.clear(); savedScrollY = 0; showFiles()
                        // Nuovo file = si scrive subito: editor interno
                        // scrivibile, non solo file vuoto nella lista.
                        viewText(f)
                    } else toast(t("exists_already"))
                }
                catch (e: Exception) { toast(t("share_fail")) }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun volumeRoots(): List<Pair<String, File>> {
        val out = mutableListOf<Pair<String, File>>()
        try {
            val sm = getSystemService(android.os.storage.StorageManager::class.java)
            for (vol in sm.storageVolumes) {
                val dir = vol.directory ?: continue
                if (out.none { it.second.absolutePath == dir.absolutePath })
                    out.add((vol.getDescription(this) ?: "USB/SD") to dir)
            }
        } catch (e: Exception) { }
        return out
    }
    private fun storageRootFor(dir: File): Pair<String, File>? {
        val base = Environment.getExternalStorageDirectory()
        val roots = listOf(t("internal") to base) + volumeRoots().filter { it.second.absolutePath != base.absolutePath }
        return roots.filter { dir.absolutePath == it.second.absolutePath ||
            dir.absolutePath.startsWith(it.second.absolutePath + "/") }
            .maxByOrNull { it.second.absolutePath.length }
    }

    /**
     * Elenco cartella come ZArchiver, senza fingere accessi che non ci sono.
     * Causa del bug "/ non accessibile": File.listFiles() torna null quando
     * la cartella non ha permesso di lettura per le app (es. /storage e'
     * 751: si attraversa ma non si elenca; altre zone sono chiuse da
     * SELinux), e Krylo si fermava li'. MANAGE_EXTERNAL_STORAGE copre solo
     * la memoria condivisa, non la radice di sistema.
     * Fallback in ordine: 1) listFiles normale; 2) ls di sistema come app
     * (stesso uid, a volte riesce dove Java no); 3) voci reali note per
     * /, /storage, /storage/emulated, /mnt verificate con stat una a una
     * (la radice ha x per tutti: stat passa anche se l'elenco e' negato);
     * 4) root via su in background con cache, solo se operazioni root
     * attive o root gia' verificato attivo (POCO KernelSU).
     */

    // ---------- BACKEND PRIVILEGIATI (1.6.6) ----------
    // SU generico (KernelSU/Magisk/APatch: binario su), Shizuku passivo
    // via ADB (uid shell 2000, NON root pieno) e Sui (modulo Magisk,
    // uid 0 via API Shizuku). Stesso canale shell per elenco, conteggi,
    // copia/spostamento, eliminazione, restorecon ed esplorazione
    // Android/data-obb. Limiti detti in Impostazioni, niente finto.
    private fun accessType() = prefs.getString("root_access_type", "su") ?: "su"
    private fun initPrivileged() {
        if (privilegedListenersReady) return
        privilegedListenersReady = true
        try { if (accessType() == "sui") Sui.init(packageName) } catch (e: Exception) { }
        try {
            Shizuku.addRequestPermissionResultListener { _, grantResult ->
                val granted = grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED
                prefs.edit().putString("root_status", if (granted) "active" else "denied").apply()
                rootListCache.clear(); folderCountCache.clear(); synchronized(shellListCache) { shellListCache.clear() }
                runOnUiThread {
                    toast(if (granted) t("root_active_msg") else if (accessType() == "sui") t("root_sui_not_running") else t("shizuku_denied"))
                    if (tab == "impostazioni") showSettings()
                    else if (tab == "file") { preserveScroll(); showFiles() }
                }
            }
            Shizuku.addBinderReceivedListenerSticky {
                rootListCache.clear(); folderCountCache.clear(); synchronized(shellListCache) { shellListCache.clear() }
                runOnUiThread { if (tab == "impostazioni") showSettings() }
            }
            Shizuku.addBinderDeadListener {
                rootListCache.clear(); folderCountCache.clear(); synchronized(shellListCache) { shellListCache.clear() }
            }
        } catch (e: Exception) { }
    }
    private fun shizukuReady(): Boolean = try {
        if (accessType() == "sui") Sui.init(packageName)
        Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED
    } catch (e: Exception) { false }
    private fun privilegedListingEnabled(dir: File): Boolean =
        privilegedAllowedFor(dir.absolutePath)
    /** Shell privilegiata, SOLO da thread di lavoro. null = backend non pronto/timeout. */
    private fun execPrivileged(cmd: String, timeoutMs: Long = 30_000): Pair<Int, String>? {
        val maxOut = 8 * 1024 * 1024
        fun readCapped(input: java.io.InputStream, overflow: java.util.concurrent.atomic.AtomicBoolean): String {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > maxOut) { overflow.set(true); break }
                out.write(buf, 0, n)
            }
            return out.toString(Charsets.UTF_8.name())
        }
        return try {
            when (accessType()) {
                "shizuku", "sui" -> {
                    if (!shizukuReady()) return null
                    val service = moe.shizuku.server.IShizukuService.Stub.asInterface(Shizuku.getBinder())
                        ?: return null
                    val proc = service.newProcess(arrayOf("sh", "-c", cmd), null, null)
                        ?: return null
                    val overflow = java.util.concurrent.atomic.AtomicBoolean(false)
                    var outText = ""; var errText = ""
                    val outThread = thread {
                        try {
                            outText = readCapped(
                                android.os.ParcelFileDescriptor.AutoCloseInputStream(proc.inputStream),
                                overflow)
                        } catch (e: Exception) { }
                    }
                    val errThread = thread {
                        try {
                            errText = readCapped(
                                android.os.ParcelFileDescriptor.AutoCloseInputStream(proc.errorStream),
                                overflow)
                        } catch (e: Exception) { }
                    }
                    val finished = try {
                        proc.waitForTimeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS.name)
                    } catch (e: Exception) { false }
                    if (!finished || overflow.get()) {
                        try { proc.destroy() } catch (e: Exception) { }
                        outThread.join(1000); errThread.join(1000)
                        return null
                    }
                    outThread.join(2000); errThread.join(2000)
                    val code = proc.exitValue()
                    if (code == 0) prefs.edit().putString("root_status", "active").apply()
                    code to (outText + errText)
                }
                else -> {
                    val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
                    val overflow = java.util.concurrent.atomic.AtomicBoolean(false)
                    var outText = ""; var errText = ""
                    val outThread = thread {
                        try { outText = readCapped(proc.inputStream, overflow) }
                        catch (e: Exception) { }
                    }
                    val errThread = thread {
                        try { errText = readCapped(proc.errorStream, overflow) }
                        catch (e: Exception) { }
                    }
                    val finished = proc.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                    if (!finished || overflow.get()) {
                        try { proc.destroyForcibly() } catch (e: Exception) { proc.destroy() }
                        outThread.join(1000); errThread.join(1000)
                        return null
                    }
                    outThread.join(2000); errThread.join(2000)
                    val code = proc.exitValue()
                    if (code == 0) prefs.edit().putString("root_status", "active").apply()
                    code to (outText + errText)
                }
            }
        } catch (e: Exception) { null }
    }
    private fun requestShizukuPermission() {
        initPrivileged()
        try {
            if (accessType() == "sui") Sui.init(packageName)
            when {
                !Shizuku.pingBinder() -> {
                    if (accessType() == "sui") {
                        dialog().setTitle(t("root_sui"))
                            .setMessage(t("root_sui_not_running"))
                            .setPositiveButton("OK", null).show()
                    } else {
                        dialog().setTitle(t("root_shizuku"))
                            .setMessage(t("shizuku_not_running") + "\n\n" + t("shizuku_limits"))
                            .setPositiveButton("OK") { _, _ ->
                                try {
                                    packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                                        ?.let { startActivity(it) }
                                } catch (e: Exception) { }
                            }.setNegativeButton(t("cancel"), null).show()
                    }
                }
                Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED -> {
                    prefs.edit().putString("root_status", "active").apply()
                    toast(t("root_active_msg")); if (tab == "impostazioni") showSettings()
                }
                else -> Shizuku.requestPermission(1001)
            }
        } catch (e: Exception) { toast(if (accessType() == "sui") t("root_sui_not_running") else t("shizuku_not_running")) }
    }
    /** Conteggio noto senza shell privilegiata, null = da chiedere al backend. */
    private fun knownFolderCount(f: File): Int? {
        folderCountCache[f.absolutePath]?.let { return it }
        rootListCache[f.absolutePath]?.let { return it.size }
        val direct = try { f.listFiles() } catch (e: Exception) { null }
        if (direct != null) return direct.size
        knownChildren(f)?.let { return it.size }
        return null
    }
    /** Registra l'etichetta conteggio: numero vero appena arriva, mai 0 finto. */
    private fun bindFolderCount(f: File, view: TextView, suffix: String) {
        val known = knownFolderCount(f)
        if (known != null) { view.text = "$known ${t("items")}$suffix"; return }
        if (!privilegedListingEnabled(f)) { view.text = "— ${t("items")}$suffix"; return }
        view.text = "… ${t("items")}$suffix"
        val list = folderCountLabels.getOrPut(f.absolutePath) { mutableListOf() }
        list.add(view to suffix)
        if (list.size > 4) list.removeAt(0)
        requestFolderCounts(listOf(f))
    }
    /** Conteggi in UN solo processo privilegiato per tutte le cartelle visibili:
     *  le righe si registrano una a una, la coda parte dopo 150ms in batch. */
    private fun requestFolderCounts(dirs: List<File>) {
        synchronized(folderCountQueue) {
            for (d in dirs) if (folderCountQueue.none { it.absolutePath == d.absolutePath })
                folderCountQueue.add(d)
            if (folderCountFlushScheduled) return
            folderCountFlushScheduled = true
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            val batch = synchronized(folderCountQueue) {
                folderCountFlushScheduled = false
                val copy = folderCountQueue.toList(); folderCountQueue.clear(); copy
            }
            requestFolderCountsNow(batch)
        }, 150)
    }
    private fun requestFolderCountsNow(dirs: List<File>) {
        val todo = dirs.filter { privilegedListingEnabled(it) && knownFolderCount(it) == null }
            .filter { synchronized(folderCountPending) {
                if (it.absolutePath in folderCountPending) false
                else { folderCountPending.add(it.absolutePath); true }
            } }
        if (todo.isEmpty()) {
            todo.forEach { synchronized(folderCountPending) { folderCountPending.remove(it.absolutePath) } }
            return
        }
        val generation = cacheGeneration
        thread {
            val script = todo.mapIndexed { i, d ->
                val q = shellQuote(d.absolutePath)
                "printf '@@KRYLO_COUNT@@$i\\000'; " +
                    "for p in $q/* $q/.[!.]* $q/..?*; do " +
                    "[ -e \"\$p\" ] || [ -L \"\$p\" ] || continue; printf 'x\\000'; done"
            }.joinToString("; ")
            val result = execPrivileged(script)
            val counts = mutableMapOf<String, Int>()
            if (result != null && result.first == 0) {
                var idx = -1; var n = 0
                fun flush() { if (idx in todo.indices) counts[todo[idx].absolutePath] = n }
                for (token in result.second.split('\u0000')) {
                    if (token.startsWith("@@KRYLO_COUNT@@")) {
                        flush(); idx = token.removePrefix("@@KRYLO_COUNT@@").trim().toIntOrNull() ?: -1; n = 0
                    } else if (token == "x") n++
                }
                flush()
            }
            runOnUiThread {
                for (d in todo) {
                    synchronized(folderCountPending) { folderCountPending.remove(d.absolutePath) }
                    val n = counts[d.absolutePath]
                    if (n != null && generation == cacheGeneration) {
                        folderCountCache[d.absolutePath] = n
                        folderCountLabels[d.absolutePath]?.forEach { (view, suffix) ->
                            view.text = "$n ${t("items")}$suffix"
                        }
                    } else {
                        folderCountLabels[d.absolutePath]?.forEach { (view, suffix) ->
                            view.text = "— ${t("items")}$suffix"
                        }
                    }
                }
            }
        }
    }
    private fun isKnownSystemDir(f: File): Boolean =
        f.absolutePath in setOf("/", "/storage", "/storage/emulated", "/mnt")
    private fun listChildren(dir: File): Array<File>? {
        val direct = try { dir.listFiles() } catch (e: Exception) { null }
        if (direct != null) return direct
        synchronized(shellListCache) { shellListCache[dir.absolutePath] }
            ?.let { return it.toTypedArray() }
        rootListCache[dir.absolutePath]?.let { return it.toTypedArray() }
        // Shell non privilegiata ASYNC (mai processo sul thread UI):
        // al completamento la cartella si ridisegna se ancora corrente.
        requestShellListing(dir)
        if (privilegedListingEnabled(dir)) requestRootListing(dir)
        knownChildren(dir)?.let { if (it.isNotEmpty()) return it }
        return null
    }
    private fun requestShellListing(dir: File) {
        val path = dir.absolutePath
        synchronized(shellListPending) {
            if (path in shellListPending) return
            synchronized(shellListCache) {
                if (shellListCache.containsKey(path)) return
            }
            shellListPending.add(path)
        }
        val generation = cacheGeneration
        thread {
            val kids = lsChildren(dir, root = false)
            synchronized(shellListPending) { shellListPending.remove(path) }
            if (kids != null && generation == cacheGeneration) {
                synchronized(shellListCache) { shellListCache[path] = kids.toList() }
                runOnUiThread {
                    if (tab == "file" && categoryFilter == null && !searchActive &&
                        currentDir.absolutePath == path) {
                        preserveScroll(); showFiles()
                    }
                }
            }
        }
    }
    private fun lsChildren(dir: File, root: Boolean): Array<File>? = try {
        // Nomi delimitati da NUL: newline/spazi nei nomi non rompono il
        // parsing e nessun nome può imitare un marcatore di sezione.
        val script = "d=\"\$1\"; for p in \"\$d\"/* \"\$d\"/.[!.]* \"\$d\"/..?*; do " +
            "[ -e \"\$p\" ] || [ -L \"\$p\" ] || continue; printf '%s\\000' \"\${p##*/}\"; done"
        val (code, out) = if (root) {
            if (!privilegedListingEnabled(dir)) (1 to "")
            else execPrivileged(
                "d=" + shellQuote(dir.absolutePath) + "; " +
                    "for p in \"\$d\"/* \"\$d\"/.[!.]* \"\$d\"/..?*; do " +
                    "[ -e \"\$p\" ] || [ -L \"\$p\" ] || continue; " +
                    "printf '%s\\000' \"\${p##*/}\"; done",
                timeoutMs = 15_000) ?: (1 to "")
        } else {
            val proc = ProcessBuilder("/system/bin/sh", "-c", script, "krylo", dir.absolutePath)
                .redirectErrorStream(true).start()
            var text = ""
            val reader = thread {
                try { text = proc.inputStream.bufferedReader().readText() }
                catch (e: Exception) { }
            }
            val finished = proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) proc.destroyForcibly()
            reader.join(1000)
            (if (finished) proc.exitValue() else 1) to text
        }
        if (code != 0) null else out.split('\u0000')
            .filter { it.isNotEmpty() && it != "." && it != ".." && !it.contains('/') }
            .map { File(dir, it) }.toList().toTypedArray()
            .takeIf { it.isNotEmpty() }
    } catch (e: Exception) { null }
    private fun knownChildren(dir: File): Array<File>? {
        val names = when (dir.absolutePath) {
            "/" -> listOf("acct", "apex", "bin", "bugreports", "cache", "config",
                "d", "data", "data_mirror", "debug_ramdisk", "dev", "etc", "init",
                "linkerconfig", "lost+found", "metadata", "mnt", "odm", "odm_dlkm",
                "oem", "postinstall", "proc", "product", "sdcard",
                "second_stage_resources", "storage", "sys", "system",
                "system_dlkm", "system_ext", "vendor", "vendor_dlkm")
            "/storage" -> listOf("emulated", "self") +
                volumeRoots().map { it.second.name }
            "/storage/emulated" -> listOf("0")
            "/mnt" -> listOf("androidwritable", "asec", "expand", "installer",
                "media_rw", "obb", "pass_through", "product", "runtime",
                "sdcard", "secure", "user", "vendor")
            else -> return null
        }.distinct()
        val real = names.map { File(dir, it) }.filter {
            try { it.exists() } catch (e: Exception) { false }
        }
        // Se stat e' negato per tutto, le voci standard restano percorsi
        // veri da tentare; se stat passa, mostro solo cio' che esiste.
        return (if (real.isNotEmpty()) real else names.map { File(dir, it) })
            .toTypedArray()
    }
    private fun requestRootListing(dir: File) {
        val path = dir.absolutePath
        synchronized(rootListPending) {
            if (path in rootListPending || rootListCache.containsKey(path)) return
            rootListPending.add(path)
        }
        val generation = cacheGeneration
        thread {
            val kids = lsChildren(dir, root = true)
            synchronized(rootListPending) { rootListPending.remove(path) }
            if (kids != null && generation == cacheGeneration) {
                rootListCache[path] = kids.toList()
                while (rootListCache.size > 64) {
                    val eldest = rootListCache.keys.firstOrNull { it != path } ?: break
                    rootListCache.remove(eldest)
                }
                folderCountCache[path] = kids.size
                runOnUiThread {
                    if (tab == "file" && categoryFilter == null &&
                        currentDir.absolutePath == path) showFiles()
                }
            }
        }
    }
    /** Genitore navigabile fino alla radice /: /storage/emulated/0 -> ... -> /storage -> /. */
    private fun parentFolder(dir: File): File? =
        if (dir.absolutePath == "/") null else dir.parentFile
    private fun navigateTo(dir: File, record: Boolean = true,
        preserveSelection: Boolean = false) {
        if (record && dir.absolutePath != currentDir.absolutePath) {
            navBackStack.add(currentDir.absolutePath)
            while (navBackStack.size > 50) navBackStack.removeAt(0)
            navForwardStack.clear()
        }
        if (!preserveSelection) selected.clear()
        currentDir = dir; categoryFilter = null; searchActive = false; searchRoot = null; fileSearchOpen = false
        savedScrollY = 0; restoreScroll = true; tab = "file"; resetContentTransition(); buildBottomNav(); showFiles(); animateContentIn()
    }
    private fun navBack() {
        val prev = navBackStack.removeLastOrNull() ?: return
        navForwardStack.add(currentDir.absolutePath)
        while (navForwardStack.size > 50) navForwardStack.removeAt(0)
        navigateTo(File(prev), record = false)
    }
    private fun navForward() {
        val next = navForwardStack.removeLastOrNull() ?: return
        navBackStack.add(currentDir.absolutePath)
        while (navBackStack.size > 50) navBackStack.removeAt(0)
        navigateTo(File(next), record = false)
    }
    /** Vai al percorso scritto: cartella = entra, file = apri la sua cartella. */
    private fun goToPath(input: String) {
        val target = File(PathNav.resolve(input, currentDir.absolutePath))
        when {
            target.isDirectory || target.absolutePath == "/" ||
                target.absolutePath == "/storage" ||
                target.absolutePath == "/storage/emulated" -> navigateTo(target)
            target.isFile -> target.parentFile?.let { navigateTo(it) }
            else -> toast(t("path_not_found") + target.absolutePath)
        }
    }
    private fun preserveScroll() { savedScrollY = scrollView.scrollY; restoreScroll = true }
    private fun sortLabel() = t("sort") + ": " + when (sortMode) {
        "dimensione" -> t("sort_size"); "data" -> t("sort_date"); else -> t("sort_name")
    } + if (prefBool("sort_desc", false)) " ↓" else ""
    private fun setRowSelected(path: String, sel: Boolean) {
        rowViews[path]?.let { (row, icon) ->
            row.background = rounded(if (sel) accentSoft else cardBg, 16)
            if (sel) { icon.setImageResource(R.drawable.ic_check); icon.setColorFilter(gold) }
            else { icon.scaleType = ImageView.ScaleType.FIT_CENTER
                icon.setImageResource(iconFor(File(path))); icon.setColorFilter(folderTint(File(path)))
                loadThumb(File(path), icon) }
        }
    }
    private fun updateHeaderSelectBtn() {
        val btn = headerSelectBtn ?: return
        val visible = try { headerVisible?.invoke() } catch (e: Exception) { null } ?: return
        btn.text = if (visible.isNotEmpty() && visible.all { it.absolutePath in selected })
            t("deselect_all") else t("select_all")
    }
    /** Seleziona/Deseleziona tutto sui soli elementi visibili, etichetta sempre coerente. */
    private fun selectAllButton(visible: () -> List<File>): Button {
        fun allSel(): Boolean { val v = visible(); return v.isNotEmpty() && v.all { it.absolutePath in selected } }
        lateinit var btnRef: Button
        btnRef = smallBtn(if (allSel()) t("deselect_all") else t("select_all"), cardBg) {
            val v = visible()
            if (allSel()) {
                selected.removeAll(v.map { it.absolutePath }.toSet())
                v.forEach { setRowSelected(it.absolutePath, false) }
                if (selected.isEmpty()) restoreContextBar() else selectionBar()
            } else {
                selected.addAll(v.map { it.absolutePath })
                v.forEach { setRowSelected(it.absolutePath, true) }
                selectionBar()
            }
            btnRef.text = if (allSel()) t("deselect_all") else t("select_all")
        }
        headerSelectBtn = btnRef; headerVisible = visible
        return btnRef
    }
    /** Riga azioni sottile per categoria/ricerca: seleziona tutto, ordina, elenco/griglia. */
    private fun listActionsRow(visible: () -> List<File>, onSort: () -> Unit, onView: () -> Unit) {
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(selectAllButton(visible),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        actions.addView(smallBtn(sortLabel(), cardBg) {
            sortMode = when (sortMode) { "nome" -> "dimensione"; "dimensione" -> "data"; else -> "nome" }
            preserveScroll(); onSort()
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        actions.addView(smallBtn(if (gridMode()) t("view_grid") else t("view_list"), cardBg) {
            prefs.edit().putString("view_mode", if (gridMode()) "elenco" else "griglia").apply()
            preserveScroll(); onView()
        })
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true; isScrollbarFadingEnabled = false; scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET; setPadding(0, 0, 0, dp(10)); clipToPadding = false; addView(actions)
        }, lp().apply { bottomMargin = dp(8) })
    }
    private fun displayFolderName(dir: File): String {
        val base = Environment.getExternalStorageDirectory()
        return when {
            dir.absolutePath == base.absolutePath -> t("internal")
            dir.name == "0" && dir.parentFile?.name == "emulated" -> t("internal")
            volumeRoots().firstOrNull { it.second.absolutePath == dir.absolutePath } != null ->
                volumeRoots().first { it.second.absolutePath == dir.absolutePath }.first
            dir.name.isEmpty() -> dir.absolutePath
            else -> dir.name
        }
    }
    private fun smallBtn(text: String, bg: Int, click: () -> Unit) = btn(text, bg, ink, click).apply {
        // Pillole strette in larghezza, ma altezza toccabile e testo
        // non schiacciato (prima 30dp: bersaglio piccolo, discendenti tagliate).
        textSize = 12.5f * fontScale(); setPadding(dp(10), dp(6), dp(10), dp(6))
        minHeight = dp(48); minimumHeight = dp(48); minWidth = 0; maxLines = 1
    }
    private fun bookmarksPanel() {
        if (!prefBool("bookmarks_panel", true)) return
        val list = bookmarks().map { File(it) }.filter { it.isDirectory }
        if (list.isEmpty()) return
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for (dir in list) {
            val chip = smallBtn("" + displayFolderName(dir),
                if (currentDir.absolutePath == dir.absolutePath) accentSoft else cardBg) {
                navigateTo(dir)
            }
            chip.setOnLongClickListener {
                dialog().setTitle(t("remove_bookmark_q"))
                    .setMessage(displayFolderName(dir))
                    .setPositiveButton(t("remove_bookmark")) { _, _ -> toggleBookmark(dir); preserveScroll(); showFiles() }
                    .setNegativeButton(t("cancel"), null).show()
                true
            }
            row.addView(chip, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true; isScrollbarFadingEnabled = false; scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET; setPadding(0, 0, 0, dp(10)); clipToPadding = false; addView(row)
        }, lp().apply { bottomMargin = dp(4) })
    }
    private fun fileHeader(base: File) {
        // Header File come prima: casetta, nome cartella, stella segnalibro.
        // Tocchi la casetta e scegli il percorso vero dove andare.
        val places = mutableListOf<Pair<String, File>>(
            t("internal") to base,
            "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            t("documents") to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            "DCIM" to File(base, "DCIM"),
            "Pictures" to File(base, "Pictures")
        )
        for ((name, dir) in volumeRoots())
            if (dir.absolutePath != base.absolutePath) places.add(name to dir)
        places.add("/storage" to File("/storage"))
        places.add("/" to File("/"))
        // / e /storage restano sempre: su alcuni telefoni stat/listFiles
        // sono negati alle app (permessi 751/SELinux) ma i percorsi sono
        // veri e navigabili con i fallback di listChildren().
        val realPlaces = places.filter {
            it.second.isDirectory || it.second.absolutePath == "/" ||
                it.second.absolutePath == "/storage"
        }.distinctBy { it.second.absolutePath }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val homeBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(cardBg, 14)
            setPadding(dp(14), dp(10), dp(12), dp(10)); minimumHeight = dp(48)
            contentDescription = t("places")
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_home); setColorFilter(ink)
            }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { rightMargin = dp(4) })
            addView(label("▾", 13f, muted, true))
            pressFeedback(this)
            setOnClickListener {
                haptic(this)
                val items = realPlaces.map { "${it.first} — ${it.second.absolutePath}" } +
                    listOf(t("go_path_menu"), t("search") + "…")
                sheetMenu(t("places"), items) { w ->
                    when {
                        w < realPlaces.size -> navigateTo(realPlaces[w].second)
                        w == realPlaces.size -> {
                            val input = EditText(this@MainActivity).apply {
                                hint = t("path_hint"); textSize = 15f; maxLines = 1
                                setText(currentDir.absolutePath); setSelection(text.length)
                                setTextColor(ink); setHintTextColor(muted)
                                background = rounded(cardBg, 14); setPadding(dp(14), dp(10), dp(14), dp(10))
                            }
                            val wrap = LinearLayout(this@MainActivity).apply {
                                orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
                                addView(input, lp())
                            }
                            dialog().setTitle(t("go_path_menu")).setView(wrap)
                                .setPositiveButton(t("go_path")) { _, _ -> goToPath(input.text.toString()) }
                                .setNegativeButton(t("cancel"), null).show()
                        }
                        else -> { fileSearchOpen = true; preserveScroll(); showFiles() }
                    }
                }
            }
        }
        header.addView(homeBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(12) })
        header.addView(label(displayFolderName(currentDir), 20f, ink, true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        val marked = currentDir.absolutePath in bookmarks()
        header.addView(smallBtn(if (marked) "★" else "☆", cardBg) {
            toggleBookmark(currentDir); preserveScroll(); showFiles()
        }.apply {
            minHeight = dp(48); minimumHeight = dp(48); minWidth = dp(52)
            textSize = 18f
            contentDescription = if (marked) t("remove_bookmark_named") else t("add_bookmark_named")
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        content.addView(header, lp().apply { bottomMargin = dp(10) })

        // Ricerca solo se la chiedi dalla casetta: una riga, poi sparisce.
        if (fileSearchOpen) {
            val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val input = EditText(this).apply {
                hint = t("search_folder_hint"); textSize = 15f; maxLines = 1
                setTextColor(ink); setHintTextColor(muted)
                background = rounded(cardBg, 14); setPadding(dp(14), dp(10), dp(14), dp(10))
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                        val q = text.toString().trim()
                        if (q.isNotEmpty()) searchFiles(q, currentDir)
                        true
                    } else false
                }
            }
            searchRow.addView(input, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; rightMargin = dp(8) })
            searchRow.addView(btn(t("search"), gold, onGold) {
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) searchFiles(q, currentDir)
            })
            content.addView(searchRow, lp().apply { bottomMargin = dp(8) })
            input.post { input.requestFocus() }
        }
        bookmarksPanel()
    }
    private fun showFiles() {
        searchActive = false
        content.removeAllViews(); rowViews.clear()
        if (selected.isEmpty()) { overlay.removeAllViews(); hideFab() }
        if (!hasAccess()) { overlay.removeAllViews(); hideFab(); permissionCard(); return }
        val base = Environment.getExternalStorageDirectory()

        if (selected.isNotEmpty()) selectionBar() else if (clipboard != null) pasteBar()
        showFab()

        val filter = categoryFilter
        if (filter != null) {
            fun render(results: List<File>) {
                if (tab != "file" || categoryFilter != filter) return
                resetContentTransition()
                content.removeAllViews(); rowViews.clear()
                if (selected.isNotEmpty()) selectionBar() else if (clipboard != null) pasteBar()
                showFab()
                content.addView(label("${t(filter.first)} • ${results.size} ${t("files_word")} • ${fmt(results.sumOf { it.length() })}", 18f, ink, true)
                    .apply { setPadding(0, 0, 0, dp(8)) })
                val shown = sortFiles(results)
                listActionsRow({ shown }, { showFiles() }, { showFiles() })
                addFiles(shown, showPath = true)
                if (restoreScroll) { restoreScroll = false; scrollView.post { scrollView.scrollTo(0, savedScrollY) } }
            }
            val cached = categoryCache[filter.first]
            if (cached != null) {
                render(cached)
            } else {
                content.addView(label(t(filter.first), 20f, ink, true))
                content.addView(label(t("searching"), 14f, muted).apply { setPadding(0, dp(4), 0, dp(12)) })
                val generation = cacheGeneration
                thread {
                    val results = mutableListOf<File>()
                    walkFiles { if (it.extension.lowercase(Locale.ROOT) in filter.second) results.add(it) }
                    if (generation == cacheGeneration) categoryCache[filter.first] = results
                    runOnUiThread { if (generation == cacheGeneration) render(results) }
                }
            }
            return
        }

        fileHeader(base)
        val actionsInner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val actions = actionsInner
        actions.addView(smallBtn("+ " + t("new_folder_btn").removePrefix("+ ").trim(), cardBg) { createFolder() },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        val listing = listChildren(currentDir)
        fun allHere() = (listing ?: emptyArray())
            .filter { showHidden || !it.name.startsWith(".") }
        actions.addView(selectAllButton { allHere() },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        actions.addView(smallBtn("${t("hidden_files")}: ${if (showHidden) t("hide") else t("show")}", cardBg) {
            showHidden = !showHidden; preserveScroll(); showFiles()
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        actions.addView(smallBtn(sortLabel(), cardBg) {
            sortMode = when (sortMode) { "nome" -> "dimensione"; "dimensione" -> "data"; else -> "nome" }
            preserveScroll(); showFiles()
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        actions.addView(smallBtn(if (gridMode()) t("view_grid") else t("view_list"), cardBg) {
            prefs.edit().putString("view_mode", if (gridMode()) "elenco" else "griglia").apply()
            preserveScroll(); showFiles()
        })
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true; isScrollbarFadingEnabled = false; scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET; setPadding(0, 0, 0, dp(10)); clipToPadding = false; addView(actionsInner)
        }, lp().apply { bottomMargin = dp(10) })

        val children = (listing ?: emptyArray())
            .filter { showHidden || !it.name.startsWith(".") }
        val sortedBase = children.sortedWith(
            compareByDescending<File> { it.isDirectory }.then(
                when (sortMode) {
                    "dimensione" -> compareByDescending<File> { it.length() }
                    "data" -> compareByDescending<File> { it.lastModified() }
                    else -> compareBy<File> { it.name.lowercase(Locale.ROOT) }
                }
            )
        )
        val sorted = if (prefBool("sort_desc", false)) sortedBase.reversed() else sortedBase
        if (prefBool("dotdot_entry", true) && parentFolder(currentDir) != null) {
            val upRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = rounded(cardBg, 16); setPadding(dp(14), dp(12), dp(14), dp(12))
                pressFeedback(this)
                setOnClickListener { haptic(this); parentFolder(currentDir)?.let { navigateTo(it) } }
            }
            upRow.addView(label("..", 18f, gold, true).apply { setPadding(0, 0, dp(14), 0) })
            upRow.addView(label(t("parent_folder"), 15f, ink))
            val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            wrap.addView(upRow, lp().apply { bottomMargin = dp(8) })
            content.addView(wrap)
        }
        if (sorted.isEmpty()) content.addView(label(
            if (listing == null) t("root_empty") else t("empty_folder"), 16f, muted))
        addFiles(sorted)
        content.addView(label(t("hint_tap"), 13f, muted)
            .apply { setPadding(0, dp(6), 0, 0) })
        if (restoreScroll) { restoreScroll = false; scrollView.post { scrollView.scrollTo(0, savedScrollY) } }
    }
    private fun sortFiles(files: List<File>): List<File> {
        val sorted = when (sortMode) {
            "dimensione" -> files.sortedByDescending { it.length() }
            "data" -> files.sortedByDescending { it.lastModified() }
            else -> files.sortedBy { it.name.lowercase(Locale.ROOT) }
        }
        return if (prefBool("sort_desc", false)) sorted.reversed() else sorted
    }
    private fun selectionBar() {
        hideFab()
        val files = selected.map { File(it) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 16); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        bar.addView(label("${files.size} ${t("selected")} • ${fmt(files.sumOf { if (it.isFile) it.length() else 0 })}", 15f, ink, true).apply { maxLines = 1 })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4)) }
        fun act(t: String, click: () -> Unit) =
            row.addView(btn(t, accentSoft, ink, click).apply { maxLines = 1; textSize = 13f; setPadding(dp(14), dp(8), dp(14), dp(8)) },
                lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        act(t("copy")) { clipboard = files to false; selected.clear(); overlay.removeAllViews(); hideFab(); tab = "file"; categoryFilter = null; buildBottomNav(); showFiles(); toast(t("copied_msg")) }
        act(t("move_to")) { clipboard = files to true; selected.clear(); overlay.removeAllViews(); hideFab(); tab = "file"; categoryFilter = null; buildBottomNav(); showFiles(); toast(t("cut_msg")) }
        if (files.any { it.isFile }) act(t("share")) { shareFiles(files.filter { it.isFile }) }
        act(t("compress")) { compressZip(files) }
        if (files.size == 1 && isExtractable(files[0]))
            act(t("extract")) { extractZip(files[0]) }
        if (files.size == 1) {
            act(t("rename")) { renameFile(files[0]) }
            act(t("details")) { details(files[0]) }
        }
        if (files.any { it.isFile }) act(t("move_to_trash")) { trashSelected(files) }
        // Seleziona tutto = INTERA lista corrente (displayedFiles),
        // anche le pagine non ancora create dal "Mostra altro".
        val visiblePaths = displayedFiles.map { it.absolutePath }
        val allVisibleSelected = visiblePaths.isNotEmpty() && visiblePaths.all { it in selected }
        act(if (allVisibleSelected) t("deselect_all") else t("select_all")) {
            val nowVisible = displayedFiles.map { it.absolutePath }
            if (nowVisible.isNotEmpty() && nowVisible.all { it in selected }) {
                selected.removeAll(nowVisible.toSet())
                for (path in nowVisible) setRowSelected(path, false)
                if (selected.isEmpty()) restoreContextBar() else selectionBar()
            } else {
                selected.addAll(nowVisible)
                for (path in nowVisible) setRowSelected(path, true)
                selectionBar()
            }
            updateHeaderSelectBtn()
        }
        act("✕") { selected.clear(); refresh() }
        bar.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true; isScrollbarFadingEnabled = false; scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET; setPadding(0, 0, 0, dp(10)); clipToPadding = false; addView(row)
        })
        overlay.removeAllViews(); hideFab()
        bar.elevation = dp(12).toFloat()
        animateOverlay("selection", bar)
        overlay.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = barBottomMargin(70)
        })
    }
    private fun pasteBar() {
        hideFab()
        val (files, isCut) = clipboard ?: return
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(accentSoft, 16); setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        bar.addView(label("${files.size} ${if (isCut) t("to_move") else t("to_copy")}", 15f, ink, true).apply { maxLines = 1 },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        bar.addView(btn(
            if (prefBool("paste_interactive", true)) t("paste_in") else t("paste"),
            gold, onGold) { pasteHere() },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(btn("✕", cardBg, ink) { clipboard = null; overlay.removeAllViews(); hideFab(); refresh() })
        bar.elevation = dp(12).toFloat()
        overlay.removeAllViews(); hideFab()
        animateOverlay("paste", bar)
        overlay.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = barBottomMargin(70)
        })
    }
    private fun pasteHere() {
        val (files, isCut) = clipboard ?: return
        if (prefBool("paste_interactive", true)) {
            val root = Environment.getExternalStorageDirectory()
            val choices = listOf(
                "${t("here_label")} (${displayFolderName(currentDir)})" to currentDir,
                "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                t("documents") to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                t("images") to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                t("internal") to root
            )
            sheetMenu(t("paste_in"), choices.map { it.first }) { w -> pasteTo(files, isCut, choices[w].second) }
            return
        }
        val destDir = if (categoryFilter != null) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) else currentDir
        pasteTo(files, isCut, destDir)
    }
    private fun pasteTo(files: List<File>, isCut: Boolean, destDir: File) {
        // Controllo conflitti fuori dal thread UI (stat su ogni file).
        thread {
            val conflicts = files.filter { SafeFileOps.existsNoFollow(File(destDir, it.name)) }
            runOnUiThread {
                if (conflicts.isNotEmpty() && prefBool("confirm_overwrite", true)) {
                    dialog().setTitle(t("confirm_overwrite_t"))
                        .setMessage("${conflicts.size} ${t("files_exist_in")} ${displayFolderName(destDir)}:\n" + conflicts.joinToString("\n") { it.name })
                        .setPositiveButton(t("overwrite")) { _, _ -> doPaste(files, isCut, destDir, true) }
                        .setNeutralButton(t("rename_word")) { _, _ -> doPaste(files, isCut, destDir, false) }
                        .setNegativeButton(t("cancel"), null).show()
                } else {
                    doPaste(files, isCut, destDir, !prefBool("confirm_overwrite", true))
                }
            }
        }
    }
    private fun doPaste(files: List<File>, isCut: Boolean, destDir: File, overwrite: Boolean) {
        val clipboardAtStart = clipboard
        beginOperation()
        thread {
            var done = 0
            var failed = 0
            val remaining = mutableListOf<File>()
            withFileOperationLock {
            try {
                // P0: deduplica sorgenti e scarta i figli già contenuti in
                // una cartella selezionata (copiarli due volte o dentro la
                // copia del genitore creava risultati imprevedibili).
                val planned = mutableListOf<File>()
                for (f in files.distinctBy { SafeFileOps.canonical(it).path }
                    .sortedBy { SafeFileOps.canonical(it).path.length }) {
                    if (planned.any { it.isDirectory && SafeFileOps.isSameOrInside(f, it) }) {
                        done++ // già incluso nella copia del genitore
                    } else planned.add(f)
                }
                val reservedNames = mutableSetOf<String>()
                for (f in planned) {
                    if (operationCancelled()) { remaining.add(f); continue }
                    // Nomi destinazione riservati dentro lo stesso incolla:
                    // due sorgenti omonime non si sovrascrivono tra loro.
                    var preferred = f.name
                    run {
                        var i = 1
                        while (reservedNames.any { it.equals(preferred, true) }) {
                            val dot = f.name.lastIndexOf('.')
                            preferred = if (dot > 0) "${f.name.substring(0, dot)} ($i)${f.name.substring(dot)}"
                            else "${f.name} ($i)"
                            i++
                        }
                    }
                    reservedNames.add(preferred)
                    // P0: overwrite su antenato/sorgente/dentro la sorgente
                    // rifiutato SEMPRE, anche root/privilegiato: cancellare
                    // la destinazione cancellerebbe la sorgente stessa.
                    val destFile = File(destDir, preferred)
                    val srcCanon = SafeFileOps.canonical(f).path
                    val destCanon = SafeFileOps.canonical(destFile).path
                    val destDirCanon = SafeFileOps.canonical(destDir).path
                    val ancestorOverwrite = overwrite &&
                        (destCanon == srcCanon ||
                            srcCanon.startsWith(destCanon + "/") ||
                            destCanon.startsWith(srcCanon + "/"))
                    val intoItself = f.isDirectory &&
                        (destDirCanon == srcCanon ||
                            destDirCanon.startsWith(srcCanon + "/"))
                    if (ancestorOverwrite || intoItself) {
                        failed++; remaining.add(f); continue
                    }
                    val result = SafeFileOps.pasteOne(
                        source = f,
                        destDir = destDir,
                        overwrite = overwrite,
                        isCut = isCut,
                        preferredName = preferred,
                        reservedNames = reservedNames - preferred
                    )
                    var committedDest = if (result.committed) result.dest else null
                    var sourceGone = result.sourceRemoved || result.alreadyThere
                    if (!result.committed && !operationCancelled() &&
                        privilegedAllowedFor(f.absolutePath) &&
                        privilegedAllowedFor(File(destDir, preferred).absolutePath)) {
                        val rootDest = rootPaste(f, destDir, preferred, isCut, overwrite)
                        if (rootDest != null) {
                            committedDest = rootDest
                            sourceGone = !isCut || !SafeFileOps.existsNoFollow(f)
                        }
                    }
                    if (committedDest != null) {
                        done++
                        restoreconIfNeeded(committedDest)
                        if (isCut && sourceGone) notifyMediaRemoved(listOf(f.absolutePath))
                        notifyMediaAdded(listOf(committedDest.absolutePath))
                        // Se la destinazione è committata ma la sorgente
                        // tagliata non si è potuta rimuovere, NON rimettere
                        // l'elemento negli appunti: riprovare duplicherebbe.
                        if (isCut && !sourceGone) failed++
                    } else {
                        failed++
                        remaining.add(f)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("Krylo Manager", "paste", e)
            } finally { endOperation() }
            }
            runOnUiThread {
                // Solo se gli appunti sono ancora quelli di questa
                // operazione: un nuovo copia/taglia non va azzerato.
                if (clipboard == clipboardAtStart)
                    clipboard = if (remaining.isEmpty()) null else remaining to isCut
                selected.removeAll(files.map { it.absolutePath }.toSet())
                val msg = "${t("done")}: $done ${t("files_word")} " +
                    if (isCut) t("moved_word") else t("copied_word")
                toast(if (failed > 0) "$msg • $failed ${t("share_fail")}" else msg)
                refresh(true)
            }
        }
    }
    /**
     * Fallback privilegiato P0: copia in staging nascosto nella cartella
     * destinazione, verifica, poi commit con backup/rollback. La vecchia
     * destinazione non viene mai cancellata prima che lo staging sia pronto
     * (prima: rm -rf dest && cp, e con dest==sorgente si auto-cancellava).
     * Restituisce la destinazione committata o null.
     */
    private fun rootPaste(f: File, destDir: File, preferredName: String,
                          isCut: Boolean, overwrite: Boolean): File? {
        // Mai dentro se stessa, mai sopra la sorgente.
        if (f.isDirectory && SafeFileOps.isSameOrInside(destDir, f)) return null
        val sameParent = SafeFileOps.canonical(destDir) ==
            SafeFileOps.canonical(f.parentFile ?: f)
        if (sameParent && preferredName == f.name) {
            if (isCut) return f // già lì
            return null // copia su se stesso: il percorso normale rinomina
        }
        val dest = File(destDir, preferredName)
        if (SafeFileOps.canonical(dest) == SafeFileOps.canonical(f)) return null
        if (!privilegedAllowedFor(f.absolutePath) ||
            !privilegedAllowedFor(dest.absolutePath)) return null
        val stamp = System.nanoTime().toString()
        val staging = File(destDir, ".krylo-root-paste-$stamp.tmp")
        val backup = File(destDir, ".krylo-root-backup-$stamp.tmp")
        val srcQ = shellQuote(f.absolutePath)
        val dirQ = shellQuote(destDir.absolutePath)
        val destQ = shellQuote(dest.absolutePath)
        val stagingQ = shellQuote(staging.absolutePath)
        val backupQ = shellQuote(backup.absolutePath)
        // Verifica staging: esistenza + per i file dimensione uguale; per le
        // cartelle conteggio file uguale. cp -r di una cartella crea davvero
        // l'albero (il vecchio copyTo creava la cartella vuota).
        val verify = "[ -e $stagingQ ] && " +
            "if [ -f $srcQ ]; then [ \"$(stat -c %s $srcQ)\" = \"$(stat -c %s $stagingQ)\" ]; " +
            "elif [ -d $srcQ ]; then [ \"$(find $srcQ -type f | wc -l)\" = \"$(find $stagingQ -type f | wc -l)\" ]; " +
            "else [ -e $stagingQ ]; fi"
        val commit = if (overwrite) {
            // Backup della vecchia destinazione, commit, pulizia backup.
            // Se il commit fallisce il backup torna al suo posto.
            "if [ -e $destQ ] || [ -L $destQ ]; then mv $destQ $backupQ || exit 1; fi; " +
            "if mv $stagingQ $destQ; then rm -rf $backupQ; else " +
            "if [ -e $backupQ ] || [ -L $backupQ ]; then mv $backupQ $destQ; fi; exit 1; fi"
        } else {
            // Senza overwrite: se il nome è occupato non toccare nulla.
            "if [ -e $destQ ] || [ -L $destQ ]; then rm -rf $stagingQ; exit 1; fi; " +
            "mv $stagingQ $destQ"
        }
        val cmd = "mkdir -p $dirQ && rm -rf $stagingQ $backupQ && " +
            "cp -r $srcQ $stagingQ && $verify && $commit"
        if (overwrite) SafeFileOps.writeBackupMeta(backup, dest.name)
        val ok = try {
            execPrivileged(cmd, timeoutMs = 600_000)?.first == 0 && SafeFileOps.existsNoFollow(dest)
        } catch (e: Exception) { false }
        if (!ok) {
            // Pulizia staging privilegiata best-effort; il backup, se esiste
            // e la destinazione manca, è l'unica copia: non cancellarlo.
            try {
                execPrivileged(
                    "rm -rf $stagingQ; " +
                    "if [ ! -e $destQ ] && { [ -e $backupQ ] || [ -L $backupQ ]; }; " +
                    "then mv $backupQ $destQ; fi"
                )
            } catch (_: Exception) { }
            return null
        }
        if (isCut) {
            // Sorgente rimossa solo dopo commit verificato.
            try { execPrivileged("rm -rf $srcQ", timeoutMs = 120_000) } catch (_: Exception) { }
        }
        return dest
    }
    private fun trashSelected(files: List<File>) {
        val realFiles = files.filter { it.isFile }
        if (realFiles.isEmpty()) { toast(t("folders_no_trash")); return }
        dialog().setTitle(t("move_trash_q"))
            .setMessage("${realFiles.size} ${t("files_word")}, ${fmt(realFiles.sumOf { it.length() })}. ${t("restore_note")}")
            .setPositiveButton(t("move")) { _, _ ->
                beginOperation()
                thread {
                    var moved = 0
                    val movedPaths = mutableListOf<String>()
                    withFileOperationLock {
                    try {
                        for (f in realFiles) {
                            if (operationCancelled()) break
                            if (moveToTrash(f)) { moved++; movedPaths.add(f.absolutePath) }
                        }
                    } catch (e: Exception) { } finally { endOperation() }
                    }
                    runOnUiThread {
                        purgeReferences(movedPaths)
                        if (selected.isEmpty()) { overlay.removeAllViews(); hideFab() }
                        toast(if (moved == realFiles.size) "$moved ${t("moved_trash")}"
                              else "$moved/${realFiles.size} ${t("moved_trash")}")
                        refresh(true)
                    }
                }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun shareFiles(files: List<File>) {
        if (files.isEmpty()) { toast(t("select_one")); return }
        try {
            val uris = ArrayList(files.map { FileShareProvider.uriFor("$packageName.fileprovider", it) })
            val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply {
                type = mimeOf(files[0]); putExtra(Intent.EXTRA_STREAM, uris[0])
            } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"; putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            grantClip(intent, uris, t("share_with"))
            val chooser = Intent.createChooser(intent, t("share_with"))
            grantClip(chooser, uris, t("share_with"))
            startActivity(chooser)
        } catch (e: Exception) { toast(t("share_fail")) }
    }
    private fun mimeOf(f: File) = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(f.extension.lowercase(Locale.ROOT)) ?: "*/*"
    private fun openFile(f: File, externalPreview: Boolean = false) {
        try {
            if (f.extension.lowercase(Locale.ROOT) in setOf("apks","xapk","apkm")) { installApks(f); return }
            if (f.extension.lowercase(Locale.ROOT) == "pdf") { viewPdf(f); return }
            if (f.extension.lowercase(Locale.ROOT) in setOf("mp3","wav","ogg","flac","m4a","aac","opus")) { playAudio(f); return }
            if (f.extension.lowercase(Locale.ROOT) == "obb") {
                toast(t("split_obb_unsupported"), true); return
            }
            if (f.extension.lowercase(Locale.ROOT) in setOf("zip","rar","7z","tar","gz","tgz","xz")) {
                // Tap: rar/7z/xz esterni onesti (niente viewer interno
                // finto); zip/tar/gz/tgz viewer interno. La preferenza
                // "apri archivi con app esterna" resta rispettata.
                val ext = f.extension.lowercase(Locale.ROOT)
                if (prefBool("open_archive_external", false) ||
                    ext in setOf("rar", "7z", "xz")) openArchiveExternal(f)
                else viewZip(f)
                return
            }
            if (f.extension.lowercase(Locale.ROOT) in setOf("txt","log","md","json","xml","csv","ini","sh","kt","java","py","html","css","js","php")) { viewText(f); return }
            if (f.extension.lowercase(Locale.ROOT) in setOf("jpg","jpeg","png","webp","gif","bmp","heic")) { viewImage(f, externalPreview); return }
            if (isVideoFile(f)) { playVideo(f, if (externalPreview) listOf(f) else null); return }
            val isApk = f.extension.lowercase(Locale.ROOT) == "apk"
            val uri = FileShareProvider.uriFor("$packageName.fileprovider", f)
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri,
                    if (isApk) "application/vnd.android.package-archive" else mimeOf(f))
                grantClip(this, listOf(uri), f.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) { toast(t("no_app_open") + ": " + (e.message ?: "")) }
    }
    private fun installApkDirect(f: File) {
        if (!canInstall()) { requestInstallPermission(f); return }
        if (!f.exists() || f.length() == 0L) { toast(t("install_failed") + ": " + t("empty_file_word")); return }
        toast(t("install_preparing"))
        thread {
            val installer = packageManager.packageInstaller
            var sessionId = -1
            var session: android.content.pm.PackageInstaller.Session? = null
            var committed = false
            try {
                val info = packageManager.getPackageArchiveInfo(f.absolutePath, 0)
                    ?: throw Exception(t("invalid_apk"))
                val params = android.content.pm.PackageInstaller.SessionParams(
                    android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(info.packageName)
                params.setSize(f.length())
                sessionId = installer.createSession(params)
                session = installer.openSession(sessionId)
                session!!.openWrite("base.apk", 0, f.length()).use { out ->
                    f.inputStream().use { it.copyTo(out) }
                    session!!.fsync(out)
                }
                val intent = Intent(this, InstallResultReceiver::class.java).apply { action = InstallResultReceiver.ACTION_INSTALL_RESULT }
                val pi = android.app.PendingIntent.getBroadcast(this, sessionId, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE)
                session!!.commit(pi.intentSender)
                committed = true
                runOnUiThread { toast(t("install_confirm_system")) }
            } catch (e: Exception) {
                // P1: sessione mai abbandonata in caso di errore restava
                // appesa nel PackageInstaller fino a scadenza sistema.
                if (!committed && sessionId >= 0) try {
                    installer.abandonSession(sessionId)
                } catch (_: Exception) { }
                runOnUiThread { toast(t("install_failed") + ": " + (e.message ?: "")) }
            } finally {
                try { session?.close() } catch (_: Exception) { }
                // Copia in cache/install: dopo commit (o errore) non serve.
                deleteInstallCacheCopy(f)
            }
        }
    }
    private fun cloneApk(f: File) {
        beginOperation()
        thread {
            val result = withFileOperationLock {
                SafeFileOps.pasteOne(f, f.parentFile ?: currentDir, overwrite = false,
                    isCut = false, preferredName = f.nameWithoutExtension + "-clone.apk")
            }
            endOperation()
            val dest = result.dest
            runOnUiThread {
                if (result.committed && dest != null) {
                    notifyMediaAdded(listOf(dest.absolutePath))
                    toast("${t("clone_created")}: ${dest.name}")
                } else toast(t("share_fail"))
                refresh(true)
            }
        }
    }

    private fun cloneFullDialog(f: File) {
        val info = try { packageManager.getPackageArchiveInfo(f.absolutePath, 0) } catch (e: Exception) { null }
        val oldPkg = info?.packageName
        if (oldPkg.isNullOrEmpty()) { toast(t("share_fail")); return }
        val input = EditText(this).apply {
            setText(ApkCloner.suggestPackage(oldPkg)); setSelection(text.length)
        }
        styleInput(input)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(label(t("clone_full_msg"), 14f, muted).apply { setPadding(dp(20), dp(8), dp(20), dp(4)) })
        box.addView(label(t("clone_shared_key_warn"), 13f, muted)
            .apply { setPadding(dp(20), dp(2), dp(20), dp(4)) })
        box.addView(input)
        dialog().setTitle(t("clone_full")).setView(box)
            .setPositiveButton(t("clone_full")) { _, _ ->
                val newPkg = input.text.toString().trim()
                if (!newPkg.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")) || newPkg == oldPkg) {
                    toast(t("share_fail")); return@setPositiveButton
                }
                toast(t("clone_full") + "\u2026", true)
                beginOperation()
                thread {
                    var dest: File? = null
                    val res = try {
                        withFileOperationLock {
                            val dir = f.parentFile ?: currentDir
                            var attempt = 0
                            var cloned: ApkCloner.Result? = null
                            while (attempt < 20 && cloned == null) {
                                attempt++
                                val candidate = File(dir, SafeFileOps.freeName(dir,
                                    f.nameWithoutExtension + "-clone.apk"))
                                try {
                                    cloned = ApkCloner.clone(f, candidate, oldPkg, newPkg,
                                        File(filesDir, "clonekey"))
                                    dest = candidate
                                } catch (e: Exception) {
                                    if (e.message != "clone_dest_exists") throw e
                                }
                            }
                            // Verifica finale indipendente: package nuovo
                            // e certificato presenti nell'APK prodotto.
                            val produced = dest
                            if (cloned != null && produced != null) {
                                val archive = packageManager.getPackageArchiveInfo(
                                    produced.absolutePath, 0)
                                val certs = signerInfo(newPkg, produced.absolutePath)?.current
                                if (archive?.packageName != newPkg || certs.isNullOrEmpty()) {
                                    SafeFileOps.deleteTree(produced)
                                    dest = null
                                    null
                                } else cloned
                            } else null
                        }
                    } catch (e: Exception) { null } finally { endOperation() }
                    runOnUiThread {
                        val produced = dest
                        if (res != null && produced != null) {
                            notifyMediaAdded(listOf(produced.absolutePath))
                            toast("${t("clone_created")}: ${produced.name} ($newPkg)", true)
                            refresh(true)
                        } else toast(t("share_fail"))
                    }
                }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun installApks(f: File) {
        if (!canInstall()) { requestInstallPermission(f); return }
        if (!f.exists() || f.length() == 0L) { toast(t("install_failed") + ": " + t("empty_file_word")); return }
        toast(t("preparing_apks"))
        thread {
            val installer = packageManager.packageInstaller
            var sessionId = -1
            var session: android.content.pm.PackageInstaller.Session? = null
            var committed = false
            var tmpDir: File? = null
            try {
                // Validazione COMPLETA prima di creare la sessione:
                // OBB rifiutati onestamente, max 64 APK / 4 GiB totali,
                // duplicati rifiutati, stesso package/version/firma
                // SHA-256, base presente, ABI compatibile.
                data class Part(val name: String, val file: File)
                val parts = mutableListOf<Part>()
                tmpDir = File(cacheDir, "install-splits-" + java.util.UUID.randomUUID())
                    .apply { mkdirs() }
                var totalBytes = 0L
                java.util.zip.ZipFile(f).use { zip ->
                    val entries = zip.entries().toList()
                        .filter { !it.isDirectory }
                    if (entries.any { it.name.lowercase(Locale.ROOT).endsWith(".obb") })
                        throw Exception(t("split_obb_unsupported"))
                    val apkEntries = entries.filter {
                        it.name.lowercase(Locale.ROOT).endsWith(".apk")
                    }
                    if (apkEntries.isEmpty()) {
                        runOnUiThread { toast(t("apks_no_apk")) }
                        return@thread
                    }
                    if (apkEntries.size > 64) throw Exception(t("split_too_many"))
                    val seenNames = mutableSetOf<String>()
                    for (e in apkEntries) {
                        val name = e.name.substringAfterLast('/')
                        if (!seenNames.add(name.lowercase(Locale.ROOT)))
                            throw Exception(t("split_duplicate"))
                        if (e.size > 4L * 1024 * 1024 * 1024)
                            throw Exception(t("split_too_big"))
                    }
                    for (e in apkEntries) {
                        val name = safeIncomingName(e.name.substringAfterLast('/'))
                        val out = File(tmpDir, name)
                        zip.getInputStream(e).use { input ->
                            out.outputStream().use { output ->
                                val buf = ByteArray(65536)
                                while (true) {
                                    val n = input.read(buf); if (n < 0) break
                                    totalBytes += n
                                    if (totalBytes > 4L * 1024 * 1024 * 1024)
                                        throw Exception(t("split_too_big"))
                                    output.write(buf, 0, n)
                                }
                            }
                        }
                        parts.add(Part(name, out))
                    }
                }
                var pkg: String? = null
                var version = -1L
                var signers: Set<String>? = null
                var hasBase = false
                val splitNames = mutableSetOf<String>()
                val abiTokens = mapOf(
                    "arm64_v8a" to "arm64-v8a", "armeabi_v7a" to "armeabi-v7a",
                    "armeabi" to "armeabi", "x86_64" to "x86_64", "x86" to "x86")
                val abiSplits = mutableSetOf<String>()
                for (part in parts) {
                    val info = packageManager.getPackageArchiveInfo(part.file.absolutePath, 0)
                        ?: throw Exception(t("split_invalid") + ": " + part.name)
                    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
                        else @Suppress("DEPRECATION") info.versionCode.toLong()
                    val partSigners = signerInfo(info.packageName, part.file.absolutePath)
                        ?.current?.takeIf { it.isNotEmpty() }
                        ?: throw Exception(t("split_mismatch"))
                    if (pkg == null) {
                        pkg = info.packageName; version = code; signers = partSigners
                    } else if (info.packageName != pkg || code != version ||
                        partSigners != signers) {
                        throw Exception(t("split_mismatch"))
                    }
                    val splits = info.splitNames?.toList().orEmpty()
                    if (splits.isEmpty()) {
                        if (hasBase) throw Exception(t("split_duplicate"))
                        hasBase = true
                    }
                    for (s in splits) {
                        if (!splitNames.add(s)) throw Exception(t("split_duplicate"))
                        for ((token, abi) in abiTokens) {
                            if (s.lowercase(Locale.ROOT).contains(token)) abiSplits.add(abi)
                        }
                    }
                    val lowerName = part.name.lowercase(Locale.ROOT)
                    for ((token, abi) in abiTokens) {
                        if (lowerName.contains(token)) abiSplits.add(abi)
                    }
                }
                if (!hasBase) throw Exception(t("split_no_base"))
                if (abiSplits.isNotEmpty() &&
                    abiSplits.none { it in Build.SUPPORTED_ABIS.toList() })
                    throw Exception(t("split_abi_incompatible"))
                // Solo ora la sessione: niente sessioni abbandonate da
                // pacchetti invalidi.
                val params = android.content.pm.PackageInstaller.SessionParams(
                    android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                pkg?.let { params.setAppPackageName(it) }
                params.setSize(totalBytes)
                sessionId = installer.createSession(params)
                session = installer.openSession(sessionId)
                for (part in parts) {
                    session!!.openWrite(part.name, 0, part.file.length()).use { out ->
                        part.file.inputStream().use { it.copyTo(out) }
                        session!!.fsync(out)
                    }
                }
                val intent = Intent(this, InstallResultReceiver::class.java).apply { action = InstallResultReceiver.ACTION_INSTALL_RESULT }
                val pi = android.app.PendingIntent.getBroadcast(this, sessionId, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE)
                session!!.commit(pi.intentSender)
                committed = true
                runOnUiThread { toast("${t("install_started")} (${parts.size} ${t("parts_word")}): ${t("install_confirm_system")}") }
            } catch (e: Exception) {
                if (!committed && sessionId >= 0) try {
                    installer.abandonSession(sessionId)
                } catch (_: Exception) { }
                runOnUiThread { toast(t("apks_install_failed") + ": " + (e.message ?: "")) }
            } finally {
                try { session?.close() } catch (_: Exception) { }
                tmpDir?.let { SafeFileOps.deleteTree(it) }
                deleteInstallCacheCopy(f)
            }
        }
    }
    private var player: android.media.MediaPlayer? = null
    private fun playAudio(f: File) {
        try { player?.release() } catch (e: Exception) { }
        val mp = android.media.MediaPlayer()
        player = mp
        try {
            mp.setDataSource(f.absolutePath)
        } catch (e: Exception) { toast(t("share_fail")); return }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(8)) }
        layout.addView(label(f.name, 16f, ink, true).apply { maxLines = 2 })
        fun fmtTime(ms: Int) = String.format(Locale.ROOT, "%d:%02d", ms / 60000, (ms / 1000) % 60)
        val timeLabel = label("0:00 / 0:00", 13f, muted)
        layout.addView(timeLabel.apply { setPadding(0, dp(8), 0, 0) })
        val seek = android.widget.SeekBar(this).apply { max = 0; minimumHeight = dp(48); progressTintList = android.content.res.ColorStateList.valueOf(gold); progressBackgroundTintList = android.content.res.ColorStateList.valueOf(line); thumbTintList = android.content.res.ColorStateList.valueOf(gold) }
        layout.addView(seek)
        var prepared = false
        val playBtn = btn("▶ " + t("play"), gold, onGold) {
            if (!prepared) return@btn
            try { if (mp.isPlaying) mp.pause() else mp.start() } catch (e: Exception) { }
        }
        layout.addView(playBtn, lp().apply { topMargin = dp(10) })
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && prepared) try { mp.seekTo(progress) } catch (e: Exception) { }
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val updater = object : Runnable {
            override fun run() {
                try {
                    seek.progress = mp.currentPosition
                    timeLabel.text = "${fmtTime(mp.currentPosition)} / ${fmtTime(mp.duration)}"
                    playBtn.text = if (mp.isPlaying) "⏸ " + t("pause") else "▶ " + t("play")
                    handler.postDelayed(this, 500)
                } catch (e: Exception) { }
            }
        }
        // prepareAsync: durata/seek/start solo in onPrepared, mai
        // prepare() sincrono sul thread UI.
        mp.setOnPreparedListener {
            prepared = true
            seek.max = mp.duration
            timeLabel.text = "0:00 / ${fmtTime(mp.duration)}"
            try { mp.start() } catch (e: Exception) { }
            handler.post(updater)
        }
        mp.setOnErrorListener { _, _, _ ->
            toast(t("share_fail")); true
        }
        try { mp.prepareAsync() } catch (e: Exception) { toast(t("share_fail")); return }
        dialog().setTitle(t("audio_player")).setView(layout)
            .setPositiveButton(t("close")) { _, _ ->
                handler.removeCallbacks(updater)
                try { mp.stop(); mp.release() } catch (e: Exception) { }
                player = null
            }
            .setOnDismissListener {
                handler.removeCallbacks(updater)
                try { if (mp.isPlaying) mp.stop(); mp.release() } catch (e: Exception) { }
                player = null
            }.show()
    }
    // Lettore video interno per le anteprime (1.5.9): TextureView +
    // MediaPlayer di sistema, nessuna libreria pesante. Riconosce tutti
    // i contenitori comuni (MP4/M4V, MKV, WEBM, MOV, AVI, 3GP, TS,
    // MPG, WMV, FLV, OGV, DIVX, VOB, ASF, RM...): MP4/MKV/WEBM/MOV/3GP
    // con codec standard (H.264/H.265/VP8/VP9/AV1 secondo telefono)
    // partono; AVI/WMV/FLV e codec esotici dipendono dal telefono e,
    // se non supportati, il lettore lo dice e offre "Apri con...".
    // Controlli: play/pausa, -10s/+10s (anche doppio tocco ai lati),
    // seek con tempi, precedente/successivo nella lista, schermo
    // intero con rotazione, controlli che si nascondono da soli.
    private fun playVideo(startFile: File, playlistIn: List<File>? = null,
        onTrashed: ((File) -> Unit)? = null,
        beforeTrash: ((File) -> Boolean)? = null) {
        var playlist = (playlistIn ?: displayedFiles.filter { isVideoFile(it) && it.exists() })
            .distinctBy { it.absolutePath }
        if (playlist.none { it.absolutePath == startFile.absolutePath }) {
            playlist = (startFile.parentFile?.listFiles() ?: emptyArray())
                .filter { it.isFile && isVideoFile(it) }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
        }
        if (playlist.none { it.absolutePath == startFile.absolutePath })
            playlist = listOf(startFile)
        var index = playlist.indexOfFirst { it.absolutePath == startFile.absolutePath }
            .coerceAtLeast(0)
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var mp: android.media.MediaPlayer? = null
        var surface: android.view.Surface? = null
        var surfaceTextureRef: android.graphics.SurfaceTexture? = null
        var prepared = false
        var failed = false
        var completed = false
        var fullscreen = false
        var closed = false
        var seeking = false
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val focusListener = android.media.AudioManager.OnAudioFocusChangeListener { change ->
            if (change == android.media.AudioManager.AUDIOFOCUS_LOSS ||
                change == android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                try { if (mp?.isPlaying == true) mp?.pause() } catch (e: Exception) { }
            }
        }
        val focusRequest = android.media.AudioFocusRequest.Builder(
            android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener(focusListener).build()

        fun darkPill() = GradientDrawable().apply {
            setColor(Color.argb(150, 0, 0, 0)); cornerRadius = dp(16).toFloat()
        }
        fun iconBtn(res: Int, desc: String, sizeDp: Int = 48, padDp: Int = 12): ImageView =
            ImageView(this).apply {
                setImageResource(res); setColorFilter(Color.WHITE)
                contentDescription = desc
                layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
                setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
                pressFeedback(this)
            }
        fun fmtTime(ms: Int): String {
            val totalSec = (ms.coerceAtLeast(0)) / 1000
            return if (totalSec >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d",
                totalSec / 3600, (totalSec % 3600) / 60, totalSec % 60)
            else String.format(Locale.ROOT, "%d:%02d", totalSec / 60, totalSec % 60)
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        val stage = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.BLACK); cornerRadius = dp(16).toFloat()
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240))
        }
        val texture = object : android.view.TextureView(this@MainActivity) {
            // aspect = proporzione di visualizzazione del video: serve
            // SOLO ad adattare palco e view alle proporzioni (1.6.1).
            // Nessuna rotazione/transform dei pixel: comportamento
            // 1.5.9, il player mostra il video come lo consegna Android.
            var aspect = 16f / 9f
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                val maxW = MeasureSpec.getSize(widthSpec)
                val maxH = MeasureSpec.getSize(heightSpec)
                var w = maxW
                var h = (w / aspect).toInt()
                if (h > maxH) { h = maxH; w = (h * aspect).toInt() }
                setMeasuredDimension(w.coerceAtLeast(1), h.coerceAtLeast(1))
            }
        }
        stage.addView(texture, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER))
        val spinner = ProgressBar(this).apply {
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            contentDescription = t("video_loading")
        }
        stage.addView(spinner, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        val centerBtn = iconBtn(R.drawable.ic_play, t("play"), 72, 18).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(150, 0, 0, 0))
            }
            visibility = View.GONE
        }
        stage.addView(centerBtn, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        // Barra superiore sul video: nome, contatore, chiudi
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = darkPill(); setPadding(dp(14), dp(2), dp(4), dp(2))
        }
        val nameLbl = label("", 15f, Color.WHITE, true).apply { maxLines = 1 }
        topBar.addView(nameLbl, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        val counterLbl = label("", 13f, Color.WHITE).apply {
            maxLines = 1; setPadding(dp(8), 0, dp(4), 0)
        }
        topBar.addView(counterLbl)
        val closeBtn = iconBtn(R.drawable.ic_close, t("close"))
        topBar.addView(closeBtn)
        stage.addView(topBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP).apply { setMargins(dp(8), dp(8), dp(8), 0) })
        // Barra inferiore sul video: seek + tempi + controlli
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = darkPill(); setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        val seekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val curLbl = label("0:00", 12f, Color.WHITE).apply { maxLines = 1 }
        val totLbl = label("0:00", 12f, Color.WHITE).apply { maxLines = 1 }
        val seek = android.widget.SeekBar(this).apply {
            minimumHeight = dp(48)
            progressTintList = android.content.res.ColorStateList.valueOf(gold)
            progressBackgroundTintList =
                android.content.res.ColorStateList.valueOf(Color.argb(120, 255, 255, 255))
            thumbTintList = android.content.res.ColorStateList.valueOf(gold)
        }
        seekRow.addView(curLbl)
        seekRow.addView(seek, lp(0, dp(48)).apply {
            weight = 1f; leftMargin = dp(8); rightMargin = dp(8)
        })
        seekRow.addView(totLbl)
        bottomBar.addView(seekRow)
        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val prevBtn = iconBtn(R.drawable.ic_prev, "‹")
        val backBtn = iconBtn(R.drawable.ic_replay10, "-10s")
        val playBtn = iconBtn(R.drawable.ic_play, t("play"), 56, 14)
        val fwdBtn = iconBtn(R.drawable.ic_forward10, "+10s")
        val nextBtn = iconBtn(R.drawable.ic_next, "›")
        val fsBtn = iconBtn(R.drawable.ic_fullscreen, t("fullscreen"))
        ctrlRow.addView(prevBtn); ctrlRow.addView(backBtn); ctrlRow.addView(playBtn)
        ctrlRow.addView(fwdBtn); ctrlRow.addView(nextBtn)
        ctrlRow.addView(View(this), lp(0, 1).apply { weight = 1f })
        ctrlRow.addView(fsBtn)
        bottomBar.addView(ctrlRow)
        stage.addView(bottomBar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM).apply { setMargins(dp(8), 0, dp(8), dp(8)) })
        // Errore codec onesto, sul video
        val errorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(20), dp(16), dp(20), dp(16))
            visibility = View.GONE
        }
        val errorLbl = label("", 14f, Color.WHITE).apply {
            gravity = Gravity.CENTER
        }
        errorBox.addView(errorLbl)
        val errorOpenBtn = btn(t("open_with"), gold, onGold) {
            openExternal(playlist[index])
        }
        errorBox.addView(errorOpenBtn, lp().apply { topMargin = dp(12) })
        stage.addView(errorBox, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER).apply { setMargins(dp(12), 0, dp(12), 0) })
        box.addView(stage)
        val metaLbl = label("", 13f, muted).apply {
            setLines(2); ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(10), 0, 0)
        }
        box.addView(metaLbl)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(2))
        }
        val openWithBtn = btn(t("open_with"), cardBg, ink) { openExternal(playlist[index]) }
            .apply { maxLines = 1 }
        actions.addView(openWithBtn, lp(0, dp(48)).apply { weight = 1f })
        var trashBtn: Button? = null
        if (onTrashed != null) {
            trashBtn = btn(t("move_to_trash"), gold, onGold) {}.apply { maxLines = 1 }
            actions.addView(trashBtn, lp(0, dp(48)).apply {
                weight = 1f; leftMargin = dp(8)
            })
        }
        box.addView(actions)

        val dlg = dialog().setView(box).create()

        fun currentFile() = playlist[index]
        fun updatePlayUi() {
            val playing = try { mp?.isPlaying == true } catch (e: Exception) { false }
            playBtn.setImageResource(
                if (completed) R.drawable.ic_replay
                else if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            playBtn.contentDescription =
                if (completed) t("replay") else if (playing) t("pause") else t("play")
            centerBtn.setImageResource(
                if (completed) R.drawable.ic_replay else R.drawable.ic_play)
            centerBtn.visibility =
                if (!playing && !failed && prepared) View.VISIBLE else View.GONE
            spinner.visibility =
                if (!prepared && !failed) View.VISIBLE else View.GONE
        }
        val hideRunnable = Runnable {
            if (!closed && !failed) {
                topBar.visibility = View.GONE
                bottomBar.visibility = View.GONE
            }
        }
        fun showControls(autoHide: Boolean = true) {
            topBar.visibility = View.VISIBLE
            bottomBar.visibility = View.VISIBLE
            handler.removeCallbacks(hideRunnable)
            val playing = try { mp?.isPlaying == true } catch (e: Exception) { false }
            if (autoHide && playing && !failed)
                handler.postDelayed(hideRunnable, 3000)
        }
        fun togglePlay() {
            if (failed || !prepared) return
            try {
                val player = mp ?: return
                if (completed) {
                    completed = false
                    player.seekTo(0); player.start()
                } else if (player.isPlaying) player.pause()
                else {
                    audioManager.requestAudioFocus(focusRequest)
                    player.start()
                }
            } catch (e: Exception) { }
            updatePlayUi(); showControls()
        }
        fun seekBy(deltaMs: Int) {
            if (failed || !prepared) return
            try {
                val player = mp ?: return
                val target = (player.currentPosition + deltaMs)
                    .coerceIn(0, maxOf(0, player.duration))
                player.seekTo(target)
                completed = false
                seek.progress = target
                curLbl.text = fmtTime(target)
            } catch (e: Exception) { }
            updatePlayUi(); showControls()
        }
        fun releasePlayer() {
            try { mp?.stop() } catch (e: Exception) { }
            try { mp?.release() } catch (e: Exception) { }
            mp = null; prepared = false
            try { surface?.release() } catch (e: Exception) { }
            surface = null
        }
        fun showError() {
            failed = true; prepared = false
            errorLbl.text = t("video_unsupported")
            errorBox.visibility = View.VISIBLE
            centerBtn.visibility = View.GONE
            spinner.visibility = View.GONE
            showControls(autoHide = false)
            updatePlayUi()
        }
        fun startCurrent() {
            val f = currentFile()
            nameLbl.text = f.name
            counterLbl.text = if (playlist.size > 1) "${index + 1} / ${playlist.size}" else ""
            metaLbl.text = fmt(f.length()) + " • " +
                f.extension.uppercase(Locale.ROOT) + "\n" + (f.parent ?: "")
            prevBtn.alpha = if (index > 0) 1f else 0.35f
            nextBtn.alpha = if (index < playlist.lastIndex) 1f else 0.35f
            failed = false; completed = false; prepared = false
            errorBox.visibility = View.GONE
            seek.progress = 0; seek.max = 0
            curLbl.text = "0:00"; totLbl.text = "0:00"
            releasePlayer()
            updatePlayUi(); showControls(autoHide = false)
            val st = surfaceTextureRef ?: return
            val player = android.media.MediaPlayer()
            mp = player
            try {
                val surf = android.view.Surface(st)
                surface = surf
                player.setSurface(surf)
                player.setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build())
                player.setDataSource(f.absolutePath)
                player.setOnPreparedListener { p ->
                    if (closed || mp !== p) return@setOnPreparedListener
                    prepared = true
                    // Dimensioni CODIFICATE + rotazione + SAR dal track
                    // format: p.videoWidth/Height su alcuni telefoni sono
                    // gia' ruotate, e scambiarle di nuovo dava l'aspect
                    // opposto (video schiacciato). MediaExtractor da' i
                    // valori grezzi veri; fallback retriever, poi player.
                    var vw = 0; var vh = 0; var rot = 0; var par = 1f
                    try {
                        val ex = android.media.MediaExtractor()
                        try {
                            ex.setDataSource(f.absolutePath)
                            for (i in 0 until ex.trackCount) {
                                val fmt = ex.getTrackFormat(i)
                                val mime = fmt.getString(
                                    android.media.MediaFormat.KEY_MIME) ?: ""
                                if (!mime.startsWith("video/")) continue
                                if (fmt.containsKey(android.media.MediaFormat.KEY_WIDTH))
                                    vw = fmt.getInteger(android.media.MediaFormat.KEY_WIDTH)
                                if (fmt.containsKey(android.media.MediaFormat.KEY_HEIGHT))
                                    vh = fmt.getInteger(android.media.MediaFormat.KEY_HEIGHT)
                                if (fmt.containsKey("rotation-degrees"))
                                    rot = fmt.getInteger("rotation-degrees")
                                // SAR (pixel non quadrati, es. anamorfici)
                                if (fmt.containsKey("sar-width") &&
                                    fmt.containsKey("sar-height")) {
                                    val sw = fmt.getInteger("sar-width")
                                    val sh = fmt.getInteger("sar-height")
                                    if (sw > 0 && sh > 0) par = sw.toFloat() / sh
                                }
                                // Area visibile se diversa dal codificato
                                if (fmt.containsKey("crop-left") &&
                                    fmt.containsKey("crop-right") &&
                                    fmt.containsKey("crop-top") &&
                                    fmt.containsKey("crop-bottom")) {
                                    val cw = fmt.getInteger("crop-right") -
                                        fmt.getInteger("crop-left") + 1
                                    val ch = fmt.getInteger("crop-bottom") -
                                        fmt.getInteger("crop-top") + 1
                                    if (cw > 0 && ch > 0) { vw = cw; vh = ch }
                                }
                                break
                            }
                        } finally { ex.release() }
                    } catch (e: Exception) { }
                    if (vw <= 0 || vh <= 0) {
                        try {
                            val r = android.media.MediaMetadataRetriever()
                            try {
                                r.setDataSource(f.absolutePath)
                                vw = r.extractMetadata(android.media
                                    .MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                                    ?.toIntOrNull() ?: 0
                                vh = r.extractMetadata(android.media
                                    .MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                                    ?.toIntOrNull() ?: 0
                                rot = r.extractMetadata(android.media
                                    .MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                                    ?.toIntOrNull() ?: 0
                            } finally { r.release() }
                        } catch (e: Exception) { }
                    }
                    if (vw <= 0 || vh <= 0) { vw = p.videoWidth; vh = p.videoHeight; rot = 0 }
                    if (vw > 0 && vh > 0) {
                        val dispW = vw * par
                        texture.aspect = if (rot == 90 || rot == 270)
                            vh / dispW else dispW / vh
                        texture.requestLayout()
                        if (!fullscreen) {
                            val hPx = resources.displayMetrics.heightPixels
                            val wPx = resources.displayMetrics.widthPixels
                            val stageH = minOf(dp(420), maxOf(dp(200),
                                ((wPx - dp(32)) / texture.aspect).toInt()
                                    .coerceAtMost((hPx * 0.52f).toInt())))
                            stage.layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, stageH)
                            stage.requestLayout()
                        }
                    }
                    seek.max = maxOf(0, p.duration)
                    totLbl.text = fmtTime(p.duration)
                    audioManager.requestAudioFocus(focusRequest)
                    p.start()
                    updatePlayUi(); showControls()
                }
                player.setOnCompletionListener { p ->
                    if (mp !== p) return@setOnCompletionListener
                    completed = true
                    seek.progress = seek.max
                    curLbl.text = fmtTime(p.duration)
                    updatePlayUi(); showControls(autoHide = false)
                }
                player.setOnErrorListener { p, _, _ ->
                    if (mp === p && !closed) showError()
                    true
                }
                player.setOnInfoListener { _, what, _ ->
                    when (what) {
                        android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START ->
                            spinner.visibility = View.VISIBLE
                        android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END ->
                            spinner.visibility = View.GONE
                    }
                    false
                }
                player.prepareAsync()
            } catch (e: Exception) {
                if (!closed) showError()
            }
        }
        fun goTo(newIndex: Int) {
            if (newIndex !in playlist.indices || newIndex == index) return
            index = newIndex
            startCurrent()
        }
        val updater = object : Runnable {
            override fun run() {
                if (closed) return
                try {
                    val player = mp
                    if (player != null && prepared && !seeking && !completed) {
                        seek.progress = player.currentPosition
                        curLbl.text = fmtTime(player.currentPosition)
                    }
                    updatePlayUi()
                } catch (e: Exception) { }
                handler.postDelayed(this, 250)
            }
        }
        fun stageHeight(): Int {
            val hPx = resources.displayMetrics.heightPixels
            val wPx = resources.displayMetrics.widthPixels
            return if (fullscreen) hPx
            else minOf(dp(420), maxOf(dp(200),
                ((wPx - dp(32)) / texture.aspect).toInt()
                    .coerceAtMost((hPx * 0.52f).toInt())))
        }
        fun applyFullscreen() {
            val win = dlg.window ?: return
            if (fullscreen) {
                box.setPadding(0, 0, 0, 0)
                metaLbl.visibility = View.GONE
                actions.visibility = View.GONE
                win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT)
                @Suppress("DEPRECATION")
                win.decorView.systemUiVisibility =
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                requestedOrientation =
                    if (texture.aspect >= 1f)
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                fsBtn.setImageResource(R.drawable.ic_fullscreen_exit)
                fsBtn.contentDescription = t("exit_fullscreen")
            } else {
                box.setPadding(dp(16), dp(14), dp(16), dp(10))
                metaLbl.visibility = View.VISIBLE
                actions.visibility = View.VISIBLE
                win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT)
                requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                applySystemBars()
                fsBtn.setImageResource(R.drawable.ic_fullscreen)
                fsBtn.contentDescription = t("fullscreen")
            }
            stage.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, stageHeight())
            stage.requestLayout()
            showControls()
        }
        texture.surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(
                st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                surfaceTextureRef = st
                if (!closed && mp == null) startCurrent()
            }
            override fun onSurfaceTextureSizeChanged(
                st: android.graphics.SurfaceTexture, w: Int, h: Int) { }
            override fun onSurfaceTextureDestroyed(
                st: android.graphics.SurfaceTexture): Boolean {
                surfaceTextureRef = null
                try { mp?.setSurface(null) } catch (e: Exception) { }
                try { st.release() } catch (e: Exception) { }
                return true
            }
            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) { }
        }
        val gesture = android.view.GestureDetector(this,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: android.view.MotionEvent) = true
                override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                    if (bottomBar.visibility == View.VISIBLE) {
                        handler.removeCallbacks(hideRunnable)
                        topBar.visibility = View.GONE
                        bottomBar.visibility = View.GONE
                    } else showControls()
                    return true
                }
                override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                    haptic(stage)
                    seekBy(if (e.x < stage.width / 2) -10000 else 10000)
                    return true
                }
            })
        stage.setOnTouchListener { _, ev -> gesture.onTouchEvent(ev); true }
        playBtn.setOnClickListener { haptic(it); togglePlay() }
        centerBtn.setOnClickListener { haptic(it); togglePlay() }
        backBtn.setOnClickListener { haptic(it); seekBy(-10000) }
        fwdBtn.setOnClickListener { haptic(it); seekBy(10000) }
        prevBtn.setOnClickListener { haptic(it); goTo(index - 1) }
        nextBtn.setOnClickListener { haptic(it); goTo(index + 1) }
        fsBtn.setOnClickListener { haptic(it); fullscreen = !fullscreen; applyFullscreen() }
        closeBtn.setOnClickListener { haptic(it); dlg.dismiss() }
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int,
                fromUser: Boolean) {
                if (fromUser) curLbl.text = fmtTime(progress)
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {
                seeking = true; showControls(autoHide = false)
            }
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                seeking = false
                if (prepared && !failed) {
                    try {
                        mp?.seekTo(sb?.progress ?: 0)
                        completed = false
                    } catch (e: Exception) { }
                }
                updatePlayUi(); showControls()
            }
        })
        trashBtn?.setOnClickListener {
            trashBtn?.let { haptic(it) }
            val f = currentFile()
            beginOperation()
            thread {
                // P0 Pulizia: riverifica snapshot/hash prima del cestino.
                val stale = beforeTrash != null && !beforeTrash(f)
                val ok = try { !stale && moveToTrash(f) } finally { endOperation() }
                runOnUiThread {
                    if (closed) return@runOnUiThread
                    if (stale) toast(t("clean_stale_skipped"), true)
                    else if (ok) {
                        toast(t("done"))
                        onTrashed?.invoke(f)
                        playlist = playlist.filter { it.absolutePath != f.absolutePath }
                        if (playlist.isEmpty()) dlg.dismiss()
                        else {
                            if (index > playlist.lastIndex) index = playlist.lastIndex
                            startCurrent()
                        }
                    } else toast(t("share_fail"))
                }
            }
        }
        videoPauseHook = {
            try { if (mp?.isPlaying == true) mp?.pause() } catch (e: Exception) { }
            updatePlayUi()
        }
        videoConfigHook = {
            if (!closed) {
                stage.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, stageHeight())
                stage.requestLayout()
            }
        }
        dlg.setOnDismissListener {
            closed = true
            handler.removeCallbacks(updater)
            handler.removeCallbacks(hideRunnable)
            releasePlayer()
            try { audioManager.abandonAudioFocusRequest(focusRequest) }
            catch (e: Exception) { }
            if (fullscreen) {
                requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                applySystemBars()
            }
            videoPauseHook = null
            videoConfigHook = null
        }
        // Nome/contatore/meta prima di show(): niente dialogo che cresce.
        nameLbl.text = currentFile().name
        counterLbl.text = if (playlist.size > 1) "${index + 1} / ${playlist.size}" else ""
        metaLbl.text = fmt(currentFile().length()) + " • " +
            currentFile().extension.uppercase(Locale.ROOT) +
            "\n" + (currentFile().parent ?: "")
        prevBtn.alpha = if (index > 0) 1f else 0.35f
        nextBtn.alpha = if (index < playlist.lastIndex) 1f else 0.35f
        dlg.show()
        dlg.window?.addFlags(
            android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.post(updater)
    }
    // Modificatore PDF: annotazioni (evidenzia, sottolinea, disegno,
    // testo, nota adesiva), annulla/ripeti, salva copia con nome e
    // cartella a scelta. L'originale non viene mai toccato e le pagine
    // NON vengono renderizzate: PdfAnnotator (PDFBox Android, Apache
    // 2.0) aggiunge annotazioni PDF native alla copia, conservando
    // testo selezionabile, link, form e annotazioni esistenti.
    private data class PdfAnn(val page: Int, val type: String,
        val pts: MutableList<Pair<Float, Float>>, val text: String, val color: Int,
        var rotDelta: Int = 0,
        var strokes: List<List<Pair<Float, Float>>> = emptyList(),
        var imgW: Int = 0, var imgH: Int = 0,
        var imgRgb: ByteArray? = null, var imgAlpha: ByteArray? = null) {
        var sigBmp: android.graphics.Bitmap? = null
    }
    private fun toPdfAnn(a: PdfAnn) = PdfAnnotator.Ann(a.page, a.type, a.pts.toList(),
        a.text, a.color, a.rotDelta, a.strokes, a.imgW, a.imgH, a.imgRgb, a.imgAlpha)
    private data class PdfEditState(val anns: List<PdfAnn>, val order: List<Int>,
        val rotations: Map<Int, Int>, val merge: List<File>, val pageIdx: Int)
    private fun viewPdf(f: File) {
        thread {
            try {
                val fd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = android.graphics.pdf.PdfRenderer(fd)
                if (renderer.pageCount == 0) { renderer.close(); fd.close(); runOnUiThread { toast(t("preview_unavailable")) }; return@thread }
                runOnUiThread {
                    var pageIdx = 0; var token = 0
                    var tool = "view"; var dirty = false
                    val palette = listOf(Color.parseColor("#D32F2F"), Color.parseColor("#1565C0"),
                        Color.parseColor("#2E7D32"), Color.parseColor("#6A1B9A"), Color.BLACK)
                    var colorIdx = 0
                    val anns = mutableListOf<PdfAnn>()
                    // Step 2: ordine pagine (indici originali), rotazioni
                    // aggiuntive per pagina originale, PDF da unire in fondo.
                    val pageOrder = (0 until renderer.pageCount).toMutableList()
                    val rotations = mutableMapOf<Int, Int>()
                    val mergeFiles = mutableListOf<File>()
                    fun origPage() = pageOrder[pageIdx.coerceIn(0, pageOrder.size - 1)]
                    fun totalPages() = pageOrder.size
                    val undoStack = mutableListOf<PdfEditState>()
                    val redoStack = mutableListOf<PdfEditState>()
                    fun snapshot() = PdfEditState(
                        anns.map { it.copy(pts = it.pts.toMutableList(), strokes = it.strokes.map { st -> st.toList() }) },
                        pageOrder.toList(), rotations.toMap(), mergeFiles.toList(), pageIdx)
                    fun pushUndo() { undoStack.add(snapshot()); if (undoStack.size > 60) undoStack.removeAt(0); redoStack.clear() }
                    val pageCache = object : LinkedHashMap<Int, android.graphics.Bitmap>(4, 0.75f, true) {
                        override fun removeEldestEntry(e: MutableMap.MutableEntry<Int, android.graphics.Bitmap>) = size > 3
                    }
                    fun renderPage(pos: Int): android.graphics.Bitmap? = try {
                        synchronized(renderer) {
                            val page = renderer.openPage(pageOrder[pos])
                            try {
                                val w = 900; val h = (w.toFloat() * page.height / maxOf(1, page.width)).toInt().coerceIn(400, 1400)
                                val raw = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).also {
                                    it.eraseColor(Color.WHITE)
                                    page.render(it, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                                val delta = rotations[pageOrder[pos]] ?: 0
                                if (delta % 360 == 0) raw else {
                                    val m = android.graphics.Matrix().apply { postRotate(delta.toFloat()) }
                                    android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                                }
                            } finally { page.close() }
                        }
                    } catch (e: Exception) { null } catch (e: OutOfMemoryError) { thumbCache.evictAll(); null }
                    fun preloadPages(center: Int) {
                        thread {
                            for (n in listOf(center + 1, center - 1)) {
                                if (n !in 0 until totalPages()) continue
                                if (synchronized(pageCache) { pageCache.containsKey(n) }) continue
                                val b = renderPage(n) ?: continue
                                synchronized(pageCache) { pageCache[n] = b }
                            }
                        }
                    }
                    // Vista pagina: bitmap + annotazioni, pinch zoom, swipe
                    // in modalita' Vista, trascinamento per annotare.
                    var curBmp: android.graphics.Bitmap? = null
                    var scale = 1f; var tx = 0f; var ty = 0f
                    var current: PdfAnn? = null
                    lateinit var pageView: View
                    fun pageRect(v: View): android.graphics.RectF {
                        val b = curBmp ?: return android.graphics.RectF(0f, 0f, v.width.toFloat(), v.height.toFloat())
                        val s = minOf(v.width.toFloat() / b.width, v.height.toFloat() / b.height)
                        val w = b.width * s; val h = b.height * s
                        return android.graphics.RectF((v.width - w) / 2, (v.height - h) / 2,
                            (v.width + w) / 2, (v.height + h) / 2)
                    }
                    fun drawAnn(c: android.graphics.Canvas, a: PdfAnn, r: android.graphics.RectF) {
                        fun X(p: Pair<Float, Float>) = r.left + p.first * r.width()
                        fun Y(p: Pair<Float, Float>) = r.top + p.second * r.height()
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                        when (a.type) {
                            "highlight" -> if (a.pts.size >= 2) {
                                paint.color = Color.argb(90, 255, 235, 59); paint.style = android.graphics.Paint.Style.FILL
                                c.drawRect(minOf(X(a.pts[0]), X(a.pts[1])), minOf(Y(a.pts[0]), Y(a.pts[1])),
                                    maxOf(X(a.pts[0]), X(a.pts[1])), maxOf(Y(a.pts[0]), Y(a.pts[1])), paint)
                            }
                            "underline" -> if (a.pts.size >= 2) {
                                paint.color = a.color; paint.strokeWidth = maxOf(2f, r.height() * 0.004f)
                                paint.style = android.graphics.Paint.Style.STROKE; paint.strokeCap = android.graphics.Paint.Cap.ROUND
                                val y = maxOf(Y(a.pts[0]), Y(a.pts[1]))
                                c.drawLine(minOf(X(a.pts[0]), X(a.pts[1])), y, maxOf(X(a.pts[0]), X(a.pts[1])), y, paint)
                            }
                            "draw" -> if (a.pts.size >= 2) {
                                paint.color = a.color; paint.strokeWidth = maxOf(2.5f, r.height() * 0.005f)
                                paint.style = android.graphics.Paint.Style.STROKE
                                paint.strokeCap = android.graphics.Paint.Cap.ROUND; paint.strokeJoin = android.graphics.Paint.Join.ROUND
                                val path = android.graphics.Path()
                                path.moveTo(X(a.pts[0]), Y(a.pts[0]))
                                for (p in a.pts.drop(1)) path.lineTo(X(p), Y(p))
                                c.drawPath(path, paint)
                            }
                            "text" -> if (a.pts.isNotEmpty()) {
                                paint.color = a.color; paint.textSize = r.height() * 0.024f
                                paint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                                a.text.split("\n").forEachIndexed { i, line ->
                                    c.drawText(line, X(a.pts[0]), Y(a.pts[0]) + i * paint.textSize * 1.25f, paint)
                                }
                            }
                            "signature" -> if (a.pts.size >= 2) {
                                val left = minOf(X(a.pts[0]), X(a.pts[1])); val top = minOf(Y(a.pts[0]), Y(a.pts[1]))
                                val w = kotlin.math.abs(X(a.pts[1]) - X(a.pts[0])); val h = kotlin.math.abs(Y(a.pts[1]) - Y(a.pts[0]))
                                if (a.imgRgb != null && a.imgW > 0 && a.imgH > 0) {
                                    if (a.sigBmp == null) {
                                        val px = IntArray(a.imgW * a.imgH)
                                        for (i in px.indices) {
                                            val al = a.imgAlpha?.get(i)?.toInt()?.and(0xFF) ?: 255
                                            px[i] = android.graphics.Color.argb(al,
                                                a.imgRgb!![i * 3].toInt() and 0xFF,
                                                a.imgRgb!![i * 3 + 1].toInt() and 0xFF,
                                                a.imgRgb!![i * 3 + 2].toInt() and 0xFF)
                                        }
                                        a.sigBmp = android.graphics.Bitmap.createBitmap(px, a.imgW, a.imgH, android.graphics.Bitmap.Config.ARGB_8888)
                                    }
                                    c.drawBitmap(a.sigBmp!!, null, android.graphics.RectF(left, top, left + w, top + h),
                                        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                                } else {
                                    paint.color = a.color; paint.strokeWidth = maxOf(2.5f, h * 0.035f)
                                    paint.style = android.graphics.Paint.Style.STROKE
                                    paint.strokeCap = android.graphics.Paint.Cap.ROUND; paint.strokeJoin = android.graphics.Paint.Join.ROUND
                                    for (st in a.strokes) if (st.size >= 2) {
                                        val path = android.graphics.Path()
                                        path.moveTo(left + st[0].first * w, top + st[0].second * h)
                                        for (pt in st.drop(1)) path.lineTo(left + pt.first * w, top + pt.second * h)
                                        c.drawPath(path, paint)
                                    }
                                }
                            }
                            "note" -> if (a.pts.isNotEmpty()) {
                                val w = r.width() * 0.34f; val ts = r.height() * 0.02f
                                paint.textSize = ts
                                val lines = mutableListOf<String>()
                                for (para in a.text.split("\n")) {
                                    var cur = ""
                                    for (word in para.split(" ")) {
                                        if (paint.measureText("$cur $word") > w - 16 && cur.isNotEmpty()) { lines.add(cur); cur = word }
                                        else cur = if (cur.isEmpty()) word else "$cur $word"
                                    }
                                    lines.add(cur)
                                }
                                val h = lines.size * ts * 1.3f + 16f
                                val left = minOf(X(a.pts[0]), r.right - w); val top = minOf(Y(a.pts[0]), r.bottom - h)
                                paint.color = Color.argb(235, 255, 241, 118); paint.style = android.graphics.Paint.Style.FILL
                                c.drawRoundRect(left, top, left + w, top + h, 10f, 10f, paint)
                                paint.color = Color.parseColor("#333333")
                                lines.forEachIndexed { i, line ->
                                    c.drawText(line, left + 8f, top + 8f + ts + i * ts * 1.3f, paint)
                                }
                            }
                        }
                    }
                    var showPageRef: (() -> Unit)? = null
                    var signaturePickerRef: ((Pair<Float, Float>) -> Unit)? = null
                    var downX = 0f; var downY = 0f; var lastX = 0f; var lastY = 0f
                    var pinchDist = 0f; var moved = false
                    pageView = object : View(this) {
                        override fun onDraw(c: android.graphics.Canvas) {
                            super.onDraw(c)
                            val b = curBmp ?: return
                            c.save()
                            c.translate(width / 2f + tx, height / 2f + ty); c.scale(scale, scale)
                            c.translate(-width / 2f, -height / 2f)
                            val r = pageRect(this)
                            c.drawBitmap(b, null, r, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                            for (a in anns) if (a.page == origPage()) drawAnn(c, a, r)
                            current?.let { drawAnn(c, it, r) }
                            c.restore()
                        }
                        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
                            fun toNorm(x: Float, y: Float): Pair<Float, Float> {
                                val ux = (x - width / 2f - tx) / scale + width / 2f
                                val uy = (y - height / 2f - ty) / scale + height / 2f
                                val r = pageRect(this)
                                return ((ux - r.left) / r.width()).coerceIn(0f, 1f) to
                                    ((uy - r.top) / r.height()).coerceIn(0f, 1f)
                            }
                            when (e.actionMasked) {
                                android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                                    if (e.pointerCount == 2) {
                                        pinchDist = kotlin.math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                                        current = null; invalidate()
                                    }
                                }
                                android.view.MotionEvent.ACTION_DOWN -> {
                                    downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; moved = false
                                    if (tool in setOf("highlight", "underline", "draw")) {
                                        val p = toNorm(e.x, e.y)
                                        current = PdfAnn(origPage(), tool, mutableListOf(p, p), "", palette[colorIdx], rotations[origPage()] ?: 0)
                                    }
                                }
                                android.view.MotionEvent.ACTION_MOVE -> {
                                    if (e.pointerCount == 2 && pinchDist > 0) {
                                        val d = kotlin.math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
                                        scale = (scale * d / pinchDist).coerceIn(1f, 4f); pinchDist = d
                                        if (scale <= 1.01f) { scale = 1f; tx = 0f; ty = 0f }
                                        invalidate(); return true
                                    }
                                    if (kotlin.math.abs(e.x - downX) + kotlin.math.abs(e.y - downY) > dp(10)) moved = true
                                    val cur = current
                                    if (cur != null) {
                                        val p = toNorm(e.x, e.y)
                                        if (cur.type == "draw") cur.pts.add(p) else cur.pts[1] = p
                                        invalidate()
                                    } else if (tool == "view" && scale > 1f) {
                                        tx += e.x - lastX; ty += e.y - lastY; invalidate()
                                    }
                                    lastX = e.x; lastY = e.y
                                }
                                android.view.MotionEvent.ACTION_UP -> {
                                    val cur = current; current = null
                                    when {
                                        cur != null -> {
                                            val tiny = cur.type != "draw" &&
                                                kotlin.math.abs(cur.pts[1].first - cur.pts[0].first) < 0.01f &&
                                                kotlin.math.abs(cur.pts[1].second - cur.pts[0].second) < 0.01f
                                            if (!tiny && cur.pts.size >= 2) {
                                                pushUndo(); anns.add(cur); dirty = true
                                            }
                                            invalidate()
                                        }
                                        tool in setOf("text", "note") && !moved -> {
                                            val p = toNorm(e.x, e.y); val kind = tool
                                            val input = styleInput(EditText(this@MainActivity).apply {
                                                hint = t(if (kind == "text") "pdf_add_text" else "pdf_add_note")
                                                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                                                minLines = 2
                                            })
                                            dialog().setTitle(t(if (kind == "text") "pdf_add_text" else "pdf_add_note"))
                                                .setView(input)
                                                .setPositiveButton("OK") { _, _ ->
                                                    val txt = input.text.toString().trim()
                                                    if (txt.isNotEmpty()) {
                                                        pushUndo()
                                                        anns.add(PdfAnn(origPage(), kind, mutableListOf(p), txt, palette[colorIdx], rotations[origPage()] ?: 0))
                                                        dirty = true; pageView.invalidate()
                                                    }
                                                }.setNegativeButton(t("cancel"), null).show()
                                        }
                                        tool == "sign" && !moved -> signaturePickerRef?.invoke(toNorm(e.x, e.y))
                                        tool == "view" && scale <= 1f && moved -> {
                                            val dx = e.x - downX
                                            if (kotlin.math.abs(dx) > dp(60) &&
                                                kotlin.math.abs(dx) > kotlin.math.abs(e.y - downY)) {
                                                val n = pageIdx + if (dx < 0) 1 else -1
                                                if (n in 0 until totalPages()) { haptic(pageView); pageIdx = n; showPageRef?.invoke() }
                                            }
                                        }
                                    }
                                }
                                android.view.MotionEvent.ACTION_CANCEL -> { current = null; invalidate() }
                            }
                            return true
                        }
                    }
                    pageView.background = rounded(accentSoft, 16)
                    pageView.minimumHeight = dp(220)
                    pageView.layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f }
                    // Padding sicuro: le due righe inferiori restano sopra
                    // gesture bar/pulsanti di sistema (inset reale, limitato).
                    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), dp(10), dp(12), dp(8) + sysInsetBottom.coerceAtMost(dp(28))) }
                    box.addView(label(t("pdf_edit") + " · " + f.name, 14f, ink, true).apply {
                        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(0, 0, 0, dp(6)) })
                    // Barra strumenti
                    val toolBtns = mutableMapOf<String, Button>()
                    val toolsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    fun refreshTools() {
                        for ((k, b) in toolBtns) {
                            val active = k == tool
                            b.background = rounded(if (active) gold else cardBg, 12)
                            b.setTextColor(if (active) onGold else ink)
                        }
                    }
                    for ((key, labelKey) in listOf("view" to "pdf_view", "highlight" to "pdf_highlight",
                        "underline" to "pdf_underline", "draw" to "pdf_draw",
                        "text" to "pdf_text", "note" to "pdf_note", "sign" to "pdf_sign")) {
                        val b = btn(t(labelKey), cardBg, ink) { tool = key; refreshTools() }
                        b.textSize = 12.5f * fontScale(); b.maxLines = 1
                        b.minHeight = dp(48); b.minimumHeight = dp(48)
                        b.setPadding(dp(10), dp(4), dp(10), dp(4))
                        toolBtns[key] = b
                        toolsRow.addView(b, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
                    }
                    box.addView(HorizontalScrollView(this).apply {
                        isHorizontalScrollBarEnabled = true; isScrollbarFadingEnabled = false; scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET; setPadding(0, 0, 0, dp(10)); clipToPadding = false; addView(toolsRow)
                    })
                    box.addView(label(t("pdf_hint"), 11f, muted).apply {
                        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(0, dp(4), 0, dp(6)) })
                    // Step 2: gestore pagine / unisci / dividi
                    lateinit var showPageFn: () -> Unit
                    fun clearPageCache() { synchronized(pageCache) { pageCache.clear() } }
                    fun pageManager() {
                        val listBox = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10))
                        }
                        listBox.addView(label(t("pdf_page_ops_hint"), 12f, muted).apply { setPadding(0, 0, 0, dp(8)) })
                        var mgr: AlertDialog? = null
                        fun rebuild() {
                            while (listBox.childCount > 1) listBox.removeViewAt(1)
                            pageOrder.forEachIndexed { pos, orig ->
                                val row = LinearLayout(this@MainActivity).apply {
                                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                                    setPadding(0, dp(3), 0, dp(3))
                                }
                                val rot = rotations[orig] ?: 0
                                row.addView(label(t("pdf_page") + " " + (orig + 1) +
                                    if (rot != 0) " \u27f3" + rot + "\u00b0" else "",
                                    14f, ink, pos == pageIdx).apply { maxLines = 1 },
                                    lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
                                fun small(txt: String, act: () -> Unit): Button {
                                    val b = btn(txt, cardBg, ink) { act() }
                                    b.textSize = 13f; b.minWidth = dp(48); b.minimumWidth = dp(48)
                                    b.minHeight = dp(48); b.minimumHeight = dp(48); b.maxLines = 1
                                    b.setPadding(dp(4), dp(6), dp(4), dp(6)); return b
                                }
                                row.addView(small("\u2191") {
                                    if (pos > 0) { pushUndo(); val tmp = pageOrder[pos - 1]
                                        pageOrder[pos - 1] = pageOrder[pos]; pageOrder[pos] = tmp
                                        if (pageIdx == pos) pageIdx = pos - 1
                                        else if (pageIdx == pos - 1) pageIdx = pos
                                        dirty = true; clearPageCache(); rebuild(); showPageFn() }
                                })
                                row.addView(small("\u2193") {
                                    if (pos < pageOrder.size - 1) { pushUndo(); val tmp = pageOrder[pos + 1]
                                        pageOrder[pos + 1] = pageOrder[pos]; pageOrder[pos] = tmp
                                        if (pageIdx == pos) pageIdx = pos + 1
                                        else if (pageIdx == pos + 1) pageIdx = pos
                                        dirty = true; clearPageCache(); rebuild(); showPageFn() }
                                })
                                row.addView(small("\u27f3") {
                                    pushUndo()
                                    val nd = ((rotations[orig] ?: 0) + 90) % 360
                                    if (nd == 0) rotations.remove(orig) else rotations[orig] = nd
                                    for (a in anns) if (a.page == orig) {
                                        for (i in a.pts.indices) {
                                            val pt = a.pts[i]; a.pts[i] = (1f - pt.second) to pt.first
                                        }
                                        a.rotDelta = nd
                                        if (a.type == "signature") {
                                            a.strokes = a.strokes.map { st -> st.map { pt -> (1f - pt.second) to pt.first } }
                                            a.sigBmp = null
                                            if (a.imgRgb != null && a.imgW > 0 && a.imgH > 0) {
                                                // Ruota i pixel immagine di 90 gradi
                                                val nw = a.imgH; val nh = a.imgW
                                                val nrgb = ByteArray(a.imgRgb!!.size); val nalpha = ByteArray(nw * nh)
                                                for (y in 0 until a.imgH) for (x in 0 until a.imgW) {
                                                    val src = y * a.imgW + x
                                                    val dst = x * nw + (a.imgH - 1 - y)
                                                    nrgb[dst * 3] = a.imgRgb!![src * 3]
                                                    nrgb[dst * 3 + 1] = a.imgRgb!![src * 3 + 1]
                                                    nrgb[dst * 3 + 2] = a.imgRgb!![src * 3 + 2]
                                                    nalpha[dst] = a.imgAlpha?.get(src) ?: -1
                                                }
                                                a.imgW = nw; a.imgH = nh; a.imgRgb = nrgb; a.imgAlpha = nalpha
                                            }
                                        }
                                    }
                                    dirty = true; clearPageCache(); rebuild(); showPageFn()
                                })
                                row.addView(small("\uD83D\uDDD1") {
                                    if (pageOrder.size <= 1) { toast(t("pdf_last_page")); return@small }
                                    pushUndo(); pageOrder.removeAt(pos)
                                    anns.removeAll { it.page == orig }
                                    if (pageIdx >= pageOrder.size) pageIdx = pageOrder.size - 1
                                    dirty = true; clearPageCache(); rebuild(); showPageFn()
                                })
                                listBox.addView(row)
                            }
                        }
                        rebuild()
                        mgr = dialog().setTitle(t("pdf_pages") + " \u00b7 " + f.name)
                            .setView(ScrollView(this@MainActivity).apply { addView(listBox) })
                            .setPositiveButton("OK", null).show()
                    }
                    fun mergePicker() {
                        val dirs = listOfNotNull(f.parentFile,
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
                        val found = dirs.flatMap { d ->
                            d.listFiles()?.filter { it.isFile && it.extension.equals("pdf", true) &&
                                it.absolutePath != f.absolutePath } ?: emptyList()
                        }.distinctBy { it.absolutePath }.sortedBy { it.name.lowercase(Locale.ROOT) }
                        if (found.isEmpty()) { toast(t("pdf_merge_none")); return }
                        val selected = mutableListOf<File>()
                        val listBox = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(10))
                        }
                        listBox.addView(label(t("pdf_merge_pick"), 13f, muted).apply { setPadding(0, 0, 0, dp(8)) })
                        for (cand in found) {
                            val cb = android.widget.CheckBox(this@MainActivity).apply {
                                text = cand.name; textSize = 14f * fontScale(); setTextColor(ink)
                                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                                minimumHeight = dp(48)
                                buttonTintList = android.content.res.ColorStateList.valueOf(gold)
                                setOnCheckedChangeListener { _, checked ->
                                    if (checked) selected.add(cand) else selected.remove(cand)
                                }
                            }
                            listBox.addView(cb)
                        }
                        dialog().setTitle(t("pdf_merge"))
                            .setView(ScrollView(this@MainActivity).apply { addView(listBox) })
                            .setPositiveButton("OK") { _, _ ->
                                if (selected.isNotEmpty()) {
                                    pushUndo(); mergeFiles.addAll(selected); dirty = true
                                    toast(t("pdf_merged_note") + ": " + selected.size)
                                }
                            }.setNegativeButton(t("cancel"), null).show()
                    }
                    fun splitPicker() {
                        val total = totalPages() + mergeFiles.sumOf { mf ->
                            try { val fd2 = android.os.ParcelFileDescriptor.open(mf,
                                android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                                val r2 = android.graphics.pdf.PdfRenderer(fd2)
                                val c = r2.pageCount; r2.close(); fd2.close(); c
                            } catch (e: Exception) { 0 }
                        }
                        fun doSplit(ranges: List<IntRange>) {
                            val folders = listOf(
                                t("pdf_same_folder") to (f.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)),
                                "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                                t("documents") to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
                            sheetMenu(t("pdf_split"), folders.map { it.first }) { idx ->
                                val dir = folders[idx].second
                                val base = f.name.removeSuffix(".pdf").removeSuffix(".PDF")
                                thread {
                                    val created = PdfAnnotator.writeSplitCopies(this@MainActivity, f,
                                        anns.map { toPdfAnn(it) },
                                        pageOrder.toList(), rotations.toMap(), mergeFiles.toList(),
                                        ranges, dir, base)
                                    runOnUiThread {
                                        if (created.isNotEmpty()) {
                                            toast(t("pdf_split_done") + ": " + created.size, true)
                                            dirty = false; invalidateCache(); refresh(true)
                                        } else toast(t("pdf_save_fail"), true)
                                    }
                                }
                            }
                        }
                        sheetMenu(t("pdf_split"), listOf(t("pdf_split_each"), t("pdf_split_at"), t("pdf_split_range"))) { pick ->
                            when (pick) {
                                0 -> doSplit((0 until total).map { it..it })
                                1 -> {
                                    if (pageIdx >= total - 1) toast(t("pdf_last_page"))
                                    else doSplit(listOf(0..pageIdx, pageIdx + 1 until total))
                                }
                                else -> {
                                    val input = styleInput(EditText(this@MainActivity).apply {
                                        hint = t("pdf_split_range_hint")
                                        inputType = InputType.TYPE_CLASS_TEXT
                                    })
                                    dialog().setTitle(t("pdf_split_range")).setView(input)
                                        .setPositiveButton("OK") { _, _ ->
                                            val m = Regex("(\\d+)\\s*-\\s*(\\d+)").find(input.text.toString())
                                            val single = input.text.toString().trim().toIntOrNull()
                                            when {
                                                m != null -> {
                                                    val a = m.groupValues[1].toInt() - 1
                                                    val b = m.groupValues[2].toInt() - 1
                                                    if (a in 0 until total && b in a until total) doSplit(listOf(a..b))
                                                    else toast(t("pdf_save_fail"))
                                                }
                                                single != null && single in 1..total -> doSplit(listOf(single - 1..single - 1))
                                                else -> toast(t("pdf_save_fail"))
                                            }
                                        }.setNegativeButton(t("cancel"), null).show()
                                }
                            }
                        }
                    }

                    // Step 3: firma visiva disegnata o da immagine, applicata
                    // nella copia come contenuto pagina PDFBox (non firma
                    // digitale certificata). Ultima firma riusabile.
                    fun placeSignature(at: Pair<Float, Float>, aspect: Float,
                        strokes: List<List<Pair<Float, Float>>>, bmp: android.graphics.Bitmap?) {
                        val pageAspect = (curBmp?.width?.toFloat() ?: 0.707f) / maxOf(1, curBmp?.height ?: 1000)
                        val wNorm = 0.38f
                        val hNorm = (wNorm * pageAspect / maxOf(0.5f, aspect)).coerceIn(0.03f, 0.35f)
                        val x1 = at.first.coerceIn(0f, 1f - wNorm); val y1 = at.second.coerceIn(0f, 1f - hNorm)
                        var rgb: ByteArray? = null; var alpha: ByteArray? = null; var iw = 0; var ih = 0
                        if (bmp != null) {
                            iw = bmp.width; ih = bmp.height
                            val px = IntArray(iw * ih); bmp.getPixels(px, 0, iw, 0, 0, iw, ih)
                            rgb = ByteArray(px.size * 3); alpha = ByteArray(px.size)
                            for (i in px.indices) {
                                alpha[i] = android.graphics.Color.alpha(px[i]).toByte()
                                rgb[i * 3] = android.graphics.Color.red(px[i]).toByte()
                                rgb[i * 3 + 1] = android.graphics.Color.green(px[i]).toByte()
                                rgb[i * 3 + 2] = android.graphics.Color.blue(px[i]).toByte()
                            }
                            thread { try {
                                java.io.FileOutputStream(File(filesDir, "signature.png")).use {
                                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                            } catch (e: Exception) {} }
                        }
                        pushUndo()
                        anns.add(PdfAnn(origPage(), "signature",
                            mutableListOf(x1 to y1, (x1 + wNorm) to (y1 + hNorm)), "",
                            palette[colorIdx], rotations[origPage()] ?: 0, strokes, iw, ih, rgb, alpha))
                        dirty = true; pageView.invalidate()
                    }
                    fun drawSignature(at: Pair<Float, Float>) {
                        val strokes = mutableListOf<MutableList<Pair<Float, Float>>>()
                        val pad = object : View(this@MainActivity) {
                            override fun onDraw(c: android.graphics.Canvas) {
                                super.onDraw(c)
                                c.drawColor(Color.WHITE)
                                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    color = palette[colorIdx]; strokeWidth = dp(3).toFloat()
                                    style = android.graphics.Paint.Style.STROKE
                                    strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                                }
                                for (st in strokes) if (st.size >= 2) {
                                    val path = android.graphics.Path()
                                    path.moveTo(st[0].first * width, st[0].second * height)
                                    for (pt in st.drop(1)) path.lineTo(pt.first * width, pt.second * height)
                                    c.drawPath(path, paint)
                                }
                            }
                            override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
                                val p = (e.x / maxOf(1, width)).coerceIn(0f, 1f) to
                                    (e.y / maxOf(1, height)).coerceIn(0f, 1f)
                                when (e.actionMasked) {
                                    android.view.MotionEvent.ACTION_DOWN -> strokes.add(mutableListOf(p))
                                    android.view.MotionEvent.ACTION_MOVE -> strokes.lastOrNull()?.add(p)
                                }
                                invalidate(); return true
                            }
                        }
                        pad.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            minOf(dp(220), (resources.displayMetrics.heightPixels * 0.38f).toInt()))
                        val wrap = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(6))
                            addView(label(t("pdf_sign_hint"), 12f, muted).apply { setPadding(0, 0, 0, dp(8)) })
                            addView(pad)
                        }
                        val d = dialog().setTitle(t("pdf_sign_draw")).setView(wrap)
                            .setPositiveButton("OK", null)
                            .setNeutralButton(t("pdf_sign_clear"), null)
                            .setNegativeButton(t("cancel"), null).create()
                        d.setOnShowListener {
                            d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { strokes.clear(); pad.invalidate() }
                            d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                val valid = strokes.filter { it.size >= 2 }
                                if (valid.isEmpty()) { toast(t("pdf_sign_empty")); return@setOnClickListener }
                                // Render per riuso come ultima firma
                                val bmp = android.graphics.Bitmap.createBitmap(900, 300, android.graphics.Bitmap.Config.ARGB_8888)
                                val c = android.graphics.Canvas(bmp)
                                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                    color = palette[colorIdx]; strokeWidth = 7f
                                    style = android.graphics.Paint.Style.STROKE
                                    strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
                                }
                                for (st in valid) {
                                    val path = android.graphics.Path()
                                    path.moveTo(st[0].first * 900, st[0].second * 300)
                                    for (pt in st.drop(1)) path.lineTo(pt.first * 900, pt.second * 300)
                                    c.drawPath(path, paint)
                                }
                                thread { try {
                                    java.io.FileOutputStream(File(filesDir, "signature.png")).use {
                                        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                                } catch (e: Exception) {} }
                                placeSignature(at, 3f, valid.map { it.toList() }, null)
                                d.dismiss()
                            }
                        }
                        d.show()
                    }
                    fun signaturePicker(at: Pair<Float, Float>) {
                        val last = File(filesDir, "signature.png")
                        val opts = mutableListOf<Pair<String, () -> Unit>>()
                        if (last.exists() && last.length() > 0) opts.add(t("pdf_sign_last") to {
                            thread {
                                val bmp = try {
                                    if (last.length() > 32L * 1024 * 1024) null
                                    else last.inputStream().use { input ->
                                        readBytesCapped(input, 32L * 1024 * 1024)
                                            ?.let { decodeBitmapScaled(it) }
                                    }
                                } catch (e: Exception) { null }
                                runOnUiThread {
                                    if (bmp != null) placeSignature(at, bmp.width.toFloat() / maxOf(1, bmp.height), emptyList(), bmp)
                                    else toast(t("preview_unavailable"))
                                }
                            }
                        })
                        opts.add(t("pdf_sign_draw") to { drawSignature(at) })
                        opts.add(t("pdf_sign_image") to {
                            pendingSigImage = { bmp ->
                                if (bmp != null) placeSignature(at, bmp.width.toFloat() / maxOf(1, bmp.height), emptyList(), bmp)
                                else toast(t("preview_unavailable"))
                            }
                            try {
                                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
                                }
                                @Suppress("DEPRECATION") startActivityForResult(intent, 7004)
                            } catch (e: Exception) { pendingSigImage = null; toast(t("preview_unavailable")) }
                        })
                        sheetMenu(t("pdf_sign"), opts.map { it.first }) { idx -> opts[idx].second() }
                    }
                    signaturePickerRef = { at -> signaturePicker(at) }
                    val opsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(6)) }
                    for ((labelKey, act) in listOf<Pair<String, () -> Unit>>(
                        "pdf_pages" to { pageManager() },
                        "pdf_merge" to { mergePicker() },
                        "pdf_split" to { splitPicker() })) {
                        val b = btn(t(labelKey), cardBg, ink) { act() }
                        b.textSize = 12.5f * fontScale(); b.maxLines = 1
                        b.minHeight = dp(48); b.minimumHeight = dp(48)
                        b.setPadding(dp(8), dp(4), dp(8), dp(4))
                        opsRow.addView(b, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; rightMargin = dp(6) })
                    }
                    box.addView(opsRow)

                    box.addView(pageView)
                    val counter = label("", 13f, muted, true).apply { gravity = Gravity.CENTER; maxLines = 1 }
                    val prev = btn("\u2039", cardBg, ink) {}; val next = btn("\u203a", cardBg, ink) {}
                    for (b in listOf(prev, next)) {
                        b.textSize = 16f; b.maxLines = 1
                        b.minHeight = dp(48); b.minimumHeight = dp(48)
                        b.setPadding(dp(4), dp(4), dp(4), dp(4))
                    }
                    val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(2)) }
                    nav.addView(prev, lp(dp(52)).apply { rightMargin = dp(6) })
                    nav.addView(counter, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; rightMargin = dp(6) })
                    nav.addView(next, lp(dp(52))); box.addView(nav)
                    // Annulla / Ripeti / Colore / Salva copia
                    val editRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, 0) }
                    fun restoreState(st: PdfEditState) {
                        anns.clear(); anns.addAll(st.anns)
                        pageOrder.clear(); pageOrder.addAll(st.order)
                        rotations.clear(); rotations.putAll(st.rotations)
                        mergeFiles.clear(); mergeFiles.addAll(st.merge)
                        pageIdx = st.pageIdx.coerceIn(0, pageOrder.size - 1)
                        dirty = true; clearPageCache(); showPageFn()
                    }
                    val undoBtn = btn("\u21a9", cardBg, ink) {
                        if (undoStack.isNotEmpty()) {
                            redoStack.add(snapshot())
                            restoreState(undoStack.removeAt(undoStack.size - 1))
                        }
                    }
                    val redoBtn = btn("\u21aa", cardBg, ink) {
                        if (redoStack.isNotEmpty()) {
                            undoStack.add(snapshot())
                            restoreState(redoStack.removeAt(redoStack.size - 1))
                        }
                    }
                    val colorBtn = btn("\u25cf", cardBg, palette[colorIdx]) {}
                    colorBtn.setOnClickListener {
                        haptic(colorBtn)
                        colorIdx = (colorIdx + 1) % palette.size
                        colorBtn.setTextColor(palette[colorIdx])
                    }
                    val saveBtn = btn(t("pdf_save_copy"), gold, onGold) { savePdfCopy(f, anns, pageOrder.toList(), rotations.toMap(), mergeFiles.toList(), renderer.pageCount) { dirty = false } }
                    lateinit var dlg: AlertDialog
                    fun requestClose() {
                        if (!dirty) dlg.dismiss()
                        else dialog().setMessage(t("pdf_discard"))
                            .setPositiveButton(t("close")) { _, _ -> dlg.dismiss() }
                            .setNegativeButton(t("cancel"), null).show()
                    }
                    val closeBtn = btn(t("close"), cardBg, ink) { requestClose() }
                    undoBtn.contentDescription = t("pdf_undo")
                    redoBtn.contentDescription = t("pdf_redo")
                    colorBtn.contentDescription = t("pdf_color")
                    for (b in listOf(undoBtn, redoBtn, colorBtn)) {
                        b.textSize = 16f; b.maxLines = 1
                        b.minHeight = dp(48); b.minimumHeight = dp(48)
                        b.setPadding(dp(4), dp(4), dp(4), dp(4))
                        editRow.addView(b, lp(dp(48)).apply { rightMargin = dp(6) })
                    }
                    for (b in listOf(saveBtn, closeBtn)) {
                        b.textSize = 12.5f * fontScale(); b.maxLines = 1
                        b.minHeight = dp(48); b.minimumHeight = dp(48)
                        b.setPadding(dp(8), dp(4), dp(8), dp(4))
                    }
                    editRow.addView(saveBtn, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1.2f; rightMargin = dp(6) })
                    editRow.addView(closeBtn, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 0.8f })
                    box.addView(editRow)
                    // Niente ScrollView attorno a tutto: la pagina si
                    // restringe/allarga con weight e le due righe inferiori
                    // restano sempre visibili dentro il dialogo.
                    dlg = dialog().setView(box).create()
                    dlg.setOnKeyListener { _, keyCode, ev ->
                        if (keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                            ev.action == android.view.KeyEvent.ACTION_UP) { requestClose(); true } else false
                    }
                    fun showPage() {
                        val my = ++token
                        scale = 1f; tx = 0f; ty = 0f
                        counter.text = t("pdf_page") + " " + (pageIdx + 1) + "/" + totalPages() + if (origPage() != pageIdx) " (\u00b7 " + (origPage() + 1) + ")" else ""
                        prev.alpha = if (pageIdx > 0) 1f else 0.35f
                        next.alpha = if (pageIdx < totalPages() - 1) 1f else 0.35f
                        val cachedPage = synchronized(pageCache) { pageCache[pageIdx] }
                        if (cachedPage != null) {
                            curBmp = cachedPage; pageView.invalidate(); preloadPages(pageIdx); return
                        }
                        thread {
                            val bmp = renderPage(pageIdx)
                            if (bmp != null) synchronized(pageCache) { pageCache[pageIdx] = bmp }
                            runOnUiThread {
                                if (my != token || !dlg.isShowing) return@runOnUiThread
                                if (bmp != null) { curBmp = bmp; pageView.invalidate(); preloadPages(pageIdx) }
                                else toast(t("preview_unavailable"))
                            }
                        }
                    }
                    showPageRef = { showPage() }; showPageFn = { showPage() }
                    prev.setOnClickListener { haptic(prev); if (pageIdx > 0) { pageIdx--; showPage() } }
                    next.setOnClickListener { haptic(next); if (pageIdx < totalPages() - 1) { pageIdx++; showPage() } }
                    dlg.setOnDismissListener {
                        synchronized(pageCache) { pageCache.clear() }
                        try { renderer.close() } catch (e: Exception) {}
                        try { fd.close() } catch (e: Exception) {}
                    }
                    // Dialogo quasi a schermo intero ma dentro le barre di
                    // sistema: larghezza/altezza dagli insets reali, cosi'
                    // pagina e righe inferiori non vengono mai tagliate.
                    // Impostata PRIMA di show(): dopo, la finestra si
                    // ridimensionava e ricentrava a vista.
                    val wi = window?.decorView?.rootWindowInsets
                    val insetTop = wi?.systemWindowInsetTop ?: 0
                    val insetBottom = wi?.systemWindowInsetBottom ?: sysInsetBottom
                    val availH = resources.displayMetrics.heightPixels - insetTop - insetBottom
                    dlg.window?.setLayout(
                        (resources.displayMetrics.widthPixels * 0.97f).toInt(),
                        (availH * 0.98f).toInt().coerceAtLeast(dp(420)))
                    dlg.show()
                    refreshTools(); showPage()
                }
            } catch (e: Exception) { runOnUiThread { toast(t("preview_unavailable") + ": " + (e.message ?: "")) } }
        }
    }
    // Salva copia annotata: nome e cartella a scelta, originale intatto
    // (se il nome coincide con l'originale, suffisso automatico).
    private fun savePdfCopy(f: File, anns: List<PdfAnn>, order: List<Int>,
        rotations: Map<Int, Int>, mergeFiles: List<File>, origCount: Int, onSaved: () -> Unit) {
        val hasOps = order != (0 until origCount).toList() || rotations.isNotEmpty() || mergeFiles.isNotEmpty()
        if (anns.isEmpty() && !hasOps) { toast(t("pdf_no_changes")); return }
        val base = f.name.removeSuffix(".pdf").removeSuffix(".PDF")
        val suffix = if (hasOps) "-modificato.pdf" else "-annotato.pdf"
        val input = styleInput(EditText(this).apply {
            setText(base + suffix); setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT
        })
        val folders = listOf(
            t("pdf_same_folder") to (f.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)),
            "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            t("documents") to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
        dialog().setTitle(t("pdf_save_name")).setView(input)
            .setPositiveButton(t("pdf_save_copy")) { _, _ ->
                var name = input.text.toString().trim().ifEmpty { base + suffix }
                if (!name.lowercase(Locale.ROOT).endsWith(".pdf")) name += ".pdf"
                sheetMenu(t("pdf_save_copy"), folders.map { it.first } + t("save_drive")) { idx ->
                    if (idx >= folders.size) {
                        thread {
                            val tmpDir = File(cacheDir, "drive").apply { mkdirs() }
                            val ok = PdfAnnotator.writeEditedCopy(this, f,
                                anns.map { toPdfAnn(it) }, order, rotations, mergeFiles, tmpDir, name)
                            runOnUiThread {
                                if (ok != null) saveToDrive(ok, name, true) { onSaved() }
                                else toast(t("pdf_save_fail"), true)
                            }
                        }
                        return@sheetMenu
                    }
                    val dir = folders[idx].second
                    thread {
                        val ok = PdfAnnotator.writeEditedCopy(this, f,
                            anns.map { toPdfAnn(it) },
                            order, rotations, mergeFiles, dir, name)
                        runOnUiThread {
                            if (ok != null) {
                                toast(t("pdf_saved") + ": " + ok.name, true)
                                onSaved(); invalidateCache(); refresh(true)
                            } else toast(t("pdf_save_fail"), true)
                        }
                    }
                }
            }.setNegativeButton(t("cancel"), null).show()
    }

    private fun viewText(f: File) {
        // Editor interno serio (segnalazione Stefano 25/12/2026):
        // tap su file testo = scrivibile con Salva/Chiudi; Nuovo file
        // apre qui subito. File oltre 512 KB: anteprima troncata in
        // sola lettura, mai salvare il troncato sopra l'originale.
        // Contenuto binario/non UTF-8: sola lettura onesta.
        thread {
            val cap = 512L * 1024
            val sizeAtOpen = try { f.length() } catch (e: Exception) { 0L }
            val mtimeAtOpen = try { f.lastModified() } catch (e: Exception) { 0L }
            var truncated = sizeAtOpen > cap
            var readOnlyReason: String? = if (truncated) t("text_too_large_ro") else null
            var text = ""
            var hasBom = false
            var crlf = false
            var originalDigest: ByteArray? = null
            try {
                val bytes = f.inputStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(65536)
                    var remaining = cap
                    while (remaining > 0) {
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                        if (n < 0) break
                        out.write(buf, 0, n); remaining -= n
                    }
                    out.toByteArray()
                }
                if (bytes.any { it == 0.toByte() }) {
                    readOnlyReason = t("text_binary_ro")
                    text = String(bytes, Charsets.UTF_8)
                } else {
                    val body = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
                        bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                        hasBom = true; bytes.copyOfRange(3, bytes.size)
                    } else bytes
                    try {
                        text = Charsets.UTF_8.newDecoder()
                            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                            .decode(java.nio.ByteBuffer.wrap(body)).toString()
                    } catch (e: Exception) {
                        // Ultimo carattere tagliato dal cap != file non
                        // UTF-8: se troncato resta anteprima sola lettura.
                        if (!truncated) readOnlyReason = t("text_binary_ro")
                        text = String(body, Charsets.UTF_8)
                    }
                }
                crlf = text.contains("\r\n")
                if (!truncated) originalDigest =
                    java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            } catch (e: Exception) {
                readOnlyReason = t("text_binary_ro"); text = ""
            }
            val editable = readOnlyReason == null
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val editor = EditText(this).apply {
                    inputType = InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NONE
                    gravity = Gravity.TOP or Gravity.START
                    hint = t("text_write_here")
                    setText(text)
                    isFocusable = true; isFocusableInTouchMode = true
                    isCursorVisible = editable
                    if (!editable) keyListener = null
                }
                styleInput(editor)
                editor.ellipsize = null; editor.isSingleLine = false
                editor.setHorizontallyScrolling(false)
                val editorH = minOf(dp(380),
                    (resources.displayMetrics.heightPixels * 0.55f).toInt())
                (editor.layoutParams as? LinearLayout.LayoutParams)?.height = editorH
                val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                readOnlyReason?.let { reason ->
                    box.addView(label(reason, 13f, muted).apply {
                        ellipsize = null; maxLines = 4
                        setPadding(dp(20), dp(10), dp(20), dp(2))
                    })
                }
                box.addView(editor)
                var dirty = false
                editor.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { dirty = true }
                    override fun afterTextChanged(s: android.text.Editable?) {}
                })
                val builder = dialog().setTitle(f.name).setView(box)
                    .setCancelable(false)
                if (editable) builder.setPositiveButton(t("text_save"), null)
                builder.setNegativeButton(t("close"), null)
                val dlg = builder.create()
                fun requestClose() {
                    if (!editable || !dirty) { dlg.dismiss(); return }
                    dialog().setTitle(t("text_unsaved_t"))
                        .setMessage(t("text_unsaved_msg"))
                        .setPositiveButton(t("text_discard")) { _, _ -> dlg.dismiss() }
                        .setNegativeButton(t("cancel"), null).show()
                }
                dlg.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                        event.action == android.view.KeyEvent.ACTION_UP) {
                        requestClose(); true
                    } else false
                }
                dlg.show()
                dlg.window?.setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                        android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                dlg.getButton(AlertDialog.BUTTON_NEGATIVE)
                    ?.setOnClickListener { haptic(it); requestClose() }
                if (editable) {
                    editor.requestFocus()
                    try { editor.setSelection(editor.text.length) } catch (e: Exception) {}
                    dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { btnView ->
                        haptic(btnView)
                        var outText = editor.text.toString()
                        if (crlf) outText = outText.replace("\r\n", "\n").replace("\n", "\r\n")
                        val payload = (if (hasBom) byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
                            else ByteArray(0)) + outText.toByteArray(Charsets.UTF_8)
                        btnView.isEnabled = false
                        thread {
                            // Logica in SafeFileOps.saveEditorText:
                            // scrive sul target del symlink (il link
                            // resta un link) preservando i permessi,
                            // mai rename sopra il percorso aperto.
                            val result = SafeFileOps.saveEditorText(
                                f, payload, sizeAtOpen, mtimeAtOpen, originalDigest)
                            runOnUiThread {
                                btnView.isEnabled = true
                                when (result) {
                                    SafeFileOps.EDITOR_SAVE_OK -> {
                                        dirty = false; invalidateCache()
                                        notifyMediaAdded(listOf(f.absolutePath))
                                        toast(t("text_saved")); dlg.dismiss()
                                    }
                                    SafeFileOps.EDITOR_SAVE_CHANGED ->
                                        toast(t("text_changed_on_disk"), true)
                                    SafeFileOps.EDITOR_SAVE_SYMLINK_TARGET_MISSING ->
                                        toast(t("text_symlink_broken"), true)
                                    else -> toast(t("text_save_fail"), true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    private fun isImageFile(f: File) = f.extension.lowercase(Locale.ROOT) in
        setOf("jpg","jpeg","png","webp","gif","bmp","heic")
    // Torna alla lista posizionata sulla riga del file corrente (es. dopo
    // swipe fino alla foto 120 nel visualizzatore, chiudi/indietro non deve
    // riportare alla 30 o in cima). Riprova qualche volta: Home/ricerca
    // ricaricano in modo asincrono e Pulizia e' paginata (cleanReveal
    // carica i blocchi fino alla riga).
    private fun scrollToFileRow(path: String, attempts: Int = 12) {
        if (attempts <= 0) return
        scrollView.postDelayed({
            cleanReveal?.invoke(path)
            val row: View? = rowViews[path]?.first
                ?: checks.firstOrNull { it.second.file.absolutePath == path }?.first?.parent as? View
            if (row == null || !row.isAttachedToWindow) {
                scrollToFileRow(path, attempts - 1); return@postDelayed
            }
            var y = 0; var v: View = row
            while (v !== content) {
                y += v.top
                v = v.parent as? View ?: break
            }
            scrollView.scrollTo(0, maxOf(0, y - dp(12)))
            pumpThumbs(true)
        }, 60)
    }
    // Barra di contesto da ripristinare quando la selezione si svuota:
    // nel Cestino Svuota deve restare sempre a portata di mano, mai perso
    // dopo seleziona/deseleziona o in fondo alla lista.
    private fun restoreContextBar() {
        overlay.removeAllViews(); hideFab()
        when {
            tab == "cestino" -> {
                val files = (trashDir().listFiles() ?: emptyArray())
                    .sortedByDescending { it.lastModified() }
                if (files.isNotEmpty()) trashBar(files.toList())
            }
            clipboard != null -> pasteBar()
            tab == "file" -> showFab()
        }
    }
    private fun viewImage(f: File, externalPreview: Boolean = false) {
        // Immagini della lista/cartella/categoria corrente; se il file non
        // e' nella lista mostrata (cestino, apertura esterna), le sorelle
        // nella stessa cartella.
        var images = if (externalPreview) listOf(f)
            else displayedFiles.filter { isImageFile(it) && it.exists() }
        if (!externalPreview && images.none { it.absolutePath == f.absolutePath }) {
            images = (f.parentFile?.listFiles() ?: emptyArray())
                .filter { it.isFile && isImageFile(it) }
                .sortedBy { it.name.lowercase(Locale.ROOT) }
        }
        if (images.none { it.absolutePath == f.absolutePath }) images = listOf(f)
        val start = images.indexOfFirst { it.absolutePath == f.absolutePath }.coerceAtLeast(0)
        showViewer(images.map { Found(it, "") }, start,
            externalPreview = externalPreview,
            onTrashed = { file -> selected.remove(file.absolutePath); invalidateCache() },
            onClose = { trashed, current ->
                if (trashed) refresh(true)
                if (current != null) scrollToFileRow(current.absolutePath)
            })
    }
    // Visualizzatore zoomabile con swipe avanti/indietro tra le immagini
    // della stessa lista e pulsante Sposta nel cestino: dopo il cestino
    // passa automaticamente alla successiva (o chiude se era l'ultima rimasta).
    private fun showViewer(itemsIn: List<Found>, startIn: Int,
        externalPreview: Boolean = false,
        onTrashed: (File) -> Unit, onClose: (Boolean, File?) -> Unit) {
        val items = itemsIn.toMutableList()
        if (items.isEmpty()) return
        var index = startIn.coerceIn(0, items.lastIndex)
        var trashedAny = false
        var loadToken = 0
        // Precaricamento leggero: solo precedente/successiva, campionate
        // secondo l'heap (768px telefoni deboli, 1024px gli altri), una
        // decode alla volta, cache max 3 bitmap liberata alla chiusura.
        val viewerMaxDim = if (Runtime.getRuntime().maxMemory() < 256L * 1024 * 1024) 768 else 1024
        val bmpCache = object : LinkedHashMap<String, android.graphics.Bitmap>(4, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, android.graphics.Bitmap>) = size > 3
        }
        val inFlight = mutableSetOf<String>()
        var cacheGen = 0
        val decodeLock = Any()
        fun preloadNeighbors(center: Int) {
            for (n in listOf(center + 1, center - 1)) {
                if (n !in items.indices) continue
                val file = items[n].file; val key = file.absolutePath; val gen = cacheGen
                if (synchronized(bmpCache) { bmpCache.containsKey(key) || !inFlight.add(key) }) continue
                thread {
                    val bmp = synchronized(decodeLock) { decodeCleanPreview(file, viewerMaxDim) }
                    synchronized(bmpCache) { inFlight.remove(key); if (bmp != null && gen == cacheGen) bmpCache[key] = bmp }
                }
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(8))
        }
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = rounded(accentSoft, 16)
            // Altezza dalla finestra reale meno le barre inferiori:
            // in landscape prima il dialogo veniva tagliato sotto.
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels - dp(272))
                    .coerceIn(dp(96), dp(420)))
        }
        box.addView(iv)
        // Altezze fisse in righe: nome/meta che passano da 1 a 2 righe
        // allo swipe non devono cambiare l'altezza del dialogo e
        // farlo ricentrare/spostare.
        val nameLbl = label("", 16f, ink, true).apply {
            setLines(2); ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(12), 0, 0)
        }
        box.addView(nameLbl)
        val metaLbl = label("", 13f, muted).apply {
            setLines(2); ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        box.addView(metaLbl)
        val hint = label(t("preview_swipe_hint"), 12f, muted).apply {
            setLines(1); ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, 0)
        }
        box.addView(hint)
        // Barra inferiore ordinata in due righe compatte: navigazione
        // con contatore centrale sempre interamente visibile, poi
        // Cestino e Chiudi affiancati dentro il layout (niente pulsante
        // dialogo staccato sotto, niente contatore schiacciato tra
        // cestino e freccia come nello screenshot segnalato).
        val counter = label("", 14f, ink, true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            setPadding(dp(8), 0, dp(8), 0)
        }
        val prevBtn = btn("‹", cardBg, ink) {}.apply {
            minHeight = dp(48); setPadding(0, 0, 0, 0)
        }
        val nextBtn = btn("›", cardBg, ink) {}.apply {
            minHeight = dp(48); setPadding(0, 0, 0, 0)
        }
        // Da Apri con/Condividi l'azione principale e' Chiudi: il cestino
        // resta disponibile ma secondario, per evitare tocchi sbagliati.
        // Dentro File/Pulizia resta invece l'azione oro principale.
        val trashBtn = btn(t("move_to_trash"),
            if (externalPreview) cardBg else gold,
            if (externalPreview) ink else onGold) {}.apply {
            minHeight = dp(48); maxLines = 1
        }
        val closeBtn = btn(t("close"),
            if (externalPreview) gold else cardBg,
            if (externalPreview) onGold else ink) {}.apply {
            minHeight = dp(48); maxLines = 1; minWidth = dp(92)
        }
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        navRow.addView(prevBtn, lp(dp(52), dp(48)))
        navRow.addView(counter, lp(0, dp(48)).apply { weight = 1f })
        navRow.addView(nextBtn, lp(dp(52), dp(48)))
        box.addView(navRow)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        if (externalPreview) {
            actions.addView(closeBtn, lp(0, dp(48)).apply {
                weight = 1.35f; rightMargin = dp(8)
            })
            actions.addView(trashBtn, lp(0, dp(48)).apply { weight = 1f })
        } else {
            actions.addView(trashBtn, lp(0, dp(48)).apply {
                weight = 1f; rightMargin = dp(8)
            })
            actions.addView(closeBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        }
        box.addView(actions)
        val dlg = dialog().setView(box).create()
        var viewerClosed = false
        closeBtn.setOnClickListener { haptic(closeBtn); dlg.dismiss() }
        dlg.setOnDismissListener { viewerClosed = true; cacheGen++; synchronized(bmpCache) { bmpCache.clear() }; onClose(trashedAny, items.getOrNull(index)?.file) }
        fun showCurrent() {
            val item = items[index]; val f = item.file
            val token = ++loadToken
            nameLbl.text = f.name
            metaLbl.text = fmt(f.length()) +
                (if (item.reason.isNotEmpty()) " • ${item.reason}" else "") +
                "\n" + (f.parent ?: "")
            counter.text = "${index + 1} / ${items.size}"
            prevBtn.alpha = if (index > 0) 1f else 0.35f
            nextBtn.alpha = if (index < items.lastIndex) 1f else 0.35f
            hint.text = t("preview_swipe_hint")
            val cached = synchronized(bmpCache) { bmpCache[f.absolutePath] }
            if (cached != null) {
                // Gia' precaricata: nessuna schermata vuota allo swipe.
                iv.clearColorFilter(); iv.setPadding(0, 0, 0, 0)
                iv.setImageBitmap(cached)
                enablePinchZoom(iv, cached) { dir ->
                    val n = index + dir
                    if (n in items.indices) { haptic(iv); index = n; showCurrent() }
                }
                preloadNeighbors(index)
                return
            }
            // Non in cache: l'immagine precedente resta visibile finche'
            // la nuova non e' pronta; segnaposto solo alla prima apertura.
            if (iv.drawable == null) {
                iv.setImageResource(iconFor(f)); iv.setColorFilter(folderTint(f))
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                iv.setPadding(dp(28), dp(28), dp(28), dp(28))
            }
            val shownPath = f.absolutePath; val shownGen = cacheGen
            thread {
                val bmp = synchronized(decodeLock) { decodeCleanPreview(f, viewerMaxDim) }
                if (bmp != null && shownGen == cacheGen) synchronized(bmpCache) { bmpCache[shownPath] = bmp }
                runOnUiThread {
                    if (token != loadToken || viewerClosed) return@runOnUiThread
                    if (bmp != null) {
                        iv.clearColorFilter(); iv.setPadding(0, 0, 0, 0)
                        iv.setImageBitmap(bmp)
                        enablePinchZoom(iv, bmp) { dir ->
                            val n = index + dir
                            if (n in items.indices) { haptic(iv); index = n; showCurrent() }
                        }
                        preloadNeighbors(index)
                    } else hint.text = t("preview_unavailable")
                }
            }
        }
        prevBtn.setOnClickListener { if (index > 0) { haptic(prevBtn); index--; showCurrent() } }
        nextBtn.setOnClickListener { if (index < items.lastIndex) { haptic(nextBtn); index++; showCurrent() } }
        var trashBusy = false
        fun doTrashCurrent() {
            if (trashBusy || items.isEmpty()) return
            val item = items[index]
            val f = item.file
            trashBusy = true
            trashBtn.isEnabled = false; prevBtn.isEnabled = false; nextBtn.isEnabled = false
            beginOperation()
            thread {
                val stale = item.scanSize >= 0 && !revalidateCleanItem(item)
                val ok = try { !stale && moveToTrash(f) } finally { endOperation() }
                runOnUiThread {
                    trashBusy = false
                    trashBtn.isEnabled = true; prevBtn.isEnabled = true; nextBtn.isEnabled = true
                    if (!dlg.isShowing) return@runOnUiThread
                    if (stale) toast(t("clean_stale_skipped"), true)
                    else if (ok) {
                        trashedAny = true
                        onTrashed(f)
                        val removedAt = items.indexOfFirst { it.file.absolutePath == f.absolutePath }
                        if (removedAt >= 0) items.removeAt(removedAt)
                        cacheGen++; synchronized(bmpCache) { bmpCache.clear(); inFlight.clear() }
                        toast(t("done"))
                        if (items.isEmpty()) dlg.dismiss()
                        else {
                            if (removedAt in 0 until index) index--
                            if (index > items.lastIndex) index = items.lastIndex
                            if (index < 0) index = 0
                            showCurrent()
                        }
                    } else toast(t("share_fail"))
                }
            }
        }
        trashBtn.setOnClickListener {
            if (trashBusy) return@setOnClickListener
            haptic(trashBtn)
            if (externalPreview) {
                dialog().setTitle(t("move_trash_q"))
                    .setMessage(items[index].file.name + "\n" + t("restore_note"))
                    .setPositiveButton(t("move")) { _, _ -> doTrashCurrent() }
                    .setNegativeButton(t("cancel"), null).show()
            } else doTrashCurrent()
        }
        // Popola testi/contatore/segnaposto PRIMA di show(): prima il
        // dialogo appariva vuoto e poi cresceva/ricentrava quando
        // showCurrent() riempiva le etichette.
        showCurrent()
        dlg.show()
    }
    private fun renameFile(f: File) {
        val input = EditText(this).apply {
            setText(f.name); setSelection(f.nameWithoutExtension.length)
        }
        styleInput(input)
        dialog().setTitle(t("rename")).setView(input)
            .setPositiveButton(t("rename")) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && name != f.name) {
                    val dest = File(f.parentFile, name)
                    when {
                        // "a/b" non e' un nome: prima spostava in una
                        // sottocartella o falliva senza spiegare.
                        !SafeFileOps.isValidEntryName(name) ->
                            toast(t("invalid_name"), true)
                        SafeFileOps.existsNoFollow(dest) -> toast(t("exists_name"))
                        !hasAccess() -> { toast(t("perm_needed")); requestAccess() }
                        f.renameTo(dest) && dest.exists() -> {
                            notifyMediaRemoved(listOf(f.absolutePath))
                            notifyMediaAdded(listOf(dest.absolutePath))
                            // Via riferimenti al vecchio percorso
                            // (selezione/appunti/segnalibri), gli altri restano.
                            val wasSelected = f.absolutePath in selected
                            purgeReferences(listOf(f.absolutePath))
                            if (wasSelected) selected.add(dest.absolutePath)
                            toast(t("renamed")); refresh(true)
                        }
                        else -> toast(t("rename_fail") + ": " + f.absolutePath)
                    }
                }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun details(f: File) {
        dialog().setTitle(f.name)
            .setMessage("${t("path")}: ${f.absolutePath}\n${t("size")}: ${if (f.isDirectory) t("folder_word") else fmt(f.length())}\n${t("modified")}: ${SimpleDateFormat("d MMM yyyy HH:mm", appLocale()).format(Date(f.lastModified()))}")
            .setPositiveButton("OK", null).show()
    }
    private fun createFolder() {
        if (!inRealFolder()) return
        val input = EditText(this).apply {
            hint = t("folder_name")
        }
        styleInput(input)
        dialog().setTitle(t("new_folder")).setView(input)
            .setPositiveButton(t("create")) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    val newDir = File(currentDir, name)
                    // "a/b" non e' un nome: prima mkdirs creava
                    // cartelle annidate in silenzio.
                    if (!SafeFileOps.isValidEntryName(name)) {
                        toast(t("invalid_name"), true)
                    } else if (newDir.isDirectory || newDir.mkdir()) {
                        invalidateCache(); toast(t("folder_created"))
                        currentDir = newDir; categoryFilter = null; searchActive = false
                        selected.clear(); savedScrollY = 0; tab = "file"; buildBottomNav(); showFiles()
                    } else toast(t("create_fail"))
                }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun sheetMenu(title: String, items: List<String>, rowMaxLines: Int = 2,
        rowHeightDp: Int = 60, onPick: (Int) -> Unit) {
        // Titolo fisso fuori dallo scroll e lista con altezza massima:
        // con molte voci il dialogo non esce piu' dallo schermo e il
        // titolo non scorre via.
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        outer.addView(label(title, 17f, ink, true).apply {
            maxLines = 2; setPadding(dp(12), dp(8), dp(12), dp(12))
        })
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dlg: android.app.AlertDialog
        items.forEachIndexed { idx, text ->
            val rowItem = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14)); minimumHeight = dp(52)
                background = rounded(cardBg, 14)
                pressFeedback(this)
                setOnClickListener { haptic(this); dlg.dismiss(); onPick(idx) }
            }
            rowItem.addView(label(text, 16f, ink).apply { this.maxLines = rowMaxLines },
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
            sheet.addView(rowItem, lp().apply { bottomMargin = dp(6) })
        }
        val scrollH = minOf(items.size * dp(rowHeightDp) + dp(6),
            (resources.displayMetrics.heightPixels * 0.68f).toInt())
        outer.addView(ScrollView(this).apply { addView(sheet) },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, scrollH))
        dlg = dialog().setView(outer).create()
        dlg.show()
    }
    // Campo di testo unico stile Krylo Manager: scheda arrotondata Monet come la
    // ricerca in Home, niente sottolineatura di sistema nei dialoghi.
    private fun styleInput(e: EditText) = e.apply {
        setTextColor(ink); setHintTextColor(muted); textSize = 15f * fontScale()
        // Una riga per nomi/percorsi/package: niente campo che cresce
        // e sposta i pulsanti del dialogo; note PDF restano multiriga.
        if ((inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0) isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        background = rounded(cardBg, 14)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        val m = dp(16)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(m, dp(8), m, dp(4)) }
    }
    // Ogni dialogo dell'app: scheda arrotondata sul fondo Monet e pulsanti
    // a pillola (primario accent, secondari scheda), mai stile di sistema.
    private inner class KryloDialogBuilder :
        AlertDialog.Builder(this@MainActivity,
            if (dark) R.style.Theme_DialogDark else R.style.Theme_DialogLight) {
        override fun create(): AlertDialog {
            val d = super.create()
            d.window?.setWindowAnimations(if (animationsOn()) R.style.KryloDialogAnimation else 0)
            // Costruisci contenuto e pulsanti PRIMA di show() e applica
            // stile/dimensione in modo sincrono: con un post dopo la
            // prima apertura la finestra nasceva con dimensione di
            // sistema e poi si ridimensionava/ricentrava a vista
            // (frame adjustment segnalato su immagine e pressione lunga).
            // Un dialogo con proprio OnShow (pad firma) non perde nulla:
            // lo stile e' gia' applicato qui, non in un listener.
            d.create()
            run {
                d.window?.setBackgroundDrawable(rounded(cream, 20))
                d.window?.setGravity(Gravity.CENTER)
                // Larghezza sicura per ogni dialogo (conferme incluse):
                // mai a filo schermo, dove pulsanti e angoli arrotondati
                // risultavano tagliati a destra. Il visualizzatore PDF
                // imposta poi esplicitamente la sua dimensione ampia,
                // sempre prima di show().
                val safeW = minOf((resources.displayMetrics.widthPixels * 0.90f).toInt(), dp(560))
                d.window?.setLayout(safeW, ViewGroup.LayoutParams.WRAP_CONTENT)
                // Pannello pulsanti con respiro reale dai bordi della scheda.
                val anyButton = d.getButton(AlertDialog.BUTTON_POSITIVE)
                    ?: d.getButton(AlertDialog.BUTTON_NEGATIVE)
                    ?: d.getButton(AlertDialog.BUTTON_NEUTRAL)
                (anyButton?.parent as? ViewGroup)?.let { panel ->
                    panel.clipToPadding = false
                    panel.clipChildren = false
                    panel.setPadding(dp(16), dp(4), dp(16), dp(12))
                }
                for (which in intArrayOf(AlertDialog.BUTTON_POSITIVE,
                        AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) {
                    val b = d.getButton(which) ?: continue
                    if (b.text.isNullOrEmpty()) { b.visibility = View.GONE; continue }
                    val primary = which == AlertDialog.BUTTON_POSITIVE
                    b.isAllCaps = false; b.textSize = 14f * fontScale()
                    b.maxLines = 2; b.ellipsize = android.text.TextUtils.TruncateAt.END
                    b.minWidth = 0; b.minimumWidth = 0
                    b.setTextColor(if (primary) onGold else ink)
                    b.background = rounded(if (primary) gold else cardBg, 12)
                    b.minHeight = dp(48); b.minimumHeight = dp(48)
                    b.setPadding(dp(12), dp(8), dp(12), dp(8))
                    b.setOnTouchListener { v, ev ->
                        when (ev.actionMasked) {
                            android.view.MotionEvent.ACTION_DOWN -> {
                                haptic(v)
                                if (animationsOn()) { v.animate().cancel()
                                    v.animate().scaleX(0.985f).scaleY(0.985f).setDuration(120).start() }
                            }
                            android.view.MotionEvent.ACTION_UP,
                            android.view.MotionEvent.ACTION_CANCEL -> {
                                v.animate().cancel()
                                if (animationsOn()) v.animate().scaleX(1f).scaleY(1f).setDuration(200)
                                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
                                else { v.scaleX = 1f; v.scaleY = 1f }
                            }
                        }
                        false
                    }
                    (b.layoutParams as? LinearLayout.LayoutParams)?.let {
                        it.setMargins(dp(8), dp(4), 0, dp(4)); b.layoutParams = it
                    }
                }
            }
            return d
        }
    }
    private fun dialog(): AlertDialog.Builder = KryloDialogBuilder()
    private fun toast(msg: String, long: Boolean = false) = Toast.makeText(this, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()



    private fun isExtractable(f: File): Boolean {
        if (!f.isFile) return false
        val n = f.name.lowercase(Locale.ROOT)
        return n.endsWith(".zip") || n.endsWith(".tar.gz") || n.endsWith(".tgz") ||
            n.endsWith(".tar") || n.endsWith(".gz")
    }
    private fun archiveBaseName(f: File): String {
        val n = f.name
        val lower = n.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".tar.gz") -> n.dropLast(7)
            lower.endsWith(".tgz") -> n.dropLast(4)
            else -> f.nameWithoutExtension
        }
    }
    private fun isInsideDir(dir: File, out: File): Boolean {
        val d = dir.canonicalPath; val o = out.canonicalPath
        return o == d || o.startsWith(d + "/")
    }

    private fun setAsWallpaper(f: File) {
        sheetMenu(t("set_wallpaper"), listOf(t("wall_home"), t("wall_lock"), t("wall_both"), t("wall_system"))) { w ->
            if (w == 3) {
                try {
                    val uri = FileShareProvider.uriFor("$packageName.fileprovider", f)
                    val i = android.app.WallpaperManager.getInstance(this).getCropAndSetWallpaperIntent(uri)
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(i)
                } catch (e: Exception) { toast(t("wall_fail")) }
                return@sheetMenu
            }
            val flag = when (w) {
                0 -> android.app.WallpaperManager.FLAG_SYSTEM
                1 -> android.app.WallpaperManager.FLAG_LOCK
                else -> android.app.WallpaperManager.FLAG_SYSTEM or android.app.WallpaperManager.FLAG_LOCK
            }
            thread {
                val ok = try {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath, bounds)
                    var sample = 1
                    val maxDim = 2048
                    while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) sample *= 2
                    val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: throw Exception("decode")
                    val wm = android.app.WallpaperManager.getInstance(this)
                    if (Build.VERSION.SDK_INT >= 24) wm.setBitmap(bmp, null, true, flag) else wm.setBitmap(bmp)
                    true
                } catch (e: Exception) { false }
                runOnUiThread { toast(if (ok) t("wall_done") else t("wall_fail")) }
            }
        }
    }
    private fun setAsAudio(f: File) {
        val types = listOf(
            android.media.RingtoneManager.TYPE_RINGTONE to t("set_ringtone"),
            android.media.RingtoneManager.TYPE_NOTIFICATION to t("set_notification"),
            android.media.RingtoneManager.TYPE_ALARM to t("set_alarm"))
        sheetMenu(t("set_as"), types.map { it.second }) { w ->
            val (type, label) = types[w]
            if (Build.VERSION.SDK_INT >= 23 && !Settings.System.canWrite(this)) {
                pendingRingtone = Triple(f, type, label)
                dialog().setTitle(label).setMessage(t("write_settings_needed"))
                    .setPositiveButton(t("write_settings_open")) { _, _ ->
                        try {
                            pendingRingtoneAwaiting = true
                            prefs.edit().putBoolean("pending_ring_awaiting", true)
                                .putString("pending_ring_path", f.absolutePath)
                                .putInt("pending_ring_type", type)
                                .putString("pending_ring_label", label).apply()
                            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                        } catch (e: Exception) {
                            try { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)) }
                            catch (e2: Exception) {
                                pendingRingtone = null; pendingRingtoneAwaiting = false
                                prefs.edit().remove("pending_ring_awaiting").apply()
                                toast(t("ring_fail") + ": " + (e2.message ?: e2.javaClass.simpleName))
                            }
                        }
                    }
                    .setNegativeButton(t("cancel")) { _, _ -> pendingRingtone = null }
                    .show()
            } else applyRingtone(f, type, label)
        }
    }
    private fun audioMime(f: File): String = when (f.extension.lowercase(Locale.ROOT)) {
        "mp3" -> "audio/mpeg"; "m4a", "aac" -> "audio/mp4"; "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"; "flac" -> "audio/flac"; "wav" -> "audio/x-wav"
        "mid", "midi" -> "audio/midi"; "amr" -> "audio/amr"; "3gp" -> "audio/3gpp"
        else -> mimeOf(f).takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
    }
    private fun applyRingtone(f: File, type: Int, label: String) {
        // BUG CRITICO segnalato: suoneria impostata e poi sparita/cancellata.
        // Cause nel vecchio codice:
        // 1) Copia via MediaStore insert con stesso DISPLAY_NAME in
        //    Ringtones/Krylo Manager: re-impostando lo stesso file (o un file gia'
        //    in Ringtones) l'insert/openOutputStream("w") poteva troncare
        //    il file sorgente stesso prima della lettura -> originale
        //    azzerato/cancellato e suoneria vuota rimossa dal sistema.
        // 2) File creato via MediaStore = "di proprieta'" di Krylo Manager:
        //    disinstallando/reinstallando Krylo Manager Android puo' cancellare i
        //    media creati dall'app, e la suoneria sparisce con lei.
        // Ora: snapshot in cache prima di tutto (mai leggere la sorgente
        // mentre si scrive la destinazione), scrittura diretta nella
        // cartella pubblica Ringtones/Notifications/Alarms/Krylo Manager con nome
        // unico (abbiamo accesso a tutti i file), fsync, verifica byte
        // per byte di lunghezza, scansione MediaScanner (file non di
        // proprieta' di Krylo Manager: sopravvive a disinstallazione), fallback
        // MediaStore con nome unico, verifica finale leggendo l'URI e
        // rileggendo il valore di sistema. L'originale non viene mai
        // toccato ne' cancellato.
        thread {
            var error: String? = null
            var snapshot: File? = null
            try {
                if (!f.isFile || f.length() == 0L) throw Exception("file non valido")
                if (Build.VERSION.SDK_INT >= 23 && !Settings.System.canWrite(this))
                    throw Exception(t("write_settings_denied"))
                val srcLen = f.length()
                // Snapshot: da qui in poi la sorgente non serve piu'.
                snapshot = File(cacheDir, "ringtone-snapshot." + f.extension)
                f.inputStream().use { i ->
                    java.io.FileOutputStream(snapshot).use { o -> i.copyTo(o); o.fd.sync() }
                }
                if (snapshot.length() != srcLen) throw Exception("snapshot incompleto")
                val dirName = when (type) {
                    android.media.RingtoneManager.TYPE_NOTIFICATION -> Environment.DIRECTORY_NOTIFICATIONS
                    android.media.RingtoneManager.TYPE_ALARM -> Environment.DIRECTORY_ALARMS
                    else -> Environment.DIRECTORY_RINGTONES
                }
                val isRing = type == android.media.RingtoneManager.TYPE_RINGTONE
                val isNotif = type == android.media.RingtoneManager.TYPE_NOTIFICATION
                val isAlarm = type == android.media.RingtoneManager.TYPE_ALARM
                // Nome unico: mai sovrascrivere un file esistente.
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                val uniqueName = f.nameWithoutExtension + "-" + stamp +
                    if (f.extension.isNotEmpty()) "." + f.extension else ""
                var uri: Uri? = null
                // Via principale: file vero in cartella pubblica.
                try {
                    @Suppress("DEPRECATION")
                    val destDir = File(Environment.getExternalStoragePublicDirectory(dirName), "Krylo Manager")
                    if (!destDir.exists()) destDir.mkdirs()
                    var dest = File(destDir, uniqueName)
                    var k = 1
                    while (dest.exists()) {
                        dest = File(destDir, f.nameWithoutExtension + "-" + stamp +
                            " (" + k + ")." + f.extension); k++
                    }
                    snapshot.inputStream().use { i ->
                        java.io.FileOutputStream(dest).use { o -> i.copyTo(o); o.fd.sync() }
                    }
                    if (dest.length() != srcLen) {
                        try { dest.delete() } catch (_: Exception) {}
                        throw Exception("copia incompleta")
                    }
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var scanned: Uri? = null
                    android.media.MediaScannerConnection.scanFile(
                        this, arrayOf(dest.absolutePath), arrayOf(audioMime(f))) { _, u ->
                        scanned = u; latch.countDown()
                    }
                    latch.await(15, java.util.concurrent.TimeUnit.SECONDS)
                    uri = scanned
                    // Flag ringtone sulla riga scansionata (best effort)
                    uri?.let { u ->
                        try {
                            contentResolver.update(u, android.content.ContentValues().apply {
                                put(android.provider.MediaStore.Audio.Media.IS_RINGTONE, if (isRing) 1 else 0)
                                put(android.provider.MediaStore.Audio.Media.IS_NOTIFICATION, if (isNotif) 1 else 0)
                                put(android.provider.MediaStore.Audio.Media.IS_ALARM, if (isAlarm) 1 else 0)
                                put(android.provider.MediaStore.Audio.Media.IS_MUSIC, 0)
                            }, null, null)
                        } catch (_: Exception) {}
                    }
                } catch (e: Exception) {
                    android.util.Log.e("Krylo Manager", "ringtone direct copy", e)
                    uri = null
                }
                // Fallback MediaStore (nome unico, snapshot come sorgente)
                if (uri == null && Build.VERSION.SDK_INT >= 29) {
                    val collection = android.provider.MediaStore.Audio.Media
                        .getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
                        put(android.provider.MediaStore.MediaColumns.TITLE, f.nameWithoutExtension)
                        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, audioMime(f))
                        put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "$dirName/Krylo Manager")
                        put(android.provider.MediaStore.Audio.Media.ARTIST, "Krylo Manager")
                        put(android.provider.MediaStore.Audio.Media.IS_RINGTONE, if (isRing) 1 else 0)
                        put(android.provider.MediaStore.Audio.Media.IS_NOTIFICATION, if (isNotif) 1 else 0)
                        put(android.provider.MediaStore.Audio.Media.IS_ALARM, if (isAlarm) 1 else 0)
                        put(android.provider.MediaStore.Audio.Media.IS_MUSIC, 0)
                        put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val inserted = contentResolver.insert(collection, values)
                        ?: throw Exception("MediaStore insert null")
                    try {
                        val out = contentResolver.openOutputStream(inserted, "w")
                            ?: throw Exception("openOutputStream null")
                        snapshot.inputStream().use { input -> out.use { input.copyTo(it) } }
                        val done = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        if (contentResolver.update(inserted, done, null, null) < 1)
                            throw Exception("MediaStore update IS_PENDING")
                    } catch (e: Exception) {
                        try { contentResolver.delete(inserted, null, null) } catch (_: Exception) {}
                        throw e
                    }
                    uri = inserted
                }
                val finalUri = uri ?: throw Exception("nessun URI suoneria")
                // Verifica persistenza: l'URI deve restituire tutti i byte.
                val readBack = contentResolver.openInputStream(finalUri)?.use { input ->
                    val buf = ByteArray(8192); var total = 0L
                    while (true) { val r = input.read(buf); if (r < 0) break; total += r }
                    total
                } ?: -1L
                if (readBack != srcLen)
                    throw Exception("verifica copia: $readBack/$srcLen byte")
                android.media.RingtoneManager.setActualDefaultRingtoneUri(this, type, finalUri)
                val actual = android.media.RingtoneManager.getActualDefaultRingtoneUri(this, type)
                if (actual == null || actual.toString() != finalUri.toString())
                    throw Exception("sistema: " + (actual?.toString() ?: "null"))
                // Originale intatto: controllo esplicito, mai cancellato.
                if (!f.exists() || f.length() != srcLen)
                    throw Exception("originale alterato")
            } catch (e: Exception) {
                android.util.Log.e("Krylo Manager", "applyRingtone", e)
                error = e.message ?: e.javaClass.simpleName
            } finally {
                try { snapshot?.delete() } catch (_: Exception) {}
            }
            runOnUiThread {
                toast(if (error == null) t("ring_done") + ": " + label + " (" + f.name + ")"
                      else t("ring_fail") + ": " + error)
            }
        }
    }
    // Menu contestuale unico per ⋮ e pressione lunga, con logica per contesto:
    // - "file" (File/Home/categorie/ricerca): azione principale del tipo in
    //   testa, funzioni del tipo, Condividi/Drive, gestione (Seleziona/Copia/
    //   Sposta/Rinomina/Comprimi), Vai alla cartella fuori dalla cartella
    //   corrente, Dettagli, distruttive in fondo (Cestino, Elimina per sempre).
    //   Niente doppioni: Taglia=Sposta (una sola voce), Visualizza ZIP una
    //   volta sola, clone solo sugli APK.
    // - "clean" (Pulizia): solo Dettagli/Condividi/Sposta nel cestino.
    // - "trash" (Cestino): solo Ripristina/Dettagli/Elimina per sempre.
    private fun showFileMenu(f: File, menuContext: String = "file") {
        val ext = f.extension.lowercase(Locale.ROOT)
        val isZip = f.isFile && ext == "zip"
        val isApk = f.isFile && ext == "apk"
        val isSplit = f.isFile && ext in setOf("apks", "xapk", "apkm")
        val isArchive = f.isFile && ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz", "xz")
        val items = mutableListOf<Pair<String, () -> Unit>>()
        fun deleteForever() {
            dialog().setTitle(t("delete_forever_q"))
                .setMessage(f.name)
                .setPositiveButton(t("delete")) { _, _ ->
                    beginOperation()
                    thread {
                        val gone = deleteForeverReal(f)
                        val ok = gone
                        endOperation()
                        runOnUiThread {
                            if (gone) purgeReferences(listOf(f.absolutePath))
                            else selected.remove(f.absolutePath)
                            toast(if (ok && gone) t("done")
                                  else if (!hasAccess()) t("perm_needed")
                                  else t("share_fail") + ": " + f.name)
                            if (!hasAccess()) requestAccess()
                            refresh(true)
                        }
                    }
                }.setNegativeButton(t("cancel"), null).show()
        }
        when (menuContext) {
            "clean" -> {
                items.add(t("open") to { openFile(f) })
                f.parentFile?.let { parent ->
                    items.add(t("go_to_folder") to { navigateTo(parent) })
                }
                items.add(t("details") to { details(f) })
                items.add(t("share") to { shareFiles(listOf(f)) })
                items.add(t("move_to_trash") to {
                    val item = cleanItemByPath(f.absolutePath)
                    fun doTrash() {
                        beginOperation()
                        thread {
                            // P0: niente cestino Pulizia senza riverifica.
                            val stale = item == null || !revalidateCleanItem(item)
                            val ok = !stale && moveToTrash(f)
                            endOperation()
                            runOnUiThread {
                                overlay.removeAllViews(); hideFab(); checks.clear()
                                if (ok) purgeReferences(listOf(f.absolutePath))
                                else cleanSelectedPaths.remove(f.absolutePath)
                                toast(when {
                                    ok -> t("done")
                                    stale -> t("clean_stale_skipped")
                                    else -> t("share_fail")
                                }, stale)
                                startScan()
                            }
                        }
                    }
                    if (item == null || item.keeper || !item.flagged) {
                        dialog().setTitle(t("move_trash_q"))
                            .setMessage(f.name + "\n\n" + t("clean_keeper_warn"))
                            .setPositiveButton(t("move")) { _, _ -> doTrash() }
                            .setNegativeButton(t("cancel"), null).show()
                    } else doTrash()
                })
            }
            "trash" -> {
                items.add(t("restore_item") to { restoreFromTrash(f) })
                items.add(t("details") to { details(f) })
                items.add(t("delete_forever") to { deleteForever() })
            }
            else -> {
                // 1) Azione principale del tipo
                val primaryLabel = when {
                    f.isDirectory -> t("open_folder")
                    isApk || isSplit -> t("install")
                    isZip -> t("view_contents")
                    isArchive && isExtractable(f) -> t("extract_menu")
                    isArchive -> t("open_external")
                    ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp") ||
                        ext in videoExts -> t("view")
                    else -> t("open")
                }
                items.add(primaryLabel to {
                    when {
                        f.isDirectory -> navigateTo(f)
                        isApk -> installApkDirect(f)
                        isSplit -> installApks(f)
                        isZip -> viewZip(f)
                        isArchive && isExtractable(f) -> extractZip(f)
                        isArchive -> openArchiveExternal(f)
                        else -> openFile(f)
                    }
                })
                // 2) Funzioni specifiche del tipo
                if (isApk) {
                    items.add(t("install_with") to {
                        val uri = FileShareProvider.uriFor("$packageName.fileprovider", f)
                        val view = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri,
                                "application/vnd.android.package-archive")
                            grantClip(this, listOf(uri), f.name)
                        }
                        val chooser = Intent.createChooser(view, t("install_with"))
                        grantClip(chooser, listOf(uri), f.name)
                        try { startActivity(chooser) }
                        catch (e: Exception) { toast(t("no_app_open")) }
                    })
                    items.add(t("clone_full") + "\u2026" to { cloneFullDialog(f) })
                    items.add(t("clone_copy") to { cloneApk(f) })
                }
                if (isZip) {
                    items.add(t("extract_menu") to { extractZip(f) })
                    items.add(t("verify_zip") to { verifyZip(f) })
                }
                if (isArchive) items.add(t("open_external") to { openArchiveExternal(f) })
                if (f.isFile && !isApk && !isSplit && !isArchive)
                    items.add(t("open_with") to { openExternal(f) })
                if (f.isFile && ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic"))
                    items.add(t("set_wallpaper") + "\u2026" to { setAsWallpaper(f) })
                if (f.isFile && ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp"))
                    items.add(t("qr_read_image") to { decodeQrFile(f) })
                if (f.isFile && ext in setOf("mp3", "m4a", "flac", "ogg", "wav", "aac", "opus", "mid", "midi"))
                    items.add(t("set_as") + "\u2026" to { setAsAudio(f) })
                if (f.isDirectory)
                    items.add((if (f.absolutePath in bookmarks()) t("remove_bookmark")
                               else t("add_bookmark")) to {
                        toggleBookmark(f)
                        if (tab == "file") { preserveScroll(); showFiles() }
                    })
                // 3) Condivisione
                if (f.isFile) {
                    items.add(t("share") to { shareFiles(listOf(f)) })
                    items.add(t("save_drive") + "\u2026" to { saveToDrive(f) })
                }
                // 4) Gestione file
                items.add((if (f.absolutePath in selected) t("deselect_item")
                           else t("select_item")) to { toggleSelect(f, withHaptic = true) })
                items.add(t("copy") to {
                    clipboard = listOf(f) to false; selected.clear()
                    tab = "file"; categoryFilter = null; searchActive = false
                    buildBottomNav(); showFiles(); toast(t("copied_msg"))
                })
                items.add(t("move_to") to {
                    clipboard = listOf(f) to true; selected.clear()
                    tab = "file"; categoryFilter = null; searchActive = false
                    buildBottomNav(); showFiles(); toast(t("cut_msg"))
                })
                items.add(t("rename") to { renameFile(f) })
                items.add(t("compress") + "\u2026" to { compressWithName(listOf(f)) })
                // 5) Contesto: fuori dalla cartella corrente (Home, categorie, ricerca)
                val parent = f.parentFile
                if (parent != null && parent.isDirectory &&
                    parent.absolutePath != currentDir.absolutePath)
                    items.add(t("go_to_folder") to { navigateTo(parent) })
                if (kryloPlugins().isNotEmpty())
                    items.add(t("plugin_for_file") + "\u2026" to { showPlugins(f) })
                items.add(t("details") to { details(f) })
                // 6) Distruttive in fondo, mai in mezzo
                if (f.isFile) items.add(t("move_to_trash") to {
                    beginOperation()
                    thread {
                        val ok = try { moveToTrash(f) } finally { endOperation() }
                        runOnUiThread {
                            if (ok) purgeReferences(listOf(f.absolutePath))
                            else selected.remove(f.absolutePath)
                            toast(if (ok) t("done") else t("share_fail")); refresh(true)
                        }
                    }
                })
                items.add(t("delete_forever") to { deleteForever() })
            }
        }
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(12)) }
        val headIcon = ImageView(this).apply {
            setImageResource(iconFor(f)); setColorFilter(folderTint(f))
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(14) }
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        head.addView(headIcon); loadThumb(f, headIcon)
        val headTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headTexts.addView(label(f.name, 16f, ink, true).apply { maxLines = 2 })
        headTexts.addView(label(
            if (f.isDirectory) t("folder_word") else fmt(f.length()), 13f, muted))
        if (menuContext == "file" && f.parent != null)
            headTexts.addView(label(f.parent ?: "", 12f, muted).apply { maxLines = 1 })
        head.addView(headTexts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        sheet.addView(head)
        lateinit var dlg: android.app.AlertDialog
        for ((labelText, action) in items) {
            val rowItem = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14)); minimumHeight = dp(52)
                background = rounded(cardBg, 14)
                pressFeedback(this)
                setOnClickListener { haptic(this); dlg.dismiss(); action() }
            }
            rowItem.addView(label(labelText, 16f, ink).apply { maxLines = 2 },
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
            sheet.addView(rowItem, lp().apply { bottomMargin = dp(6) })
        }
        val scroll = ScrollView(this).apply { addView(sheet) }
        scroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            minOf(items.size * dp(60) + dp(110),
                (resources.displayMetrics.heightPixels * 0.72f).toInt()))
        dlg = dialog().setView(scroll).create()
        dlg.show()
    }
    // Apri con un'altra app (selettore di sistema, Krylo Manager esclusa per non
    // ricadere su se stessa): per Office, codec video non supportati dal
    // telefono e come alternativa ai lettori interni.
    private fun openExternal(f: File) {
        try {
            val uri = FileShareProvider.uriFor("$packageName.fileprovider", f)
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeOf(f))
                grantClip(this, listOf(uri), f.name)
            }
            val others = packageManager.queryIntentActivities(view, 0)
                .filter { it.activityInfo.packageName != packageName }
            if (others.isEmpty()) { toast(t("no_app_open")); return }
            val chooser = Intent.createChooser(view, t("open_with"))
            grantClip(chooser, listOf(uri), f.name)
            if (Build.VERSION.SDK_INT >= 24) {
                chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                    arrayOf(android.content.ComponentName(packageName, MainActivity::class.java.name)))
            }
            startActivity(chooser)
        } catch (e: Exception) { toast(t("no_app_open") + ": " + (e.message ?: "")) }
    }
    private fun compressWithName(files: List<File>) {
        val input = EditText(this).apply {
            setText(if (files.size == 1) files[0].nameWithoutExtension + ".zip" else "archive.zip")
        }
        styleInput(input)
        dialog().setTitle(t("compress")).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val raw = input.text.toString().trim().ifEmpty { "archive.zip" }
                val name = safeIncomingName(raw, "archive.zip")
                compressZipNamed(files, if (name.endsWith(".zip", true)) name else "$name.zip")
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun compressZipNamed(files: List<File>, zipNameRaw: String) {
        // Nome sempre sanitizzato anche se chiamato da altre strade.
        val zipName = safeIncomingName(zipNameRaw, "archive.zip")
            .let { if (it.endsWith(".zip", true)) it else "$it.zip" }
        val destDir = archiveDestDir(
            if (categoryFilter != null)
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                else files.firstOrNull()?.parentFile ?: currentDir)
        val selectionAtStart = files.map { it.absolutePath }.toSet()
        beginOperation()
        thread {
            var ok = false
            var sourcesKept = false
            var partialZip = false
            var dest = File(destDir, zipName)
            // Lock operazioni esteso a compressione (commit incluso).
            fileOperationLock.lock()
            try {
                destDir.mkdirs()
                // P1 delete-after-ZIP: piano completo PRIMA di scrivere.
                // walkTopDown() saltava in silenzio le sottocartelle
                // illeggibili e verifyAll controlla solo il CRC di cio'
                // che c'e' nello zip: con ROOT il rm successivo cancellava
                // anche cio' che nello zip non era mai entrato. Ora ogni
                // sorgente deve essere enumerabile e leggibile, le voci
                // dello zip devono corrispondere al piano (nome+dimensione)
                // e le sorgenti non devono essere cambiate: altrimenti
                // lo zip si crea ma gli originali NON si cancellano.
                data class PlanEntry(val rel: String, val file: File,
                    val isDir: Boolean, val size: Long, val mtime: Long)
                val plan = mutableListOf<PlanEntry>()
                var planComplete = files.isNotEmpty()
                val seenRel = mutableSetOf<String>()
                fun addPlan(rel: String, file: File, isDir: Boolean) {
                    if (!seenRel.add(rel)) { planComplete = false; return }
                    plan.add(PlanEntry(rel, file, isDir,
                        if (isDir) 0L else file.length(), file.lastModified()))
                }
                fun walkPlan(dir: File, relPrefix: String) {
                    val children = dir.listFiles()
                    if (children == null) { planComplete = false; return }
                    for (child in children) {
                        val rel = "$relPrefix/${child.name}"
                        when {
                            SafeFileOps.isSymlink(child) -> {
                                // Symlink a file: se ne copia il contenuto;
                                // symlink a cartella o rotto: non
                                // enumerabile in modo sicuro, niente delete.
                                if (child.isFile && child.canRead()) addPlan(rel, child, false)
                                else planComplete = false
                            }
                            child.isDirectory -> { addPlan(rel, child, true); walkPlan(child, rel) }
                            child.isFile -> {
                                if (child.canRead()) addPlan(rel, child, false)
                                else planComplete = false
                            }
                            else -> planComplete = false // fifo/socket/device...
                        }
                    }
                }
                for (f in files) {
                    val fc = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
                    if (fc in setOf("/", "/storage", "/storage/emulated/0", "/data",
                            "/system", "/vendor", "/product") || f.name.isEmpty())
                        planComplete = false
                    when {
                        SafeFileOps.isSymlink(f) ->
                            if (f.isFile && f.canRead()) addPlan(f.name, f, false)
                            else planComplete = false
                        f.isDirectory -> { addPlan(f.name, f, true); walkPlan(f, f.name) }
                        f.isFile ->
                            if (f.canRead()) addPlan(f.name, f, false)
                            else planComplete = false
                        else -> planComplete = false
                    }
                }
                // Zip dentro una sorgente: cancellarla cancellerebbe anche
                // lo zip appena creato. In quel caso originali conservati.
                val destCanon = try { destDir.canonicalPath } catch (e: Exception) { destDir.absolutePath }
                val destInsideSource = files.any { f ->
                    val fc = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
                    destCanon == fc || destCanon.startsWith(fc + "/")
                }
                var staging: File
                do {
                    staging = File(destDir, ".krylo-zip-" + java.util.UUID.randomUUID() + ".part")
                } while (SafeFileOps.existsNoFollow(staging))
                var writtenComplete = planComplete
                try {
                    java.util.zip.ZipOutputStream(staging.outputStream().buffered(), zipCharset()).use { zip ->
                        zip.setLevel(prefs.getInt("zip_level", 6))
                        for (entry in plan) {
                            if (operationCancelled())
                                throw Exception("operation_cancelled")
                            if (entry.isDir) {
                                zip.putNextEntry(java.util.zip.ZipEntry(entry.rel + "/"))
                                zip.closeEntry()
                            } else {
                                zip.putNextEntry(java.util.zip.ZipEntry(entry.rel))
                                val copied = entry.file.inputStream().use { it.copyTo(zip) }
                                zip.closeEntry()
                                // Sorgente cambiata durante la lettura:
                                // lo zip resta, gli originali no-delete.
                                if (copied != entry.size) writtenComplete = false
                            }
                        }
                    }
                    // Verifica CRC completa + completezza voci vs piano.
                    ArchiveZip.verifyAll(staging, zipCharset())
                    val zipEntries = ArchiveZip.list(staging, zipCharset())
                        .filter { !it.isDirectory }
                        .map { it.name to it.size }.sortedBy { it.first }
                    val planFiles = plan.filter { !it.isDir }
                        .map { it.rel to it.size }.sortedBy { it.first }
                    if (zipEntries != planFiles) writtenComplete = false
                    if (operationCancelled()) throw Exception("operation_cancelled")
                    val committed = SafeFileOps.commitStagingToUnique(staging, destDir, zipName)
                    if (committed != null) dest = committed
                    ok = committed != null
                } catch (e: Exception) {
                    ok = false
                }
                if (!ok) SafeFileOps.deleteTree(staging)
                if (ok) {
                    partialZip = !writtenComplete
                    notifyMediaAdded(listOf(dest.absolutePath))
                }
                if (ok && prefBool("delete_after_zip", false)) {
                    // Riverifica sorgenti invariate dal piano (size+mtime
                    // per file, esistenza per cartelle) prima di cancellare.
                    val unchanged = writtenComplete && !destInsideSource &&
                        plan.all { entry ->
                            SafeFileOps.existsNoFollow(entry.file) &&
                                entry.file.lastModified() == entry.mtime &&
                                (entry.isDir || entry.file.length() == entry.size)
                        }
                    if (unchanged) files.forEach { deleteForeverReal(it) }
                    else sourcesKept = true
                }
            } catch (e: Exception) {
                ok = false
            } finally {
                fileOperationLock.unlock()
                endOperation()
            }
            runOnUiThread {
                selected.removeAll(selectionAtStart)
                toast(if (!ok && operationCancelled()) t("operation_cancelled")
                      else if (ok && dest.exists() && dest.length() > 0)
                        "${t("done")}: ${dest.name} (${fmt(dest.length())}) → ${destDir.absolutePath}" +
                            when {
                                sourcesKept -> "\n" + t("zip_sources_kept")
                                partialZip -> "\n" + t("zip_partial")
                                else -> ""
                            }
                      else if (!hasAccess()) t("perm_needed")
                      else t("share_fail") + ": " + dest.absolutePath, long = true)
                if (!hasAccess()) requestAccess()
                refresh(true)
            }
        }
    }
    // Anti zip-bomb: budget locale per operazione (mai globale: due
    // estrazioni parallele non devono rubarsi budget/voci).
    private fun copyLimited(input: java.io.InputStream, out: File, budget: LongArray) {
        out.parentFile?.mkdirs()
        if (SafeFileOps.existsNoFollow(out)) throw Exception("archive_conflict:" + out.name)
        out.outputStream().use { output ->
            val buf = ByteArray(65536)
            while (true) {
                if (operationCancelled()) throw Exception("operation_cancelled")
                val n = input.read(buf); if (n < 0) break
                if (n == 0) continue
                budget[0] -= n
                if (budget[0] < 0) throw Exception("extract_too_big")
                output.write(buf, 0, n)
            }
            output.flush()
            try { output.channel.force(true) } catch (e: Exception) { }
        }
    }
    private fun extractionConflicts(staging: File, destDir: File): List<String> {
        if (SafeFileOps.existsNoFollow(destDir) && !destDir.isDirectory)
            return listOf(destDir.name)
        if (!destDir.isDirectory) return emptyList()
        // Iterativo (niente ricorsione su alberi profondi).
        val conflicts = mutableListOf<String>()
        val stack = ArrayDeque<File>()
        staging.listFiles()?.forEach { stack.addLast(it) }
        while (stack.isNotEmpty()) {
            val child = stack.removeLast()
            val rel = child.relativeTo(staging).path
            val target = File(destDir, rel)
            if (SafeFileOps.existsNoFollow(target) &&
                !(child.isDirectory && target.isDirectory)) conflicts.add(rel)
            if (child.isDirectory) child.listFiles()?.forEach { stack.addLast(it) }
        }
        return conflicts
    }
    private fun commitExtraction(staging: File, destDir: File): Boolean {
        if (!SafeFileOps.existsNoFollow(destDir)) {
            destDir.parentFile?.mkdirs()
            return try {
                java.nio.file.Files.move(staging.toPath(), destDir.toPath()); true
            } catch (e: Exception) { false }
        }
        if (!destDir.isDirectory) return false
        // Merge iterativo: cartelle prima (per profondita'), poi file,
        // mai sovrascrivere un file esistente.
        var ok = true
        val all = mutableListOf<File>()
        val stack = ArrayDeque<File>()
        staging.listFiles()?.forEach { stack.addLast(it) }
        while (stack.isNotEmpty()) {
            val child = stack.removeLast()
            all.add(child)
            if (child.isDirectory) child.listFiles()?.forEach { stack.addLast(it) }
        }
        fun depth(f: File) = f.relativeTo(staging).path.count { it == '/' }
        for (src in all.filter { it.isDirectory }.sortedBy { depth(it) }) {
            val dst = File(destDir, src.relativeTo(staging).path)
            if (!dst.exists() && !dst.mkdirs()) ok = false
            if (!dst.isDirectory) ok = false
        }
        if (ok) for (src in all.filter { !it.isDirectory }) {
            if (operationCancelled()) { ok = false; break }
            val dst = File(destDir, src.relativeTo(staging).path)
            if (SafeFileOps.existsNoFollow(dst)) { ok = false; continue }
            dst.parentFile?.mkdirs()
            try {
                java.nio.file.Files.move(src.toPath(), dst.toPath())
            } catch (e: Exception) { ok = false }
        }
        if (ok) SafeFileOps.deleteTree(staging)
        return ok
    }
    private fun extractZipTo(zipFile: File, destDir: File) {
        val selectionAtStart = setOf(zipFile.absolutePath)
        beginOperation()
        thread {
            // Lock operazioni esteso a estrazione e commit.
            fileOperationLock.lock()
            try { extractZipToLocked(zipFile, destDir, selectionAtStart) }
            finally { fileOperationLock.unlock() }
        }
    }
    private fun extractZipToLocked(zipFile: File, destDir: File,
        selectionAtStart: Set<String>) {
        run {
            var count = 0
            var skipped = 0
            var ok = false
            var tooBig = false
            var tooMany = false
            var extractError: String? = null
            var conflicts: List<String> = emptyList()
            val parent = destDir.parentFile ?: Environment.getExternalStorageDirectory()
            var staging: File? = null
            try {
                parent.mkdirs()
                var candidate: File
                do {
                    candidate = File(parent, ".krylo-extract-" +
                        java.util.UUID.randomUUID() + ".part")
                } while (SafeFileOps.existsNoFollow(candidate))
                staging = candidate.apply { mkdirs() }
                val free = try { parent.usableSpace } catch (e: Exception) { 0L }
                val budget = longArrayOf(
                    if (free > 100L * 1024 * 1024) free - 100L * 1024 * 1024 else 0L)
                val entries = intArrayOf(0)
                val lowerName = zipFile.name.lowercase(Locale.ROOT)
                if (lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") ||
                    lowerName.endsWith(".tar") || lowerName.endsWith(".gz")) {
                    val skippedTar = intArrayOf(0)
                    count = extractTarGz(zipFile, staging, budget, entries, skippedTar)
                    skipped = skippedTar[0]
                    ok = count >= 0
                } else {
                    for (entry in ArchiveZip.list(zipFile, zipCharset())) {
                        if (operationCancelled())
                            throw Exception("operation_cancelled")
                        // Tetto estrazione ArchiveZip, con messaggio suo:
                        // prima stesso limite ma diceva "troppo grande".
                        if (++entries[0] > ArchiveZip.MAX_EXTRACT_ENTRIES)
                            throw Exception("extract_too_many")
                        val out = File(staging, entry.name)
                        // Voci fuori staging (path traversal): saltate ma
                        // mai in silenzio, vengono conteggiate e dette.
                        if (!isInsideDir(staging, out)) { skipped++; continue }
                        if (entry.isDirectory) out.mkdirs()
                        else {
                            // open(maxBytes) + lettura a EOF = CRC verificato.
                            ArchiveZip.open(zipFile, entry, budget[0]).use {
                                copyLimited(it, out, budget)
                            }
                            count++
                        }
                    }
                    ok = true
                }
                if (ok && operationCancelled()) ok = false
                if (ok) {
                    conflicts = extractionConflicts(staging, destDir)
                    if (conflicts.isNotEmpty()) ok = false
                    else ok = commitExtraction(staging, destDir)
                }
                if (ok) {
                    restoreconIfNeeded(destDir)
                    notifyMediaAdded(listOf(destDir.absolutePath))
                }
            } catch (e: Exception) {
                tooMany = e.message == "extract_too_many" ||
                    (e.message?.contains("too_many_entries") == true)
                tooBig = e.message == "extract_too_big" ||
                    (e.message?.startsWith("zip_entry_too_big") == true)
                if (e.message?.startsWith("archive_conflict:") == true)
                    conflicts = listOf(e.message!!.removePrefix("archive_conflict:"))
                extractError = if (tooBig || tooMany || conflicts.isNotEmpty()) null
                    else archiveErrorText(e)
                ok = false
            } finally {
                // Staging mai committato = parziale da rimuovere; se il
                // commit merge è fallito a metà, i file già spostati sono
                // integri e lo staging residuo viene comunque pulito.
                staging?.let { if (SafeFileOps.existsNoFollow(it)) SafeFileOps.deleteTree(it) }
                endOperation()
            }
            runOnUiThread {
                selected.removeAll(selectionAtStart)
                if (conflicts.isNotEmpty()) {
                    dialog().setTitle(t("archive_conflicts"))
                        .setMessage(t("archive_conflict_msg") +
                            conflicts.take(20).joinToString("\n") +
                            if (conflicts.size > 20) "\n…" else "")
                        .setPositiveButton("OK", null).show()
                } else {
                    toast(if (ok) "${t("done")}: $count ${t("files_word")} → ${displayFolderName(destDir)}" +
                            if (skipped > 0) "\n" + String.format(Locale.ROOT,
                                t("extract_skipped_entries"), skipped) else ""
                        else if (tooMany) t("extract_too_many_entries")
                        else if (tooBig) t("extract_too_big")
                        else (extractError ?: t("share_fail")),
                        tooBig || tooMany || extractError != null || skipped > 0)
                }
                refresh(true)
            }
        }
    }

    private fun extractTarGz(file: File, destDir: File, budget: LongArray,
        entries: IntArray, skipped: IntArray = intArrayOf(0)): Int {
        val lower = file.name.lowercase(Locale.ROOT)
        val pipe = prefBool("pipe_targz", true)
        if (lower.endsWith(".gz") && !lower.endsWith(".tar.gz")) {
            val base = file.name.dropLast(3).ifEmpty { "file" }
            val out = File(destDir, base)
            if (!isInsideDir(destDir, out)) return -1
            java.util.zip.GZIPInputStream(file.inputStream().buffered()).use { input ->
                copyLimited(input, out, budget)
            }
            return 1
        }
        if (!pipe && (lower.endsWith(".tar.gz") || lower.endsWith(".tgz"))) {
            // backup.tar.gz -> backup.tar (prima backup.tar.tar);
            // backup.tgz -> backup.tar.
            val base = when {
                lower.endsWith(".tar.gz") -> file.name.dropLast(7)
                else -> file.name.dropLast(4)
            }.ifEmpty { "file" }
            val out = File(destDir, "$base.tar")
            java.util.zip.GZIPInputStream(file.inputStream().buffered()).use { input ->
                copyLimited(input, out, budget)
            }
            return 1
        }
        val raw: java.io.InputStream = if (lower.endsWith(".tar")) file.inputStream().buffered()
            else java.util.zip.GZIPInputStream(file.inputStream().buffered())
        raw.use { input ->
            val result = ArchiveTar.extract(input, destDir,
                ArchiveZip.MAX_EXTRACT_ENTRIES, budget[0])
            budget[0] -= result.bytes
            entries[0] += result.files + result.dirs + result.skipped.size
            skipped[0] += result.skipped.size
            return result.files
        }
    }
    private fun skipFully(input: java.io.InputStream, bytes: Long) {
        var remaining = bytes; val buf = ByteArray(65536)
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n <= 0) break
            remaining -= n
        }
    }

    private fun openArchiveExternal(f: File) {
        try {
            val mime = when (f.extension.lowercase(Locale.ROOT)) {
                "zip" -> "application/zip"
                "rar" -> "application/vnd.rar"
                "7z" -> "application/x-7z-compressed"
                "tar" -> "application/x-tar"
                "gz" -> "application/gzip"
                "xz" -> "application/x-xz"
                else -> mimeOf(f)
            }
            val uri = FileShareProvider.uriFor("$packageName.fileprovider", f)
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                grantClip(this, listOf(uri), f.name)
            }
            val others = packageManager.queryIntentActivities(view, 0)
                .filter { it.activityInfo.packageName != packageName }
            if (others.isEmpty()) { toast(t("no_external_app")); return }
            val chooser = Intent.createChooser(view, t("open_external"))
            grantClip(chooser, listOf(uri), f.name)
            if (Build.VERSION.SDK_INT >= 24) {
                chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS,
                    arrayOf(android.content.ComponentName(packageName, MainActivity::class.java.name)))
            }
            startActivity(chooser)
        } catch (e: Exception) { toast(t("no_external_app") + ": " + (e.message ?: "")) }
    }
    private fun archiveErrorText(e: Exception): String = when {
        e.message == "operation_cancelled" -> t("operation_cancelled")
        e is ArchiveZip.Unsupported && e.encrypted -> t("archive_encrypted")
        e is ArchiveZip.Unsupported -> t("archive_unsupported")
        e.message == "archive_unsupported" -> t("archive_unsupported")
        e.message?.contains("too_many_entries") == true -> t("extract_too_many_entries")
        e.message?.startsWith("xz_memory_limit") == true -> t("archive_unsupported")
        else -> t("archive_invalid")
    }
    /** Elenco voci tar/tar.gz/tgz/gz per il viewer interno (sola
     *  lettura header, niente estrazione per guardare). Voci sintetiche
     *  ArchiveZip.Entry: entryIndex = ordine nel tar. */
    private fun listTarEntries(file: File): List<ArchiveZip.Entry> {
        val lower = file.name.lowercase(Locale.ROOT)
        if (lower.endsWith(".gz") && !lower.endsWith(".tar.gz")) {
            val name = file.name.dropLast(3).ifEmpty { "file" }
            return listOf(ArchiveZip.Entry(name, false, -1, file.length(), 0, 0, 0))
        }
        val raw: java.io.InputStream = if (lower.endsWith(".tar"))
            file.inputStream().buffered()
        else java.util.zip.GZIPInputStream(file.inputStream().buffered())
        val out = mutableListOf<ArchiveZip.Entry>()
        raw.use { input ->
            val header = ByteArray(512)
            var pendingLong: String? = null
            var pendingPax: String? = null
            fun readBlock(): Boolean {
                var off = 0
                while (off < 512) {
                    val n = input.read(header, off, 512 - off)
                    if (n < 0) return off > 0
                    off += n
                }
                return true
            }
            fun field(off: Int, len: Int): String {
                val bytes = header.copyOfRange(off, off + len)
                val end = bytes.indexOf(0).let { if (it < 0) len else it }
                return String(bytes, 0, end, Charsets.UTF_8).trim()
            }
            fun octal(off: Int, len: Int): Long {
                val s = field(off, len).trim()
                if (s.isEmpty()) return 0L
                // base-256 GNU per dimensioni grandi
                if (header[off].toInt() and 0x80 != 0) {
                    var v = (header[off].toInt() and 0x7f).toLong()
                    for (i in off + 1 until off + len) v = (v shl 8) or (header[i].toLong() and 0xff)
                    return v
                }
                return s.toLongOrNull(8) ?: 0L
            }
            fun skipData(size: Long): ByteArray? {
                val padded = ((size + 511) / 512) * 512
                if (size in 1..1_048_576) {
                    val data = ByteArray(padded.toInt())
                    var off = 0
                    while (off < data.size) {
                        val n = input.read(data, off, data.size - off)
                        if (n < 0) break
                        off += n
                    }
                    return data.copyOf(size.toInt())
                }
                skipFully(input, padded)
                return null
            }
            while (readBlock()) {
                if (header.all { it == 0.toByte() }) break
                val size = octal(124, 12)
                val type = header[156].toInt().toChar()
                when (type) {
                    'L' -> {
                        val data = skipData(size)
                        pendingLong = data?.let {
                            String(it, Charsets.UTF_8).trimEnd('\u0000')
                        }
                        continue
                    }
                    'x' -> {
                        val data = skipData(size)
                        if (data != null) {
                            val text = String(data, Charsets.UTF_8)
                            val m = Regex("path=([^\n]+)").find(text)
                            if (m != null) pendingPax = m.groupValues[1]
                        }
                        continue
                    }
                    'g', 'K' -> { skipData(size); continue }
                }
                var name = field(0, 100)
                val prefix = field(345, 155)
                if (prefix.isNotEmpty() && field(257, 6).startsWith("ustar"))
                    name = "$prefix/$name"
                name = pendingPax ?: pendingLong ?: name
                pendingLong = null; pendingPax = null
                if (name.isNotBlank() && name.length <= 8192) {
                    val isDir = type == '5' || name.endsWith("/")
                    out.add(ArchiveZip.Entry(
                        if (isDir && !name.endsWith("/")) "$name/" else name,
                        isDir, if (isDir) 0 else size, size, 0, 0,
                        out.size.toLong()))
                    if (out.size > 100_000) throw Exception("extract_too_many")
                }
                skipData(size)
            }
        }
        return out
    }
    /** Estrae UNA voce tar/gz in cache per aprirla dal viewer. */
    private fun extractTarEntry(file: File, entry: ArchiveZip.Entry,
        destDir: File, cap: Long): File? {
        val lower = file.name.lowercase(Locale.ROOT)
        val budget = longArrayOf(cap)
        val out = File(destDir, safeIncomingName(File(entry.name).name))
        if (lower.endsWith(".gz") && !lower.endsWith(".tar.gz")) {
            java.util.zip.GZIPInputStream(file.inputStream().buffered()).use { input ->
                copyLimited(input, out, budget)
            }
            return out
        }
        // Riscansione fino alla voce richiesta (per nome+dimensione,
        // prima occorrenza non ancora consumata non serve: i duplicati
        // con stesso nome aprono la prima, dichiarato nel report).
        val staging = File(destDir, ".tar-one-" + java.util.UUID.randomUUID())
            .apply { mkdirs() }
        try {
            val entries = intArrayOf(0)
            val skipped = intArrayOf(0)
            val count = extractTarGz(file, staging, budget, entries, skipped)
            if (count < 0) return null
            val found = File(staging, entry.name)
            if (!found.isFile || !isInsideDir(staging, found)) return null
            val dest = SafeFileOps.moveToUnique(found, destDir, out.name)
            return dest
        } finally {
            SafeFileOps.deleteTree(staging)
        }
    }
    private fun viewZip(zipFile: File) {
        thread {
            var entries: List<ArchiveZip.Entry> = emptyList()
            var error: String? = null
            try {
                val lower = zipFile.name.lowercase(Locale.ROOT)
                entries = if (lower.endsWith(".tar") || lower.endsWith(".tar.gz") ||
                    lower.endsWith(".tgz") || lower.endsWith(".gz"))
                    listTarEntries(zipFile)
                else ArchiveZip.list(zipFile, zipCharset())
            } catch (e: Exception) { error = archiveErrorText(e) }
            val tree = if (error == null) ArchiveBrowser.build(entries) else null
            runOnUiThread {
                val nav = ArchiveBrowser.Navigation()
                val pageSize = 100
                var shownCount = pageSize
                val scrollByPath = mutableMapOf<String, Int>()
                lateinit var dlg: android.app.AlertDialog

                val outer = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                }
                outer.addView(label(zipFile.name, 17f, ink, true).apply {
                    maxLines = 2; setPadding(dp(12), dp(8), dp(12), dp(4))
                })
                val pathRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), 0, dp(4), dp(2))
                }
                val backBtn = btn("‹ " + t("archive_back"), cardBg, ink) {}.apply {
                    minHeight = dp(48); maxLines = 1
                }
                val pathLabel = label("", 14f, muted, true).apply {
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.START
                    setPadding(dp(10), 0, dp(4), 0)
                }
                pathRow.addView(backBtn, lp(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
                pathRow.addView(pathLabel, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
                outer.addView(pathRow)
                val countLabel = label("", 13f, muted).apply {
                    setPadding(dp(12), dp(2), dp(12), dp(8))
                }
                outer.addView(countLabel)

                val sheet = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4), 0, dp(4), dp(4))
                }
                val zipScroll = ScrollView(this).apply { addView(sheet) }
                zipScroll.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (resources.displayMetrics.heightPixels * 0.72f).toInt())
                outer.addView(zipScroll)

                fun render(restoreScroll: Int? = null) {
                    val nodes = tree?.at(nav.current).orEmpty()
                    pathLabel.text = if (nav.current.isEmpty()) zipFile.name + " /"
                        else zipFile.name + " / " + nav.current.replace("/", " / ")
                    backBtn.isEnabled = nav.depth > 0
                    backBtn.alpha = if (nav.depth > 0) 1f else 0.35f
                    countLabel.text = when {
                        error != null -> ""
                        nodes.isEmpty() -> t("empty_folder")
                        else -> t("archive_showing").format(minOf(shownCount, nodes.size), nodes.size) +
                            if (tree != null && tree.skippedUnsafe > 0)
                                " • " + t("archive_unsafe_skipped").format(tree.skippedUnsafe) else ""
                    }
                    sheet.removeAllViews()
                    if (error != null) {
                        sheet.addView(label("✗ $error", 15f, ink).apply {
                            setPadding(dp(12), dp(8), dp(12), dp(8))
                        })
                        sheet.addView(
                            btn(t("open_external"), gold, onGold) {
                                dlg.dismiss(); openArchiveExternal(zipFile)
                            },
                            lp().apply { setMargins(dp(12), dp(4), dp(12), dp(8)) })
                    } else if (nodes.isEmpty()) {
                        sheet.addView(label(t("empty_folder"), 15f, muted).apply {
                            setPadding(dp(12), dp(12), dp(12), dp(12))
                        })
                    }
                    val thumbsOn = prefBool("archive_thumbs", true)
                    nodes.take(shownCount).forEach { node ->
                        val entry = node.entryIndex?.let { entries.getOrNull(it) }
                        val rowItem = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            background = rounded(cardBg, 14)
                            pressFeedback(this)
                            setOnClickListener {
                                haptic(this)
                                if (node.isDirectory) {
                                    scrollByPath[nav.current] = zipScroll.scrollY
                                    nav.enter(node.path)
                                    shownCount = pageSize
                                    render(0)
                                } else if (!prefBool("open_from_archive", true)) {
                                    toast(t("enable_open_archive_toast"))
                                } else if (entry != null) {
                                    // NON chiudere il browser archivio: il
                                    // viewer si apre sopra e Indietro/Chiudi
                                    // riporta a questa cartella e posizione.
                                    scrollByPath[nav.current] = zipScroll.scrollY
                                    openFromArchive(zipFile, entry)
                                }
                            }
                        }
                        val ext = node.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        val icon = ImageView(this).apply {
                            val fake = File(node.name)
                            setImageResource(if (node.isDirectory) R.drawable.ic_folder else iconFor(fake))
                            setColorFilter(folderTint(fake, node.isDirectory))
                            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) }
                        }
                        rowItem.addView(icon)
                        if (thumbsOn && entry != null && !node.isDirectory &&
                            zipFile.name.lowercase(Locale.ROOT).endsWith(".zip") &&
                            ext in setOf("jpg","jpeg","png","webp","gif","bmp")) {
                            val key = zipFile.absolutePath + "|" + zipFile.lastModified() + "|" +
                                zipFile.length() + "!" + node.entryIndex + "|" + entry.name
                            val cached = thumbCache[key]
                            if (cached != null) applyThumb(icon, cached)
                            else if (thumbExecutor.queue.remainingCapacity() > 0) thumbExecutor.execute {
                                val bmp = try {
                                    if (entry.size > 12_000_000) null else run {
                                        val bytes = ArchiveZip.open(zipFile, entry).use { input ->
                                            val out = java.io.ByteArrayOutputStream()
                                            val buf = ByteArray(65536); var total = 0
                                            while (true) {
                                                val n = input.read(buf); if (n <= 0) break
                                                total += n; if (total > 12_000_000) return@run null
                                                out.write(buf, 0, n)
                                            }
                                            out.toByteArray()
                                        } ?: return@run null
                                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                                        var sample = 1
                                        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
                                        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                                        val decoded = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                                            ?: return@run null
                                        val scale = minOf(112f / decoded.width, 112f / decoded.height, 1f)
                                        if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(
                                            decoded, maxOf(1, (decoded.width * scale).toInt()),
                                            maxOf(1, (decoded.height * scale).toInt()), true) else decoded
                                    }
                                } catch (e: OutOfMemoryError) { thumbCache.evictAll(); null }
                                catch (e: Exception) { null }
                                if (bmp != null) {
                                    cacheThumb(key, bmp)
                                    runOnUiThread { if (icon.isAttachedToWindow) applyThumb(icon, bmp) }
                                }
                            }
                        }
                        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                        texts.addView(label(node.name, 15f, ink).apply { maxLines = 2 })
                        val meta = if (node.isDirectory)
                            "${node.fileCount} ${t("files_word")} • ${fmt(node.size)}"
                        else if (node.size >= 0) fmt(node.size) else ""
                        if (meta.isNotEmpty()) texts.addView(label(meta, 13f, muted))
                        rowItem.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
                        if (node.isDirectory) {
                            rowItem.addView(label("›", 22f, muted, true).apply {
                                gravity = Gravity.CENTER
                                layoutParams = LinearLayout.LayoutParams(dp(28), dp(48))
                            })
                        }
                        // ⋮ per voce: Apri / Dettagli, target 48dp.
                        rowItem.addView(label("\u22EE", 22f, muted).apply {
                            gravity = Gravity.CENTER
                            minWidth = dp(48); minHeight = dp(48)
                            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                            contentDescription = t("options") + ": " + node.name
                            isClickable = true; isFocusable = true
                            pressFeedback(this)
                            setOnClickListener {
                                haptic(this)
                                sheetMenu(node.name,
                                    listOf(t("open"), t("details"))) { pick ->
                                    if (pick == 0) {
                                        if (node.isDirectory) {
                                            scrollByPath[nav.current] = zipScroll.scrollY
                                            nav.enter(node.path)
                                            shownCount = pageSize
                                            render(0)
                                        } else if (entry != null) {
                                            scrollByPath[nav.current] = zipScroll.scrollY
                                            openFromArchive(zipFile, entry)
                                        }
                                    } else {
                                        dialog().setTitle(node.name)
                                            .setMessage(
                                                t("path") + ": " + node.path + "\n" +
                                                t("size") + ": " + fmt(node.size) +
                                                if (node.isDirectory)
                                                    "\n" + node.fileCount + " " +
                                                        t("files_word")
                                                else "")
                                            .setPositiveButton("OK", null).show()
                                    }
                                }
                            }
                        })
                        sheet.addView(rowItem, lp().apply { bottomMargin = dp(6) })
                    }
                    if (error == null && nodes.size > shownCount) {
                        sheet.addView(
                            btn(t("show_more") + " (${nodes.size - shownCount})", cardBg, ink) {
                                val y = zipScroll.scrollY
                                shownCount += pageSize
                                render(y)
                            },
                            lp().apply { setMargins(dp(8), dp(4), dp(8), dp(8)) })
                    }
                    if (restoreScroll != null) {
                        zipScroll.post { zipScroll.scrollTo(0, restoreScroll) }
                    }
                }

                fun goBack(): Boolean {
                    if (!nav.back()) return false
                    shownCount = pageSize
                    render(scrollByPath[nav.current] ?: 0)
                    return true
                }
                backBtn.setOnClickListener {
                    if (nav.depth > 0) { haptic(backBtn); goBack() }
                }
                dlg = dialog().setView(outer).create()
                // Indietro sistema/gesture: prima risale le cartelle
                // dell'archivio; solo alla radice chiude e torna al file.
                dlg.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == android.view.KeyEvent.KEYCODE_BACK &&
                        event.action == android.view.KeyEvent.ACTION_DOWN) {
                        if (!goBack()) dlg.dismiss()
                        true
                    } else false
                }
                render(0)
                dlg.show()
            }
        }
    }
    private fun openFromArchive(zipFile: File, entry: ArchiveZip.Entry) {
        toast(t("opening_archive"))
        thread {
            if (!operationInProgress) operationCancel.set(false)
            val tmpDir = File(externalCacheDir ?: cacheDir, "krylo-archive").apply { mkdirs() }
            var out: File? = null
            var openError: String? = null
            val ok = try {
                val free = try { tmpDir.usableSpace } catch (ex: Exception) { 0L }
                val cap = minOf(4L * 1024 * 1024 * 1024,
                    if (free > 100L * 1024 * 1024) free - 100L * 1024 * 1024 else 0L)
                val lower = zipFile.name.lowercase(Locale.ROOT)
                out = if (lower.endsWith(".tar") || lower.endsWith(".tar.gz") ||
                    lower.endsWith(".tgz") || lower.endsWith(".gz")) {
                    extractTarEntry(zipFile, entry, tmpDir, cap)
                } else {
                    ArchiveZip.open(zipFile, entry, cap).use { input ->
                        SafeFileOps.writeStreamToUnique(input, tmpDir,
                            safeIncomingName(File(entry.name).name), cap)
                    }
                }
                out != null
            } catch (e: Exception) { openError = archiveErrorText(e); false }
            runOnUiThread {
                val opened = out
                if (ok && opened != null && opened.exists()) openFile(opened)
                else toast(openError ?: t("extract_too_big"), true)
            }
        }
    }
    private fun archiveDestDir(fallback: File): File {
        if (!prefBool("archive_folder_enabled", false)) return fallback
        val path = prefs.getString("archive_folder", "/storage/emulated/0/archives")
            ?: "/storage/emulated/0/archives"
        return File(path).apply { mkdirs() }
    }
    private fun extractZipChoose(zipFile: File) {
        val base = Environment.getExternalStorageDirectory()
        val places = listOf(
            "${t("here_label")} (${displayFolderName(zipFile.parentFile ?: base)})" to (zipFile.parentFile ?: base),
            "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            t("documents") to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            t("internal") to base
        ) + (base.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .map { it.name to it }
        sheetMenu(t("extract_to"), places.map { it.first }) { w ->
            val destBase = places[w].second
            val input = EditText(this).apply {
                setText(archiveBaseName(zipFile)); setSelection(text.length)
            }
            styleInput(input)
            dialog().setTitle(t("folder_name_in") + " " + displayFolderName(destBase)).setView(input)
                .setPositiveButton(t("extract")) { _, _ ->
                    val name = input.text.toString().trim().ifEmpty { archiveBaseName(zipFile) }
                    extractZipTo(zipFile, File(destBase, name))
                }.setNegativeButton(t("cancel"), null).show()
        }
    }

    private fun verifyZip(zipFile: File) {
        thread {
            var count = 0; var total = 0L
            var verifyError: String? = null
            val ok = try {
                val result = ArchiveZip.verifyAll(zipFile, zipCharset())
                count = result.entries; total = result.bytes; true
            } catch (e: Exception) { verifyError = archiveErrorText(e); false }
            runOnUiThread {
                dialog().setTitle(t("verify_zip"))
                    .setMessage(if (ok) "✓ ${zipFile.name}\n$count ${t("files_word")} • ${fmt(total)}"
                                else "✗ ${zipFile.name}\n${verifyError ?: ""}")
                    .setPositiveButton("OK", null).show()
            }
        }
    }

    private fun compressZip(files: List<File>) {
        if (files.isEmpty()) { toast(t("select_one")); return }
        compressWithName(files)
    }
    private fun extractZip(zipFile: File) {
        // Prima voce letterale: Qui: Download/<nome>/ (cartella
        // corrente al posto di Download se diversa).
        val parent = zipFile.parentFile
        val download = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS)
        val hereName = when {
            parent == null -> "Download"
            parent.absolutePath == download.absolutePath -> "Download"
            parent.name.isNotEmpty() -> parent.name
            else -> parent.absolutePath
        }
        sheetMenu(t("extract") + " " + zipFile.name, listOf(
            "Qui: $hereName/${archiveBaseName(zipFile)}/",
            t("extract_here_plain"),
            "Download/${archiveBaseName(zipFile)}/",
            t("choose_folder")
        )) { w ->
            when (w) {
                0 -> extractZipTo(zipFile, File(zipFile.parentFile, archiveBaseName(zipFile)))
                1 -> zipFile.parentFile?.let { extractZipTo(zipFile, it) }
                2 -> extractZipTo(zipFile, File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), archiveBaseName(zipFile)))
                3 -> extractZipChoose(zipFile)
            }
        }
    }
    private fun bugReport() {
        val info = kryloVersionLabel() + "\n${Build.MANUFACTURER} ${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n${t("bug_language")}: ${Locale.getDefault()}\n${t("bug_theme")}: $themeMode\n\n${t("bug_describe")}\n"
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_EMAIL, arrayOf("app.krylo@gmail.com"))
                putExtra(Intent.EXTRA_SUBJECT, t("bug_subject"))
                putExtra(Intent.EXTRA_TEXT, info)
            }, t("bug")))
        } catch (e: Exception) { toast(t("share_fail")) }
    }

    // ---------- PULIZIA ----------
    private fun showCleanHome() {
        // Selezione Pulizia preservata in navigazione; viene pulita
        // (prune) sui risultati correnti in showResults.
        overlay.removeAllViews(); hideFab(); checks.clear()
        // P0: risultati vecchi o con soglie cambiate non si riusano.
        // Scadenza breve (10 minuti); comunque ogni spostamento nel
        // cestino riverifica snapshot/hash subito prima (vedi sotto).
        val scanAge = System.currentTimeMillis() - lastScanAt
        if (lastScan != null && (scanAge > 10 * 60 * 1000L ||
                lastScanBigMb != bigFileMb || lastScanOldDays != oldDays)) {
            lastScan = null; lastScanAt = 0L
        }
        lastScan?.let { showResults(it, cleanGroup); return }
        content.removeAllViews()
        if (!hasAccess()) { permissionCard(); return }
        val c = card()
        c.addView(label(t("honest_analysis"), 18f, ink, true))
        c.addView(label(t("quick_desc"), 14f, muted)
            .apply { setPadding(0, dp(6), 0, dp(14)) })
        c.addView(btn(t("analyze"), gold, onGold) { startScan() }, lp())
        content.addView(c)
    }
    private fun startScan() {
        overlay.removeAllViews(); hideFab(); checks.clear()
        content.removeAllViews()
        val c = card()
        c.addView(label(t("analyzing"), 17f, ink, true))
        c.addView(label(t("analyzing_sub"), 14f, muted).apply { setPadding(0, dp(4), 0, dp(12)) })
        c.addView(ProgressBar(this).apply { isIndeterminate = true; indeterminateTintList = android.content.res.ColorStateList.valueOf(gold) })
        content.addView(c)
        thread {
            val results = scan(); lastScan = results
            lastScanAt = System.currentTimeMillis()
            lastScanBigMb = bigFileMb; lastScanOldDays = oldDays
            runOnUiThread { if (tab == "pulizia") showResults(results, cleanGroup) }
        }
    }
    private fun scan(): List<Found> {
        // Scanner Pulizia 1.4.4, piu' potente e preciso, niente falsi:
        // - un solo passaggio (prima due walk potevano vedere file diversi)
        //   e profondita' 10 invece di 6 (cartelle annidate non perse);
        // - fuori file nascosti e cache delle app (dati gestiti dalle app,
        //   suggerirli nel cestino era un falso positivo);
        // - screenshot solo se immagini, download solo segmento vero
        //   /download(s)/, file vuoti mai placeholder tipo .nomedia;
        // - duplicati certi SHA-256 a stadi da 1KB (DuplicateFinder),
        //   ragione duplicato mai persa se il file e' anche pesante;
        // - niente troncamento silenzioso a 2000: tetto 10000 con i
        //   segnalati sempre inclusi per primi e nota se parziale.
        val now = System.currentTimeMillis(); val day = 24L * 60 * 60 * 1000
        val imageExts = setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "bmp")
        val placeholders = setOf(".nomedia", ".gitkeep", ".keep", ".placeholder")
        val all = mutableListOf<File>()
        val seenPaths = HashSet<String>()
        walkFiles(10) { f ->
            if (f.name.startsWith(".") || f.name.lowercase(Locale.ROOT) in placeholders) return@walkFiles
            val low = f.absolutePath.lowercase(Locale.ROOT)
            if ("/cache/" in low || "/.cache/" in low || "/code_cache/" in low) return@walkFiles
            // Niente canonicalPath per file: walkFiles dedup le cartelle
            // per canonical, qui basta il percorso assoluto.
            if (seenPaths.add(f.absolutePath)) all.add(f)
        }
        val flagged = LinkedHashMap<String, Found>()
        fun snapshot(f: File) = f.length() to f.lastModified()
        fun flag(f: File, reason: String, duplicate: Boolean = false,
                 keeper: File? = null, duplicateHash: String? = null) {
            val prev = flagged[f.absolutePath]
            val (size, mtime) = snapshot(f)
            flagged[f.absolutePath] = when {
                prev == null -> Found(
                    f, reason, flagged = true, duplicate = duplicate,
                    scanSize = size, scanMtime = mtime,
                    keeperPath = keeper?.absolutePath,
                    keeperSize = keeper?.length() ?: -1L,
                    keeperMtime = keeper?.lastModified() ?: -1L,
                    duplicateHash = duplicateHash)
                duplicate && !prev.duplicate -> prev.copy(
                    reason = reason + " \u2022 " + prev.reason,
                    flagged = true, duplicate = true,
                    scanSize = size, scanMtime = mtime,
                    keeperPath = keeper?.absolutePath,
                    keeperSize = keeper?.length() ?: -1L,
                    keeperMtime = keeper?.lastModified() ?: -1L,
                    duplicateHash = duplicateHash)
                else -> prev
            }
        }
        for (f in all) {
            val size = f.length()
            val age = (now - f.lastModified()) / day
            val path = f.absolutePath.lowercase(Locale.ROOT)
            val ext = f.extension.lowercase(Locale.ROOT)
            val segments = path.split('/')
            when {
                size == 0L && age > 30 ->
                    flag(f, "${t("empty_file_days")} $age ${t("days_word")}")
                ext in imageExts && age > 30 &&
                    (segments.any { "screenshot" in it } || "screenshot" in f.name.lowercase(Locale.ROOT)) ->
                    flag(f, "${t("old_screenshot_days")} $age ${t("days_word")}")
                segments.any { it == "download" || it == "downloads" } &&
                    age > oldDays && size > 1_000_000 ->
                    flag(f, "${t("forgotten_days")} $age ${t("days_word")}")
                size > bigFileMb * 1_000_000L -> flag(f, t("very_heavy"))
                size > 20_000_000 && age > 365 -> flag(f, t("heavy_old"))
                ext in imageExts && size > 5_000_000 && age > 180 ->
                    flag(f, "${t("heavy_image_days")} $age ${t("days_word")}")
                ext in videoExts && size > 50_000_000 && age > 180 ->
                    flag(f, "${t("heavy_video_days")} $age ${t("days_word")}")
            }
        }
        // Duplicati certi: contenuto identico SHA-256, copia da tenere
        // scelta per cartella/nome (originale), non il piu' recente a caso.
        val duplicatePairs = DuplicateFinder.findDuplicates(all)
        val keeperPaths = duplicatePairs.map { it.second.absolutePath }.toSet()
        for ((dup, keeper) in duplicatePairs) {
            val where = keeper.parentFile?.name ?: ""
            // Hash completo allo scan: prima del cestino duplicato e
            // keeper devono risultare ancora identici a questo hash.
            val hash = DuplicateFinder.fullHashStable(dup)
            flag(dup, "${t("certain_duplicate")} ${keeper.name}" +
                (if (where.isNotEmpty()) " ($where)" else "") +
                " (${t("identical_content")}, SHA-256)", duplicate = true,
                keeper = keeper, duplicateHash = hash)
        }
        // Tutto il resto per categoria completa, come chiesto da Stefano:
        // ma non e' "recuperabile", e' solo analizzato (header onesto).
        val rest = all.filter { it.absolutePath !in flagged && it.length() > 0 }
            .map {
                Found(it, "${t("in_category")} ${cleanCategory(Found(it, ""))}",
                    scanSize = it.length(), scanMtime = it.lastModified(),
                    keeper = it.absolutePath in keeperPaths)
            }
        // Anche un keeper segnalato per altro motivo (es. pesante) resta
        // marcato keeper: "Seleziona segnalati" non deve includerlo.
        val flaggedMarked = flagged.values.map {
            if (it.file.absolutePath in keeperPaths && !it.keeper) it.copy(keeper = true) else it
        }
        val flaggedSorted = flaggedMarked.sortedByDescending { it.file.length() }
        val restSorted = rest.sortedByDescending { it.file.length() }
        val combined = flaggedSorted + restSorted
        scanTruncated = combined.size > 10_000
        return if (scanTruncated) combined.take(10_000) else combined
    }
    private fun cleanCategory(item: Found): String {
        val ext = item.file.extension.lowercase(Locale.ROOT)
        return when {
            item.duplicate -> t("certain_duplicates")
            ext in setOf("jpg","jpeg","png","webp","gif","heic","bmp") -> t("images")
            ext in videoExts -> t("videos")
            ext in setOf("pdf","doc","docx","xls","xlsx","ppt","pptx","txt","odt") -> t("documents")
            ext in setOf("apk","apks","xapk") -> t("apks")
            ext in setOf("zip","rar","7z","tar","gz","tgz","xz") -> t("archives")
            else -> t("other_files")
        }
    }
    private fun showResults(results: List<Found>, group: String? = null,
        preserveSelection: Boolean = true) {
        cleanGroup = group; cleanReveal = null
        checks.clear()
        // Prune: resta selezionato solo cio' che e' nei risultati
        // correnti (preserveSelection=false forza azzeramento esplicito).
        if (!preserveSelection && group == null && results.isEmpty())
            cleanSelectedPaths.clear()
        else {
            val current = results.map { it.file.absolutePath }.toSet()
            cleanSelectedPaths.retainAll(current)
        }
        overlay.removeAllViews(); hideFab(); content.removeAllViews()
        if (group == null && results.isNotEmpty()) {
            content.addView(label("${results.size} ${t("clean_analyzed")} \u2022 ${results.count { it.flagged }} ${t("clean_flagged")} \u2022 ${fmt(results.filter { it.flagged }.sumOf { it.file.length() })} ${t("recoverable")}", 18f, ink, true))
            if (scanTruncated) content.addView(label(t("scan_partial"), 13f, muted).apply { setPadding(0, dp(4), 0, 0) })
            content.addView(label(t("tap_category"), 14f, muted)
                .apply { setPadding(0, dp(4), 0, dp(14)) })
            val groups = results.groupBy { cleanCategory(it) }
                .entries.sortedByDescending { e -> e.value.sumOf { it.file.length() } }
            for ((name, items) in groups) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = rounded(cardBg, 16); setPadding(dp(16), dp(16), dp(16), dp(16))
                    pressFeedback(this)
                    setOnClickListener { haptic(this); showResults(results, name) }
                }
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(label("${items.size} $name", 17f, ink, true).apply { maxLines = 1 })
                texts.addView(label(fmt(items.sumOf { it.file.length() }) + if (name == t("certain_duplicates")) " " + t("recoverable") else "", 13f, muted).apply { maxLines = 1 })
                row.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
                row.addView(label("›", 24f, muted))
                content.addView(row, lp().apply { bottomMargin = dp(8) })
            }
            return
        }
        val shown = if (group == null) results else results.filter { cleanCategory(it) == group }
        if (results.isEmpty()) {
            val c = card()
            c.addView(label(t("nothing_clean"), 18f, ink, true))
            c.addView(label(t("nothing_clean_sub"), 14f, muted)
                .apply { setPadding(0, dp(6), 0, 0) })
            content.addView(c); return
        }
        content.addView(label("${results.size} ${t("clean_analyzed")} \u2022 ${results.count { it.flagged }} ${t("clean_flagged")} \u2022 ${fmt(results.filter { it.flagged }.sumOf { it.file.length() })} ${t("recoverable")}", 18f, ink, true))
            if (scanTruncated) content.addView(label(t("scan_partial"), 13f, muted).apply { setPadding(0, dp(4), 0, 0) })
        content.addView(label(t("select_trash_note"), 14f, muted)
            .apply { setPadding(0, dp(4), 0, dp(14)) })
        if (group != null) content.addView(btn("‹ " + t("categories_word"), cardBg, ink) { showResults(results) },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
        fun cleanRow(item: Found): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = rounded(cardBg, 16); setPadding(dp(12), dp(12), dp(14), dp(12))
            }
            val startOn = item.file.absolutePath in cleanSelectedPaths
            val cb = label(if (startOn) "●" else "○", 26f, if (startOn) gold else muted, true).apply {
                gravity = Gravity.CENTER; minimumWidth = dp(48); minimumHeight = dp(48)
                setPadding(0, 0, dp(4), 0); tag = startOn
            }
            checks.add(cb to item); row.addView(cb)
            val thumb = ImageView(this).apply {
                setImageResource(iconFor(item.file)); setColorFilter(folderTint(item.file))
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(12) }
                isLongClickable = true
                contentDescription = item.file.name
                setOnLongClickListener {
                    haptic(this, android.view.HapticFeedbackConstants.LONG_PRESS)
                    showCleanPreview(item, shown)
                    true
                }
            }
            row.addView(thumb); loadThumb(item.file, thumb)
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(item.file.name, 15f, ink).apply { maxLines = 2 })
            texts.addView(label("${fmt(item.file.length())} • ${item.reason}", 13f, muted).apply { maxLines = 2 })
            texts.addView(label(item.file.parent ?: "", 12f, muted).apply { maxLines = 1 })
            row.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
            row.addView(dotsButton(item.file, "clean"))
            fun toggle(withHaptic: Boolean = true) {
                val on = !(cb.tag as Boolean); cb.tag = on
                if (on) cleanSelectedPaths.add(item.file.absolutePath)
                else cleanSelectedPaths.remove(item.file.absolutePath)
                cb.text = if (on) "●" else "○"
                cb.setTextColor(if (on) gold else muted)
                if (withHaptic) haptic(row)
                cleanSelectionBar(results, group, shown)
            }
            row.contentDescription = item.file.name + ", " +
                fmt(item.file.length()) + ", " + item.reason +
                if (item.file.absolutePath in cleanSelectedPaths)
                    ", " + t("selected_word") else ""
            row.isSelected = item.file.absolutePath in cleanSelectedPaths
            row.isClickable = true; row.isFocusable = true
            pressFeedback(row)
            row.setOnClickListener { toggle() }
            // Coerenza: pressione lunga sulla riga = selezione, come in
            // File. Anteprima zoom resta sulla miniatura, opzioni da \u22ee.
            row.setOnLongClickListener {
                haptic(row, android.view.HapticFeedbackConstants.LONG_PRESS)
                toggle(withHaptic = false)
                true
            }
            return row
        }
        // Paginazione Pulizia: al massimo 60 righe per volta. Con migliaia di
        // file, creare tutte le righe (e miniature) insieme faceva crashare
        // i telefoni poco potenti; "Mostra altri" aggiunge il blocco dopo.
        // La selezione e' per percorso, quindi Seleziona tutto vale per
        // l'intera categoria anche se le righe non sono ancora caricate.
        var shownCount = 0
        lateinit var moreBtn: Button
        fun addChunk() {
            val end = minOf(shownCount + 60, shown.size)
            for (i in shownCount until end)
                content.addView(cleanRow(shown[i]), lp().apply { bottomMargin = dp(8) })
            shownCount = end
            if (shownCount < shown.size) {
                moreBtn.text = "${t("show_more")} (${shown.size - shownCount})"
                content.addView(moreBtn, lp().apply { bottomMargin = dp(8) })
            }
            cleanSelectionBar(results, group, shown)
            content.post { pumpThumbs(true) }
        }
        moreBtn = btn("", cardBg, ink) { content.removeView(moreBtn); addChunk() }
        addChunk()
        cleanReveal = { path ->
            val idx = shown.indexOfFirst { it.file.absolutePath == path }
            while (idx >= 0 && shownCount <= idx && shownCount < shown.size) {
                content.removeView(moreBtn); addChunk()
            }
        }
    }
    private fun showCleanPreview(item: Found, shown: List<Found>) {
        // Video: lettore interno vero (play/pausa/seek/schermo intero),
        // con Sposta nel cestino come le altre anteprime Pulizia.
        if (isVideoFile(item.file)) {
            val videos = shown.filter { isVideoFile(it.file) && it.file.exists() }
                .map { it.file }
            playVideo(item.file, videos.ifEmpty { listOf(item.file) },
                onTrashed = { trashed ->
                    lastScan = lastScan?.filter { it.file.absolutePath != trashed.absolutePath }
                    cleanSelectedPaths.remove(trashed.absolutePath)
                    invalidateCache()
                    if (tab == "pulizia" && lastScan != null)
                        showResults(lastScan!!, cleanGroup, preserveSelection = true)
                },
                beforeTrash = { f ->
                    cleanItemByPath(f.absolutePath)?.let { revalidateCleanItem(it) } ?: false
                })
            return
        }
        // Swipe tra le immagini della stessa categoria Pulizia; per gli
        // altri file anteprima singola, sempre con Sposta nel cestino.
        val images = shown.filter { isImageFile(it.file) && it.file.exists() }
        val items = if (isImageFile(item.file) &&
            images.any { it.file.absolutePath == item.file.absolutePath }) images
            else listOf(item)
        val start = items.indexOfFirst { it.file.absolutePath == item.file.absolutePath }
            .coerceAtLeast(0)
        showViewer(items, start,
            onTrashed = { file ->
                lastScan = lastScan?.filter { it.file.absolutePath != file.absolutePath }
                cleanSelectedPaths.remove(file.absolutePath)
                invalidateCache()
            },
            onClose = { trashed, current ->
                if (trashed && tab == "pulizia" && lastScan != null)
                    showResults(lastScan!!, cleanGroup, preserveSelection = true)
                if (current != null) scrollToFileRow(current.absolutePath)
            })
    }
    private fun decodeCleanPreview(f: File, maxDim: Int = 1280): android.graphics.Bitmap? {
        if (f.length() > 32L * 1024 * 1024) return null
        val ext = f.extension.lowercase(Locale.ROOT)
        return try {
            when {
                ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic") -> {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                }
                ext in videoExts -> {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(f.absolutePath)
                        val frame = r.getFrameAtTime(1000000,
                            android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (frame == null) null else {
                            val scale = minOf(maxDim.toFloat() / frame.width, maxDim.toFloat() / frame.height, 1f)
                            if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(frame,
                                maxOf(1, (frame.width * scale).toInt()),
                                maxOf(1, (frame.height * scale).toInt()), true) else frame
                        }
                    } finally { r.release() }
                }
                ext == "pdf" -> {
                    val fd = android.os.ParcelFileDescriptor.open(f,
                        android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                    val renderer = android.graphics.pdf.PdfRenderer(fd)
                    try {
                        val page = renderer.openPage(0)
                        try {
                            val width = 800
                            val height = (width.toFloat() * page.height / maxOf(1, page.width))
                                .toInt().coerceIn(400, 1280)
                            val b = android.graphics.Bitmap.createBitmap(width, height,
                                android.graphics.Bitmap.Config.ARGB_8888)
                            b.eraseColor(android.graphics.Color.WHITE)
                            page.render(b, null, null,
                                android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        } finally { page.close() }
                    } finally { renderer.close(); fd.close() }
                }
                ext in setOf("mp3", "m4a", "flac", "ogg", "wav", "aac", "opus") -> {
                    val r = android.media.MediaMetadataRetriever()
                    try {
                        r.setDataSource(f.absolutePath)
                        val pic = r.embeddedPicture
                        if (pic == null) null else {
                            val bounds = android.graphics.BitmapFactory.Options()
                                .apply { inJustDecodeBounds = true }
                            android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.size, bounds)
                            var sample = 1
                            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
                            android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.size,
                                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                        }
                    } finally { r.release() }
                }
                ext == "apk" -> {
                    val info = packageManager.getPackageArchiveInfo(f.absolutePath, 0)
                    info?.applicationInfo?.let { ai ->
                        ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath
                        val d = ai.loadIcon(packageManager)
                        val b = android.graphics.Bitmap.createBitmap(384, 384,
                            android.graphics.Bitmap.Config.ARGB_8888)
                        val canvas = android.graphics.Canvas(b)
                        d.setBounds(0, 0, 384, 384); d.draw(canvas); b
                    }
                }
                else -> null
            }
        } catch (e: OutOfMemoryError) { thumbCache.evictAll(); null }
        catch (e: Exception) { null }
    }
    private fun enablePinchZoom(iv: ImageView, bmp: android.graphics.Bitmap,
        onSwipe: ((Int) -> Unit)? = null) {
        iv.post {
            val vw = iv.width.toFloat(); val vh = iv.height.toFloat()
            if (vw <= 0f || vh <= 0f || bmp.width <= 0 || bmp.height <= 0) return@post
            val baseScale = minOf(vw / bmp.width, vh / bmp.height)
            var scale = baseScale
            val matrix = android.graphics.Matrix()
            matrix.setScale(baseScale, baseScale)
            matrix.postTranslate((vw - bmp.width * baseScale) / 2f,
                (vh - bmp.height * baseScale) / 2f)
            iv.scaleType = ImageView.ScaleType.MATRIX
            iv.imageMatrix = matrix
            fun clamp() {
                val values = FloatArray(9); matrix.getValues(values)
                val scaledW = bmp.width * scale; val scaledH = bmp.height * scale
                val tx = values[android.graphics.Matrix.MTRANS_X]
                val ty = values[android.graphics.Matrix.MTRANS_Y]
                val targetX = if (scaledW <= vw) (vw - scaledW) / 2f
                    else tx.coerceIn(vw - scaledW, 0f)
                val targetY = if (scaledH <= vh) (vh - scaledH) / 2f
                    else ty.coerceIn(vh - scaledH, 0f)
                matrix.postTranslate(targetX - tx, targetY - ty)
                iv.imageMatrix = matrix
            }
            val detector = android.view.ScaleGestureDetector(this,
                object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(detector: android.view.ScaleGestureDetector): Boolean {
                        val newScale = (scale * detector.scaleFactor)
                            .coerceIn(baseScale, baseScale * 6f)
                        val ratio = newScale / scale
                        matrix.postScale(ratio, ratio, detector.focusX, detector.focusY)
                        scale = newScale
                        clamp()
                        return true
                    }
                })
            var lastX = 0f; var lastY = 0f; var downX = 0f; var downY = 0f
            iv.isClickable = true
            iv.setOnTouchListener { view, event ->
                detector.onTouchEvent(event)
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        lastX = event.x; lastY = event.y; downX = event.x; downY = event.y
                    }
                    android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                        lastX = event.getX(0); lastY = event.getY(0)
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (!detector.isInProgress && event.pointerCount == 1 && scale > baseScale * 1.01f) {
                            matrix.postTranslate(event.x - lastX, event.y - lastY)
                            clamp()
                        }
                        lastX = event.x; lastY = event.y
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        // Swipe laterale solo a zoom base: se zoomata, il
                        // trascinamento sposta l'immagine e non cambia foto.
                        if (onSwipe != null && scale <= baseScale * 1.05f) {
                            val dx = event.x - downX; val dy = event.y - downY
                            if (kotlin.math.abs(dx) > dp(56) &&
                                kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f)
                                onSwipe(if (dx < 0) 1 else -1)
                        }
                        view.performClick()
                    }
                    android.view.MotionEvent.ACTION_CANCEL -> view.performClick()
                }
                true
            }
        }
    }
    /**
     * P0 risultati stantii: riverifica subito prima del cestino.
     * - file esistente, size/mtime identici allo snapshot di scansione;
     * - duplicato: keeper ancora presente, invariato, e hash completi di
     *   duplicato e keeper ancora uguali all'hash di scansione;
     * - soglie Pulizia invariate dalla scansione.
     * Chiamare da thread (hash su file grandi).
     */
    private fun revalidateCleanItem(item: Found,
        hashCache: MutableMap<String, String?>? = null): Boolean {
        // Cache hash per batch: lo stesso keeper viene riverificato per
        // ogni duplicato selezionato; chiave path+size+mtime, cosi' un
        // file cambiato nel frattempo non riusa l'hash vecchio.
        fun hashOf(file: File): String? {
            if (hashCache == null) return DuplicateFinder.fullHashStable(file)
            val key = file.absolutePath + "|" + file.length() + "|" + file.lastModified()
            return if (hashCache.containsKey(key)) hashCache[key]
                else DuplicateFinder.fullHashStable(file).also { hashCache[key] = it }
        }
        return try {
            if (lastScanBigMb != -1 &&
                (lastScanBigMb != bigFileMb || lastScanOldDays != oldDays)) return false
            val f = item.file
            if (!f.isFile) return false
            if (item.scanSize < 0 || f.length() != item.scanSize ||
                f.lastModified() != item.scanMtime) return false
            if (item.duplicate) {
                val keeperPath = item.keeperPath ?: return false
                val keeper = File(keeperPath)
                if (!keeper.isFile) return false
                if (keeper.length() != item.keeperSize ||
                    keeper.lastModified() != item.keeperMtime) return false
                val expected = item.duplicateHash ?: return false
                if (hashOf(f) != expected) return false
                if (hashOf(keeper) != expected) return false
            }
            true
        } catch (e: Exception) { false }
    }
    private fun cleanItemByPath(path: String): Found? =
        lastScan?.firstOrNull { it.file.absolutePath == path }

    private fun cleanSelectionBar(results: List<Found>, group: String?, shown: List<Found>) {
        if (shown.isEmpty()) { overlay.removeAllViews(); hideFab(); return }
        val selCount = shown.count { it.file.absolutePath in cleanSelectedPaths }
        // P0: "Seleziona tutto" in Pulizia includeva keeper e file non
        // segnalati. Ora seleziona solo i segnalati, keeper esclusi;
        // la selezione manuale resta possibile con avviso in conferma.
        val flaggedShown = shown.filter { it.flagged && !it.keeper }
        val allFlaggedSelected = flaggedShown.isNotEmpty() &&
            flaggedShown.all { it.file.absolutePath in cleanSelectedPaths }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(cardBg, 16); setPadding(dp(12), dp(8), dp(12), dp(8))
            elevation = dp(12).toFloat()
        }
        bar.addView(label("$selCount ${t("selected_word")}", 13f, ink, true).apply {
            maxLines = 1
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(btn(
            if (allFlaggedSelected) t("deselect_flagged") else t("select_flagged"), accentSoft, ink) {
            if (flaggedShown.isEmpty()) return@btn
            if (!allFlaggedSelected) cleanSelectedPaths.addAll(flaggedShown.map { it.file.absolutePath })
            else cleanSelectedPaths.removeAll(flaggedShown.map { it.file.absolutePath }.toSet())
            for ((cb, item) in checks) {
                val on = item.file.absolutePath in cleanSelectedPaths
                cb.tag = on; cb.text = if (on) "●" else "○"
                cb.setTextColor(if (on) gold else muted)
            }
            cleanSelectionBar(results, group, shown)
        }.apply {
            textSize = 13f; minHeight = dp(48); minimumHeight = dp(48); maxLines = 1
            setPadding(dp(6), dp(8), dp(6), dp(8))
            alpha = if (flaggedShown.isEmpty()) 0.45f else 1f
        }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; rightMargin = dp(8) })
        bar.addView(btn(t("move_to_trash"), gold, onGold) { moveCheckedToTrash(shown) }.apply {
            textSize = 13f; minHeight = dp(48); minimumHeight = dp(48); maxLines = 1
            setPadding(dp(6), dp(8), dp(6), dp(8))
            alpha = if (selCount == 0) 0.45f else 1f
        }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        overlay.removeAllViews(); hideFab()
        animateOverlay("clean", bar)
        overlay.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = barBottomMargin(70)
        })
    }
    // Cestino: .KryloManagerTrash (prima .KryloTrash/.SpazioLiberoTrash, vecchi nomi app).
    // Migrazione una volta al primo uso: sposta tutto il contenuto della
    // vecchia cartella nella nuova senza perdere nulla (collisioni con
    // suffisso " (n)", copia verificata se rename fallisce), poi rimuove
    // la vecchia cartella solo se vuota. Se qualcosa fallisce, il file
    // resta nella vecchia cartella e la migrazione riprova al prossimo uso.
    @Volatile private var trashMigrated = false
    private fun trashDir(): File {
        val dir = File(Environment.getExternalStorageDirectory(), ".KryloManagerTrash").apply { mkdirs() }
        // .nomedia: il contenuto del cestino non deve essere indicizzato
        // da galleria/altri manager come se fosse ancora in libreria.
        try {
            val nm = File(dir, ".nomedia")
            if (!nm.exists()) nm.createNewFile()
        } catch (e: Exception) { }
        if (!trashMigrated) synchronized(this) {
            if (!trashMigrated) {
                var allOk = true
                for (oldName in listOf(".KryloTrash", ".SpazioLiberoTrash")) {
                    val old = File(Environment.getExternalStorageDirectory(), oldName)
                    if (old.isDirectory) {
                        if (!migrateTrash(old, dir)) allOk = false
                        if ((old.listFiles()?.isEmpty() == true)) old.delete()
                    }
                }
                trashMigrated = allOk
            }
        }
        return dir
    }
    private fun migrateTrash(from: File, to: File): Boolean {
        // P0: stesso spostamento sicuro del cestino (lock, nome libero
        // senza sovrascrivere, copia ricorsiva verificata, niente
        // parziali con nome definitivo). Le cartelle non vengono più
        // ricreate vuote né i file verificati solo per lunghezza.
        var ok = true
        for (f in from.listFiles() ?: return true) {
            if (SafeFileOps.moveToUnique(f, to, f.name) == null) ok = false
        }
        return ok
    }
    private fun moveToTrash(file: File): Boolean {
        if (!SafeFileOps.existsNoFollow(file)) return false
        val originalPath = file.absolutePath
        // P0: scelta nome + commit sotto lock in SafeFileOps; collisioni
        // con un altro spostamento simultaneo non sovrascrivono nulla e
        // una copia parziale non resta mai con nome definitivo.
        val dest = SafeFileOps.moveToUnique(file, trashDir(), file.name)
        val ok = dest != null && !SafeFileOps.existsNoFollow(file)
        if (ok && dest != null) {
            // Origine per il ripristino nella cartella di provenienza.
            prefs.edit().putString("trash_origin_" + dest.name,
                file.parentFile?.absolutePath ?: "").apply()
        }
        // Il file non e' piu' al percorso originale: via la riga
        // MediaStore, cosi' galleria/altri manager non lo vedono piu'.
        if (ok) notifyMediaRemoved(listOf(originalPath))
        return ok
    }
    /** Ripristino dal cestino nella cartella di origine (Download se
     *  sconosciuta, es. file cestinati da versioni vecchie). */
    private fun restoreFromTrash(f: File) {
        beginOperation()
        thread {
            var dest: File? = null
            var ok = false
            withFileOperationLock {
                val origin = prefs.getString("trash_origin_" + f.name, null)
                val originDir = origin?.let { File(it) }
                val destDir = if (originDir != null && originDir.isDirectory)
                    originDir
                else Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS)
                dest = SafeFileOps.moveToUnique(f, destDir, f.name)
                ok = dest != null && !SafeFileOps.existsNoFollow(f)
                if (ok) prefs.edit().remove("trash_origin_" + f.name).apply()
            }
            endOperation()
            runOnUiThread {
                if (ok && dest != null) {
                    notifyMediaAdded(listOf(dest.absolutePath))
                    invalidateCache(); toast(t("restored"))
                } else toast(t("restore_fail"))
                showTrash()
            }
        }
    }
    private fun moveCheckedToTrash(shown: List<Found>) {
        val sel = shown.filter { it.file.absolutePath in cleanSelectedPaths }
        if (sel.isEmpty()) { toast(t("select_one")); return }
        // P0: selezione manuale di keeper/non segnalati = avviso esplicito.
        val risky = sel.any { it.keeper || !it.flagged }
        val message = "${sel.size} ${t("files_word")}, " +
            "${fmt(sel.sumOf { it.file.length() })}. ${t("restore_note")}" +
            if (risky) "\n\n" + t("clean_keeper_warn") else ""
        dialog().setTitle(t("move_trash_q"))
            .setMessage(message)
            .setPositiveButton(t("move")) { _, _ ->
                beginOperation()
                thread {
                    var moved = 0
                    var stale = 0
                    withFileOperationLock {
                    try {
                        val hashCache = mutableMapOf<String, String?>()
                        for (item in sel) {
                            if (operationCancelled()) break
                            // Riverifica immediatamente prima: se il file
                            // (o il keeper) è cambiato dopo l'analisi, non
                            // si cestina sulla base di dati vecchi.
                            if (!revalidateCleanItem(item, hashCache)) { stale++; continue }
                            if (moveToTrash(item.file)) moved++ else stale++
                        }
                    } finally { endOperation() }
                    }
                    runOnUiThread {
                        purgeReferences(sel.map { it.file.absolutePath })
                        overlay.removeAllViews(); hideFab(); checks.clear()
                        toast("$moved ${t("moved_trash")}")
                        if (stale > 0) toast(t("clean_stale_skipped"), true)
                        startScan()
                    }
                }
            }.setNegativeButton(t("cancel"), null).show()
    }

    // ---------- CESTINO ----------
    private fun showTrash() {
        content.removeAllViews(); overlay.removeAllViews(); hideFab()
        val files = (trashDir().listFiles() ?: emptyArray())
            .filter { it.name != ".nomedia" }
            .sortedByDescending { it.lastModified() }
        if (files.isEmpty()) {
            val c = card()
            c.addView(label(t("empty_trash_title"), 18f, ink, true))
            c.addView(label(t("empty_trash_sub"), 14f, muted)
                .apply { setPadding(0, dp(6), 0, 0) })
            content.addView(c); return
        }
        content.addView(label("${files.size} ${t("files_word")} • ${fmt(files.sumOf { it.length() })}", 18f, ink, true))
        content.addView(label(t("trash_hint"), 14f, muted)
            .apply { setPadding(0, dp(4), 0, dp(14)) })
        displayedFiles = files
        var trashShown = 0
        lateinit var trashMoreBtn: Button
        fun addTrashChunk() {
            val end = minOf(trashShown + 100, files.size)
            for (f in files.subList(trashShown, end)) {
            val rowWrap = fileRow(f, menuContext = "trash")
            val row = rowWrap.getChildAt(0)
            // Cestino: niente selezione, pressione lunga = elimina per
            // sempre con conferma (come dice trash_hint), opzioni da \u22ee.
            row.setOnLongClickListener {
                haptic(row, android.view.HapticFeedbackConstants.LONG_PRESS)
                dialog().setTitle(t("delete_forever_q"))
                    .setMessage(f.name)
                    .setPositiveButton(t("delete")) { _, _ ->
                        beginOperation()
                        thread {
                            val gone = deleteForeverReal(f)
                            endOperation()
                            runOnUiThread {
                                toast(if (gone) t("done") else t("share_fail") + ": " + f.name)
                                invalidateCache(); showTrash()
                            }
                        }
                    }.setNegativeButton(t("cancel"), null).show()
                true
            }
            row.setOnClickListener {
                haptic(row)
                restoreFromTrash(f)
            }
            content.addView(rowWrap)
            }
            trashShown = end
            if (trashShown < files.size) {
                trashMoreBtn.text = t("show_more") + " (${files.size - trashShown})"
                content.addView(trashMoreBtn, lp().apply { bottomMargin = dp(8) })
            }
        }
        trashMoreBtn = btn("", cardBg, ink) {
            content.removeView(trashMoreBtn); addTrashChunk()
        }.apply { minHeight = dp(48); minimumHeight = dp(48) }
        addTrashChunk()
        trashBar(files.toList())
    }
    // Barra fissa Cestino sopra la navigazione: Svuota sempre raggiungibile,
    // mai in fondo alla lista (come Pulizia). Ripristino/eliminazione singoli
    // restano tocco/pressione lunga sulla riga: non esistono azioni sui
    // selezionati nel Cestino, quindi nessuna altra azione da fissare.
    private fun trashBar(files: List<File>) {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(cardBg, 16); setPadding(dp(12), dp(8), dp(12), dp(8))
            elevation = dp(12).toFloat()
        }
        bar.addView(label("${files.size} ${t("files_word")} \u2022 ${fmt(files.sumOf { it.length() })}", 13f, ink, true).apply {
            maxLines = 1
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(btn(t("empty_trash_btn"), gold, onGold) {
            dialog().setTitle(t("empty_trash_q"))
                .setMessage("${files.size} ${t("files_word")}, ${fmt(files.sumOf { it.length() })}: ${t("deleted_forever")}.")
                .setPositiveButton(t("empty_btn")) { _, _ ->
                    beginOperation()
                    thread {
                        // delete() semplice falliva in silenzio sulle
                        // cartelle non vuote: ora ricorsivo e verificato.
                        var goneCount = 0
                        for (f in files) {
                            if (operationCancelled()) break
                            if (deleteForeverReal(f)) goneCount++
                        }
                        endOperation()
                        runOnUiThread {
                            purgeReferences(files.map { it.absolutePath })
                            files.forEach {
                                prefs.edit().remove("trash_origin_" + it.name).apply()
                            }
                            invalidateCache()
                            toast(if (goneCount == files.size)
                                "$goneCount ${t("files_word")} ${t("deleted_forever")}"
                                else "$goneCount/${files.size} ${t("deleted_forever")}")
                            showTrash()
                        }
                    }
                }.setNegativeButton(t("cancel"), null).show()
        }.apply {
            textSize = 13f; minHeight = dp(48); minimumHeight = dp(48); maxLines = 1
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        overlay.removeAllViews(); hideFab()
        animateOverlay("trash", bar)
        overlay.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = barBottomMargin(70)
        })
    }

    // ---------- IMPOSTAZIONI ----------
    private fun settingRow(title: String, sub: String, click: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 16); setPadding(dp(16), dp(14), dp(16), dp(14))
            minimumHeight = dp(56)
            contentDescription = title + ". " + sub
            isClickable = true; isFocusable = true
            pressFeedback(this)
            setOnClickListener { haptic(this); click() }
        }
        row.addView(label(title, 16f, ink).apply { maxLines = 2 })
        row.addView(label(sub, 13f, muted).apply { maxLines = 3; setPadding(0, dp(2), 0, 0) })
        content.addView(row, lp().apply { bottomMargin = dp(8) })
    }
    private fun toggleRow(title: String, sub: String, key: String, def: Boolean) {
        val on = prefBool(key, def)
        settingRow((if (on) "● " else "○ ") + title, sub) {
            setPrefBool(key, !on)
            if (key == "fast_scroll" && ::scrollView.isInitialized)
                scrollView.isVerticalScrollBarEnabled = !on
            showSettings()
        }
    }
    // Stato root mostrato in Permessi e ROOT: per Shizuku/Sui letto
    // dal vivo, per SU dalla preferenza aggiornata a ogni verifica o
    // operazione privilegiata riuscita. Spunta sempre a destra.
    private fun rootStatusNow(): String =
        if (accessType() != "su") {
            if (shizukuReady()) "active"
            else if (try { Shizuku.pingBinder() } catch (e: Exception) { false }) "denied" else "none"
        } else prefs.getString("root_status", "unknown") ?: "unknown"
    private fun rootStatusLabel(): String = when (rootStatusNow()) {
        "active" -> t("root_status_active").removePrefix("\u2713 ").trim() + " \u2713"
        "denied" -> t("root_status_denied")
        "none" -> t("root_status_none")
        else -> t("root_status_unknown")
    }
    private var lastRootRecheckAt = 0L
    // Rientro nell'app (es. dopo aver concesso in KernelSU/Magisk):
    // riverifica silenziosa SU, throttled, solo se operazioni attive.
    private fun silentRootRecheck() {
        if (accessType() != "su" || !prefBool("root_ops", false)) return
        if (prefs.getString("root_status", "unknown") == "active") return
        val now = System.currentTimeMillis()
        if (now - lastRootRecheckAt < 10_000) return
        lastRootRecheckAt = now
        thread {
            val res = execPrivileged("id")
            val active = res?.first == 0 && (res.second.contains("uid=0"))
            if (active) {
                prefs.edit().putString("root_status", "active").apply()
                runOnUiThread { if (tab == "impostazioni") showSettings() }
            }
        }
    }
    private fun setAppIconMode(mode: String) {
        prefs.edit().putString("app_icon", mode).apply()
        val pm = packageManager
        val staticAlias = android.content.ComponentName(this, "$packageName.LauncherStatic")
        val dynamicAlias = android.content.ComponentName(this, "$packageName.LauncherDynamic")
        val dynamic = mode == "dinamica"
        // Abilita prima il nuovo alias, poi disabilita l'altro: mai doppia
        // icona stabile e mai zero icone se il processo muore in mezzo.
        pm.setComponentEnabledSetting(if (dynamic) dynamicAlias else staticAlias,
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            android.content.pm.PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(if (dynamic) staticAlias else dynamicAlias,
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            android.content.pm.PackageManager.DONT_KILL_APP)
        toast(t("app_icon_changed"), true)
        showSettings()
    }

    private fun showSettings() {
        // Tracker 16/12: mantieni posizione dopo ogni operazione.
        if (tab == "impostazioni" && ::scrollView.isInitialized && !rebuildingSettings && content.childCount > 0)
            settingsScrollY = scrollView.scrollY
        rebuildingSettings = true
        overlay.removeAllViews(); hideFab()
        content.removeAllViews()
        scrollView.post {
            scrollView.scrollTo(0, settingsScrollY)
            rebuildingSettings = false
        }
        sectionTitle(t("appearance"))
        settingRow(t("theme") + ": " + when (themeMode) {
            "chiaro" -> t("theme_light"); "scuro" -> t("theme_dark"); else -> t("theme_system")
        }, "Monet / Material You") {
            val modes = listOf("sistema" to t("theme_system"), "chiaro" to t("theme_light"), "scuro" to t("theme_dark"))
            sheetMenu(t("theme"), modes.map { (if (it.first == themeMode) "✓ " else "") + it.second }) { w ->
                themeMode = modes[w].first; recreate()
            }
        }
        settingRow(t("app_icon") + ": " + if (prefs.getString("app_icon", "statica") == "dinamica") t("icon_dynamic") else t("icon_static"), t("app_icon_sub")) {
            val opts = listOf("statica" to t("icon_static"), "dinamica" to t("icon_dynamic"))
            val cur = prefs.getString("app_icon", "statica")
            sheetMenu(t("app_icon"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                setAppIconMode(opts[w].first)
            }
        }
        settingRow(t("language_title"), t("system_word") + ", Italiano, English, Español, Français, Deutsch, Português") {
            val langs = listOf("sistema" to t("system_word"), "it" to "Italiano", "en" to "English",
                "es" to "Español", "fr" to "Français", "de" to "Deutsch", "pt" to "Português")
            val cur = prefs.getString("language", "sistema")
            sheetMenu(t("language_title"), langs.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("language", langs[w].first).apply(); recreate()
            }
        }
        sectionTitle(t("clean"))
        settingRow("${t("big_threshold")}: $bigFileMb MB", t("tap_change")) {
            chooseNumber(t("big_threshold_title"), listOf(20, 50, 100, 200, 500), bigFileMb) { bigFileMb = it; showSettings() }
        }
        settingRow("${t("old_downloads")}: $oldDays ${t("days")}", t("tap_change")) {
            chooseNumber(t("old_downloads_title"), listOf(30, 90, 180, 365), oldDays) { oldDays = it; showSettings() }
        }
        settingRow(if (showHidden) t("hidden_on") else t("hidden_off"),
            if (showHidden) t("hidden_tap_hide") else t("hidden_tap_show")) {
            showHidden = !showHidden; showSettings()
        }

        sectionTitle(t("general"))
        toggleRow(t("confirm_overwrite_t"), t("confirm_overwrite_sub"), "confirm_overwrite", true)
        toggleRow(t("delete_after_zip"), t("delete_after_zip_sub"), "delete_after_zip", false)
        toggleRow(t("paste_interactive"), t("paste_interactive_sub"), "paste_interactive", true)
        toggleRow(t("confirm_interrupt"), t("confirm_interrupt_sub"), "confirm_interrupt", true)
        settingRow(t("back_action") + ": " + when (prefs.getString("back_action", "up")) {
            "home" -> t("back_home"); "exit" -> t("back_exit"); else -> t("parent_folder")
        }, t("back_action_sub")) {
            val opts = listOf("up" to t("parent_folder"), "home" to t("back_home"), "exit" to t("back_exit"))
            val cur = prefs.getString("back_action", "up")
            sheetMenu(t("back_action"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("back_action", opts[w].first).apply(); showSettings()
            }
        }
        toggleRow(t("archive_folder_dedicated"), t("archive_folder_dedicated_sub"), "archive_folder_enabled", false)
        settingRow(t("archive_folder_row"), prefs.getString("archive_folder", "/storage/emulated/0/archives") ?: "") {
            val base = Environment.getExternalStorageDirectory()
            val places = listOf(
                t("internal") + "/archives" to File(base, "archives"),
                "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                t("documents") to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                t("internal") to base
            )
            sheetMenu(t("archive_folder_row"), places.map { it.first } + t("custom_path")) { w ->
                if (w < places.size) {
                    prefs.edit().putString("archive_folder", places[w].second.absolutePath).putBoolean("archive_folder_enabled", true).apply(); showSettings()
                } else {
                    val input = EditText(this).apply {
                        setText(prefs.getString("archive_folder", "/storage/emulated/0/archives"))
                    }
                    styleInput(input)
                    dialog().setTitle(t("archive_folder_path")).setView(input)
                        .setPositiveButton("OK") { _, _ ->
                            val path = input.text.toString().trim()
                            if (path.isNotEmpty()) prefs.edit().putString("archive_folder", path).putBoolean("archive_folder_enabled", true).apply()
                            showSettings()
                        }.setNegativeButton(t("cancel"), null).show()
                }
            }
        }
        sectionTitle(t("interface_word"))
        toggleRow(t("animations"), t("animations_sub"), "animations", true)
        toggleRow(t("fast_scroll"), t("fast_scroll_sub"), "fast_scroll", true)
        settingRow(t("font_size") + ": " + when (prefs.getString("font_size", "normale")) {
            "piccola" -> t("size_small"); "grande" -> t("size_large"); else -> t("size_normal")
        }, t("font_size_sub")) {
            val opts = listOf("piccola" to t("size_small"), "normale" to t("size_normal"), "grande" to t("size_large"))
            val cur = prefs.getString("font_size", "normale")
            sheetMenu(t("font_size"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("font_size", opts[w].first).apply(); recreate()
            }
        }
        settingRow(t("list_size") + ": " + if (compactList()) t("size_compact") else t("size_normal"),
            t("list_size_sub")) {
            val opts = listOf("normale" to t("size_normal"), "compatta" to t("size_compact"))
            val cur = prefs.getString("list_density", "normale")
            sheetMenu(t("list_size"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("list_density", opts[w].first).apply(); showSettings()
            }
        }
        toggleRow(t("fab_transparent"), t("fab_transparent_sub"), "fab_transparent", false)
        settingRow(t("folder_color") + ": " + when (prefs.getString("folder_color", "monet")) {
            "azzurro" -> t("color_blue"); "verde" -> t("color_green"); "arancio" -> t("color_orange"); else -> "Monet"
        }, if (prefs.getString("icon_theme", "piatto") == "piatto") t("folder_color_sub")
           else t("folder_color_sub") + " \u2014 " + t("icon_theme") + ": " +
               if (prefs.getString("icon_theme", "piatto") == "minimal") t("icon_minimal") else "Monet") {
            val opts = listOf("monet" to "Monet", "azzurro" to t("color_blue"), "verde" to t("color_green"), "arancio" to t("color_orange"))
            val cur = prefs.getString("folder_color", "monet")
            sheetMenu(t("folder_color"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("folder_color", opts[w].first).apply(); showSettings()
            }
        }
        settingRow(t("icon_theme") + ": " + when (prefs.getString("icon_theme", "piatto")) {
            "monet" -> "Monet"; "minimal" -> t("icon_minimal"); else -> t("icon_flat")
        }, t("icon_theme_sub")) {
            val opts = listOf("piatto" to t("icon_flat"), "monet" to "Monet", "minimal" to t("icon_minimal"))
            val cur = prefs.getString("icon_theme", "piatto")
            sheetMenu(t("icon_theme"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("icon_theme", opts[w].first).apply(); showSettings()
            }
        }
        settingRow(t("view_mode") + ": " + if (gridMode()) t("view_grid") else t("view_list"),
            t("view_mode_sub")) {
            val opts = listOf("elenco" to t("view_list"), "griglia" to t("view_grid"))
            val cur = prefs.getString("view_mode", "elenco")
            sheetMenu(t("view_mode"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("view_mode", opts[w].first).apply(); showSettings()
            }
        }
        toggleRow(t("bookmarks_panel"), t("bookmarks_panel_sub"), "bookmarks_panel", true)
        settingRow(t("bg_color") + ": " + when (prefs.getString("bg_color", "predefinito")) {
            "azzurro" -> t("color_blue"); "verde" -> t("color_green"); "arancio" -> t("color_orange")
            "rosa" -> t("color_pink"); "viola" -> t("color_purple"); else -> t("bg_default")
        }, t("bg_color_sub")) {
            val opts = listOf("predefinito" to t("bg_default") + " (Monet)", "azzurro" to t("color_blue"),
                "verde" to t("color_green"), "arancio" to t("color_orange"),
                "rosa" to t("color_pink"), "viola" to t("color_purple"))
            val cur = prefs.getString("bg_color", "predefinito")
            sheetMenu(t("bg_color"), opts.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("bg_color", opts[w].first).apply(); recreate()
            }
        }
        sectionTitle(t("file_management"))
        toggleRow(t("show_size"), t("show_size_sub"), "show_size", true)
        toggleRow(t("show_date"), t("show_date_sub"), "show_date", true)
        toggleRow(t("previews"), t("previews_sub"), "previews", true)
        toggleRow(t("square_thumbs"), t("square_thumbs_sub"), "square_thumbs", false)
        toggleRow(t("show_time"), t("show_time_sub"), "show_time", false)
        toggleRow(t("pdf_preview"), t("pdf_preview_sub"), "pdf_preview", true)
        toggleRow(t("music_covers"), t("music_covers_sub"), "music_covers", true)
        toggleRow(t("dotdot_use"), t("dotdot_use_sub"), "dotdot_entry", true)
        toggleRow(t("sort_desc"), t("sort_desc_sub"), "sort_desc", false)
        sectionTitle(t("compression"))
        toggleRow(t("open_from_archive"), t("open_from_archive_sub"), "open_from_archive", true)
        toggleRow(t("archive_thumbs"), t("archive_thumbs_sub"), "archive_thumbs", true)
        toggleRow(t("open_archive_external"), t("open_archive_external_sub"), "open_archive_external", false)
        settingRow(t("zip_level") + ": " + prefs.getInt("zip_level", 6), t("zip_level_sub")) {
            chooseNumber(t("zip_level_title"), listOf(0, 1, 6, 9), prefs.getInt("zip_level", 6)) {
                prefs.edit().putInt("zip_level", it).apply(); showSettings()
            }
        }
        settingRow(t("zip_charset") + ": " + (prefs.getString("zip_charset", "UTF-8") ?: "UTF-8"), t("zip_charset_sub")) {
            val opts = listOf("UTF-8", "windows-1252", "ISO-8859-1", "IBM437")
            sheetMenu(t("zip_charset"), opts) { w ->
                prefs.edit().putString("zip_charset", opts[w]).apply(); showSettings()
            }
        }
        toggleRow(t("pipe_targz"), t("pipe_targz_sub"), "pipe_targz", true)
        sectionTitle(t("permissions"))
        settingRow(t("perm_card") + if (hasAccess()) " \u2713" else "",
            if (hasAccess()) t("perm_already") else t("perm_card_sub")) {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> requestAccess()
                hasAccess() -> try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")))
                } catch (e: Exception) { toast(t("perm_already")) }
                else -> requestAccess()
            }
        }
        settingRow(if (canInstall()) t("install_perm_on") else t("install_perm_off"),
            t("install_perm_sub")) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")))
                else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")))
            } catch (e: Exception) { toast(t("install_perm_off")) }
        }
        val notifGranted = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        settingRow(if (notifGranted) t("notif_on") else t("notif_off"),
            t("notif_ops_sub")) {
            try {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            } catch (e: Exception) {
                if (!notifGranted && Build.VERSION.SDK_INT >= 33)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
                else toast(t("perm_already"))
            }
        }
        sectionTitle("ROOT")
        settingRow(t("root_status") + ": " + rootStatusLabel(),
            t("root_check_sub")) { checkRoot() }
        settingRow(t("root_access_type") + ": " + when (accessType()) {
            "shizuku" -> t("root_shizuku"); "sui" -> t("root_sui"); else -> t("root_su")
        }, if (accessType() == "su") t("root_access_type_sub") else t("shizuku_limits")) {
            val types = listOf("su", "shizuku", "sui")
            val labels = listOf(t("root_su"), t("root_shizuku"), t("root_sui"))
                .mapIndexed { i, label -> if (types[i] == accessType()) "✓ $label" else label }
            sheetMenu(t("root_access_type"), labels) { w ->
                prefs.edit().putString("root_access_type", types[w]).apply()
                rootListCache.clear(); folderCountCache.clear(); synchronized(shellListCache) { shellListCache.clear() }
                if (types[w] == "su") showSettings() else requestShizukuPermission()
                if (tab == "impostazioni") showSettings()
            }
        }
        toggleRow(t("root_ops_t"), t("root_ops_sub"), "root_ops", false)
        toggleRow(t("root_data_t"), t("root_data_sub"), "root_data", false)
        settingRow(t("root_explore_data"), t("root_explore_sub")) {
            if (!prefBool("root_ops", false) || !prefBool("root_data", false)) toast(t("root_enable_first"))
            else { currentDir = File("/storage/emulated/0/Android/data"); showTab("file") }
        }
        settingRow(t("root_explore_obb"), t("root_explore_sub")) {
            if (!prefBool("root_ops", false) || !prefBool("root_data", false)) toast(t("root_enable_first"))
            else { currentDir = File("/storage/emulated/0/Android/obb"); showTab("file") }
        }
        toggleRow(t("root_selinux"), t("root_selinux_sub"), "root_selinux", false)
        sectionTitle(t("plugin_section"))
        val plugins = kryloPlugins()
        settingRow(t("plugin_catalog"), t("plugin_catalog_sub")) { showPluginCatalog() }
        settingRow(t("plugin_search"),
            if (plugins.isEmpty()) t("plugin_none_sub")
            else "${plugins.size} " + t("plugin_found_sub")) { showPlugins() }
        settingRow(t("qr_scanner"), t("qr_scan_sub")) { scanQrCamera() }
        settingRow(t("qr_from_image"), t("qr_scan_sub")) { scanQrImage() }
        sectionTitle(t("sec_title"))
        settingRow(t("sec_title"), t("sec_sub")) {
            dialog().setTitle(t("sec_title")).setMessage(t("sec_msg"))
                .setPositiveButton("OK", null).show()
        }
        sectionTitle(t("support"))
        settingRow(t("bug"), t("bug_sub")) { bugReport() }
        settingRow(t("support"), t("support_sub")) {
            try {
                startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:app.krylo@gmail.com")).apply {
                    putExtra(Intent.EXTRA_SUBJECT, t("support_subject"))
                })
            } catch (e: Exception) { toast("app.krylo@gmail.com") }
        }
        settingRow("♥ " + t("donate"), t("donate_sub")) {
            dialog().setTitle(t("donate"))
                .setMessage(t("donate_msg"))
                .setPositiveButton(t("donate_open")) { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://revolut.me/stefanyh5g")))
                    } catch (e: Exception) { toast("https://revolut.me/stefanyh5g") }
                }
                .setNegativeButton(t("cancel"), null).show()
        }
        sectionTitle(t("about"))
        settingRow(kryloVersionLabel(), t("about_desc")) {
            dialog().setTitle(kryloVersionLabel())
                .setMessage(t("about_desc") + "\n\napp.krylo@gmail.com")
                .setPositiveButton("OK", null).show()
        }
        settingRow(t("licenses_title"), t("licenses_sub")) { showLicenses() }
        if (!STABLE_CHANNEL) {
            sectionTitle(t("upd_title"))
            toggleRow(t("upd_auto"), t("upd_auto_sub"), "update_auto", true)
            settingRow(t("upd_check_now"),
                t("upd_check_sub") + " • " + t("upd_current") + " " +
                    installedVersionName() + " (versionCode " + installedVersionCode() + ")") {
                checkForUpdates(true)
            }
        }
    }
    // Licenze terze dentro l'APK (assets/licenses/): attribuzioni e
    // testi completi leggibili offline, senza rete anche in stable.
    private fun showLicenses() {
        val files = listOf(
            "licenses/THIRD-PARTY-NOTICES.txt",
            "licenses/LICENSE-Apache-2.0.txt",
            "licenses/LICENSE-Shizuku-MIT.txt",
            "licenses/LICENSE-XZ-public-domain.txt")
        val text = files.joinToString("\n\n----------------\n\n") { path ->
            try {
                assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (e: Exception) { path }
        }
        val body = label(text, 13f, ink).apply {
            setTextIsSelectable(true)
            ellipsize = null; maxLines = Int.MAX_VALUE
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        val scroll = ScrollView(this).apply { addView(body) }
        dialog().setTitle(t("licenses_title")).setView(scroll)
            .setPositiveButton("OK", null).show()
    }
    private fun chooseNumber(title: String, values: List<Int>, current: Int, onPick: (Int) -> Unit) {
        sheetMenu(title, values.map { if (it == current) "✓ $it" else "$it" }) { w -> onPick(values[w]) }
    }
    private fun shellQuote(path: String) = "'" + path.replace("'", "'\\''") + "'"
    /** Dopo una copia in zone protette, ripristina il contesto SELinux di default via su.
     *  Chiamare solo da thread di lavoro. Non fa nulla se toggle spento o destinazione normale. */
    private fun restoreconIfNeeded(dest: File) {
        if (!prefBool("root_selinux", false)) return
        val path = dest.absolutePath
        if (!privilegedAllowedFor(path)) return
        val protected = (path.startsWith("/data/") && !path.startsWith("/data/media/")) ||
            path.startsWith("/system/") || path.startsWith("/sys/") ||
            path.contains("/Android/data/") || path.contains("/Android/obb/") ||
            path.endsWith("/Android/data") || path.endsWith("/Android/obb")
        if (!protected) return
        try {
            execPrivileged("restorecon -R " + shellQuote(path) +
                " 2>/dev/null || /system/bin/restorecon -R " + shellQuote(path))
        } catch (e: Exception) { /* onesto: senza root non si può, la copia resta valida */ }
    }

    // ---------- AGGIORNAMENTI (canary 1.4.6, da testare prima della beta) ----------
    // Permesso INTERNET aggiunto SOLO per questo: GitHub per le
    // release pubbliche Orkxrate/Krylo (beta incluse, draft escluse),
    // download APK da GitHub solo su tocco dell'utente. Toggle off =
    // nessuna chiamata automatica. Logica pura in UpdateChecker.kt.
    private var updateCheckRunning = false
    private var updateDownloading = false
    @Volatile private var updateDownloadCancelled = false
    @Volatile private var updateConn: java.net.HttpURLConnection? = null

    private fun installedVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }
    private fun installedVersionCode(): Long = try {
        val info = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()
    } catch (e: Exception) { 0L }
    /**
     * P0: digest SHA-256 dei certificati di firma. L'APK di aggiornamento
     * deve avere esattamente gli stessi certificati dell'app installata,
     * altrimenti è di un altro canale (beta debug vs stable release) e
     * Android lo rifiuterebbe dopo il download.
     */
    private fun signerInfo(packageName: String, archivePath: String?):
            UpdateLogic.SignerInfo? {
        return try {
            val flags = if (Build.VERSION.SDK_INT >= 28)
                android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            else @Suppress("DEPRECATION") android.content.pm.PackageManager.GET_SIGNATURES
            val info = (if (archivePath != null)
                packageManager.getPackageArchiveInfo(archivePath, flags)
            else packageManager.getPackageInfo(packageName, flags))
                ?: return null
            fun digest(bytes: ByteArray): String =
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            if (Build.VERSION.SDK_INT >= 28) {
                val signing = info.signingInfo ?: return null
                if (signing.hasMultipleSigners()) {
                    val current = signing.apkContentsSigners
                        ?.map { digest(it.toByteArray()) }?.toSet().orEmpty()
                    if (current.isEmpty()) null
                    else UpdateLogic.SignerInfo(current, multipleSigners = true)
                } else {
                    // History ordinata originale -> corrente e verificata
                    // dal sistema: consente rotazione valida senza aprire
                    // al canale con firma diversa.
                    val history = signing.signingCertificateHistory
                        ?.map { digest(it.toByteArray()) }.orEmpty()
                    if (history.isEmpty()) null
                    else UpdateLogic.SignerInfo(setOf(history.last()), history)
                }
            } else {
                @Suppress("DEPRECATION")
                val current = info.signatures
                    ?.map { digest(it.toByteArray()) }?.toSet().orEmpty()
                if (current.isEmpty()) null
                else UpdateLogic.SignerInfo(current,
                    multipleSigners = current.size > 1)
            }
        } catch (e: Exception) { null }
    }
    private fun kryloVersionLabel() =
        "Krylo Manager " + installedVersionName() + " — " + t("upd_channel")

    /** GET https con redirect manuali (solo https), timeout e UA GitHub. */
    private fun httpsGet(url: String, accept: String?): java.net.HttpURLConnection {
        var current = url
        var attempts = 0
        while (attempts < 6) {
            attempts++
            require(UpdateLogic.isAllowedUpdateUrl(current)) { "URL fuori allowlist GitHub" }
            val conn = java.net.URL(current).openConnection() as java.net.HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10000
            conn.readTimeout = 20000
            conn.setRequestProperty("User-Agent", "Krylo-Manager/" + installedVersionName())
            if (accept != null) conn.setRequestProperty("Accept", accept)
            updateConn = conn
            val code = conn.responseCode
            if (code in intArrayOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrEmpty() || !UpdateLogic.isAllowedUpdateUrl(loc))
                    throw Exception("redirect non sicuro")
                current = loc
                continue
            }
            if (code != 200) {
                conn.disconnect()
                throw Exception("HTTP $code")
            }
            return conn
        }
        throw Exception("troppi redirect")
    }


    /** Testo https con limite dimensione (JSON API, Atom, HTML asset). */
    private fun fetchText(url: String, accept: String?, maxBytes: Int): String {
        val conn = httpsGet(url, accept)
        try {
            return conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw Exception("risposta troppo grande")
                }
                out.toString("UTF-8")
            }
        } finally { conn.disconnect() }
    }

    /**
     * Release pubbliche con riserva: prima api.github.com (2 tentativi),
     * se il DNS/rete la blocca (visto sul POCO: "Unable to resolve host
     * api.github.com") si passa a github.com: feed Atom delle release +
     * pagina expanded_assets per gli APK. Stesse verifiche dopo
     * (versionCode dichiarato, SHA-256, package e versionCode reale).
     * Se anche github.com non risponde, l'errore originale risale e il
     * dialogo spiega la diagnosi DNS con apertura pagina release.
     */
    private fun fetchReleasesWithFallback(): List<UpdateLogic.Release> {
        var lastError: Exception? = null
        for (attempt in 1..2) {
            try {
                val json = fetchText(
                    "https://api.github.com/repos/Orkxrate/Krylo/releases?per_page=20",
                    "application/vnd.github+json", 2 * 1024 * 1024)
                val releases = UpdateLogic.parseReleases(json)
                if (releases.isNotEmpty()) return releases
                lastError = Exception("risposta vuota")
            } catch (e: Exception) {
                lastError = e
                if (attempt == 1) Thread.sleep(1200)
            }
        }
        // Riserva github.com (host diverso: spesso risolve anche quando
        // api.github.com e' bloccata da DNS privato/filtri della ROM).
        try {
            val atom = fetchText(
                "https://github.com/Orkxrate/Krylo/releases.atom",
                "application/atom+xml", 2 * 1024 * 1024)
            val base = UpdateLogic.parseAtomReleases(atom)
            if (base.isEmpty()) throw Exception("feed vuoto")
            val withAssets = base.take(6).map { rel ->
                try {
                    val html = fetchText(
                        "https://github.com/Orkxrate/Krylo/releases/expanded_assets/" + rel.tag,
                        "text/html", 2 * 1024 * 1024)
                    rel.copy(assets = UpdateLogic.parseExpandedAssets(html))
                } catch (e: Exception) { rel }
            }
            // Se una release piu' recente esiste ma i suoi asset non si
            // sono potuti leggere, non dire "aggiornato": e' un errore.
            val installed = installedVersionCode()
            val channel = if (STABLE_CHANNEL) UpdateLogic.Channel.STABLE
                else UpdateLogic.Channel.BETA
            val newerUnreadable = withAssets.any { rel ->
                val code = UpdateLogic.extractVersionCode(rel.body)
                // Solo il proprio canale: una stable più recente non è
                // un errore per la beta (P0 separazione canali).
                UpdateLogic.releaseChannel(rel) == channel &&
                    code != null && code.toLong() > installed &&
                    UpdateLogic.chooseApkAsset(rel, channel) == null
            }
            if (newerUnreadable) throw Exception("asset non leggibili")
            return withAssets
        } catch (e: Exception) {
            // Diagnosi: se la causa e' DNS su entrambi gli host, marcala.
            val dns = generateSequence(e as Throwable?) { it.cause }
                .any { it is java.net.UnknownHostException } ||
                generateSequence(lastError as Throwable?) { it.cause }
                .any { it is java.net.UnknownHostException }
            throw Exception(if (dns) "DNS" else (e.message ?: "rete"))
        }
    }

    private fun checkForUpdates(manual: Boolean) {
        if (updateCheckRunning || updateDownloading) {
            if (manual) toast(t("upd_checking"))
            return
        }
        if (!manual) {
            if (!prefBool("update_auto", true)) return // toggle off: zero rete
            val last = prefs.getLong("update_last_check", 0L)
            if (System.currentTimeMillis() - last < 24L * 60 * 60 * 1000) return
        }
        updateCheckRunning = true
        if (manual) toast(t("upd_checking"))
        thread {
            var candidate: UpdateLogic.Candidate? = null
            var error: String? = null
            try {
                val releases = fetchReleasesWithFallback()
                candidate = UpdateLogic.findUpdate(
                    releases, installedVersionCode(), installedVersionName(),
                    // P0: mai incrociare i canali beta/stable.
                    if (STABLE_CHANNEL) UpdateLogic.Channel.STABLE
                    else UpdateLogic.Channel.BETA,
                    // Marker cambio firma: alert solo se certificato
                    // dichiarato diverso dalla firma installata.
                    signerInfo(packageName, null))
                // Throttle solo dopo un controllo riuscito: offline al
                // primo avvio non deve bloccare il controllo per 24h.
                prefs.edit().putLong("update_last_check", System.currentTimeMillis()).apply()
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            val cand = candidate
            val err = error
            runOnUiThread {
                updateCheckRunning = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    cand != null -> showUpdateDialog(cand)
                    err != null -> if (manual) {
                        val msg = when (err) {
                            "HTTP 403", "HTTP 429" -> t("upd_rate_limit")
                            "DNS" -> t("upd_dns_error")
                            else -> t("upd_error")
                        }
                        dialog().setTitle(t("upd_title")).setMessage(msg)
                            .setPositiveButton(t("upd_retry")) { _, _ -> checkForUpdates(true) }
                            .setNeutralButton(t("upd_open_release")) { _, _ ->
                                try {
                                    startActivity(Intent(Intent.ACTION_VIEW,
                                        Uri.parse("https://github.com/Orkxrate/Krylo/releases")))
                                } catch (e: Exception) { toast(t("upd_error"), true) }
                            }
                            .setNegativeButton("OK", null).show()
                    } // automatico offline: silenzio, nessun crash
                    manual -> dialog().setTitle(t("upd_title"))
                        .setMessage(t("upd_up_to_date") + "\n\n" + t("upd_current") +
                            " " + installedVersionName() +
                            " (versionCode " + installedVersionCode() + ")")
                        .setPositiveButton("OK", null).show()
                }
            }
        }
    }

    private fun showUpdateDialog(cand: UpdateLogic.Candidate) {
        val rel = cand.release
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
        }
        box.addView(label(t("upd_new") + ": " + rel.tag.removePrefix("v") +
            (if (cand.remoteCode != null) " (versionCode " + cand.remoteCode + ")" else ""),
            17f, ink, true).apply { maxLines = 2 })
        box.addView(label(t("upd_current") + ": " + installedVersionName() +
            " (versionCode " + installedVersionCode() + ") • " +
            cand.asset.name + " • " + fmt(cand.asset.size),
            13f, muted).apply { maxLines = 3; setPadding(0, dp(4), 0, 0) })
        if (cand.fallbackTag) box.addView(label(t("upd_no_code_warn"), 13f, gold)
            .apply { setPadding(0, dp(8), 0, 0) })
        if (cand.signatureChange) box.addView(label(t("upd_sig_change_warn"), 14f, gold, true)
            .apply { setPadding(0, dp(10), 0, 0) })
        // Note essenziali: via le righe tecniche versionCode/SHA.
        val notes = rel.body.lines().filter { line ->
            !line.contains("versionCode", ignoreCase = true) &&
                !line.contains("sha-256", ignoreCase = true) &&
                !line.contains("sha256", ignoreCase = true) &&
                !line.contains("krylo-signature-change", ignoreCase = true) &&
                !line.contains("new-signing-certificate", ignoreCase = true)
        }.joinToString("\n").trim().take(1200)
        box.addView(label(t("upd_notes"), 14f, ink, true)
            .apply { setPadding(0, dp(12), 0, dp(4)) })
        val notesView = label(if (notes.isEmpty()) t("upd_no_notes") else notes, 13f, muted)
        box.addView(ScrollView(this).apply { addView(notesView) },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)))
        dialog().setTitle(t("upd_available")).setView(box)
            .setPositiveButton(if (cand.signatureChange) t("upd_sig_download") else t("upd_download_install")) { _, _ -> downloadUpdate(cand) }
            .setNeutralButton(t("upd_open_release")) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rel.htmlUrl)))
                } catch (e: Exception) { toast(rel.htmlUrl, true) }
            }
            .setNegativeButton(t("upd_later"), null)
            .show()
    }

    // Tracker 16/12: elimina APK beta dopo aggiornamento automatico.
    // Prima dell'installer salvo percorso+versionCode target; al
    // rientro, se la versione installata e' quella (o superiore),
    // elimino il file scaricato e la sua riga MediaStore.
    private fun cleanupInstalledUpdateApk() {
        val path = prefs.getString("pending_update_apk", null) ?: return
        val target = prefs.getLong("pending_update_code", 0L)
        if (target <= 0L || installedVersionCode() < target) return
        thread {
            val f = File(path)
            val gone = try { if (f.exists()) f.delete(); !f.exists() } catch (e: Exception) { !f.exists() }
            if (gone) {
                prefs.edit().remove("pending_update_apk").remove("pending_update_code").apply()
                runOnUiThread {
                    // Vecchie versioni salvavano in Download: pulisci anche
                    // la riga MediaStore. In cache privata non serve.
                    if (!path.startsWith(cacheDir.absolutePath))
                        notifyMediaRemoved(listOf(path))
                    toast(t("upd_apk_deleted"))
                }
            }
        }
    }
    private fun downloadUpdate(cand: UpdateLogic.Candidate) {
        if (updateDownloading) return
        updateDownloading = true
        updateDownloadCancelled = false
        val status = label(t("upd_downloading"), 14f, muted)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0
            progressDrawable = GradientDrawable().apply { setColor(gold); cornerRadius = dp(6).toFloat() }
            background = GradientDrawable().apply { setColor(line); cornerRadius = dp(6).toFloat() }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
            addView(status)
            addView(bar, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)).apply { topMargin = dp(12) })
        }
        val dlg = dialog().setTitle(t("upd_available")).setView(box)
            .setCancelable(false)
            .setNegativeButton(t("cancel")) { _, _ ->
                updateDownloadCancelled = true
                try { updateConn?.disconnect() } catch (e: Exception) { }
            }
            .create()
        dlg.show()
        thread {
            var part: File? = null
            var failure: String? = null
            var dest: File? = null
            try {
                // TOCTOU: prima download/verifica in Download pubblico,
                // dove un'altra app con accesso storage poteva scambiare
                // il .part verificato o l'APK finale prima che
                // l'installer lo leggesse. Ora tutto in cache privata;
                // l'installer scelto riceve l'URI con grant di lettura.
                val dir = File(cacheDir, "update").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
                dir.listFiles()?.forEach { old ->
                    if (old.lastModified() in 1 until cutoff)
                        SafeFileOps.deleteTree(old)
                }
                val safeName = safeIncomingName(cand.asset.name, "Krylo-Manager-update.apk")
                    .let { if (it.lowercase(Locale.ROOT).endsWith(".apk")) it else "$it.apk" }
                dest = File(dir, safeName)
                part = File(dir, ".krylo-update-" + java.util.UUID.randomUUID() + ".part")
                val conn = httpsGet(cand.asset.url, "application/octet-stream")
                val total = if (cand.asset.size > 0) cand.asset.size else conn.contentLengthLong
                val usable = try { dir.usableSpace } catch (e: Exception) { 0L }
                val downloadCap = minOf(500L * 1024 * 1024,
                    if (usable > 64L * 1024 * 1024) usable - 64L * 1024 * 1024 else 0L,
                    if (total > 0) total else Long.MAX_VALUE)
                if (downloadCap <= 0) throw Exception("SIZE")
                var done = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (updateDownloadCancelled) throw InterruptedException("cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            done += n
                            if (done > downloadCap) throw Exception("SIZE")
                            out.write(buf, 0, n)
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    runOnUiThread {
                                        bar.progress = pct
                                        status.text = t("upd_downloading") + " " + pct +
                                            "% • " + fmt(done) + " / " + fmt(total)
                                    }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (updateDownloadCancelled) throw InterruptedException("cancelled")
                // Verifiche prima di proporre l'installazione: dimensione,
                // SHA-256 se dichiarato, package e versionCode REALE.
                if (!UpdateLogic.sizeMatches(cand.asset.size, part.length()))
                    throw Exception("SIZE")
                if (cand.expectedSha256 != null &&
                    !UpdateLogic.shaMatches(cand.expectedSha256, UpdateLogic.sha256Hex(part)))
                    throw Exception("SHA")
                val info = packageManager.getPackageArchiveInfo(part.absolutePath, 0)
                val archiveCode = if (info == null) -1L
                    else if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                if (info == null || info.packageName != packageName ||
                    archiveCode <= installedVersionCode())
                    throw Exception("PKG")
                // P0: stessa firma dell'installata, o niente installazione.
                // Eccezione dichiarata (beta 1.9.17): firma cambiata con
                // certificato nuovo dichiarato nelle note: verifico quel
                // certificato e salvo in Download, MAI installo sopra.
                val installedSigner = signerInfo(packageName, null)
                val archiveSigner = signerInfo(packageName, part.absolutePath)
                if (cand.signatureChange) {
                    val expected = cand.expectedSignerSha256
                    if (expected == null ||
                        !UpdateLogic.signerMatchesExpected(expected, archiveSigner))
                        throw Exception("SIGNATURE_CHANGE")
                } else if (!UpdateLogic.signatureCompatible(installedSigner, archiveSigner))
                    throw Exception("SIGNATURE")
                // Commit nella stessa cartella privata: rename atomico
                // con sostituzione, niente copia+hash dell'APK intero.
                val renamed = try {
                    java.nio.file.Files.move(part.toPath(), dest.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    true
                } catch (e: Exception) { false }
                if (!renamed && !SafeFileOps.moveReplacing(part, dest))
                    throw Exception("PKG")
            } catch (e: InterruptedException) {
                failure = "CANCELLED"
            } catch (e: Exception) {
                failure = when {
                    updateDownloadCancelled -> "CANCELLED"
                    e.message in listOf("SIZE", "SHA", "PKG", "SIGNATURE", "SIGNATURE_CHANGE") -> e.message
                    else -> t("upd_error")
                }
            }
            val fail = failure
            val finalDest = dest
            runOnUiThread {
                updateDownloading = false
                updateConn = null
                try { dlg.dismiss() } catch (e: Exception) { }
                if (fail != null) {
                    // Mai lasciare in giro un APK non verificato/annullato.
                    try { part?.delete() } catch (e: Exception) { }
                    when (fail) {
                        "CANCELLED" -> toast(t("upd_cancelled"))
                        "SIZE" -> dialog().setTitle(t("upd_title"))
                            .setMessage(t("upd_verify_size")).setPositiveButton("OK", null).show()
                        "SHA" -> dialog().setTitle(t("upd_title"))
                            .setMessage(t("upd_verify_sha")).setPositiveButton("OK", null).show()
                        "PKG" -> dialog().setTitle(t("upd_title"))
                            .setMessage(t("upd_verify_pkg")).setPositiveButton("OK", null).show()
                        "SIGNATURE" -> dialog().setTitle(t("upd_title"))
                            .setMessage(t("upd_verify_signature")).setPositiveButton("OK", null).show()
                        "SIGNATURE_CHANGE" -> dialog().setTitle(t("upd_title"))
                            .setMessage(t("upd_sig_verify_fail")).setPositiveButton("OK", null).show()
                        else -> dialog().setTitle(t("upd_title"))
                            .setMessage(fail)
                            .setPositiveButton(t("upd_retry")) { _, _ -> checkForUpdates(true) }
                            .setNegativeButton("OK", null).show()
                    }
                    return@runOnUiThread
                }
                if (finalDest == null || !finalDest.exists()) return@runOnUiThread
                if (cand.signatureChange) {
                    thread {
                        val dlDir = Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
                        var out = File(dlDir, finalDest.name)
                        var n = 1
                        while (out.exists()) { out = File(dlDir, finalDest.name.removeSuffix(".apk") + " (" + n + ").apk"); n++ }
                        val ok = try { finalDest.copyTo(out); out.length() == finalDest.length() } catch (e: Exception) { false }
                        if (ok) { notifyMediaAdded(listOf(out.absolutePath)); try { finalDest.delete() } catch (e: Exception) { } }
                        runOnUiThread {
                            if (ok) dialog().setTitle(t("upd_title"))
                                .setMessage(t("upd_sig_saved") + "\n\nDownload/" + out.name)
                                .setPositiveButton("OK", null).show()
                            else dialog().setTitle(t("upd_title"))
                                .setMessage(t("upd_error")).setPositiveButton("OK", null).show()
                        }
                    }
                    return@runOnUiThread
                }
                // Niente notifyMediaAdded: l'APK sta in cache privata,
                // non in Download (vedi TOCTOU sopra).
                invalidateCache()
                prefs.edit().putString("pending_update_apk", finalDest.absolutePath)
                    .putLong("pending_update_code", cand.remoteCode?.toLong()
                        ?: (installedVersionCode() + 1)).apply()
                toast(t("upd_downloaded"), true)
                // Scelta installer di Stefano rispettata: ACTION_VIEW senza
                // forzare Krylo Manager. Se Krylo Manager e' il predefinito scelto da lui,
                // rientra in handleIncomingIntent -> PackageInstaller; se
                // e' predefinito un altro installer va a quello; se nessuno,
                // Android mostra il selettore di sistema.
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(
                            FileShareProvider.uriFor("$packageName.fileprovider", finalDest),
                            "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                } catch (e: Exception) {
                    installApkDirect(finalDest)
                }
            }
        }
    }

    // ---------- DRIVE via selettore di sistema (nessun OAuth in Krylo Manager,
    // nessun OAuth in Krylo Manager: sceglie l'utente account/cartella in Drive,
    // OneDrive, Nextcloud o locale; il file resta suo anche cambiando cell) ----------
    private var pendingDriveFile: File? = null
    private var pendingDriveDelete = false
    private var pendingDriveOnSaved: (() -> Unit)? = null
    private var pendingSigImage: ((android.graphics.Bitmap?) -> Unit)? = null
    private fun saveToDrive(f: File, displayName: String = f.name,
        deleteAfter: Boolean = false, onSaved: (() -> Unit)? = null) {
        pendingDriveFile = f; pendingDriveDelete = deleteAfter; pendingDriveOnSaved = onSaved
        try {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeOf(f)
                putExtra(Intent.EXTRA_TITLE, displayName)
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, 7003)
        } catch (e: Exception) {
            pendingDriveFile = null; pendingDriveOnSaved = null
            if (deleteAfter) try { f.delete() } catch (ex: Exception) {}
            toast(t("drive_fail"), true)
        }
    }
    private fun openFromDrive() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, 7005)
        } catch (e: Exception) { toast(t("drive_fail"), true) }
    }
    private fun displayNameOf(uri: android.net.Uri): String {
        try {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { return safeIncomingName(it) }
            }
        } catch (e: Exception) {}
        return safeIncomingName(uri.lastPathSegment?.substringAfterLast('/'))
    }

    // ---------- SCANNER QR (ZXing locale, nessuna rete per la scansione) ----------
    private var qrPhotoFile: File? = null
    private fun scanQrCamera() {
        try {
            val dir = File(cacheDir, "qr").apply { mkdirs() }
            val photo = File(dir, "qr-${System.currentTimeMillis()}.jpg")
            qrPhotoFile = photo
            val uri = FileShareProvider.uriFor("$packageName.fileprovider", photo)
            val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, 7001)
        } catch (e: Exception) { toast(t("qr_camera_fail")) }
    }
    private fun scanQrImage() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"
            }
            @Suppress("DEPRECATION") startActivityForResult(intent, 7002)
        } catch (e: Exception) { toast(t("qr_camera_fail")) }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7003) {
            val src = pendingDriveFile; val del = pendingDriveDelete; val cb = pendingDriveOnSaved
            pendingDriveFile = null; pendingDriveOnSaved = null; pendingDriveDelete = false
            val uri = data?.data
            if (resultCode != RESULT_OK || src == null || uri == null) {
                if (del) try { src?.delete() } catch (e: Exception) {}
                return
            }
            thread {
                var copied = -1L
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        src.inputStream().use { input -> copied = input.copyTo(out) }
                    }
                } catch (e: Exception) { copied = -1L }
                val ok = copied == src.length() && copied >= 0
                if (del) try { src.delete() } catch (e: Exception) {}
                runOnUiThread {
                    if (ok) { toast(t("drive_saved") + ": " + displayNameOf(uri), true); cb?.invoke() }
                    else toast(t("drive_fail"), true)
                }
            }
            return
        }
        if (requestCode == 7004) {
            val cb = pendingSigImage; pendingSigImage = null
            val uri = data?.data
            if (resultCode != RESULT_OK || uri == null) return // annullato: nessun errore
            thread {
                val bmp = try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        readBytesCapped(input, 32L * 1024 * 1024)
                            ?.let { decodeBitmapScaled(it) }
                    }
                } catch (e: Exception) { null }
                runOnUiThread { cb?.invoke(bmp) }
            }
            return
        }
        if (requestCode == 7005) {
            val uri = data?.data
            if (resultCode != RESULT_OK || uri == null) return
            thread {
                var out: File? = null
                try {
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    val name = displayNameOf(uri).replace(Regex("[/\\\\]"), "_")
                    out = File(dir, name); var n = 1
                    while (out!!.exists()) {
                        val base = name.substringBeforeLast('.', name)
                        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
                        out = File(dir, "$base ($n)$ext"); n++
                    }
                    contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { input.copyTo(it) }
                    } ?: throw Exception("no stream")
                } catch (e: Exception) { out?.delete(); out = null }
                runOnUiThread {
                    val f = out
                    if (f != null && f.exists()) { invalidateCache(); refresh(true); openFile(f) }
                    else toast(t("drive_fail"), true)
                }
            }
            return
        }
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            7001 -> qrPhotoFile?.let { if (it.exists() && it.length() > 0) decodeQrFile(it) else toast(t("qr_not_found"), true) }
            7002 -> data?.data?.let { uri ->
                thread {
                    val codes = try {
                        contentResolver.openInputStream(uri)?.use { input ->
                            readBytesCapped(input, 32L * 1024 * 1024)
                                ?.let { decodeCodesFromBytes(it) }
                        } ?: emptyList()
                    } catch (e: Exception) { emptyList() }
                    runOnUiThread {
                        if (codes.isNotEmpty()) showQrResult(codes) else toast(t("qr_not_found"), true)
                    }
                }
            }
        }
    }
    private fun decodeBitmapScaled(bytes: ByteArray): android.graphics.Bitmap? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: return null
        // Rotazione EXIF: le foto fotocamera sono spesso di traverso e un
        // codice 1D ruotato non si legge. Prima veniva ignorata.
        val rotation = try {
            val exif = android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
            when (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: Exception) { 0f }
        if (rotation == 0f) return bmp
        return try {
            val matrix = android.graphics.Matrix().apply { postRotate(rotation) }
            val rotated = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (rotated !== bmp) bmp.recycle()
            rotated
        } catch (e: Throwable) { bmp }
    }
    private fun decodeQrFile(f: File) {
        thread {
            val codes = try {
                if (f.length() > 32L * 1024 * 1024) emptyList()
                else f.inputStream().use { input ->
                    readBytesCapped(input, 32L * 1024 * 1024)
                        ?.let { decodeCodesFromBytes(it) }
                } ?: emptyList()
            } catch (e: Exception) { emptyList() }
            // Solo la foto temporanea dello scanner si elimina, mai
            // un'immagine dell'utente aperta dal menu file.
            try {
                val qrDir = File(cacheDir, "qr").canonicalPath
                if (f.canonicalPath.startsWith(qrDir + "/")) f.delete()
            } catch (e: Exception) { }
            runOnUiThread {
                if (codes.isNotEmpty()) showQrResult(codes) else toast(t("qr_not_found"), true)
            }
        }
    }
    /**
     * Scanner codici 1.4.4: QR e codici a barre (CodeScanner, tentativi in
     * cascata). Se l'immagine e' enorme e il codice piccolo, riprova sui
     * ritagli a piena risoluzione (centro e quadranti): ridurre tutta la
     * foto a 2400px poteva cancellare un codice piccolo.
     */
    private fun decodeCodesFromBytes(bytes: ByteArray): List<CodeScanner.ScannedCode> {
        val bmp = decodeBitmapScaled(bytes) ?: return emptyList()
        val codes = decodeCodesBitmap(bmp)
        if (codes.isNotEmpty()) return codes
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth; val h = bounds.outHeight
        if (w <= 2600 && h <= 2600) return emptyList()
        val decoder = try {
            @Suppress("DEPRECATION")
            android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        } catch (e: Exception) { null } ?: return emptyList()
        try {
            // Centro 50%, poi quadranti sovrapposti al 60%.
            val regions = listOf(
                android.graphics.Rect(w / 4, h / 4, w * 3 / 4, h * 3 / 4),
                android.graphics.Rect(0, 0, w * 3 / 5, h * 3 / 5),
                android.graphics.Rect(w * 2 / 5, 0, w, h * 3 / 5),
                android.graphics.Rect(0, h * 2 / 5, w * 3 / 5, h),
                android.graphics.Rect(w * 2 / 5, h * 2 / 5, w, h)
            )
            for (rect in regions) {
                var sample = 1
                while (rect.width() / sample > 2000 || rect.height() / sample > 2000) sample *= 2
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                val region = try { decoder.decodeRegion(rect, opts) } catch (e: Throwable) { null }
                    ?: continue
                val found = decodeCodesBitmap(region)
                if (found.isNotEmpty()) return found
            }
        } finally {
            try { decoder.recycle() } catch (e: Exception) {}
        }
        return emptyList()
    }
    private fun decodeCodesBitmap(bmp: android.graphics.Bitmap): List<CodeScanner.ScannedCode> {
        return try {
            val pixels = IntArray(bmp.width * bmp.height)
            bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            CodeScanner.decode(pixels, bmp.width, bmp.height)
        } catch (e: Throwable) { emptyList() }
    }
    private fun showQrResult(codes: List<CodeScanner.ScannedCode>) {
        val first = codes.first()
        val text = first.text
        // Wi-Fi: i valori possono contenere \; \, \: \\ con escape.
        fun wifiField(key: String): String {
            val m = Regex(key + ":((?:\\\\.|[^;])*)").find(text) ?: return ""
            return m.groupValues[1].replace(Regex("\\\\(.)"), "$1")
        }
        val wifi = if (text.startsWith("WIFI:", true)) {
            val ssid = wifiField("S"); val pass = wifiField("P")
            "\n\n" + t("qr_wifi") + ": $ssid" + if (pass.isNotEmpty()) "\nPassword: $pass" else ""
        } else ""
        val others = if (codes.size > 1)
            "\n\n" + t("code_others") + ":\n" +
                codes.drop(1).joinToString("\n") { it.format + ": " + it.text }
        else ""
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(14), dp(20), dp(6))
        }
        box.addView(label(t("code_format") + ": " + first.format + "\n\n" + text + wifi + others, 16f, ink).apply { setTextIsSelectable(true) })
        lateinit var dlg: android.app.AlertDialog
        fun actionBtn(labelText: String, action: () -> Unit) {
            box.addView(btn(labelText, cardBg, ink) { action() }, lp().apply { topMargin = dp(10) })
        }
        actionBtn(t("qr_copy")) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("QR", text))
            toast(t("qr_copied")); dlg.dismiss()
        }
        if (text.startsWith("http://", true) || text.startsWith("https://", true) ||
            text.startsWith("mailto:", true) || text.startsWith("tel:", true) || text.startsWith("geo:", true) ||
            text.startsWith("sms:", true) || text.startsWith("smsto:", true)) {
            actionBtn(t("qr_open_link")) {
                // Anti-phishing/antispam 1.4.5: mai aprire diretto. Mostra
                // destinazione vera e rischi (http, IP, punycode, trucco @,
                // azioni email/SMS/telefono che possono costare o spammare).
                val uri = Uri.parse(text.trim())
                val host = uri.host ?: ""
                val risks = mutableListOf<String>()
                if (uri.scheme.equals("http", true)) risks.add(t("link_risk_http"))
                if (host.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}")) || host.contains(":"))
                    risks.add(t("link_risk_ip"))
                if (host.contains("xn--", true)) risks.add(t("link_risk_puny"))
                if (!uri.userInfo.isNullOrEmpty()) risks.add(t("link_risk_userinfo"))
                if (uri.scheme?.lowercase(Locale.ROOT) in setOf("mailto", "tel", "sms", "smsto"))
                    risks.add(t("link_risk_action"))
                val dest = if (host.isNotEmpty()) host else text.trim()
                dialog().setTitle(t("link_warn_title"))
                    .setMessage(t("link_warn_msg") + "\n\n" + dest + "\n\n" + text.trim() +
                        if (risks.isEmpty()) "" else "\n\n⚠ " + risks.joinToString("\n⚠ "))
                    .setPositiveButton(t("link_open_anyway")) { _, _ ->
                        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                        catch (e: Exception) { toast(t("no_app_open")) }
                        dlg.dismiss()
                    }
                    .setNegativeButton(t("cancel"), null).show()
            }
        }
        actionBtn(t("share")) {
            try {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
                }, t("share_with")))
            } catch (e: Exception) { toast(t("share_fail")) }
            dlg.dismiss()
        }
        actionBtn(t("qr_save_txt")) {
            thread {
                val ok = try {
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    var dest = File(dir, "qr.txt"); var i = 1
                    while (dest.exists()) { dest = File(dir, "qr ($i).txt"); i++ }
                    dest.writeText(text); true
                } catch (e: Exception) { false }
                runOnUiThread { toast(if (ok) t("qr_saved") else t("share_fail")); if (ok) invalidateCache() }
            }
            dlg.dismiss()
        }
        dlg = dialog().setTitle(t("qr_result")).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("OK", null).create()
        dlg.show()
    }

    // ---------- PLUGIN KRYLO (intent dedicato) ----------
    private data class KryloPlugin(val label: String, val pkg: String,
        val activity: String, val desc: String, val official: Boolean = false)
    private fun isOfficialPluginPackage(pkg: String): Boolean =
        pkg in setOf(
            "it.spaziolibero.plugin.imageconverter",
            "it.spaziolibero.plugin.texteditor",
            "it.spaziolibero.plugin.batchrename",
            "it.spaziolibero.plugin.audioextractor",
            "it.spaziolibero.plugin.folderbackup",
            "it.spaziolibero.plugin.documentscanner") &&
            UpdateLogic.signerMatchesExpected(
                "03afe19d62df543d47480cd4dfe379857f689284ff9c91d89e15b6a05e024d2a",
                signerInfo(pkg, null))
    private fun kryloPlugins(): List<KryloPlugin> {
        // BUG 1.6.12: il plugin dichiarava <data image/*> nel filtro
        // PLUGIN, ma la query non aveva tipo: Android non lo faceva
        // corrispondere, quindi Impostazioni/catalogo/menu lo vedevano
        // come non installato. Query con e senza tipo, unite e dedupe.
        val found = LinkedHashMap<String, KryloPlugin>()
        for (type in listOf<String?>(null, "*/*", "image/*")) {
            try {
                val intent = Intent("it.spaziolibero.app.action.PLUGIN")
                    .addCategory(Intent.CATEGORY_DEFAULT)
                if (type != null) intent.type = type
                @Suppress("DEPRECATION")
                val rows = packageManager.queryIntentActivities(intent,
                    android.content.pm.PackageManager.GET_META_DATA or
                    android.content.pm.PackageManager.MATCH_ALL)
                for (ri in rows) {
                    if (ri.activityInfo.packageName == packageName) continue
                    if (!ri.activityInfo.enabled || !ri.activityInfo.exported) continue
                    val meta = ri.activityInfo.metaData
                    val pkg = ri.activityInfo.packageName
                    val official = isOfficialPluginPackage(pkg)
                    val catalog = officialPlugins.firstOrNull { it.pkg == pkg }
                    val plugin = KryloPlugin(
                        label = if (official && catalog != null) t(catalog.nameKey)
                            else ri.loadLabel(packageManager).toString(),
                        pkg = pkg,
                        activity = ri.activityInfo.name,
                        desc = if (official && catalog != null) t(catalog.subKey)
                            else meta?.getString("krylo_plugin_description") ?: pkg,
                        official = official
                    )
                    found[plugin.pkg + "/" + plugin.activity] = plugin
                }
            } catch (e: Exception) { }
        }
        return found.values.sortedBy { it.label.lowercase(Locale.ROOT) }
    }
    private data class OfficialPluginState(val plugin: KryloPlugin,
        val versionName: String, val versionCode: Long, val verified: Boolean)
    private fun officialPluginState(op: OfficialPlugin): OfficialPluginState? {
        // Versione REALE installata: senza confronto col catalogo,
        // un plugin vecchio risultava "Installato: apri" per sempre
        // e gli aggiornamenti (es. fix status bar) non arrivavano.
        return try {
            val info = packageManager.getPackageInfo(op.pkg, 0)
            if (info.applicationInfo?.enabled == false) null
            else {
                val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                val verified = isOfficialPluginPackage(op.pkg)
                val plugin = kryloPlugins().firstOrNull { it.pkg == op.pkg }
                    ?: KryloPlugin(t(op.nameKey), op.pkg, op.activity, t(op.subKey), verified)
                OfficialPluginState(plugin, info.versionName ?: "?", code, verified)
            }
        } catch (e: Exception) { null }
    }
    private fun showPlugins(file: File? = null) {
        // Menu plugin filtrato per tipo file: ufficiali noti solo per
        // i tipi che gestiscono, sconosciuti/terzi sempre mostrati.
        val allPlugins = kryloPlugins()
        val plugins = if (file == null) allPlugins else {
            val ext = file.extension.lowercase(Locale.ROOT)
            val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
            val textExts = setOf("txt", "log", "md", "json", "xml", "csv", "ini",
                "sh", "kt", "java", "py", "html", "css", "js", "php")
            allPlugins.filter { plugin ->
                when (plugin.pkg) {
                    "it.spaziolibero.plugin.imageconverter" ->
                        file.isDirectory || ext in imageExts
                    "it.spaziolibero.plugin.texteditor" ->
                        file.isDirectory || ext in textExts
                    "it.spaziolibero.plugin.audioextractor" ->
                        file.isDirectory || ext in videoExts ||
                            ext in setOf("mp3", "wav", "ogg", "flac", "m4a", "aac", "opus")
                    "it.spaziolibero.plugin.documentscanner" ->
                        file.isDirectory || ext in imageExts || ext == "pdf"
                    // batchrename/folderbackup e sconosciuti: sempre
                    else -> true
                }
            }
        }
        if (plugins.isEmpty()) {
            dialog().setTitle(t("plugin_search")).setMessage(t("plugin_none_msg"))
                .setPositiveButton("OK", null).show()
            return
        }
        sheetMenu(t("plugin_search"), plugins.map {
            it.label + (if (it.official) "" else " • " + t("plugin_unverified")) +
                "\n" + it.desc
        }) { w ->
            openPlugin(plugins[w], file)
        }
    }
// Catalogo ufficiale: Convertitore (Step 1) + Editor testo (Step 2)
    // + Rinomina in massa (Step 3) + Estrattore audio (Step 4)
    // + Backup cartelle (Step 5) + Scanner documenti (Step 6).
    // Release GitHub plugins-v1.2.0 separata dalle beta Krylo: nelle
    // note NON c'e' la riga "versionCode:" che legge l'update checker,
    // quindi non viene mai proposta come aggiornamento dell'app.
    private data class OfficialPlugin(val nameKey: String, val subKey: String,
        val pkg: String, val activity: String, val apkName: String, val url: String,
        val sha256: String, val versionName: String, val versionCode: Long)
    private val officialPlugins = listOf(
        OfficialPlugin("plugin_official_image", "plugin_official_image_sub",
            "it.spaziolibero.plugin.imageconverter",
            "it.spaziolibero.plugin.imageconverter.MainActivity",
            "Krylo-Image-Converter-1.0.8.apk",
            "https://github.com/Orkxrate/Krylo/releases/download/plugins-v1.2.0/Krylo-Image-Converter-1.0.8.apk",
            "9be52adcfa3bcfdc7f9961f2d2aa1a3f0a8b7d68643e2db0b04d9c3207d4f3f7", "1.0.8", 9),
        OfficialPlugin("plugin_official_text", "plugin_official_text_sub",
            "it.spaziolibero.plugin.texteditor",
            "it.spaziolibero.plugin.texteditor.MainActivity",
            "Krylo-Text-Editor-1.0.7.apk",
            "https://github.com/Orkxrate/Krylo/releases/download/plugins-v1.2.0/Krylo-Text-Editor-1.0.7.apk",
            "d5a44bb0d5050eace63c806e68577857a34c783b0dfcb9ab17d822d1e90678d0", "1.0.7", 8),
        OfficialPlugin("plugin_official_rename", "plugin_official_rename_sub",
            "it.spaziolibero.plugin.batchrename",
            "it.spaziolibero.plugin.batchrename.MainActivity",
            "Krylo-Batch-Rename-1.0.8.apk",
            "https://github.com/Orkxrate/Krylo/releases/download/plugins-v1.2.0/Krylo-Batch-Rename-1.0.8.apk",
            "3f143b2390b30a4f60bc5e33340550c125c9e98e2711cbdd4295d736f5912ea2", "1.0.8", 9),
        OfficialPlugin("plugin_official_audio", "plugin_official_audio_sub",
            "it.spaziolibero.plugin.audioextractor",
            "it.spaziolibero.plugin.audioextractor.MainActivity",
            "Krylo-Audio-Extractor-1.0.7.apk",
            "https://github.com/Orkxrate/Krylo/releases/download/plugins-v1.2.0/Krylo-Audio-Extractor-1.0.7.apk",
            "9b2e60c3c125564d6549c1d8b4e31099897d3ef5e6bd41aceeb92c06b974fd00", "1.0.7", 8),
        OfficialPlugin("plugin_official_backup", "plugin_official_backup_sub",
            "it.spaziolibero.plugin.folderbackup",
            "it.spaziolibero.plugin.folderbackup.MainActivity",
            "Krylo-Folder-Backup-1.0.6.apk",
            "https://github.com/Orkxrate/Krylo/releases/download/plugins-v1.2.0/Krylo-Folder-Backup-1.0.6.apk",
            "52450bc96df4eee0001c18624dd6509ac8ffb1631f125965dbd93efdeee82460", "1.0.6", 7),
        OfficialPlugin("plugin_official_scanner", "plugin_official_scanner_sub",
            "it.spaziolibero.plugin.documentscanner",
            "it.spaziolibero.plugin.documentscanner.MainActivity",
            "Krylo-Document-Scanner-1.0.4.apk",
            "https://github.com/Orkxrate/Krylo/releases/download/plugins-v1.2.0/Krylo-Document-Scanner-1.0.4.apk",
            "16f6da1d4cbd9517545b76011f6bf1dacd6f20891779197fa8fd1945c7bb0e4c", "1.0.4", 5)
    )
    private fun showPluginCatalog() {
        val states = officialPlugins.associate { it.pkg to officialPluginState(it) }
        val items = officialPlugins.map { op ->
            val st = states[op.pkg]
            t(op.nameKey) + " " + op.versionName + "\n" + t(op.subKey) + "\n" + when {
                st != null && !st.verified -> t("plugin_unverified")
                st == null -> t("plugin_not_installed")
                st.versionCode < op.versionCode -> String.format(Locale.ROOT,
                    t("plugin_update_available"), st.versionName, op.versionName)
                else -> t("plugin_installed_open") + " \u00b7 v" + st.versionName
            }
        }
        sheetMenu(t("plugin_catalog"), items, rowMaxLines = 3, rowHeightDp = 88) { w ->
            val op = officialPlugins[w]
            val st = officialPluginState(op)
            // Vecchio = aggiorna; aggiornato = apri; assente = scarica.
            // Stable senza INTERNET: download ufficiale nel browser.
            if (st != null && st.verified && st.versionCode >= op.versionCode) openPlugin(st.plugin)
            else if (STABLE_CHANNEL) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(op.url))) }
                catch (e: Exception) { toast(op.url) }
            } else downloadOfficialPlugin(op)
        }
    }
    @Volatile private var pluginDownloading = false
    private fun downloadOfficialPlugin(op: OfficialPlugin) {
        if (pluginDownloading) { toast(t("plugin_downloading"), true); return }
        pluginDownloading = true
        toast(t("plugin_downloading"), true)
        thread {
            var dest: File? = null
            var ok = false
            try {
                // TOCTOU come per l'update: download e verifica SHA/firma
                // in cache privata, non in Download pubblico dove il file
                // verificato poteva essere scambiato prima dell'installer.
                val dir = File(cacheDir, "plugins").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
                dir.listFiles()?.forEach { old ->
                    if (old.lastModified() in 1 until cutoff)
                        SafeFileOps.deleteTree(old)
                }
                SafeFileOps.deleteTree(File(dir, op.apkName))
                val conn = httpsGet(op.url, null)
                if (conn.responseCode !in 200..299) throw Exception("HTTP " + conn.responseCode)
                if (conn.contentLengthLong > 100L * 1024 * 1024)
                    throw Exception("plugin too large")
                dest = conn.inputStream.use { input ->
                    SafeFileOps.writeStreamToUnique(input, dir, op.apkName,
                        100L * 1024 * 1024)
                }
                conn.disconnect()
                if (dest == null) throw Exception("plugin download failed")
                val sha = UpdateLogic.sha256Hex(dest)
                val info = packageManager.getPackageArchiveInfo(dest.absolutePath, 0)
                val archiveCode = if (info == null) -1L
                    else if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                ok = sha.equals(op.sha256, ignoreCase = true) &&
                    info != null && info.packageName == op.pkg &&
                    archiveCode == op.versionCode &&
                    UpdateLogic.signerMatchesExpected(
                        "03afe19d62df543d47480cd4dfe379857f689284ff9c91d89e15b6a05e024d2a",
                        signerInfo(op.pkg, dest.absolutePath))
                if (!ok) dest.delete()
            } catch (e: Exception) { ok = false }
            runOnUiThread {
                pluginDownloading = false
                val f = dest
                when {
                    ok && f != null && f.exists() -> {
                        // Scelta installatore all'utente, mai forzata.
                        try {
                            val uri = FileShareProvider.uriFor("$packageName.fileprovider", f)
                            val view = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri,
                                    "application/vnd.android.package-archive")
                                grantClip(this, listOf(uri), f.name)
                            }
                            val chooser = Intent.createChooser(view, t("install_with"))
                            grantClip(chooser, listOf(uri), f.name)
                            startActivity(chooser)
                        } catch (e: Exception) { toast(t("plugin_download_fail")) }
                    }
                    f != null && !f.exists() -> toast(t("plugin_verify_fail"))
                    else -> toast(t("plugin_download_fail"))
                }
            }
        }
    }
    private fun openPlugin(plugin: KryloPlugin, file: File? = null,
        confirmedUnverified: Boolean = false) {
        if (!plugin.official && !isOfficialPluginPackage(plugin.pkg) &&
            !confirmedUnverified) {
            dialog().setTitle(t("plugin_unverified"))
                .setMessage(plugin.label + "\n" + plugin.pkg + "\n\n" +
                    t("plugin_unverified_msg"))
                .setPositiveButton("OK") { _, _ ->
                    openPlugin(plugin, file, confirmedUnverified = true)
                }
                .setNegativeButton(t("cancel"), null).show()
            return
        }
        try {
            val intent = Intent("it.spaziolibero.app.action.PLUGIN").apply {
                setClassName(plugin.pkg, plugin.activity)
                addCategory(Intent.CATEGORY_DEFAULT)
                putExtra("krylo_version", installedVersionName())
                // Path assoluti solo a plugin ufficiali verificati:
                // gli altri ricevono solo l'URI con grant.
                val officialNow = plugin.official && isOfficialPluginPackage(plugin.pkg)
                if (officialNow)
                    putExtra("krylo_current_dir", currentDir.absolutePath)
                // Tema scelto in Krylo: il plugin lo applica e lo
                // ricorda anche per l'avvio autonomo dal launcher.
                putExtra("krylo_theme_mode", themeMode)
                putExtra("krylo_theme_dark", dark)
                putExtra("krylo_bg_color",
                    prefs.getString("bg_color", "predefinito") ?: "predefinito")
                putExtra("krylo_language_mode",
                    prefs.getString("language", "sistema") ?: "sistema")
                putExtra("krylo_language", langCode())
                putExtra("krylo_animations", animationsOn())
                putExtra("krylo_font_scale", fontScale())
                if (file != null) {
                    val uri = FileShareProvider.uriFor("$packageName.fileprovider", file)
                    if (officialNow) putExtra("krylo_file_path", file.absolutePath)
                    putExtra(Intent.EXTRA_STREAM, uri)
                    setDataAndType(uri, mimeOf(file))
                    clipData = android.content.ClipData.newUri(contentResolver, file.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            startActivity(intent)
            if (!animationsOn()) @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        } catch (e: Exception) { toast(t("plugin_open_fail") + ": " + plugin.label) }
    }
    private fun checkRoot() {
        if (accessType() != "su" && !shizukuReady()) { requestShizukuPermission(); return }
        thread {
            var status = "none"
            val result = try {
                val res = execPrivileged("id; getenforce 2>/dev/null")
                val out = res?.second?.trim() ?: ""
                val code = res?.first ?: -1
                when {
                    code == 0 && out.contains("uid=0") -> { status = "active"; t("root_active_msg") + ": " + out.replace("\n", " · ") }
                    code == 0 && out.contains("uid=2000") -> { status = "active"; t("root_backend_active") + " (Shizuku shell): " + out.replace("\n", " · ") }
                    else -> { status = "denied"; t("root_denied_msg") + " (" + code + ")" }
                }
            } catch (e: Exception) {
                status = "none"; t("root_none_msg")
            }
            prefs.edit().putString("root_status", status).apply()
            runOnUiThread {
                if (tab == "impostazioni") showSettings()
                dialog().setTitle(t("root_status")).setMessage(result)
                    .setPositiveButton("OK") { _, _ -> if (tab == "impostazioni") showSettings() }.show()
            }
        }
    }
}
