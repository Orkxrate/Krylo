package it.spaziolibero.plugin.batchrename

/**
 * Testi del plugin nelle sei lingue di Krylo Manager.
 *
 * MainActivity passa sempre la coppia (italiano, inglese) a
 * [translate] insieme alla lingua scelta in Krylo ([KryloUi.language]):
 * italiano e inglese arrivano gia' pronti dal chiamante, qui stanno
 * le traduzioni complete in spagnolo, francese, tedesco e portoghese
 * di ogni stringa passata a s(it, en).
 *
 * Le stringhe statiche sono indicizzate sul testo inglese esatto.
 * Quelle dinamiche (con valori interpolati: percorso, conteggi,
 * errore) sono riconosciute con regex sul testo inglese e i valori
 * catturati vengono reinseriti tali e quali nei segnaposto {1},
 * {2}, ... della traduzione: nomi, percorsi e conteggi non vengono
 * mai alterati.
 */
object PluginStrings {

    private data class T(
        val es: String,
        val fr: String,
        val de: String,
        val pt: String
    ) {
        fun get(lang: String): String = when (lang) {
            "es" -> es
            "fr" -> fr
            "de" -> de
            else -> pt
        }
    }

    fun translate(language: String, it: String, en: String): String {
        val lang = normalize(language)
        return when (lang) {
            "it" -> it
            "es", "fr", "de", "pt" ->
                dynamic(lang, en) ?: STATIC[en]?.get(lang) ?: en
            else -> en
        }
    }

    /** Accetta codici ("pt", "pt-PT", "pt_BR") e nomi lingua Krylo. */
    private fun normalize(language: String): String {
        val raw = language.trim().lowercase()
        val code = raw.substringBefore('-').substringBefore('_')
        return when {
            code in setOf("it", "en", "es", "fr", "de", "pt") -> code
            raw.startsWith("ital") -> "it"
            raw.startsWith("engl") || raw.startsWith("ingles") -> "en"
            raw.startsWith("espa") || raw.startsWith("span") ||
                raw.startsWith("spagn") -> "es"
            raw.startsWith("fran") || raw.startsWith("fren") ||
                raw.startsWith("franc") -> "fr"
            raw.startsWith("deut") || raw.startsWith("germ") ||
                raw.startsWith("ted") -> "de"
            raw.startsWith("port") -> "pt"
            else -> code
        }
    }

    private val STATIC: Map<String, T> = mapOf(
        "Rename the direct files in a folder, with a mandatory preview before applying." to T(
            es = "Renombra los archivos directos de una carpeta, con vista previa obligatoria antes de aplicar.",
            fr = "Renomme les fichiers directs d’un dossier, avec aperçu obligatoire avant d’appliquer.",
            de = "Benenne die direkten Dateien in einem Ordner um, mit Pflichtvorschau vor dem Anwenden.",
            pt = "Renomeia os ficheiros diretos de uma pasta, com pré-visualização obrigatória antes de aplicar."
        ),
        "Choose a folder: only direct files are renamed, with a mandatory preview before applying." to T(
            es = "Elige una carpeta: solo renombro los archivos directos, con vista previa obligatoria antes de aplicar.",
            fr = "Choisis un dossier : je ne renomme que les fichiers directs, avec aperçu obligatoire avant d’appliquer.",
            de = "Wähle einen Ordner: Ich benenne nur die direkten Dateien um, mit Pflichtvorschau vor dem Anwenden.",
            pt = "Escolhe uma pasta: renomeio apenas os ficheiros diretos, com pré-visualização obrigatória antes de aplicar."
        ),
        "Choose folder" to T(
            es = "Elegir carpeta",
            fr = "Choisir le dossier",
            de = "Ordner wählen",
            pt = "Escolher pasta"
        ),
        "Preview" to T(
            es = "Vista previa",
            fr = "Aperçu",
            de = "Vorschau",
            pt = "Pré-visualização"
        ),
        "Apply" to T(
            es = "Aplicar",
            fr = "Appliquer",
            de = "Anwenden",
            pt = "Aplicar"
        ),
        "Rules" to T(
            es = "Reglas",
            fr = "Règles",
            de = "Regeln",
            pt = "Regras"
        ),
        "Find…" to T(
            es = "Buscar…",
            fr = "Rechercher…",
            de = "Suchen…",
            pt = "Procurar…"
        ),
        "Replace with…" to T(
            es = "Reemplazar con…",
            fr = "Remplacer par…",
            de = "Ersetzen durch…",
            pt = "Substituir por…"
        ),
        "Prefix…" to T(
            es = "Prefijo…",
            fr = "Préfixe…",
            de = "Präfix…",
            pt = "Prefixo…"
        ),
        "Suffix…" to T(
            es = "Sufijo…",
            fr = "Suffixe…",
            de = "Suffix…",
            pt = "Sufixo…"
        ),
        "Numbering" to T(
            es = "Numeración",
            fr = "Numérotation",
            de = "Nummerierung",
            pt = "Numeração"
        ),
        "From (1)" to T(
            es = "Desde (1)",
            fr = "À partir de (1)",
            de = "Ab (1)",
            pt = "A partir de (1)"
        ),
        "Digits (3)" to T(
            es = "Cifras (3)",
            fr = "Chiffres (3)",
            de = "Stellen (3)",
            pt = "Dígitos (3)"
        ),
        "No preview yet." to T(
            es = "Aún no hay vista previa.",
            fr = "Aucun aperçu pour le moment.",
            de = "Noch keine Vorschau.",
            pt = "Ainda não há pré-visualização."
        ),
        "Extension is kept. Colliding or unchanged names are skipped, never overwritten. Nothing is renamed without confirmation." to T(
            es = "La extensión se conserva. Los nombres en colisión o sin cambios se omiten, nunca se sobrescriben. Nada se renombra sin confirmación.",
            fr = "L’extension est conservée. Les noms en collision ou inchangés sont ignorés, jamais écrasés. Rien n’est renommé sans confirmation.",
            de = "Die Erweiterung bleibt erhalten. Kollidierende oder unveränderte Namen werden übersprungen, nie überschrieben. Nichts wird ohne Bestätigung umbenannt.",
            pt = "A extensão é mantida. Nomes em colisão ou inalterados são ignorados, nunca sobrescritos. Nada é renomeado sem confirmação."
        ),
        "Folder picker not available" to T(
            es = "Selector de carpetas no disponible",
            fr = "Sélecteur de dossier non disponible",
            de = "Ordnerauswahl nicht verfügbar",
            pt = "Seletor de pastas não disponível"
        ),
        "Reading folder…" to T(
            es = "Leyendo carpeta…",
            fr = "Lecture du dossier…",
            de = "Ordner wird gelesen…",
            pt = "A ler a pasta…"
        ),
        "Choose a folder with files first" to T(
            es = "Primero elige una carpeta con archivos",
            fr = "Choisis d’abord un dossier contenant des fichiers",
            de = "Wähle zuerst einen Ordner mit Dateien",
            pt = "Primeiro escolhe uma pasta com ficheiros"
        ),
        "Set at least one rule" to T(
            es = "Configura al menos una regla",
            fr = "Définis au moins une règle",
            de = "Stelle mindestens eine Regel ein",
            pt = "Define pelo menos uma regra"
        ),
        "(collision, skipped)" to T(
            es = "(colisión, omitido)",
            fr = "(collision, ignoré)",
            de = "(Kollision, übersprungen)",
            pt = "(colisão, ignorado)"
        ),
        "Preview ready. Check it, then tap Apply." to T(
            es = "Vista previa lista. Revísala y luego toca Aplicar.",
            fr = "Aperçu prêt. Vérifie-le, puis touche Appliquer.",
            de = "Vorschau bereit. Prüfe sie und tippe dann auf Anwenden.",
            pt = "Pré-visualização pronta. Verifica-a e depois toca em Aplicar."
        ),
        "Nothing to apply: make a preview first" to T(
            es = "Nada que aplicar: haz primero la vista previa",
            fr = "Rien à appliquer : fais d’abord l’aperçu",
            de = "Nichts anzuwenden: Erstelle zuerst die Vorschau",
            pt = "Nada para aplicar: faz primeiro a pré-visualização"
        ),
        "Batch rename" to T(
            es = "Renombrado en masa",
            fr = "Renommage en masse",
            de = "Massenumbenennung",
            pt = "Renomeação em massa"
        ),
        "Cancel" to T(
            es = "Cancelar",
            fr = "Annuler",
            de = "Abbrechen",
            pt = "Cancelar"
        ),
        "Rename" to T(
            es = "Renombrar",
            fr = "Renommer",
            de = "Umbenennen",
            pt = "Renomear"
        ),
        "Renaming…" to T(
            es = "Renombrando…",
            fr = "Renommage en cours…",
            de = "Umbenennen läuft…",
            pt = "A renomear…"
        )
    )

    private data class Dynamic(val pattern: Regex, val text: T)

    private val DYNAMIC: List<Dynamic> = listOf(
        Dynamic(
            Regex(
                "^Folder from Krylo: (.*?)\\nTap “Choose folder” and confirm it in the system picker: " +
                    "without that grant the plugin cannot rename \\(no storage permission\\)\\.$",
                RegexOption.DOT_MATCHES_ALL
            ),
            T(
                es = "Carpeta de Krylo: {1}\nToca «Elegir carpeta» y confírmala en el selector del sistema: sin ese permiso el plugin no puede renombrar (sin permiso de almacenamiento).",
                fr = "Dossier de Krylo : {1}\nTouche « Choisir le dossier » et confirme-le dans le sélecteur du système : sans cette autorisation, le plugin ne peut pas renommer (aucune autorisation de stockage).",
                de = "Ordner aus Krylo: {1}\nTippe auf „Ordner wählen“ und bestätige ihn in der Systemauswahl: Ohne diese Berechtigung kann das Plugin nicht umbenennen (keine Speicherberechtigung).",
                pt = "Pasta do Krylo: {1}\nToca em «Escolher pasta» e confirma-a no seletor do sistema: sem essa permissão, o plugin não pode renomear (sem permissão de armazenamento)."
            )
        ),
        Dynamic(
            Regex("^Could not read folder: (.*)$", RegexOption.DOT_MATCHES_ALL),
            T(
                es = "No se pudo leer la carpeta: {1}",
                fr = "Impossible de lire le dossier : {1}",
                de = "Ordner konnte nicht gelesen werden: {1}",
                pt = "Não foi possível ler a pasta: {1}"
            )
        ),
        Dynamic(
            Regex("^(\\d+) files in folder\\. Set the rules and tap Preview\\.$"),
            T(
                es = "{1} archivos en la carpeta. Configura las reglas y toca Vista previa.",
                fr = "{1} fichiers dans le dossier. Définis les règles et touche Aperçu.",
                de = "{1} Dateien im Ordner. Stelle die Regeln ein und tippe auf Vorschau.",
                pt = "{1} ficheiros na pasta. Define as regras e toca em Pré-visualização."
            )
        ),
        Dynamic(
            Regex("^To rename: (\\d+) · Collisions skipped: (\\d+) · Unchanged: (\\d+)\\n\\n$"),
            T(
                es = "Para renombrar: {1} · Colisiones omitidas: {2} · Sin cambios: {3}\n\n",
                fr = "À renommer : {1} · Collisions ignorées : {2} · Inchangés : {3}\n\n",
                de = "Umzubenennen: {1} · Kollisionen übersprungen: {2} · Unverändert: {3}\n\n",
                pt = "Para renomear: {1} · Colisões ignoradas: {2} · Inalterados: {3}\n\n"
            )
        ),
        Dynamic(
            Regex("^Rename (\\d+) files as previewed\\? Collisions and unchanged files are skipped\\.$"),
            T(
                es = "¿Renombrar {1} archivos como en la vista previa? Las colisiones y los archivos sin cambios se omiten.",
                fr = "Renommer {1} fichiers comme dans l’aperçu ? Les collisions et les fichiers inchangés sont ignorés.",
                de = "{1} Dateien wie in der Vorschau umbenennen? Kollisionen und unveränderte Dateien werden übersprungen.",
                pt = "Renomear {1} ficheiros como na pré-visualização? As colisões e os ficheiros inalterados são ignorados."
            )
        ),
        Dynamic(
            Regex("^Done: (\\d+) renamed, (\\d+) errors\\. Reloading folder…$"),
            T(
                es = "Hecho: {1} renombrados, {2} errores. Volviendo a leer la carpeta…",
                fr = "Terminé : {1} renommés, {2} erreurs. Relecture du dossier…",
                de = "Fertig: {1} umbenannt, {2} Fehler. Ordner wird erneut gelesen…",
                pt = "Concluído: {1} renomeados, {2} erros. A reler a pasta…"
            )
        ),
        Dynamic(
            Regex("^(\\d+) files renamed$"),
            T(
                es = "{1} archivos renombrados",
                fr = "{1} fichiers renommés",
                de = "{1} Dateien umbenannt",
                pt = "{1} ficheiros renomeados"
            )
        )
    )

    private fun dynamic(lang: String, en: String): String? {
        for (entry in DYNAMIC) {
            val match = entry.pattern.matchEntire(en) ?: continue
            val values = match.groupValues.drop(1)
            // Sostituisce i segnaposto sul solo modello: i valori
            // inseriti (percorsi, nomi, errori) non vengono mai
            // reinterpretati, anche se contengono {1}, % o $.
            return PLACEHOLDER.replace(entry.text.get(lang)) { hit ->
                values.getOrElse(hit.groupValues[1].toInt() - 1) { hit.value }
            }
        }
        return null
    }

    // \\} escapata: su Android (ICU) una } non escapata e' PatternSyntaxException
    // e faceva crashare il plugin all'avvio (ExceptionInInitializerError).
    private val PLACEHOLDER = Regex("""\{(\d+)\}""")
}
