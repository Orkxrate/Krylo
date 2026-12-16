package it.spaziolibero.plugin.imageconverter

/**
 * Traduzioni del plugin nella lingua scelta in Krylo Manager
 * (it/en/es/fr/de/pt), come l'app principale.
 *
 * MainActivity chiama s(it, en) con la coppia italiano/inglese:
 * per "it"/"en" si restituisce direttamente la stringa passata,
 * per es/fr/de/pt si cerca la traduzione completa qui sotto.
 * Le stringhe statiche sono in una mappa esatta con chiave la
 * stringa italiana; quelle dinamiche (con valori interpolati,
 * es. il nome del file) sono gestite con regex/template in modo
 * da preservare variabili, numeri e nomi.
 */
object PluginStrings {

    fun translate(language: String, it: String, en: String): String {
        // Accetta anche forme tipo "es-ES"/"pt_PT".
        val lang = language.lowercase()
            .substringBefore('-').substringBefore('_')
        return when (lang) {
            "it" -> it
            "en" -> en
            "es", "fr", "de", "pt" ->
                static[lang]?.get(it) ?: dynamic(lang, it) ?: en
            else -> en
        }
    }

    /** Stringhe dinamiche: pattern sulla forma italiana runtime e
     *  template tradotto con $1 = valore interpolato originale. */
    private data class Dynamic(
        val pattern: Regex,
        val templates: Map<String, String>
    )

    private val dynamics = listOf(
        // "Formato non supportato da questo telefono: $sourceName"
        Dynamic(
            Regex(
                "^Formato non supportato da questo telefono: (.+)$",
                RegexOption.DOT_MATCHES_ALL
            ),
            mapOf(
                "es" to "Formato no compatible con este teléfono: \$1",
                "fr" to "Format non pris en charge par ce téléphone : \$1",
                "de" to "Format wird von diesem Telefon nicht unterstützt: \$1",
                "pt" to "Formato não suportado por este telefone: \$1"
            )
        )
    )

    private fun dynamic(lang: String, it: String): String? {
        for (d in dynamics) {
            val m = d.pattern.matchEntire(it) ?: continue
            val template = d.templates[lang] ?: continue
            // Sostituzione letterale: il valore (es. nome file con $)
            // non deve essere interpretato come riferimento a gruppi.
            var result = template
            for (i in 1 until m.groupValues.size) {
                result = result.replace("\$$i", m.groupValues[i])
            }
            return result
        }
        return null
    }

    /** Traduzioni statiche complete: chiave = stringa italiana
     *  esatta passata a s(it, en) in MainActivity. */
    private val static: Map<String, Map<String, String>> = mapOf(
        "es" to mapOf(
            "Converti, ridimensiona e comprimi un'immagine. L'originale non viene mai toccato; il risultato va in Download." to
                "Convierte, redimensiona y comprime una imagen. El original nunca se toca; el resultado va a Download.",
            "Scegli immagine" to "Elegir imagen",
            "Nessuna immagine scelta" to "Ninguna imagen elegida",
            "Converti e salva in Download" to "Convertir y guardar en Download",
            "Formati in uscita: JPEG, PNG, WebP. Se il formato di partenza non è supportato dal telefono, te lo dico senza fingere." to
                "Formatos de salida: JPEG, PNG, WebP. Si el formato de origen no es compatible con este teléfono, te lo diré sin fingir.",
            "Formato: " to "Formato: ",
            "Ridimensiona: " to "Redimensionar: ",
            "Qualità JPEG/WebP: " to "Calidad JPEG/WebP: ",
            " (PNG è senza perdita)" to " (PNG no tiene pérdida)",
            "Caricamento…" to "Cargando…",
            " (anteprima ridotta per memoria)" to
                " (vista previa reducida por memoria)",
            "Conversione in corso…" to "Convirtiendo…",
            "Download non accessibile" to "Download no accesible",
            "Conversione fallita" to "Conversión fallida",
            "Errore sconosciuto" to "Error desconocido",
            "Salvato in Download: " to "Guardado en Download: ",
            "Non riuscito: " to "Ha fallado: "
        ),
        "fr" to mapOf(
            "Converti, ridimensiona e comprimi un'immagine. L'originale non viene mai toccato; il risultato va in Download." to
                "Convertissez, redimensionnez et compressez une image. L'original n'est jamais modifié ; le résultat va dans Download.",
            "Scegli immagine" to "Choisir une image",
            "Nessuna immagine scelta" to "Aucune image choisie",
            "Converti e salva in Download" to
                "Convertir et enregistrer dans Download",
            "Formati in uscita: JPEG, PNG, WebP. Se il formato di partenza non è supportato dal telefono, te lo dico senza fingere." to
                "Formats de sortie : JPEG, PNG, WebP. Si le format source n'est pas pris en charge par ce téléphone, je le dirai honnêtement.",
            "Formato: " to "Format : ",
            "Ridimensiona: " to "Redimensionner : ",
            "Qualità JPEG/WebP: " to "Qualité JPEG/WebP : ",
            " (PNG è senza perdita)" to " (PNG est sans perte)",
            "Caricamento…" to "Chargement…",
            " (anteprima ridotta per memoria)" to
                " (aperçu réduit pour la mémoire)",
            "Conversione in corso…" to "Conversion en cours…",
            "Download non accessibile" to "Download inaccessible",
            "Conversione fallita" to "Échec de la conversion",
            "Errore sconosciuto" to "Erreur inconnue",
            "Salvato in Download: " to "Enregistré dans Download : ",
            "Non riuscito: " to "Échec : "
        ),
        "de" to mapOf(
            "Converti, ridimensiona e comprimi un'immagine. L'originale non viene mai toccato; il risultato va in Download." to
                "Konvertiere, skaliere und komprimiere ein Bild. Das Original wird nie verändert; das Ergebnis landet in Download.",
            "Scegli immagine" to "Bild auswählen",
            "Nessuna immagine scelta" to "Kein Bild ausgewählt",
            "Converti e salva in Download" to
                "Konvertieren und in Download speichern",
            "Formati in uscita: JPEG, PNG, WebP. Se il formato di partenza non è supportato dal telefono, te lo dico senza fingere." to
                "Ausgabeformate: JPEG, PNG, WebP. Wenn das Ausgangsformat von diesem Telefon nicht unterstützt wird, sage ich das ehrlich.",
            "Formato: " to "Format: ",
            "Ridimensiona: " to "Skalieren: ",
            "Qualità JPEG/WebP: " to "JPEG/WebP-Qualität: ",
            " (PNG è senza perdita)" to " (PNG ist verlustfrei)",
            "Caricamento…" to "Laden…",
            " (anteprima ridotta per memoria)" to
                " (Vorschau aus Speichergründen verkleinert)",
            "Conversione in corso…" to "Konvertierung läuft…",
            "Download non accessibile" to "Download nicht zugänglich",
            "Conversione fallita" to "Konvertierung fehlgeschlagen",
            "Errore sconosciuto" to "Unbekannter Fehler",
            "Salvato in Download: " to "In Download gespeichert: ",
            "Non riuscito: " to "Fehlgeschlagen: "
        ),
        "pt" to mapOf(
            "Converti, ridimensiona e comprimi un'immagine. L'originale non viene mai toccato; il risultato va in Download." to
                "Converta, redimensione e comprima uma imagem. O original nunca é alterado; o resultado vai para Download.",
            "Scegli immagine" to "Escolher imagem",
            "Nessuna immagine scelta" to "Nenhuma imagem escolhida",
            "Converti e salva in Download" to "Converter e guardar em Download",
            "Formati in uscita: JPEG, PNG, WebP. Se il formato di partenza non è supportato dal telefono, te lo dico senza fingere." to
                "Formatos de saída: JPEG, PNG, WebP. Se o formato de origem não for suportado por este telefone, direi isso honestamente.",
            "Formato: " to "Formato: ",
            "Ridimensiona: " to "Redimensionar: ",
            "Qualità JPEG/WebP: " to "Qualidade JPEG/WebP: ",
            " (PNG è senza perdita)" to " (PNG é sem perda)",
            "Caricamento…" to "A carregar…",
            " (anteprima ridotta per memoria)" to
                " (pré-visualização reduzida por memória)",
            "Conversione in corso…" to "A converter…",
            "Download non accessibile" to "Download inacessível",
            "Conversione fallita" to "A conversão falhou",
            "Errore sconosciuto" to "Erro desconhecido",
            "Salvato in Download: " to "Guardado em Download: ",
            "Non riuscito: " to "Não foi possível: "
        )
    )
}
