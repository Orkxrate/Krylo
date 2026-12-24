package it.spaziolibero.plugin.documentscanner

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale

/**
 * Linguaggio visivo Krylo Manager per i plugin ufficiali: stessa
 * palette Monet (Material You) chiaro/scuro di sistema dell'app
 * principale, header "Krylo Manager", schede arrotondate, pills
 * strette, pulsanti a pillola, press feedback, feedback aptico, finestra non immersive con inset corretti.
 * Tema scelto in Krylo Manager (sistema/chiaro/scuro + sfondo Monet
 * o personalizzato) ricevuto via intent e ricordato per l'avvio
 * autonomo dal launcher. Anche animazioni on/off e font scale
 * seguono Krylo (provider, extra krylo_animations, preferenze):
 * con animazioni OFF niente press scale ne' window animation.
 * Prima ogni plugin aveva fondo scuro fisso e controlli di sistema:
 * generico e scollegato da Krylo, anche in tema chiaro.
 */
class KryloUi(private val a: Activity) {
    var ink = Color.parseColor("#1C1917"); private set
    var accent = Color.parseColor("#B8860B"); private set
    var cream = Color.parseColor("#FAF7F0"); private set
    var cardBg = Color.WHITE; private set
    var muted = Color.parseColor("#78716C"); private set
    var line = Color.parseColor("#E7E0D2"); private set
    var accentSoft = Color.parseColor("#F5ECD7"); private set
    var dark = false; private set
    var themeMode = "sistema"; private set
    var bgColor = "predefinito"; private set
    var languageMode = "sistema"; private set
    var language = "en"; private set
    var animationsEnabled = true; private set
    var fontScale = 1f; private set
    var appearanceSignature = ""; private set

    init {
        val systemDark = (a.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        // Tema Krylo: l'app principale passa la scelta (sistema/
        // chiaro/scuro + colore sfondo) nell'intent del contratto
        // plugin. La ricordiamo nelle preferenze del plugin cosi'
        // anche l'avvio autonomo dal launcher resta coerente con
        // Krylo, invece di seguire sempre e solo il sistema.
        // Fonte corrente: provider read-only di Krylo Manager. Cosi'
        // tema, lingua e sfondo seguono l'app anche dal launcher e
        // dopo un cambio impostazioni; extras e preferenze ricordate
        // sono solo fallback per Krylo vecchie o plugin autonomo.
        val appearance = resolveAppearance(a)
        themeMode = appearance.themeMode
        bgColor = appearance.bgColor
        languageMode = appearance.languageMode
        language = appearance.language
        animationsEnabled = appearance.animations
        fontScale = appearance.fontScale
        appearanceSignature = appearance.signature
        dark = when (themeMode) {
            "scuro" -> true
            "chiaro" -> false
            else -> systemDark
        }
        a.getSharedPreferences("krylo_theme", Context.MODE_PRIVATE).edit()
            .putString("mode", themeMode)
            .putString("bg_color", bgColor)
            .putString("language_mode", languageMode)
            .putString("language", language)
            .putBoolean("animations", animationsEnabled)
            .putFloat("font_scale", fontScale)
            .putString("appearance_signature", appearanceSignature)
            .apply()
        fun monet(id: Int): Int? = if (Build.VERSION.SDK_INT >= 31) try {
            a.getColor(id)
        } catch (e: Exception) { null } else null
        val monetAccent = monet(if (dark) android.R.color.system_accent1_200
            else android.R.color.system_accent1_600)
        val monetBg = monet(if (dark) android.R.color.system_neutral1_900
            else android.R.color.system_neutral1_50)
        val monetSoft = monet(if (dark) android.R.color.system_accent1_800
            else android.R.color.system_accent1_100)
        val monetCard = monet(if (dark) android.R.color.system_neutral1_800
            else android.R.color.system_neutral1_10)
        if (dark) {
            ink = Color.parseColor("#F5F0E8"); muted = Color.parseColor("#A8A29E")
            cream = monetBg ?: Color.parseColor("#141210")
            cardBg = monetCard ?: Color.parseColor("#221F1B")
            line = Color.parseColor("#3A352E")
            accentSoft = monetSoft ?: Color.parseColor("#3A3222")
            accent = monetAccent ?: Color.parseColor("#E3B341")
        } else {
            ink = Color.parseColor("#1C1917"); muted = Color.parseColor("#78716C")
            cream = monetBg ?: Color.parseColor("#FAF7F0")
            cardBg = monetCard ?: Color.WHITE
            line = Color.parseColor("#E7E0D2")
            accentSoft = monetSoft ?: Color.parseColor("#F5ECD7")
            accent = monetAccent ?: Color.parseColor("#B8860B")
        }
        // Sfondo personalizzato scelto in Krylo (stessa mappa
        // dell'app principale); predefinito = Monet di sistema.
        bgOverride(bgColor)?.let { cream = it }
        try {
            // Tema esplicito chiaro/scuro: il tema XML di sistema
            // (values/values-night) non basta quando Krylo forza
            // l'opposto del telefono.
            a.setTheme(if (dark) R.style.Theme_KryloPlugin_Dark
                else R.style.Theme_KryloPlugin_Light)
            // Finestra NON full immersive: niente layout sotto status
            // bar/navigation bar (header accavallato all'orologio).
            // Decor che si adatta alle barre di sistema, flag di
            // layout fullscreen rimossi, barre colorate come lo
            // sfondo; in piu' gli inset veri sul contenitore radice
            // (content()/scroll()) proteggono su ROM edge-to-edge.
            if (Build.VERSION.SDK_INT >= 30)
                a.window.setDecorFitsSystemWindows(true)
            a.window.addFlags(
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            a.window.clearFlags(
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
            a.window.setBackgroundDrawable(ColorDrawable(cream))
            // Animazioni OFF in Krylo: niente animazione finestra.
            if (!animationsEnabled) a.window.setWindowAnimations(0)
            a.window.statusBarColor = cream
            a.window.navigationBarColor = cream
            if (Build.VERSION.SDK_INT >= 29) {
                a.window.isStatusBarContrastEnforced = false
                a.window.isNavigationBarContrastEnforced = false
            }
            val lum = (0.299 * Color.red(cream) + 0.587 * Color.green(cream) +
                0.114 * Color.blue(cream)) / 255.0
            var flags = 0
            if (lum > 0.5) {
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                if (Build.VERSION.SDK_INT >= 26)
                    flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            @Suppress("DEPRECATION") a.window.decorView.systemUiVisibility = flags
        } catch (e: Exception) { }
    }

    private fun bgOverride(key: String?): Int? {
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

    val onAccent: Int get() {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92
                else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val lum = 0.2126 * lin(Color.red(accent)) +
            0.7152 * lin(Color.green(accent)) + 0.0722 * lin(Color.blue(accent))
        return if ((lum + 0.05) / 0.055 >= 1.05 / (lum + 0.05))
            Color.parseColor("#1C1917") else Color.WHITE
    }

    fun dp(v: Int) = (v * a.resources.displayMetrics.density + 0.5f).toInt()
    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT,
           h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) = LinearLayout.LayoutParams(w, h)
    fun rounded(bg: Int, r: Int = 18) = GradientDrawable().apply {
        setColor(bg); cornerRadius = dp(r).toFloat(); setStroke(dp(1), line)
    }
    fun haptic(v: View) {
        try { v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
        catch (e: Exception) { }
    }
    fun press(v: View) {
        // Animazioni OFF in Krylo: niente press scale (resta
        // il feedback aptico al click, che non e' animazione).
        if (!animationsEnabled) {
            v.animate().cancel(); v.scaleX = 1f; v.scaleY = 1f; return
        }
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f)
                    .setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate()
                    .scaleX(1f).scaleY(1f).setDuration(140)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
            false
        }
    }
    /** Dimensione testo scalata dal font_scale scelto in Krylo
     *  (provider/extra/preferenze): senza questo fattore i testi
     *  restavano sempre alla dimensione base. */
    fun scaledText(size: Float) = size * fontScale
    fun label(text: String, size: Float = 15f, color: Int = ink,
              bold: Boolean = false) = TextView(a).apply {
        this.text = text; textSize = scaledText(size); setTextColor(color)
        ellipsize = android.text.TextUtils.TruncateAt.END
        typeface = Typeface.create("sans-serif-medium",
            if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    fun section(text: String) = label(text, 18f, ink, true).apply {
        setPadding(dp(2), dp(4), 0, dp(10))
    }
    fun card() = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cardBg, 20)
        setPadding(dp(18), dp(16), dp(18), dp(16))
    }
    fun add(parent: LinearLayout, view: View, bottom: Int = 12, top: Int = 0) {
        parent.addView(view, lp().apply { bottomMargin = dp(bottom); topMargin = dp(top) })
    }
    fun row(vararg views: View): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { i, v ->
            addView(v, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                weight = 1f; if (i > 0) leftMargin = dp(8)
            })
        }
    }
    fun styleButton(b: Button, primary: Boolean) {
        b.background = rounded(if (primary) accent else accentSoft, 12)
        b.setTextColor(if (primary) onAccent else ink)
        b.typeface = Typeface.create("sans-serif-medium",
            if (primary) Typeface.BOLD else Typeface.NORMAL)
        b.alpha = if (b.isEnabled) 1f else 0.45f
    }
    fun btn(text: String, primary: Boolean = false, click: () -> Unit) = Button(a).apply {
        this.text = text; textSize = scaledText(14f); isAllCaps = false
        contentDescription = text
        ellipsize = android.text.TextUtils.TruncateAt.END
        minWidth = dp(48); minimumWidth = dp(48); minHeight = dp(48)
        stateListAnimator = null; elevation = 0f
        setPadding(dp(14), dp(10), dp(14), dp(10))
        styleButton(this, primary); press(this)
        setOnClickListener { haptic(this); click() }
    }
    fun stylePill(b: Button, selected: Boolean) {
        b.isSelected = selected
        b.background = rounded(if (selected) accent else cardBg, 16)
        b.setTextColor(if (selected) onAccent else ink)
        b.typeface = Typeface.create("sans-serif-medium",
            if (selected) Typeface.BOLD else Typeface.NORMAL)
        b.alpha = if (b.isEnabled) 1f else 0.45f
    }
    fun pill(text: String, selected: Boolean = false, click: () -> Unit) = Button(a).apply {
        this.text = text; textSize = scaledText(14f); isAllCaps = false; maxLines = 1
        contentDescription = text
        ellipsize = android.text.TextUtils.TruncateAt.END
        minWidth = dp(48); minimumWidth = dp(48); minHeight = dp(48)
        stateListAnimator = null; elevation = 0f
        setPadding(dp(12), dp(8), dp(12), dp(8))
        stylePill(this, selected); press(this)
        setOnClickListener { haptic(this); click() }
    }
    fun field(hint: String, numeric: Boolean = false) = EditText(a).apply {
        this.hint = hint; textSize = scaledText(15f); isSingleLine = true
        setTextColor(ink); setHintTextColor(muted)
        ellipsize = android.text.TextUtils.TruncateAt.END
        background = rounded(cream, 14)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        minHeight = dp(48); minimumWidth = dp(48)
        if (numeric) inputType = android.text.InputType.TYPE_CLASS_NUMBER
    }
    fun check(text: String) = CheckBox(a).apply {
        this.text = text; textSize = scaledText(15f); setTextColor(ink)
        minHeight = dp(48); minimumWidth = dp(48)
        buttonTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(accent, muted))
        press(this); setOnClickListener { haptic(this) }
    }
    fun styleSeek(s: SeekBar) {
        s.minimumHeight = dp(48)
        val tint = ColorStateList.valueOf(accent)
        s.progressTintList = tint; s.thumbTintList = tint
        s.progressBackgroundTintList = ColorStateList.valueOf(line)
    }
    /** Header Krylo: marchio come nell'app + badge icona plugin. */
    fun header(iconRes: Int, title: String, subtitle: String): LinearLayout {
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val brand = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(2))
        }
        brand.addView(label("Krylo", 20f, ink, true))
        brand.addView(label(" Manager", 20f, accent, true))
        brand.addView(View(a), lp(0, 1).apply { weight = 1f })
        brand.addView(ImageView(a).apply {
            setImageResource(iconRes); setColorFilter(accent)
            contentDescription = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = rounded(accentSoft, 14)
            setPadding(dp(11), dp(11), dp(11), dp(11))
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        box.addView(brand)
        box.addView(label(title, 24f, ink, true).apply {
            setPadding(dp(2), dp(14), 0, 0); maxLines = 2
        })
        box.addView(label(subtitle, 14f, muted).apply {
            setPadding(dp(2), dp(4), 0, dp(14))
        })
        return box
    }
    /** Inset veri sul contenitore radice (figlio diretto del
     *  contenuto finestra): padding base + barre di sistema/cutout.
     *  Prima il listener stava sul layout DENTRO lo ScrollView e su
     *  alcuni telefoni/ROM non riceveva mai gli inset: header sotto
     *  la status bar. Ora lo riceve sempre; con decor non immersive
     *  gli inset residui sono 0 e resta il solo padding base. */
    fun applyInsets(view: View, left: Int, top: Int, right: Int, bottom: Int) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom))
        view.setOnApplyWindowInsetsListener { v, insets ->
            val bars = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(
                WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout()) else null
            @Suppress("DEPRECATION")
            v.setPadding(
                dp(left) + (bars?.left ?: insets.systemWindowInsetLeft),
                dp(top) + (bars?.top ?: insets.systemWindowInsetTop),
                dp(right) + (bars?.right ?: insets.systemWindowInsetRight),
                dp(bottom) + (bars?.bottom ?: insets.systemWindowInsetBottom))
            WindowInsets.CONSUMED
        }
        view.post { view.requestApplyInsets() }
    }
    fun rootLayout() = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(cream)
        setPadding(dp(16), dp(10), dp(16), dp(24))
    }
    /** Contenitore radice non scrollabile con inset di sistema. */
    fun content(root: LinearLayout): View = FrameLayout(a).apply {
        setBackgroundColor(cream)
        applyInsets(this, 0, 0, 0, 0)
        addView(root, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT))
    }
    fun scroll(root: LinearLayout): View = FrameLayout(a).apply {
        setBackgroundColor(cream)
        applyInsets(this, 0, 0, 0, 0)
        addView(ScrollView(a).apply {
            setBackgroundColor(cream); isFillViewport = true; addView(root)
            // Animazioni OFF: niente effetto overscroll decorativo.
            if (!animationsEnabled) overScrollMode = View.OVER_SCROLL_NEVER
        }, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT))
    }
    /** Conferma a scheda arrotondata Monet, pulsanti a pillola. */
    fun confirm(title: String, message: String, negative: String,
                positive: String, action: () -> Unit) {
        val outer = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cream, 20)
            setPadding(dp(20), dp(18), dp(20), dp(16))
        }
        outer.addView(label(title, 17f, ink, true).apply { maxLines = 2 })
        outer.addView(label(message, 15f, muted).apply {
            setPadding(0, dp(8), 0, dp(16))
        })
        lateinit var dlg: AlertDialog
        outer.addView(row(
            btn(negative) { dlg.dismiss() },
            btn(positive, true) { dlg.dismiss(); action() }))
        dlg = AlertDialog.Builder(a).setView(outer).create()
        // Animazioni OFF in Krylo: dialogo senza window animation
        // (ne' in apertura ne' in chiusura).
        if (!animationsEnabled) dlg.window?.setWindowAnimations(0)
        dlg.show()
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val safeW = minOf((a.resources.displayMetrics.widthPixels * 0.90f).toInt(), dp(560))
        dlg.window?.setLayout(safeW, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    data class Appearance(
        val themeMode: String,
        val bgColor: String,
        val languageMode: String,
        val language: String,
        val animations: Boolean = true,
        val fontScale: Float = 1f
    ) {
        val signature: String get() =
            listOf(themeMode, bgColor, languageMode, language,
                animations.toString(), fontScale.toString()).joinToString("|")
    }

    companion object {
        private val SUPPORTED_LANGUAGES = setOf("it", "en", "es", "fr", "de", "pt")
        private val SUPPORTED_THEMES = setOf("sistema", "chiaro", "scuro")
        private val SUPPORTED_BACKGROUNDS = setOf(
            "predefinito", "azzurro", "verde", "arancio", "rosa", "viola")

        private fun cleanTheme(v: String?) =
            v?.takeIf { it in SUPPORTED_THEMES } ?: "sistema"
        private fun cleanBackground(v: String?) =
            v?.takeIf { it in SUPPORTED_BACKGROUNDS } ?: "predefinito"
        private fun cleanLanguageMode(v: String?) =
            v?.takeIf { it == "sistema" || it in SUPPORTED_LANGUAGES } ?: "sistema"
        private fun resolveLanguage(mode: String, resolved: String?): String =
            if (mode == "sistema") {
                Locale.getDefault().language.takeIf { it in SUPPORTED_LANGUAGES } ?: "en"
            } else mode

        private fun cleanFontScale(v: Float?): Float =
            v?.takeIf { it > 0f && it < Float.POSITIVE_INFINITY }
                ?.coerceIn(0.5f, 2f) ?: 1f

        private fun appearance(
            themeMode: String?, bgColor: String?,
            languageMode: String?, language: String?,
            animations: Boolean? = null, fontScale: Float? = null
        ): Appearance {
            val lm = cleanLanguageMode(languageMode)
            return Appearance(
                cleanTheme(themeMode),
                cleanBackground(bgColor),
                lm,
                resolveLanguage(lm, language),
                animations ?: true,
                cleanFontScale(fontScale)
            )
        }

        private fun providerAppearance(a: Activity): Appearance? = try {
            val uri = Uri.parse(
                "content://it.spaziolibero.app.pluginsettings/settings")
            a.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (!c.moveToFirst()) null else {
                    // Colonne animations (0/1) e font_scale: lettura
                    // difensiva, una Krylo vecchia puo' non averle;
                    // in quel caso resta il valore ricordato.
                    val p = a.getSharedPreferences(
                        "krylo_theme", Context.MODE_PRIVATE)
                    val animIdx = c.getColumnIndex("animations")
                    val fontIdx = c.getColumnIndex("font_scale")
                    appearance(
                        c.getString(c.getColumnIndexOrThrow("theme_mode")),
                        c.getString(c.getColumnIndexOrThrow("bg_color")),
                        c.getString(c.getColumnIndexOrThrow("language_mode")),
                        c.getString(c.getColumnIndexOrThrow("language")),
                        animations = (if (animIdx >= 0 && !c.isNull(animIdx))
                            runCatching { c.getInt(animIdx) != 0 }.getOrNull()
                        else null) ?: p.getBoolean("animations", true),
                        fontScale = (if (fontIdx >= 0 && !c.isNull(fontIdx))
                            runCatching { c.getFloat(fontIdx) }.getOrNull()
                        else null) ?: p.getFloat("font_scale", 1f)
                    )
                }
            }
        } catch (e: Exception) { null }

        fun resolveAppearance(a: Activity): Appearance {
            providerAppearance(a)?.let { return it }
            val i = a.intent
            val p = a.getSharedPreferences("krylo_theme", Context.MODE_PRIVATE)
            if (i?.hasExtra("krylo_theme_mode") == true ||
                i?.hasExtra("krylo_language_mode") == true ||
                i?.hasExtra("krylo_language") == true ||
                i?.hasExtra("krylo_animations") == true ||
                i?.hasExtra("krylo_font_scale") == true) {
                return appearance(
                    i.getStringExtra("krylo_theme_mode"),
                    i.getStringExtra("krylo_bg_color"),
                    i.getStringExtra("krylo_language_mode"),
                    i.getStringExtra("krylo_language"),
                    animations = if (i.hasExtra("krylo_animations"))
                        i.getBooleanExtra("krylo_animations", true)
                    else p.getBoolean("animations", true),
                    fontScale = if (i.hasExtra("krylo_font_scale"))
                        i.getFloatExtra("krylo_font_scale", 1f)
                    else p.getFloat("font_scale", 1f)
                )
            }
            return appearance(
                p.getString("mode", "sistema"),
                p.getString("bg_color", "predefinito"),
                p.getString("language_mode", "sistema"),
                p.getString("language", null),
                animations = p.getBoolean("animations", true),
                fontScale = p.getFloat("font_scale", 1f)
            )
        }

        /** True se Krylo ha cambiato tema/lingua/sfondo/animazioni/
         *  font scale da quando
         *  questa schermata plugin e' stata costruita. */
        fun appearanceChanged(a: Activity): Boolean {
            val current = providerAppearance(a) ?: return false
            val saved = a.getSharedPreferences("krylo_theme", Context.MODE_PRIVATE)
                .getString("appearance_signature", null)
            return saved != current.signature
        }
    }
}
