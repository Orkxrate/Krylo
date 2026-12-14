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

/** Krylo 2.0 — file manager + pulizia onesta, ispirato a Files by Google e Cx File Explorer. */
class MainActivity : Activity() {

    // Colori dinamici: Monet (Material You) su Pixel/Android 12+, tema chiaro/scuro/sistema
    private var ink = Color.parseColor("#1C1917")
    private var gold = Color.parseColor("#B8860B")
    private var cream = Color.parseColor("#FAF7F0")
    private var cardBg = Color.WHITE
    private var muted = Color.parseColor("#78716C")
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
            ink = Color.parseColor("#1C1917"); muted = Color.parseColor("#78716C")
            cream = monetBg ?: Color.parseColor("#FAF7F0")
            cardBg = monetCard ?: Color.WHITE
            line = Color.parseColor("#E7E0D2"); accentSoft = monetAccentSoft ?: Color.parseColor("#F5ECD7")
            gold = monetAccent ?: Color.parseColor("#B8860B")
        }
    }

    private lateinit var content: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var overlay: FrameLayout
    private val rowViews = mutableMapOf<String, Pair<LinearLayout, ImageView>>()
    private var savedScrollY = 0
    private lateinit var bottomNav: LinearLayout
    private var tab = "home"
    private var currentDir: File = Environment.getExternalStorageDirectory()
    private var sortMode = "nome" // nome | dimensione | data
    private val selected = mutableSetOf<String>()
    private var clipboard: Pair<List<File>, Boolean>? = null // files, isCut
    private var categoryFilter: Pair<String, Set<String>>? = null
    // Cache categorie: niente walkFiles completo a ogni refresh/operazione
    private val categoryCache = mutableMapOf<String, List<File>>()
    private var statsCache: Map<String, Pair<Int, Long>>? = null
    private var recentCache: List<File>? = null
    private fun invalidateCache() {
        categoryCache.clear(); statsCache = null; recentCache = null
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

    data class Found(val file: File, val reason: String)
    private val checks = mutableListOf<Pair<android.widget.TextView, Found>>()
    private var lastScan: List<Found>? = null
    private var cleanGroup: String? = null
    private val dateFmt = SimpleDateFormat("d MMM yyyy", Locale.ITALY)

    private val categories = listOf(
        Triple("images", R.drawable.ic_image, setOf("jpg","jpeg","png","webp","gif","heic","bmp")),
        Triple("videos", R.drawable.ic_video, setOf("mp4","mkv","avi","mov","webm","3gp")),
        Triple("audio", R.drawable.ic_audio, setOf("mp3","wav","ogg","flac","m4a","aac")),
        Triple("documents", R.drawable.ic_doc, setOf("pdf","doc","docx","xls","xlsx","ppt","pptx","txt","odt")),
        Triple("archives", R.drawable.ic_archive, setOf("zip","rar","7z","tar","gz","xz")),
        Triple("apks", R.drawable.ic_apk, setOf("apk","apks","xapk"))
    )


    // Traduzioni: segue la lingua di sistema (it/en/es/fr/de/pt, fallback inglese)
    private fun t(key: String): String {
        val chosen = prefs.getString("language", "sistema") ?: "sistema"
        val lang = if (chosen == "sistema") Locale.getDefault().language else chosen
        return STRINGS4[lang]?.get(key) ?: STRINGS3[lang]?.get(key) ?: STRINGS2[lang]?.get(key) ?: STRINGS[lang]?.get(key)
            ?: STRINGS4["en"]?.get(key) ?: STRINGS2["en"]?.get(key) ?: STRINGS["en"]!![key] ?: key
    }
    companion object {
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
                "search_hint" to "Cerca file per nome…", "search" to "Cerca", "categories" to "Categorie",
                "quick_clean" to "Pulizia rapida", "recent" to "Recenti", "analyze" to "Analizza il telefono",
                "theme" to "Tema", "theme_system" to "Sistema (Monet)", "theme_light" to "Chiaro", "theme_dark" to "Scuro",
                "appearance" to "Aspetto", "permissions" to "Permessi", "about" to "Informazioni"
            ),
            "en" to mapOf(
                "home" to "Home", "file" to "Files", "clean" to "Clean", "trash" to "Trash",
                "settings" to "Settings", "images" to "Images", "videos" to "Videos",
                "audio" to "Audio", "documents" to "Documents", "archives" to "Archives", "apks" to "APK apps",
                "internal" to "Internal storage", "free" to "free", "of" to "of", "used" to "used",
                "search_hint" to "Search files by name…", "search" to "Search", "categories" to "Categories",
                "quick_clean" to "Quick clean", "recent" to "Recent", "analyze" to "Analyze phone",
                "theme" to "Theme", "theme_system" to "System (Monet)", "theme_light" to "Light", "theme_dark" to "Dark",
                "appearance" to "Appearance", "permissions" to "Permissions", "about" to "About"
            ),
            "es" to mapOf(
                "home" to "Inicio", "file" to "Archivos", "clean" to "Limpieza", "trash" to "Papelera",
                "settings" to "Ajustes", "images" to "Imágenes", "videos" to "Vídeos",
                "audio" to "Audio", "documents" to "Documentos", "archives" to "Archivos zip", "apks" to "Apps APK",
                "internal" to "Almacenamiento interno", "free" to "libres", "of" to "de", "used" to "ocupado",
                "search_hint" to "Buscar archivos por nombre…", "search" to "Buscar", "categories" to "Categorías",
                "quick_clean" to "Limpieza rápida", "recent" to "Recientes", "analyze" to "Analizar el teléfono",
                "theme" to "Tema", "theme_system" to "Sistema (Monet)", "theme_light" to "Claro", "theme_dark" to "Oscuro",
                "appearance" to "Apariencia", "permissions" to "Permisos", "about" to "Información"
            ),
            "fr" to mapOf(
                "home" to "Accueil", "file" to "Fichiers", "clean" to "Nettoyage", "trash" to "Corbeille",
                "settings" to "Paramètres", "images" to "Images", "videos" to "Vidéos",
                "audio" to "Audio", "documents" to "Documents", "archives" to "Archives", "apks" to "Apps APK",
                "internal" to "Stockage interne", "free" to "libres", "of" to "sur", "used" to "utilisé",
                "search_hint" to "Rechercher un fichier…", "search" to "Chercher", "categories" to "Catégories",
                "quick_clean" to "Nettoyage rapide", "recent" to "Récents", "analyze" to "Analyser le téléphone",
                "theme" to "Thème", "theme_system" to "Système (Monet)", "theme_light" to "Clair", "theme_dark" to "Sombre",
                "appearance" to "Apparence", "permissions" to "Autorisations", "about" to "À propos"
            ),
            "de" to mapOf(
                "home" to "Start", "file" to "Dateien", "clean" to "Reinigen", "trash" to "Papierkorb",
                "settings" to "Einstellungen", "images" to "Bilder", "videos" to "Videos",
                "audio" to "Audio", "documents" to "Dokumente", "archives" to "Archive", "apks" to "APK-Apps",
                "internal" to "Interner Speicher", "free" to "frei", "of" to "von", "used" to "belegt",
                "search_hint" to "Dateien nach Name suchen…", "search" to "Suchen", "categories" to "Kategorien",
                "quick_clean" to "Schnellreinigung", "recent" to "Zuletzt", "analyze" to "Telefon analysieren",
                "theme" to "Design", "theme_system" to "System (Monet)", "theme_light" to "Hell", "theme_dark" to "Dunkel",
                "appearance" to "Darstellung", "permissions" to "Berechtigungen", "about" to "Info"
            ),
            "pt" to mapOf(
                "home" to "Início", "file" to "Ficheiros", "clean" to "Limpeza", "trash" to "Lixo",
                "settings" to "Definições", "images" to "Imagens", "videos" to "Vídeos",
                "audio" to "Áudio", "documents" to "Documentos", "archives" to "Arquivos", "apks" to "Apps APK",
                "internal" to "Armazenamento interno", "free" to "livres", "of" to "de", "used" to "ocupado",
                "search_hint" to "Procurar ficheiros pelo nome…", "search" to "Procurar", "categories" to "Categorias",
                "quick_clean" to "Limpeza rápida", "recent" to "Recentes", "analyze" to "Analisar o telemóvel",
                "theme" to "Tema", "theme_system" to "Sistema (Monet)", "theme_light" to "Claro", "theme_dark" to "Escuro",
                "appearance" to "Aspeto", "permissions" to "Permissões", "about" to "Sobre"
            )
        )

        private val STRINGS3: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf("donate" to "Dona", "donate_sub" to "Sezione in arrivo, per ora chiusa. Grazie per il pensiero!", "support" to "Supporto", "support_sub" to "Aiuto e contatti", "bug" to "Segnala un bug", "bug_sub" to "Invia una segnalazione con i dati tecnici del telefono", "select_all" to "Seleziona tutto", "move_to" to "Sposta", "compress" to "Comprimi ZIP", "extract" to "Estrai ZIP", "hidden_files" to "File nascosti", "show" to "Mostra", "hide" to "Nascondi", "here" to "qui", "verify_zip" to "Verifica archivio", "install" to "Installa", "view" to "Visualizza", "open" to "Apri", "install_perm" to "Consenti a Krylo di installare app"),
            "en" to mapOf("donate" to "Donate", "donate_sub" to "Coming soon, closed for now. Thanks for thinking of it!", "support" to "Support", "support_sub" to "Help and contacts", "bug" to "Report a bug", "bug_sub" to "Send a report with device technical info", "select_all" to "Select all", "move_to" to "Move", "compress" to "Compress ZIP", "extract" to "Extract ZIP", "hidden_files" to "Hidden files", "show" to "Show", "hide" to "Hide", "here" to "here", "verify_zip" to "Verify archive", "install" to "Install", "view" to "View", "open" to "Open", "install_perm" to "Allow Krylo to install apps"),
            "es" to mapOf("donate" to "Donar", "donate_sub" to "Próximamente, cerrado por ahora. ¡Gracias!", "support" to "Soporte", "support_sub" to "Ayuda y contactos", "bug" to "Reportar un error", "bug_sub" to "Enviar un informe con datos técnicos", "select_all" to "Seleccionar todo", "move_to" to "Mover", "compress" to "Comprimir ZIP", "extract" to "Extraer ZIP", "hidden_files" to "Archivos ocultos", "show" to "Mostrar", "hide" to "Ocultar", "here" to "aquí", "verify_zip" to "Verificar archivo", "install" to "Instalar", "view" to "Ver", "open" to "Abrir", "install_perm" to "Permite a Krylo instalar apps"),
            "fr" to mapOf("donate" to "Faire un don", "donate_sub" to "Bientôt, fermé pour le moment. Merci !", "support" to "Assistance", "support_sub" to "Aide et contacts", "bug" to "Signaler un bug", "bug_sub" to "Envoyer un rapport avec les infos techniques", "select_all" to "Tout sélectionner", "move_to" to "Déplacer", "compress" to "Compresser ZIP", "extract" to "Extraire ZIP", "hidden_files" to "Fichiers cachés", "show" to "Afficher", "hide" to "Masquer", "here" to "ici", "verify_zip" to "Vérifier l'archive", "install" to "Installer", "view" to "Afficher", "open" to "Ouvrir", "install_perm" to "Autorisez Krylo à installer des apps"),
            "de" to mapOf("donate" to "Spenden", "donate_sub" to "Kommt bald, noch geschlossen. Danke!", "support" to "Support", "support_sub" to "Hilfe und Kontakt", "bug" to "Bug melden", "bug_sub" to "Bericht mit technischen Gerätedaten senden", "select_all" to "Alles auswählen", "move_to" to "Verschieben", "compress" to "ZIP komprimieren", "extract" to "ZIP entpacken", "hidden_files" to "Versteckte Dateien", "show" to "Anzeigen", "hide" to "Ausblenden", "here" to "hier", "verify_zip" to "Archiv prüfen", "install" to "Installieren", "view" to "Ansehen", "open" to "Öffnen", "install_perm" to "Krylo das Installieren von Apps erlauben"),
            "pt" to mapOf("donate" to "Doar", "donate_sub" to "Em breve, fechado por agora. Obrigado!", "support" to "Suporte", "support_sub" to "Ajuda e contactos", "bug" to "Reportar um erro", "bug_sub" to "Enviar relatório com dados técnicos", "select_all" to "Selecionar tudo", "move_to" to "Mover", "compress" to "Comprimir ZIP", "extract" to "Extrair ZIP", "hidden_files" to "Ficheiros ocultos", "show" to "Mostrar", "hide" to "Ocultar", "here" to "aqui", "verify_zip" to "Verificar arquivo", "install" to "Instalar", "view" to "Ver", "open" to "Abrir", "install_perm" to "Permita ao Krylo instalar apps")
        )
        private val STRINGS2: Map<String, Map<String, String>> = mapOf(
            "it" to mapOf(
                "cancel" to "Annulla",
                "grant" to "Concedi permesso",
                "perm_needed" to "Permesso necessario",
                "perm_msg" to "Per leggere e gestire i file serve l'accesso alla memoria. Nessun dato lascia il telefono: tutto è locale, l'app non ha nemmeno il permesso internet.",
                "perm_card" to "Serve il permesso di accesso ai file",
                "perm_card_sub" to "Senza, Krylo non può vedere la memoria interna.",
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
                "nothing_clean" to "Niente da pulire 👍",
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
                "perm_card_sub" to "Without it, Krylo cannot see internal storage.",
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
                "nothing_clean" to "Nothing to clean 👍",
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
                "perm_card_sub" to "Sin él, Krylo no puede ver el almacenamiento interno.",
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
                "nothing_clean" to "Nada que limpiar 👍",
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
                "perm_card_sub" to "Sans elle, Krylo ne peut pas voir le stockage interne.",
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
                "nothing_clean" to "Rien à nettoyer 👍",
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
                "perm_card_sub" to "Ohne ihn kann Krylo den internen Speicher nicht sehen.",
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
                "nothing_clean" to "Nichts zu reinigen 👍",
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
                "perm_card_sub" to "Sem ela, o Krylo não consegue ver o armazenamento interno.",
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
                "nothing_clean" to "Nada para limpar 👍",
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
        applyTheme()
        buildUi()
        showTab("home")
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
        handleIncomingIntent(intent)
        intent = Intent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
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
        if (uris.isEmpty()) return
        // APK aperto con Krylo: installa diretto, niente copia "file"
        val firstName = try {
            var n = ""
            contentResolver.query(uris[0], null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) n = c.getString(idx) ?: ""
            }; n
        } catch (e: Exception) { "" }
        val mimeIn = try { contentResolver.getType(uris[0]) ?: "" } catch (e: Exception) { "" }
        if (firstName.lowercase(Locale.ROOT).endsWith(".apk") ||
            mimeIn == "application/vnd.android.package-archive" || intent.type == "application/vnd.android.package-archive") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                toast(t("install_perm"))
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                return
            }
            try {
                startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uris[0], "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (e: Exception) { toast(t("share_fail")) }
            return
        }
        thread {
            val destDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS)
            val saved = mutableListOf<File>()
            for (uri in uris) {
                try {
                    var name = "file"
                    contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
                    }
                    var dest = File(destDir, name)
                    if (!dest.exists()) {
                        contentResolver.openInputStream(uri)?.use { input ->
                            dest.outputStream().use { input.copyTo(it) }
                        }
                    }
                    if (dest.exists() && dest.length() > 0) saved.add(dest)
                } catch (e: Exception) { }
            }
            runOnUiThread {
                if (saved.isNotEmpty()) {
                    currentDir = destDir; categoryFilter = null
                    selected.clear(); selected.addAll(saved.map { it.absolutePath })
                    tab = "file"; buildBottomNav(); showFiles()
                    scrollView.post {
                        rowViews[saved.first().absolutePath]?.first?.let { row ->
                            scrollView.smoothScrollTo(0, (row.parent as View).top)
                        }
                    }
                    toast("${saved.size} ${t("files_word")} → Download")
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            selected.isNotEmpty() -> { selected.clear(); refresh() }
            tab == "file" && categoryFilter != null -> { categoryFilter = null; showTab("home") }
            tab == "file" && currentDir.absolutePath != Environment.getExternalStorageDirectory().absolutePath -> {
                currentDir.parentFile?.let { currentDir = it }; showFiles()
            }
            tab == "pulizia" && cleanGroup != null && lastScan != null -> showResults(lastScan!!)
            tab == "pulizia" && lastScan != null -> { lastScan = null; showCleanHome() }
            tab != "home" -> showTab("home")
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(bg: Int, r: Int = 18) = GradientDrawable().apply {
        setColor(bg); cornerRadius = dp(r).toFloat()
        setStroke(dp(1), line)
    }
    private fun label(t: String, s: Float, c: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = s; setTextColor(c)
        typeface = Typeface.create("sans-serif-medium", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun btn(t: String, bg: Int, fg: Int, click: () -> Unit) = Button(this).apply {
        text = t; textSize = 14f; setTextColor(fg); isAllCaps = false
        background = rounded(bg, 12); setPadding(dp(14), dp(7), dp(14), dp(7)); minHeight = dp(40)
        setOnClickListener { click() }
    }
    private fun fmt(b: Long): String = when {
        b >= 1_000_000_000 -> String.format(Locale.ITALY, "%.1f GB", b / 1e9)
        b >= 1_000_000 -> String.format(Locale.ITALY, "%.1f MB", b / 1e6)
        b >= 1_000 -> String.format(Locale.ITALY, "%.0f KB", b / 1e3)
        else -> "$b B"
    }
    private val onGold: Int
        get() {
            val lum = (0.299 * Color.red(gold) + 0.587 * Color.green(gold) + 0.114 * Color.blue(gold)) / 255.0
            return if (lum > 0.6) Color.parseColor("#1C1917") else Color.WHITE
        }
    private fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(w, h)

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(cream)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(10))
        }
        header.addView(label("Kry", 26f, ink, true))
        header.addView(label("lo", 26f, gold, true))
        header.addView(View(this), lp(0, 1).apply { weight = 1f })
        header.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_settings); setColorFilter(muted)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
            setPadding(dp(2), dp(2), dp(2), dp(2))
            setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); showTab("impostazioni") }
        })
        root.addView(header)

        scrollView = ScrollView(this).apply { isVerticalScrollBarEnabled = prefBool("fast_scroll", true); scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY }
        val scroll = scrollView
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(170))
        }
        scroll.addView(content)
        root.addView(scroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 1f })

        bottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(cardBg); setPadding(dp(8), dp(4), dp(8), dp(18))
            elevation = dp(8).toFloat()
        }
        root.addView(bottomNav)
        val frame = FrameLayout(this)
        frame.addView(root)
        overlay = FrameLayout(this)
        frame.addView(overlay, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(frame)
        buildBottomNav()
    }

    private fun buildBottomNav() {
        bottomNav.removeAllViews()
        for ((key, icon, title) in listOf(
            Triple("home", R.drawable.ic_home, t("home")), Triple("file", R.drawable.ic_folder, t("file")),
            Triple("pulizia", R.drawable.ic_clean, t("clean")), Triple("cestino", R.drawable.ic_trash, t("trash")),
            Triple("impostazioni", R.drawable.ic_settings, t("settings"))
        )) {
            val active = tab == key
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(dp(2), dp(6), dp(2), dp(4))
                if (active) background = rounded(accentSoft, 14)
                setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); showTab(key) }
            }
            item.addView(ImageView(this).apply {
                setImageResource(icon); setColorFilter(if (active) gold else muted)
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            })
            item.addView(label(title, 11f, if (active) ink else muted, active).apply {
                gravity = Gravity.CENTER; maxLines = 1
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            bottomNav.addView(item, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        }
    }

    private fun showTab(key: String) {
        tab = key; selected.clear(); overlay.removeAllViews()
        if (prefBool("animations", true)) {
            content.alpha = 0f; content.translationY = dp(12).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(220).start()
        } else { content.alpha = 1f; content.translationY = 0f }
        if (key != "file") categoryFilter = null
        buildBottomNav()
        when (key) {
            "home" -> showHome()
            "file" -> showFiles()
            "pulizia" -> showCleanHome()
            "cestino" -> showTrash()
            "impostazioni" -> showSettings()
        }
    }
    private fun refresh(invalidate: Boolean = false) {
        if (invalidate) invalidateCache()
        // NON azzerare la selezione: serve per copia/sposta/comprimi multifile
        savedScrollY = scrollView.scrollY
        buildBottomNav()
        when (tab) {
            "home" -> showHome()
            "file" -> showFiles()
            "pulizia" -> showCleanHome()
            "cestino" -> showTrash()
            "impostazioni" -> showSettings()
        }
    }

    private fun hasAccess() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true
    private fun requestAccess() {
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
        storage.addView(label("${fmt(free)} ${t("free")}", 30f, ink, true).apply { setPadding(0, dp(2), 0, 0) })
        storage.addView(label("${t("of")} ${fmt(total)} • $usedPct% ${t("used")}", 14f, muted))
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = usedPct
            progressDrawable = GradientDrawable().apply { setColor(gold); cornerRadius = dp(6).toFloat() }
            background = GradientDrawable().apply { setColor(Color.parseColor("#44403C")); cornerRadius = dp(6).toFloat() }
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
            inputType = InputType.TYPE_CLASS_TEXT
        }
        searchRow.addView(searchInput, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f; rightMargin = dp(10) })
        searchRow.addView(btn(t("search"), gold, onGold) {
            val q = searchInput.text.toString().trim()
            if (q.isNotEmpty()) searchFiles(q)
        })
        content.addView(searchRow, lp().apply { bottomMargin = dp(6) })

        sectionTitle(t("categories"))
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(grid)
        val tileLabels = mutableMapOf<String, TextView>()
        for (row in categories.chunked(2)) {
            val rowLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((name, icon, exts) in row) {
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(cardBg, 18); setPadding(dp(16), dp(14), dp(16), dp(14))
                    setOnClickListener {
                        categoryFilter = name to exts; tab = "file"; buildBottomNav(); showFiles()
                    }
                }
                tile.addView(ImageView(this).apply {
                    setImageResource(icon); setColorFilter(gold)
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                })
                tile.addView(label(t(name), 16f, ink, true).apply { setPadding(0, dp(6), 0, 0) })
                val sizeLabel = label(t("calculating"), 13f, muted)
                tileLabels[name] = sizeLabel
                tile.addView(sizeLabel)
                rowLayout.addView(tile, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    weight = 1f; rightMargin = dp(10); bottomMargin = dp(10)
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
        recentBox.addView(label(t("loading"), 14f, muted))

        thread {
            val stats = categoryStats()
            val recent = recentFiles(8)
            runOnUiThread {
                if (tab != "home") return@runOnUiThread
                for ((name, pair) in stats) tileLabels[name]?.text = "${pair.first} ${t("files_word")} • ${fmt(pair.second)}"
                recentBox.removeAllViews()
                if (recent.isEmpty()) recentBox.addView(label(t("no_recent"), 14f, muted))
                for (f in recent) recentBox.addView(fileRow(f, showPath = true))
            }
        }
    }

    private fun walkFiles(maxDepth: Int = 6, visit: (File) -> Unit) {
        val skip = setOf("Android", ".SpazioLiberoTrash")
        fun walk(dir: File, depth: Int) {
            if (depth > maxDepth) return
            val children = try { dir.listFiles() } catch (e: Exception) { null } ?: return
            for (f in children) {
                if (f.isDirectory) {
                    if (f.name !in skip && (showHidden || !f.name.startsWith("."))) walk(f, depth + 1)
                } else visit(f)
            }
        }
        walk(Environment.getExternalStorageDirectory(), 0)
    }
    private fun categoryStats(): Map<String, Pair<Int, Long>> {
        statsCache?.let { return it }
        val map = categories.associate { it.first to (0 to 0L) }.toMutableMap()
        walkFiles { f ->
            val ext = f.extension.lowercase(Locale.ROOT)
            for ((name, _, exts) in categories) if (ext in exts) {
                val cur = map[name]!!; map[name] = (cur.first + 1) to (cur.second + f.length())
            }
        }
        statsCache = map
        return map
    }
    private fun recentFiles(n: Int): List<File> {
        recentCache?.let { return it.take(n) }
        val all = mutableListOf<File>()
        walkFiles(4) { all.add(it) }
        val sorted = all.sortedByDescending { it.lastModified() }
        recentCache = sorted
        return sorted.take(n)
    }
    private fun searchFiles(query: String) {
        tab = "file"; categoryFilter = null; buildBottomNav()
        content.removeAllViews()
        content.addView(label("${t("results_for")} \"$query\"", 18f, ink, true).apply { setPadding(0, 0, 0, dp(4)) })
        content.addView(label(t("searching"), 14f, muted))
        thread {
            val results = mutableListOf<File>()
            walkFiles { if (it.name.contains(query, ignoreCase = true)) results.add(it) }
            val sorted = results.sortedByDescending { it.lastModified() }.take(200)
            runOnUiThread {
                if (tab != "file") return@runOnUiThread
                content.removeAllViews()
                content.addView(label("${sorted.size} ${t("results_for")} \"$query\"", 18f, ink, true)
                    .apply { setPadding(0, 0, 0, dp(12)) })
                if (sorted.isEmpty()) content.addView(label(t("no_results"), 15f, muted))
                for (f in sorted) content.addView(fileRow(f, showPath = true))
            }
        }
    }

    // ---------- FILE ----------
    private fun iconFor(f: File): Int = when {
        f.isDirectory -> R.drawable.ic_folder
        else -> categories.firstOrNull { f.extension.lowercase(Locale.ROOT) in it.third }?.second ?: R.drawable.ic_file
    }
    private val thumbCache = mutableMapOf<String, android.graphics.Bitmap>()
    private fun loadThumb(f: File, icon: ImageView) {
        if (!prefBool("previews", true) || !f.isFile) return
        val ext = f.extension.lowercase(Locale.ROOT)
        val isImg = ext in setOf("jpg","jpeg","png","webp","gif","bmp")
        val isVid = ext in setOf("mp4","mkv","avi","mov","webm","3gp")
        if (ext == "apk") {
            thread {
                val bmp = try {
                    val info = packageManager.getPackageArchiveInfo(f.absolutePath, 0)
                    info?.applicationInfo?.let { ai ->
                        ai.sourceDir = f.absolutePath; ai.publicSourceDir = f.absolutePath
                        val d = ai.loadIcon(packageManager)
                        val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                        val canvas = android.graphics.Canvas(b)
                        d.setBounds(0, 0, 96, 96); d.draw(canvas); b
                    }
                } catch (e: Exception) { null }
                if (bmp != null) {
                    thumbCache[f.absolutePath] = bmp
                    runOnUiThread { icon.setImageBitmap(bmp); icon.clearColorFilter() }
                }
            }
            return
        }
        if (!isImg && !isVid) return
        thumbCache[f.absolutePath]?.let { icon.setImageBitmap(it); icon.clearColorFilter(); return }
        thread {
            val bmp = try {
                if (isImg) {
                    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts)
                } else {
                    val r = android.media.MediaMetadataRetriever()
                    r.setDataSource(f.absolutePath)
                    val b = r.getFrameAtTime(1000000)
                    r.release(); b
                }
            } catch (e: Exception) { null }
            if (bmp != null) {
                val small = android.graphics.Bitmap.createScaledBitmap(bmp, 96, 96, true)
                thumbCache[f.absolutePath] = small
                runOnUiThread { icon.setImageBitmap(small); icon.clearColorFilter() }
            }
        }
    }
    private fun fileRow(f: File, showPath: Boolean = false): LinearLayout {
        val isSel = f.absolutePath in selected
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(if (isSel) accentSoft else cardBg, 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val icon = ImageView(this).apply {
            setImageResource(if (isSel) R.drawable.ic_check else iconFor(f))
            setColorFilter(if (isSel) gold else muted)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(12) }
        }
        row.addView(icon)
        if (!isSel) loadThumb(f, icon)
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(label(f.name, 15f, ink).apply { maxLines = 2 })
        val sub = if (f.isDirectory) {
            val n = try { f.listFiles()?.size ?: 0 } catch (e: Exception) { 0 }
            val parts = mutableListOf("$n ${t("items")}")
            if (prefBool("show_date", true)) parts.add(dateFmt.format(Date(f.lastModified())))
            parts.joinToString(" • ")
        } else {
            val parts = mutableListOf<String>()
            if (prefBool("show_size", true)) parts.add(fmt(f.length()))
            if (prefBool("show_date", true)) parts.add(dateFmt.format(Date(f.lastModified())))
            parts.joinToString(" • ")
        }
        texts.addView(label(sub, 13f, muted))
        if (showPath) texts.addView(label(f.parent ?: "", 12f, muted).apply { maxLines = 1 })
        row.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        row.addView(label("⋮", 22f, muted).apply {
            setPadding(dp(10), dp(6), dp(2), dp(6))
            setOnClickListener { showFileMenu(f) }
        })
        row.setOnClickListener {
            if (selected.isNotEmpty()) toggleSelect(f)
            else if (f.isDirectory) { currentDir = f; categoryFilter = null; tab = "file"; buildBottomNav(); showFiles() }
            else openFile(f)
        }
        row.setOnLongClickListener {
            row.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            toggleSelect(f); true
        }
        rowViews[f.absolutePath] = row to icon
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(row, lp().apply { bottomMargin = dp(8) })
        return wrap
    }
    private fun toggleSelect(f: File) {
        content.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        if (f.absolutePath in selected) selected.remove(f.absolutePath) else selected.add(f.absolutePath)
        // aggiorna SOLO la riga toccata e la barra sovrapposta: la lista non si muove
        rowViews[f.absolutePath]?.let { (row, icon) ->
            val sel = f.absolutePath in selected
            row.background = rounded(if (sel) accentSoft else cardBg, 16)
            if (sel) { icon.setImageResource(R.drawable.ic_check); icon.setColorFilter(gold) }
            else { icon.setImageResource(iconFor(f)); icon.setColorFilter(muted); loadThumb(f, icon) }
        }
        if (selected.isEmpty()) overlay.removeAllViews() else selectionBar()
    }

    private fun showFab() {
        if (selected.isNotEmpty()) return
        val fab = label("+", 30f, onGold, true).apply {
            gravity = Gravity.CENTER
            background = rounded(gold, 28)
            setOnClickListener {
                sheetMenu(t("create"), listOf(t("new_folder"), t("new_text_file"))) { w ->
                    if (w == 0) createFolder() else createTextFile()
                }
            }
        }
        overlay.addView(fab, FrameLayout.LayoutParams(dp(58), dp(58), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(18); bottomMargin = dp(96)
        })
    }
    private fun createTextFile() {
        val input = EditText(this).apply { hint = "nome.txt"; setTextColor(ink); setHintTextColor(muted); setPadding(dp(20), dp(14), dp(20), dp(10)) }
        dialog().setTitle(t("new_text_file")).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "nuovo.txt" }
                val f = File(currentDir, if (name.contains(".")) name else "$name.txt")
                try { if (f.createNewFile()) { toast(t("done")); showFiles() } else toast(t("exists_already")) }
                catch (e: Exception) { toast(t("share_fail")) }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun showFiles() {
        content.removeAllViews(); rowViews.clear()
        if (selected.isEmpty()) overlay.removeAllViews()
        if (!hasAccess()) { permissionCard(); return }
        val base = Environment.getExternalStorageDirectory()

        if (selected.isNotEmpty()) selectionBar()
        if (clipboard != null) pasteBar()
        showFab()

        val filter = categoryFilter
        if (filter != null) {
            fun render(results: List<File>) {
                if (tab != "file" || categoryFilter != filter) return
                content.removeAllViews(); rowViews.clear()
                if (selected.isNotEmpty()) selectionBar()
                if (clipboard != null) pasteBar()
                showFab()
                content.addView(label("${filter.first} • ${results.size} file • ${fmt(results.sumOf { it.length() })}", 18f, ink, true)
                    .apply { setPadding(0, 0, 0, dp(12)) })
                sortBar { showFiles() }
                for (f in sortFiles(results).take(300)) content.addView(fileRow(f, showPath = true))
                scrollView.post { scrollView.scrollTo(0, savedScrollY) }
            }
            val cached = categoryCache[filter.first]?.filter { it.exists() }
            if (cached != null) {
                render(cached)
            } else {
                content.addView(label("${filter.first}", 20f, ink, true))
                content.addView(label(t("searching"), 14f, muted).apply { setPadding(0, dp(4), 0, dp(12)) })
                thread {
                    val results = mutableListOf<File>()
                    walkFiles { if (it.extension.lowercase(Locale.ROOT) in filter.second) results.add(it) }
                    categoryCache[filter.first] = results
                    runOnUiThread { render(results) }
                }
            }
            return
        }

        // percorsi: memoria interna, Download, USB/SD se presenti
        val places = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun place(name: String, dir: File) {
            places.addView(btn(name, if (currentDir.absolutePath == dir.absolutePath) accentSoft else cardBg, ink) {
                currentDir = dir; categoryFilter = null; showFiles()
            }.apply { textSize = 13f; setPadding(dp(14), dp(8), dp(14), dp(8)) },
                lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        }
        place("Memoria interna", base)
        place("Download", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
        place("Documenti", Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
        try {
            val sm = getSystemService(android.os.storage.StorageManager::class.java)
            for (vol in sm.storageVolumes) {
                val dir = vol.directory
                if (dir != null && dir.absolutePath != base.absolutePath)
                    place(vol.getDescription(this) ?: "USB/SD", dir)
            }
        } catch (e: Exception) { }
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(places)
        }, lp().apply { bottomMargin = dp(10) })
        content.addView(label(currentDir.absolutePath.replace(base.absolutePath, "Memoria interna"), 14f, muted)
            .apply { setPadding(0, 0, 0, dp(10)); maxLines = 2 })
        val actionsInner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val actions = actionsInner
        if (currentDir.absolutePath != base.absolutePath)
            actions.addView(btn(t("up"), cardBg, ink) { currentDir.parentFile?.let { currentDir = it; showFiles() } },
                lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
        actions.addView(btn(t("new_folder_btn"), cardBg, ink) { createFolder() },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
        actions.addView(btn(t("select_all"), cardBg, ink) {
            val all = (try { currentDir.listFiles() } catch (e: Exception) { null } ?: emptyArray())
                .filter { showHidden || !it.name.startsWith(".") }
            selected.clear(); selected.addAll(all.map { it.absolutePath }); showFiles()
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
        actions.addView(btn("${t("hidden_files")}: ${if (showHidden) t("show") else t("hide")}", cardBg, ink) {
            showHidden = !showHidden; showFiles()
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
        actions.addView(btn("${t("sort")}: $sortMode", cardBg, ink) {
            sortMode = when (sortMode) { "nome" -> "dimensione"; "dimensione" -> "data"; else -> "nome" }
            showFiles()
        })
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(actionsInner)
        }, lp().apply { bottomMargin = dp(14) })

        val children = (try { currentDir.listFiles() } catch (e: Exception) { null } ?: emptyArray())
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
        if (sorted.isEmpty()) content.addView(label(t("empty_folder"), 16f, muted))
        for (f in sorted) content.addView(fileRow(f))
        content.addView(label(t("hint_tap"), 13f, muted)
            .apply { setPadding(0, dp(6), 0, 0) })
    }
    private fun sortFiles(files: List<File>): List<File> = when (sortMode) {
        "dimensione" -> files.sortedByDescending { it.length() }
        "data" -> files.sortedByDescending { it.lastModified() }
        else -> files.sortedBy { it.name.lowercase(Locale.ROOT) }
    }
    private fun sortBar(refreshFn: () -> Unit) {
        content.addView(btn("${t("sort")}: $sortMode", cardBg, ink) {
            sortMode = when (sortMode) { "nome" -> "dimensione"; "dimensione" -> "data"; else -> "nome" }
            refreshFn()
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
    }

    private fun selectionBar() {
        val files = selected.map { File(it) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 16); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        bar.addView(label("${files.size} ${t("selected")} • ${fmt(files.sumOf { if (it.isFile) it.length() else 0 })}", 15f, ink, true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(4)) }
        fun act(t: String, click: () -> Unit) =
            row.addView(btn(t, accentSoft, ink, click).apply { maxLines = 1; textSize = 13f; setPadding(dp(14), dp(8), dp(14), dp(8)) },
                lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        act(t("copy")) { clipboard = files to false; selected.clear(); overlay.removeAllViews(); tab = "file"; categoryFilter = null; buildBottomNav(); showFiles(); toast(t("copied_msg")) }
        act(t("move_to")) { clipboard = files to true; selected.clear(); overlay.removeAllViews(); tab = "file"; categoryFilter = null; buildBottomNav(); showFiles(); toast(t("cut_msg")) }
        act(t("compress")) { compressZip(files.filter { it.isFile }) }
        if (files.size == 1 && files[0].extension.lowercase(Locale.ROOT) == "zip")
            act(t("extract")) { extractZip(files[0]) }
        act(t("share")) { shareFiles(files.filter { it.isFile }) }
        act("Cestino") { trashSelected(files) }
        if (files.size == 1) {
            act(t("rename")) { renameFile(files[0]) }
            act(t("details")) { details(files[0]) }
        }
        act(if (selected.size > 1) t("deselect_all") else t("select_all")) {
            if (selected.size > 1) {
                selected.clear()
                for ((path, pair) in rowViews) {
                    pair.first.background = rounded(cardBg, 16)
                    pair.second.setImageResource(iconFor(File(path))); pair.second.setColorFilter(muted)
                    loadThumb(File(path), pair.second)
                }
                overlay.removeAllViews()
            } else {
                selected.clear(); selected.addAll(rowViews.keys)
                for ((_, pair) in rowViews) {
                    pair.first.background = rounded(accentSoft, 16)
                    pair.second.setImageResource(R.drawable.ic_check); pair.second.setColorFilter(gold)
                }
                selectionBar()
            }
        }
        act("✕") { selected.clear(); refresh() }
        bar.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(row)
        })
        overlay.removeAllViews()
        bar.elevation = dp(12).toFloat()
        overlay.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = dp(86)
        })
    }
    private fun pasteBar() {
        val (files, isCut) = clipboard ?: return
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(accentSoft, 16); setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        bar.addView(label("${files.size} ${if (isCut) t("to_move") else t("to_copy")}", 15f, ink, true),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        bar.addView(btn(t("paste"), gold, onGold) { pasteHere() },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(btn("✕", cardBg, ink) { clipboard = null; overlay.removeAllViews(); refresh() })
        bar.elevation = dp(12).toFloat()
        overlay.removeAllViews()
        overlay.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = dp(86)
        })
    }
    private fun pasteHere() {
        val (files, isCut) = clipboard ?: return
        if (prefBool("paste_interactive", true)) {
            val root = Environment.getExternalStorageDirectory()
            val choices = listOf(
                "Qui (${currentDir.name})" to currentDir,
                "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Documenti" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                "Immagini" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "Memoria interna" to root
            )
            sheetMenu(t("paste_in"), choices.map { it.first }) { w -> pasteTo(files, isCut, choices[w].second) }
            return
        }
        val destDir = if (categoryFilter != null) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) else currentDir
        pasteTo(files, isCut, destDir)
    }
    private fun pasteTo(files: List<File>, isCut: Boolean, destDir: File) {
        val conflicts = files.filter { File(destDir, it.name).exists() }
        if (conflicts.isNotEmpty() && prefBool("confirm_overwrite", true)) {
            dialog().setTitle(t("confirm_overwrite_t"))
                .setMessage("${conflicts.size} file esistono già in ${destDir.name}:\n" + conflicts.joinToString("\n") { it.name })
                .setPositiveButton(t("overwrite")) { _, _ -> doPaste(files, isCut, destDir, true) }
                .setNeutralButton(t("rename_word")) { _, _ -> doPaste(files, isCut, destDir, false) }
                .setNegativeButton(t("cancel"), null).show()
            return
        }
        doPaste(files, isCut, destDir, !prefBool("confirm_overwrite", true))
    }
    private fun doPaste(files: List<File>, isCut: Boolean, destDir: File, overwrite: Boolean) {
        thread {
            var done = 0
            for (f in files) {
                var dest = File(destDir, f.name); var i = 1
                if (!overwrite) while (dest.exists()) { dest = File(destDir, "${f.nameWithoutExtension} ($i).${f.extension}"); i++ }
                else if (dest.exists() && dest.absolutePath != f.absolutePath) dest.delete()
                val ok = try {
                    if (isCut) f.renameTo(dest) || (f.copyTo(dest, overwrite = false).exists() && f.delete())
                    else f.copyTo(dest, overwrite = false).exists()
                } catch (e: Exception) { false }
                if (ok) done++
            }
            runOnUiThread {
                clipboard = null; toast("${t("done")}: $done ${t("files_word")} ${if (isCut) t("moved_word") else t("copied_word")}"); refresh(true)
            }
        }
    }
    private fun trashSelected(files: List<File>) {
        val realFiles = files.filter { it.isFile }
        if (realFiles.isEmpty()) { toast(t("folders_no_trash")); return }
        dialog().setTitle(t("move_trash_q"))
            .setMessage("${realFiles.size} ${t("files_word")}, ${fmt(realFiles.sumOf { it.length() })}. ${t("restore_note")}")
            .setPositiveButton(t("move")) { _, _ ->
                thread {
                    var moved = 0
                    for (f in realFiles) if (moveToTrash(f)) moved++
                    runOnUiThread {
                        selected.clear(); overlay.removeAllViews()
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
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, t("share_with")))
        } catch (e: Exception) { toast(t("share_fail")) }
    }
    private fun mimeOf(f: File) = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(f.extension.lowercase(Locale.ROOT)) ?: "*/*"
    private fun openFile(f: File) {
        try {
            if (f.extension.lowercase(Locale.ROOT) in setOf("apks","xapk","apkm")) { installApks(f); return }
            if (f.extension.lowercase(Locale.ROOT) in setOf("mp3","wav","ogg","flac","m4a","aac")) { playAudio(f); return }
            if (f.extension.lowercase(Locale.ROOT) in setOf("zip","rar","7z","tar","gz","xz")) { showFileMenu(f); return }
            if (f.extension.lowercase(Locale.ROOT) in setOf("txt","log","md","json","xml","csv","ini","sh","kt","java","py","html","css","js","php")) { viewText(f); return }
            if (f.extension.lowercase(Locale.ROOT) in setOf("jpg","jpeg","png","webp","gif","bmp")) { viewImage(f); return }
            val isApk = f.extension.lowercase(Locale.ROOT) == "apk"
            if (isApk) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                    toast(t("install_perm"))
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                    return
                }
                val view = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(FileShareProvider.uriFor("$packageName.fileprovider", f),
                        "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(view)
                return
            }
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(FileShareProvider.uriFor("$packageName.fileprovider", f),
                    if (isApk) "application/vnd.android.package-archive" else mimeOf(f))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) { toast(t("no_app_open") + ": " + (e.message ?: "")) }
    }
    private fun installApkDirect(f: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            toast(t("install_perm"))
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        toast("Preparazione installazione…")
        thread {
            try {
                val installer = packageManager.packageInstaller
                val params = android.content.pm.PackageInstaller.SessionParams(
                    android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                val sessionId = installer.createSession(params)
                val session = installer.openSession(sessionId)
                session.openWrite(f.name, 0, f.length()).use { out ->
                    f.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(this, MainActivity::class.java).apply { action = "it.spaziolibero.INSTALL_RESULT" }
                val pi = android.app.PendingIntent.getActivity(this, sessionId, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE)
                session.commit(pi.intentSender)
                session.close()
                runOnUiThread { toast("Conferma l'installazione nella finestra di sistema") }
            } catch (e: Exception) {
                runOnUiThread { toast("Installazione fallita: " + (e.message ?: "")) }
            }
        }
    }
    private fun cloneApk(f: File) {
        thread {
            var dest = File(f.parentFile, f.nameWithoutExtension + "-clone.apk"); var i = 1
            while (dest.exists()) { dest = File(f.parentFile, f.nameWithoutExtension + "-clone ($i).apk"); i++ }
            val ok = try { f.copyTo(dest).exists() && dest.length() == f.length() } catch (e: Exception) { false }
            runOnUiThread { toast(if (ok) "${t("clone_created")}: ${dest.name}" else t("share_fail")); refresh(true) }
        }
    }
    private fun installApks(f: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            toast(t("install_perm"))
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        toast(t("preparing_apks"))
        thread {
            try {
                val installer = packageManager.packageInstaller
                val params = android.content.pm.PackageInstaller.SessionParams(
                    android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                val sessionId = installer.createSession(params)
                val session = installer.openSession(sessionId)
                var count = 0
                java.util.zip.ZipFile(f).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (!e.isDirectory && e.name.lowercase(Locale.ROOT).endsWith(".apk")) {
                            val name = e.name.substringAfterLast('/')
                            session.openWrite(name, 0, e.size).use { out ->
                                zip.getInputStream(e).use { it.copyTo(out) }
                                session.fsync(out)
                            }
                            count++
                        }
                    }
                }
                if (count == 0) { session.abandon(); runOnUiThread { toast("Nessun APK dentro il file APKS") }; return@thread }
                val intent = Intent(this, MainActivity::class.java).apply { action = "it.spaziolibero.INSTALL_RESULT" }
                val pi = android.app.PendingIntent.getActivity(this, sessionId, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE)
                session.commit(pi.intentSender)
                session.close()
                runOnUiThread { toast("Installazione avviata ($count parti): conferma nella finestra di sistema") }
            } catch (e: Exception) {
                runOnUiThread { toast("Installazione APKS fallita: " + (e.message ?: "")) }
            }
        }
    }
    private var player: android.media.MediaPlayer? = null
    private fun playAudio(f: File) {
        try { player?.release() } catch (e: Exception) { }
        val mp = android.media.MediaPlayer()
        player = mp
        try {
            mp.setDataSource(f.absolutePath); mp.prepare()
        } catch (e: Exception) { toast(t("share_fail")); return }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(8)) }
        layout.addView(label(f.name, 16f, ink, true).apply { maxLines = 2 })
        fun fmtTime(ms: Int) = String.format(Locale.ROOT, "%d:%02d", ms / 60000, (ms / 1000) % 60)
        val timeLabel = label("0:00 / ${fmtTime(mp.duration)}", 13f, muted)
        layout.addView(timeLabel.apply { setPadding(0, dp(8), 0, 0) })
        val seek = android.widget.SeekBar(this).apply { max = mp.duration }
        layout.addView(seek)
        val playBtn = btn("▶ " + t("play"), gold, onGold) {
            if (mp.isPlaying) { mp.pause() } else { mp.start() }
        }
        layout.addView(playBtn, lp().apply { topMargin = dp(10) })
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) mp.seekTo(progress)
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
                    playBtn.text = if (mp.isPlaying) "⏸ Pausa" else "▶ " + t("play")
                    handler.postDelayed(this, 500)
                } catch (e: Exception) { }
            }
        }
        handler.post(updater)
        mp.start()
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
    private fun viewText(f: File) {
        thread {
            val text = try { f.readText().take(200000) } catch (e: Exception) { "" }
            runOnUiThread {
                val tv = label(text.ifEmpty { "(vuoto)" }, 14f, ink).apply { setPadding(dp(16), dp(12), dp(16), dp(12)) }
                dialog().setTitle(f.name).setView(ScrollView(this).apply { addView(tv) })
                    .setPositiveButton("OK", null).show()
            }
        }
    }
    private fun viewImage(f: File) {
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(420))
        }
        thread {
            val bmp = try { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } catch (e: Exception) { null }
            runOnUiThread { if (bmp != null) iv.setImageBitmap(bmp) }
        }
        dialog().setTitle(f.name).setView(iv).setPositiveButton("OK", null).show()
    }
    private fun renameFile(f: File) {
        val input = EditText(this).apply {
            setText(f.name); setSelection(f.nameWithoutExtension.length)
            setTextColor(ink); setHintTextColor(muted)
            setPadding(dp(20), dp(14), dp(20), dp(10))
        }
        dialog().setTitle(t("rename")).setView(input)
            .setPositiveButton(t("rename")) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && name != f.name) {
                    val dest = File(f.parentFile, name)
                    when {
                        dest.exists() -> toast(t("exists_name"))
                        !hasAccess() -> { toast(t("perm_needed")); requestAccess() }
                        f.renameTo(dest) && dest.exists() -> { selected.clear(); toast(t("renamed")); refresh(true) }
                        else -> toast(t("rename_fail") + ": " + f.absolutePath)
                    }
                }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun details(f: File) {
        dialog().setTitle(f.name)
            .setMessage("${t("path")}: ${f.absolutePath}\n${t("size")}: ${if (f.isDirectory) t("folder_word") else fmt(f.length())}\n${t("modified")}: ${SimpleDateFormat("d MMM yyyy HH:mm", Locale.ITALY).format(Date(f.lastModified()))}")
            .setPositiveButton("OK", null).show()
    }
    private fun createFolder() {
        val input = EditText(this).apply {
            hint = t("folder_name"); setTextColor(ink); setHintTextColor(muted)
            setPadding(dp(20), dp(14), dp(20), dp(10))
        }
        dialog().setTitle(t("new_folder")).setView(input)
            .setPositiveButton(t("create")) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    if (File(currentDir, name).mkdirs()) { toast(t("folder_created")); showFiles() }
                    else toast(t("create_fail"))
                }
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun sheetMenu(title: String, items: List<String>, onPick: (Int) -> Unit) {
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        sheet.addView(label(title, 17f, ink, true).apply { setPadding(dp(12), dp(8), dp(12), dp(12)) })
        lateinit var dlg: android.app.AlertDialog
        items.forEachIndexed { idx, text ->
            val rowItem = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = rounded(cardBg, 14)
                setOnClickListener { dlg.dismiss(); onPick(idx) }
            }
            rowItem.addView(label(text, 16f, ink).apply { maxLines = 2 })
            sheet.addView(rowItem, lp().apply { bottomMargin = dp(6) })
        }
        dlg = dialog().setView(ScrollView(this).apply { addView(sheet) }).create()
        dlg.show()
    }
    private fun dialog(): AlertDialog.Builder =
        AlertDialog.Builder(this, if (dark) R.style.Theme_DialogDark else R.style.Theme_DialogLight)
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()



    private fun showFileMenu(f: File) {
        content.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val isZip = f.isFile && f.extension.lowercase(Locale.ROOT) == "zip"
        val items = mutableListOf<Pair<String, () -> Unit>>()
        val openLabel = when {
            f.isDirectory -> t("file")
            f.extension.lowercase(Locale.ROOT) == "apk" -> t("install")
            f.extension.lowercase(Locale.ROOT) in setOf("jpg","jpeg","png","webp","gif","heic","mp4","mkv","mov","webm") -> t("view")
            else -> t("open")
        }
        items.add(openLabel to {
            if (f.isDirectory) { currentDir = f; categoryFilter = null; tab = "file"; buildBottomNav(); showFiles() }
            else if (f.extension.lowercase(Locale.ROOT) == "zip") viewZip(f)
            else openFile(f)
        })
        if (isZip) {
            items.add(t("extract") + " — " + t("here") to { f.parentFile?.let { extractZipTo(f, it) } })
            items.add(t("extract") + " → ./${f.nameWithoutExtension}/" to {
                extractZipTo(f, File(f.parentFile, f.nameWithoutExtension))
            })
            items.add(t("verify_zip") to { verifyZip(f) })
            items.add(t("view") + " ZIP" to { viewZip(f) })
            items.add("Estrai in…" to { extractZipChoose(f) })
        }
        if (f.isFile && f.extension.lowercase(Locale.ROOT) == "apk")
            items.add(t("clone_apk") to { cloneApk(f) })
        if (f.isFile && f.extension.lowercase(Locale.ROOT) in setOf("apks","xapk","apkm"))
            items.add(t("install_apks") to { installApks(f) })
        if (f.isFile) items.add(t("compress") + "…" to { compressWithName(listOf(f)) })
        items.add(t("details") to { details(f) })
        items.add(t("copy") to { clipboard = listOf(f) to false; tab = "file"; categoryFilter = null; buildBottomNav(); showFiles(); toast(t("copied_msg")) })
        items.add(t("cut") to { clipboard = listOf(f) to true; tab = "file"; categoryFilter = null; buildBottomNav(); showFiles(); toast(t("cut_msg")) })
        items.add(t("move_to") to { clipboard = listOf(f) to true; tab = "file"; categoryFilter = null; buildBottomNav(); showFiles(); toast(t("cut_msg")) })
        if (f.isFile) items.add(t("trash") to {
            thread { val ok = moveToTrash(f); runOnUiThread { toast(if (ok) t("done") else t("share_fail")); refresh(true) } }
        })
        items.add(t("delete") to {
            dialog().setTitle(t("delete_forever_q"))
                .setMessage(f.name)
                .setPositiveButton(t("delete")) { _, _ ->
                    thread {
                        val ok = try {
                            if (f.isDirectory) f.deleteRecursively() else f.delete()
                        } catch (e: Exception) { false }
                        val gone = !f.exists()
                        runOnUiThread {
                            selected.clear()
                            toast(if (ok && gone) t("done")
                                  else if (!hasAccess()) t("perm_needed")
                                  else t("share_fail") + ": " + f.name)
                            if (!hasAccess()) requestAccess()
                            refresh(true)
                        }
                    }
                }.setNegativeButton(t("cancel"), null).show()
        })
        items.add(t("rename") to { renameFile(f) })
        if (f.isFile) items.add(t("share") to { shareFiles(listOf(f)) })
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(12)) }
        val headIcon = ImageView(this).apply {
            setImageResource(iconFor(f)); setColorFilter(muted)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(14) }
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        head.addView(headIcon); loadThumb(f, headIcon)
        val headTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headTexts.addView(label(f.name, 16f, ink, true).apply { maxLines = 2 })
        headTexts.addView(label(if (f.isDirectory) t("folder_word") else fmt(f.length()), 13f, muted))
        head.addView(headTexts)
        sheet.addView(head)
        lateinit var dlg: android.app.AlertDialog
        for ((labelText, action) in items) {
            val rowItem = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = rounded(cardBg, 14)
                setOnClickListener { dlg.dismiss(); action() }
            }
            rowItem.addView(label(labelText, 16f, ink))
            sheet.addView(rowItem, lp().apply { bottomMargin = dp(6) })
        }
        val scroll = ScrollView(this).apply { addView(sheet) }
        dlg = dialog().setView(scroll).create()
        dlg.show()
    }
    private fun compressWithName(files: List<File>) {
        val input = EditText(this).apply {
            setText(if (files.size == 1) files[0].nameWithoutExtension + ".zip" else "archivio.zip")
            setTextColor(ink); setHintTextColor(muted)
            setPadding(dp(20), dp(14), dp(20), dp(10))
        }
        dialog().setTitle(t("compress")).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "archivio.zip" }
                compressZipNamed(files, if (name.endsWith(".zip", true)) name else "$name.zip")
            }.setNegativeButton(t("cancel"), null).show()
    }
    private fun compressZipNamed(files: List<File>, zipName: String) {
        val destDir = if (categoryFilter != null)
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            else files.firstOrNull()?.parentFile ?: currentDir
        thread {
            var dest = File(destDir, zipName); var i = 1
            while (dest.exists()) { dest = File(destDir, "${zipName.removeSuffix(".zip")} ($i).zip"); i++ }
            val ok = try {
                java.util.zip.ZipOutputStream(dest.outputStream().buffered()).use { zip -> zip.setLevel(prefs.getInt("zip_level", 6))
                    for (f in files) {
                        zip.putNextEntry(java.util.zip.ZipEntry(f.name))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }; true
            } catch (e: Exception) { false }
            if (ok && prefBool("delete_after_zip", false)) files.forEach { it.delete() }
            runOnUiThread {
                selected.clear()
                toast(if (ok && dest.exists() && dest.length() > 0)
                        "${t("done")}: ${dest.name} (${fmt(dest.length())})"
                      else if (!hasAccess()) t("perm_needed")
                      else t("share_fail") + ": " + dest.absolutePath)
                if (!hasAccess()) requestAccess()
                refresh(true)
            }
        }
    }
    private fun extractZipTo(zipFile: File, destDir: File) {
        thread {
            var count = 0
            val ok = try {
                destDir.mkdirs()
                java.util.zip.ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val out = File(destDir, entry.name)
                        if (out.canonicalPath.startsWith(destDir.canonicalPath)) {
                            if (entry.isDirectory) out.mkdirs()
                            else { out.parentFile?.mkdirs(); out.outputStream().use { zip.copyTo(it) }; count++ }
                        }
                        zip.closeEntry(); entry = zip.nextEntry
                    }
                }; true
            } catch (e: Exception) { false }
            runOnUiThread {
                selected.clear()
                toast(if (ok) "${t("done")}: $count ${t("files_word")} → ${destDir.name}" else t("share_fail"))
                refresh(true)
            }
        }
    }

    private fun viewZip(zipFile: File) {
        thread {
            val lines = mutableListOf<String>()
            try {
                java.util.zip.ZipFile(zipFile).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        lines.add((if (e.isDirectory) "📁 " else "📄 ") + e.name +
                            if (e.isDirectory) "" else "  •  " + fmt(e.size))
                    }
                }
            } catch (e: Exception) { lines.add("✗ " + (e.message ?: "")) }
            runOnUiThread {
                sheetMenu(zipFile.name, lines.take(200)) { }
            }
        }
    }
    private fun extractZipChoose(zipFile: File) {
        val base = Environment.getExternalStorageDirectory()
        val places = listOf(
            "Qui (${zipFile.parentFile?.name})" to (zipFile.parentFile ?: base),
            "Download" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Documenti" to Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            "Memoria interna" to base
        ) + (base.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .map { it.name to it }
        sheetMenu("Estrai in… percorso", places.map { it.first }) { w ->
            val destBase = places[w].second
            val input = EditText(this).apply {
                setText(zipFile.nameWithoutExtension); setSelection(text.length)
                setTextColor(ink); setHintTextColor(muted)
                setPadding(dp(20), dp(14), dp(20), dp(10))
            }
            dialog().setTitle("Nome cartella in ${destBase.name}").setView(input)
                .setPositiveButton(t("extract")) { _, _ ->
                    val name = input.text.toString().trim().ifEmpty { zipFile.nameWithoutExtension }
                    extractZipTo(zipFile, File(destBase, name))
                }.setNegativeButton(t("cancel"), null).show()
        }
    }

    private fun verifyZip(zipFile: File) {
        thread {
            var count = 0; var total = 0L
            val ok = try {
                java.util.zip.ZipFile(zipFile).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (!e.isDirectory) {
                            zip.getInputStream(e).use { input ->
                                val buf = ByteArray(8192)
                                while (input.read(buf) > 0) { }
                            }
                            count++; total += e.size
                        }
                    }
                }; true
            } catch (e: Exception) { false }
            runOnUiThread {
                dialog().setTitle(t("verify_zip"))
                    .setMessage(if (ok) "✓ ${zipFile.name}\n$count ${t("files_word")} • ${fmt(total)}"
                                else "✗ ${zipFile.name}")
                    .setPositiveButton("OK", null).show()
            }
        }
    }

    private fun compressZip(files: List<File>) {
        if (files.isEmpty()) { toast(t("select_one")); return }
        compressWithName(files); return
        @Suppress("UNREACHABLE_CODE")
        val destDir = if (categoryFilter != null)
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) else currentDir
        thread {
            var dest = File(destDir, "archivio.zip"); var i = 1
            while (dest.exists()) { dest = File(destDir, "archivio ($i).zip"); i++ }
            val ok = try {
                java.util.zip.ZipOutputStream(dest.outputStream().buffered()).use { zip -> zip.setLevel(prefs.getInt("zip_level", 6))
                    for (f in files) {
                        zip.putNextEntry(java.util.zip.ZipEntry(f.name))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                true
            } catch (e: Exception) { false }
            if (ok && prefBool("delete_after_zip", false)) files.forEach { it.delete() }
            runOnUiThread {
                selected.clear()
                toast(if (ok) "${t("done")}: ${dest.name} (${fmt(dest.length())})" else t("share_fail"))
                refresh(true)
            }
        }
    }
    private fun extractZip(zipFile: File) {
        sheetMenu(t("extract") + " " + zipFile.name, listOf(
            "Qui, in cartella ${zipFile.nameWithoutExtension}/",
            "Qui, senza cartella",
            "Download/${zipFile.nameWithoutExtension}/",
            "Scegli cartella…"
        )) { w ->
            when (w) {
                0 -> extractZipTo(zipFile, File(zipFile.parentFile, zipFile.nameWithoutExtension))
                1 -> zipFile.parentFile?.let { extractZipTo(zipFile, it) }
                2 -> extractZipTo(zipFile, File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), zipFile.nameWithoutExtension))
                3 -> extractZipChoose(zipFile)
            }
        }
        return
        @Suppress("UNREACHABLE_CODE")
        val destDir = File(zipFile.parentFile, zipFile.nameWithoutExtension)
        thread {
            var count = 0
            val ok = try {
                destDir.mkdirs()
                java.util.zip.ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val out = File(destDir, entry.name)
                        if (out.canonicalPath.startsWith(destDir.canonicalPath)) {
                            if (entry.isDirectory) out.mkdirs()
                            else { out.parentFile?.mkdirs(); out.outputStream().use { zip.copyTo(it) }; count++ }
                        }
                        zip.closeEntry(); entry = zip.nextEntry
                    }
                }
                true
            } catch (e: Exception) { false }
            runOnUiThread {
                selected.clear()
                toast(if (ok) "${t("done")}: $count ${t("files_word")} → ${destDir.name}" else t("share_fail"))
                refresh(true)
            }
        }
    }
    private fun bugReport() {
        val info = "Krylo 1.8.0\n${Build.MANUFACTURER} ${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nLingua: ${Locale.getDefault()}\nTema: $themeMode\n\nDescrivi il problema:\n"
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_EMAIL, arrayOf("app.krylo@gmail.com"))
                putExtra(Intent.EXTRA_SUBJECT, "Krylo - bug report")
                putExtra(Intent.EXTRA_TEXT, info)
            }, t("bug")))
        } catch (e: Exception) { toast(t("share_fail")) }
    }

    // ---------- PULIZIA ----------
    private fun showCleanHome() {
        overlay.removeAllViews(); checks.clear()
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
        overlay.removeAllViews(); checks.clear()
        content.removeAllViews()
        val c = card()
        c.addView(label(t("analyzing"), 17f, ink, true))
        c.addView(label(t("analyzing_sub"), 14f, muted).apply { setPadding(0, dp(4), 0, dp(12)) })
        c.addView(ProgressBar(this).apply { isIndeterminate = true })
        content.addView(c)
        thread {
            val results = scan(); lastScan = results
            runOnUiThread { if (tab == "pulizia") showResults(results, cleanGroup) }
        }
    }
    private fun scan(): List<Found> {
        val now = System.currentTimeMillis(); val day = 24L * 60 * 60 * 1000
        val out = mutableListOf<Found>()
        val bySize = HashMap<Long, MutableList<File>>()
        walkFiles { f ->
            val size = f.length(); val age = (now - f.lastModified()) / day
            val path = f.absolutePath.lowercase(Locale.ROOT)
            when {
                size == 0L && age > 30 -> out.add(Found(f, "${t("empty_file_days")} $age ${t("days_word")}"))
                (path.contains("screenshot") || path.contains("/dcim/screenshots")) && age > 30 -> out.add(Found(f, "${t("old_screenshot_days")} $age ${t("days_word")}"))
                path.contains("/download") && age > oldDays && size > 1_000_000 -> out.add(Found(f, "${t("forgotten_days")} $age ${t("days_word")}"))
                size > bigFileMb * 1_000_000L -> out.add(Found(f, t("very_heavy")))
                size > 20_000_000 && age > 365 -> out.add(Found(f, t("heavy_old")))
                f.extension.lowercase(Locale.ROOT) in setOf("jpg","jpeg","png","webp","heic") && size > 5_000_000 && age > 180 ->
                    out.add(Found(f, "${t("heavy_image_days")} $age ${t("days_word")}"))
                f.extension.lowercase(Locale.ROOT) in setOf("mp4","mkv","mov","webm") && size > 50_000_000 && age > 180 ->
                    out.add(Found(f, "${t("heavy_video_days")} $age ${t("days_word")}"))
            }
            if (size > 500_000) bySize.getOrPut(size) { mutableListOf() }.add(f)
        }
        // duplicati veri: stessa dimensione E stesso contenuto (hash MD5)
        for ((_, group) in bySize) {
            if (group.size < 2) continue
            val byHash = HashMap<String, MutableList<File>>()
            for (f in group) {
                val hash = try {
                    val md = java.security.MessageDigest.getInstance("MD5")
                    f.inputStream().use { input ->
                        val buf = ByteArray(65536)
                        while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
                    }
                    md.digest().joinToString("") { "%02x".format(it) }
                } catch (e: Exception) { continue }
                byHash.getOrPut(hash) { mutableListOf() }.add(f)
            }
            for ((_, dup) in byHash) {
                if (dup.size < 2) continue
                val sorted = dup.sortedByDescending { it.lastModified() }
                // il più recente si tiene, gli altri sono duplicati certi
                for (f in sorted.drop(1))
                    out.add(Found(f, "${t("certain_duplicate")} ${sorted[0].name} (${t("identical_content")})"))
            }
        }
        // tutto il resto, per categoria completa
        val flagged = out.map { it.file.absolutePath }.toSet()
        walkFiles { f ->
            if (f.absolutePath !in flagged && f.length() > 0)
                out.add(Found(f, "${t("in_category")} ${cleanCategory(Found(f, ""))}"))
        }
        return out.distinctBy { it.file.absolutePath }.sortedByDescending { it.file.length() }.take(2000)
    }
    private fun cleanCategory(item: Found): String {
        val ext = item.file.extension.lowercase(Locale.ROOT)
        return when {
            item.reason.startsWith("Duplicato") -> t("certain_duplicates")
            ext in setOf("jpg","jpeg","png","webp","gif","heic","bmp") -> "Immagini"
            ext in setOf("mp4","mkv","avi","mov","webm","3gp") -> "Video"
            ext in setOf("pdf","doc","docx","xls","xlsx","ppt","pptx","txt","odt") -> "Documenti"
            ext in setOf("apk","apks","xapk") -> "App APK"
            ext in setOf("zip","rar","7z","tar","gz","xz") -> "Archivi"
            else -> t("other_files")
        }
    }
    private fun showResults(results: List<Found>, group: String? = null) {
        cleanGroup = group
        checks.clear(); overlay.removeAllViews(); content.removeAllViews()
        if (group == null && results.isNotEmpty()) {
            content.addView(label("${results.size} ${t("files_word")} • ${fmt(results.sumOf { it.file.length() })} ${t("recoverable")}", 18f, ink, true))
            content.addView(label(t("tap_category"), 14f, muted)
                .apply { setPadding(0, dp(4), 0, dp(14)) })
            val groups = results.groupBy { cleanCategory(it) }
                .entries.sortedByDescending { e -> e.value.sumOf { it.file.length() } }
            for ((name, items) in groups) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = rounded(cardBg, 16); setPadding(dp(16), dp(16), dp(16), dp(16))
                    setOnClickListener { showResults(results, name) }
                }
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(label("${items.size} $name", 17f, ink, true))
                texts.addView(label(fmt(items.sumOf { it.file.length() }) + " recuperabili", 13f, muted))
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
        content.addView(label("${results.size} ${t("files_word")} • ${fmt(results.sumOf { it.file.length() })} ${t("recoverable")}", 18f, ink, true))
        content.addView(label(t("select_trash_note"), 14f, muted)
            .apply { setPadding(0, dp(4), 0, dp(14)) })
        if (group != null) content.addView(btn("‹ " + t("categories_word"), cardBg, ink) { showResults(results) },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
        for (item in shown) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = rounded(cardBg, 16); setPadding(dp(12), dp(12), dp(14), dp(12))
            }
            val cb = label("○", 26f, muted, true).apply {
                setPadding(dp(4), 0, dp(12), 0); tag = false
            }
            checks.add(cb to item); row.addView(cb)
            val thumb = ImageView(this).apply {
                setImageResource(iconFor(item.file)); setColorFilter(muted)
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(12) }
            }
            row.addView(thumb); loadThumb(item.file, thumb)
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(item.file.name, 15f, ink).apply { maxLines = 2 })
            texts.addView(label("${fmt(item.file.length())} • ${item.reason}", 13f, muted))
            texts.addView(label(item.file.parent ?: "", 12f, muted).apply { maxLines = 1 })
            row.addView(texts, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        row.addView(label("⋮", 22f, muted).apply {
            setPadding(dp(10), dp(6), dp(2), dp(6))
            setOnClickListener { showFileMenu(item.file) }
        })
            fun toggle() {
                val on = !(cb.tag as Boolean); cb.tag = on
                cb.text = if (on) "●" else "○"
                cb.setTextColor(if (on) gold else muted)
                row.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                cleanSelectionBar(results, group)
            }
            row.setOnClickListener { toggle() }
            row.setOnLongClickListener {
                if (!(cb.tag as Boolean)) toggle()
                val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
                val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(12)) }
                val headIcon = ImageView(this).apply {
                    setImageResource(iconFor(item.file)); setColorFilter(muted)
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(14) }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                head.addView(headIcon); loadThumb(item.file, headIcon)
                val headTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                headTexts.addView(label(item.file.name, 16f, ink, true).apply { maxLines = 2 })
                headTexts.addView(label(fmt(item.file.length()), 13f, muted))
                head.addView(headTexts); sheet.addView(head)
                lateinit var dlg: android.app.AlertDialog
                val actions = listOf(t("details") to { details(item.file) },
                    t("share") to { shareFiles(listOf(item.file)) },
                    t("move_to_trash") to {
                        thread {
                            val ok = moveToTrash(item.file)
                            runOnUiThread {
                                overlay.removeAllViews(); checks.clear()
                                toast(if (ok) t("done") else t("share_fail")); startScan()
                            }
                        }
                    })
                for ((labelText, action) in actions) {
                    val rowItem = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                        background = rounded(cardBg, 14)
                        setOnClickListener { dlg.dismiss(); action() }
                    }
                    rowItem.addView(label(labelText, 16f, ink))
                    sheet.addView(rowItem, lp().apply { bottomMargin = dp(6) })
                }
                dlg = dialog().setView(ScrollView(this).apply { addView(sheet) }).create()
                dlg.show()
                true
            }
            content.addView(row, lp().apply { bottomMargin = dp(8) })
        }
        content.addView(btn(t("move_selected_trash"), gold, onGold) { moveCheckedToTrash() },
            lp().apply { topMargin = dp(8) })
    }
    private fun cleanSelectionBar(results: List<Found>, group: String?) {
        val sel = checks.filter { it.first.tag as Boolean }
        if (sel.isEmpty()) { overlay.removeAllViews(); return }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(cardBg, 16); setPadding(dp(14), dp(10), dp(14), dp(10)); elevation = dp(12).toFloat()
        }
        bar.addView(label("${sel.size} ${t("selected_word")}", 15f, ink, true),
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f })
        bar.addView(btn(t("all_word"), accentSoft, ink) {
            for ((cb, _) in checks) { cb.tag = true; cb.text = "●"; cb.setTextColor(gold) }
            cleanSelectionBar(results, group)
        }.apply { textSize = 13f; setPadding(dp(14), dp(8), dp(14), dp(8)) },
            lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(btn(t("none_word"), accentSoft, ink) {
            for ((cb, _) in checks) { cb.tag = false; cb.text = "○"; cb.setTextColor(muted) }
            overlay.removeAllViews()
        }.apply { textSize = 13f; setPadding(dp(14), dp(8), dp(14), dp(8)) })
        overlay.removeAllViews()
        overlay.addView(bar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
            leftMargin = dp(12); rightMargin = dp(12); bottomMargin = dp(96)
        })
    }
    private fun trashDir() = File(Environment.getExternalStorageDirectory(), ".SpazioLiberoTrash").apply { mkdirs() }
    private fun moveToTrash(file: File): Boolean {
        if (!file.exists()) return false
        var dest = File(trashDir(), file.name); var i = 1
        while (dest.exists()) {
            dest = File(trashDir(), if (file.extension.isEmpty())
                "${file.name} ($i)" else "${file.nameWithoutExtension} ($i).${file.extension}")
            i++
        }
        return try {
            if (file.renameTo(dest) && dest.exists() && !file.exists()) true
            else {
                file.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
                val okCopy = dest.exists() && dest.length() == file.length()
                okCopy && file.delete() && !file.exists()
            }
        } catch (e: Exception) { false }
    }
    private fun moveCheckedToTrash() {
        val sel = checks.filter { it.first.tag as Boolean }.map { it.second }
        if (sel.isEmpty()) { toast(t("select_one")); return }
        dialog().setTitle(t("move_trash_q"))
            .setMessage("${sel.size} ${t("files_word")}, ${fmt(sel.sumOf { it.file.length() })}. ${t("restore_note")}")
            .setPositiveButton(t("move")) { _, _ ->
                thread {
                    var moved = 0
                    for (item in sel) if (moveToTrash(item.file)) moved++
                    selected.clear()
                    runOnUiThread { overlay.removeAllViews(); checks.clear(); toast("$moved ${t("moved_trash")}"); startScan() }
                }
            }.setNegativeButton(t("cancel"), null).show()
    }

    // ---------- CESTINO ----------
    private fun showTrash() {
        content.removeAllViews()
        val files = (trashDir().listFiles() ?: emptyArray()).sortedByDescending { it.lastModified() }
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
        for (f in files) {
            val rowWrap = fileRow(f)
            val row = rowWrap.getChildAt(0)
            row.setOnClickListener {
                val destDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                var dest = File(destDir, f.name); var i = 1
                while (dest.exists()) { dest = File(destDir, "${f.nameWithoutExtension} ($i).${f.extension}"); i++ }

                if (f.renameTo(dest)) { toast(t("restored")); showTrash() }
                else toast(t("restore_fail"))
            }
            row.setOnLongClickListener {
                dialog().setTitle(t("delete_forever_q"))
                    .setMessage("${f.name} (${fmt(f.length())}) verrà cancellato per sempre.")
                    .setPositiveButton(t("delete")) { _, _ -> f.delete(); showTrash() }
                    .setNegativeButton(t("cancel"), null).show()
                true
            }
            content.addView(rowWrap)
        }
        content.addView(btn(t("empty_trash_btn"), gold, onGold) {
            dialog().setTitle(t("empty_trash_q"))
                .setMessage("${files.size} ${t("files_word")}, ${fmt(files.sumOf { it.length() })}: ${t("deleted_forever")}.")
                .setPositiveButton(t("empty_btn")) { _, _ ->
                    thread { files.forEach { it.delete() }; runOnUiThread { showTrash() } }
                }.setNegativeButton(t("cancel"), null).show()
        }, lp().apply { topMargin = dp(8) })
    }

    // ---------- IMPOSTAZIONI ----------
    private fun settingRow(title: String, sub: String, click: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardBg, 16); setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { click() }
        }
        row.addView(label(title, 16f, ink))
        row.addView(label(sub, 13f, muted).apply { setPadding(0, dp(2), 0, 0) })
        content.addView(row, lp().apply { bottomMargin = dp(8) })
    }
    private fun toggleRow(title: String, sub: String, key: String, def: Boolean) {
        val on = prefBool(key, def)
        settingRow((if (on) "● " else "○ ") + title, sub) {
            setPrefBool(key, !on); showSettings()
        }
    }
    private fun showSettings() {
        content.removeAllViews()
        sectionTitle(t("appearance"))
        settingRow(t("theme") + ": " + when (themeMode) {
            "chiaro" -> t("theme_light"); "scuro" -> t("theme_dark"); else -> t("theme_system")
        }, "Monet / Material You") {
            val modes = listOf("sistema" to t("theme_system"), "chiaro" to t("theme_light"), "scuro" to t("theme_dark"))
            sheetMenu(t("theme"), modes.map { (if (it.first == themeMode) "✓ " else "") + it.second }) { w ->
                themeMode = modes[w].first; recreate()
            }
        }
        settingRow("Lingua / Language", "Sistema, Italiano, English, Español, Français, Deutsch, Português") {
            val langs = listOf("sistema" to "Sistema", "it" to "Italiano", "en" to "English",
                "es" to "Español", "fr" to "Français", "de" to "Deutsch", "pt" to "Português")
            val cur = prefs.getString("language", "sistema")
            sheetMenu("Lingua / Language", langs.map { (if (it.first == cur) "✓ " else "") + it.second }) { w ->
                prefs.edit().putString("language", langs[w].first).apply(); recreate()
            }
        }
        sectionTitle(t("permissions"))
        settingRow(
            if (hasAccess()) t("access_ok") else t("access_no"),
            t("access_sub")
        ) { if (!hasAccess()) requestAccess() }
        settingRow(t("root_title"), t("root_sub")) { checkRoot() }
        settingRow(
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())
                "Installa app: permesso concesso ✓" else "Installa app: permesso da concedere",
            "Serve per installare APK e APKS da Krylo"
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls())
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            else toast("Permesso già concesso")
        }
        settingRow("Notifiche operazioni", "Avvisa quando analisi e operazioni lunghe finiscono, anche in background") {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 42)
            else toast("Notifiche già attive su questa versione Android")
        }

        sectionTitle(t("clean"))
        settingRow("${t("big_threshold")}: $bigFileMb MB", t("tap_change")) {
            chooseNumber("Soglia file grandi (MB)", listOf(20, 50, 100, 200, 500), bigFileMb) { bigFileMb = it; showSettings() }
        }
        settingRow("${t("old_downloads")}: $oldDays ${t("days")}", t("tap_change")) {
            chooseNumber("Giorni prima di segnalare un download", listOf(30, 90, 180, 365), oldDays) { oldDays = it; showSettings() }
        }
        settingRow(if (showHidden) t("hidden_on") else t("hidden_off"),
            "Tocca per ${if (showHidden) "nasconderli" else "mostrarli"}") {
            showHidden = !showHidden; showSettings()
        }

        sectionTitle(t("general"))
        toggleRow("Conferma sovrascrittura", "Chiede conferma prima di sovrascrivere un file", "confirm_overwrite", true)
        toggleRow("Elimina dopo la compressione", "Cancella gli originali dopo aver creato lo ZIP", "delete_after_zip", false)
        toggleRow("Incolla interattivo", "Scegli la cartella di destinazione quando incolli", "paste_interactive", true)
        sectionTitle(t("interface_word"))
        toggleRow(t("animations"), "Attiva o disattiva le animazioni", "animations", true)
        toggleRow(t("fast_scroll"), "Mostra il cursore di scorrimento rapido", "fast_scroll", true)
        sectionTitle(t("file_management"))
        toggleRow(t("show_size"), "Mostra la dimensione dei file", "show_size", true)
        toggleRow(t("show_date"), "Mostra la data di ultima modifica", "show_date", true)
        toggleRow(t("previews"), "Mostra le miniature di foto e video", "previews", true)
        toggleRow(t("sort_desc"), "Inverti l'ordine dei file", "sort_desc", false)
        sectionTitle(t("compression"))
        settingRow("ZIP - Livello di compressione: " + prefs.getInt("zip_level", 6), "Da 0 (nessuna) a 9 (massima)") {
            chooseNumber("Livello compressione ZIP", listOf(0, 1, 6, 9), prefs.getInt("zip_level", 6)) {
                prefs.edit().putInt("zip_level", it).apply(); showSettings()
            }
        }
        sectionTitle("ROOT")
        toggleRow("Operazioni file come root", "Esegui le operazioni sui file come utente root (KernelSU/Magisk)", "root_ops", false)
        toggleRow("Usa per Android/data e obb", "Accesso root alle cartelle protette delle app", "root_data", false)
        settingRow("Esplora Android/data come root", "Elenca le cartelle protette (richiede root concesso)") { rootList("/sdcard/Android/data") }
        settingRow("Esplora Android/obb come root", "Elenca i dati OBB delle app (richiede root concesso)") { rootList("/sdcard/Android/obb") }
        sectionTitle("Plugin")
        settingRow("Cerca plugin", "Nessun plugin installato") {
            dialog().setTitle("Plugin").setMessage("Nessun plugin disponibile in questa versione.").setPositiveButton("OK", null).show()
        }
        sectionTitle(t("support"))
        settingRow(t("bug"), t("bug_sub")) { bugReport() }
        settingRow(t("support"), t("support_sub")) {
            try {
                startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:app.krylo@gmail.com")).apply {
                    putExtra(Intent.EXTRA_SUBJECT, "Krylo - supporto")
                })
            } catch (e: Exception) { toast("app.krylo@gmail.com") }
        }
        settingRow("♥ " + t("donate"), t("donate_sub")) {
            dialog().setTitle(t("donate"))
                .setMessage(t("donate_sub"))
                .setPositiveButton("OK", null).show()
        }
        sectionTitle(t("about"))
        settingRow("Krylo 1.8.0", t("about_desc")) {}
    }
    private fun chooseNumber(title: String, values: List<Int>, current: Int, onPick: (Int) -> Unit) {
        sheetMenu(title, values.map { if (it == current) "✓ $it" else "$it" }) { w -> onPick(values[w]) }
    }
    private fun rootList(path: String) {
        if (!prefBool("root_ops", false) && !prefBool("root_data", false)) {
            toast("Attiva prima le operazioni root qui sopra"); return
        }
        thread {
            val out = try {
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "ls -1 '$path' 2>&1 | head -100"))
                val txt = proc.inputStream.bufferedReader().readText().trim()
                proc.waitFor(); txt
            } catch (e: Exception) { "Root non disponibile su questo telefono." }
            runOnUiThread {
                dialog().setTitle(path)
                    .setMessage(if (out.isEmpty()) "Cartella vuota o non accessibile." else out)
                    .setPositiveButton("OK", null).show()
            }
        }
    }
    private fun checkRoot() {
        thread {
            val result = try {
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
                val out = proc.inputStream.bufferedReader().readText().trim()
                val code = proc.waitFor()
                if (code == 0 && out.contains("uid=0")) "✓ Root attivo: $out"
                else "Root non concesso (codice $code). Se il telefono è rootato, approva la richiesta in KernelSU/Magisk e riprova."
            } catch (e: Exception) {
                "Nessun root su questo telefono: normale sui telefoni non rootati. Krylo funziona comunque sulla memoria interna."
            }
            runOnUiThread {
                dialog().setTitle("Accesso superuser").setMessage(result)
                    .setPositiveButton("OK", null).show()
            }
        }
    }
}
