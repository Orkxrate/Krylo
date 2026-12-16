package it.spaziolibero.plugin.audioextractor

/**
 * Traduzioni del plugin nelle 6 lingue di Krylo Manager.
 * MainActivity chiama s(it, en): italiano e inglese arrivano
 * gia' pronti dal call site, qui ci sono es/fr/de/pt completi
 * per ogni stringa s(...) del plugin, chiavi = testo italiano
 * esatto (spazi finali inclusi: molte stringhe si concatenano
 * con nomi, numeri e percentuali).
 * Le 3 stringhe dinamiche col codec interpolato nel call site
 * non possono stare in mappa: le riconosce una regex
 * sul testo italiano e il codec catturato viene reinserito
 * intatto nella traduzione.
 * Lingua sconosciuta o non supportata: inglese.
 */
object PluginStrings {

    fun translate(language: String, it: String, en: String): String {
        val lang = language.lowercase().substringBefore('-').substringBefore('_')
        return when (lang) {
            "it" -> it
            "es" -> ES[it] ?: dynamic(lang, it) ?: en
            "fr" -> FR[it] ?: dynamic(lang, it) ?: en
            "de" -> DE[it] ?: dynamic(lang, it) ?: en
            "pt" -> PT[it] ?: dynamic(lang, it) ?: en
            else -> en
        }
    }

    private val unavailableRe =
        Regex("""^ — non disponibile per (.+), scegli AAC$""")
    private val codecRemuxRe =
        Regex("""^Codec (.+) non remuxabile senza ricodifica: scegli AAC\.$""")
    private val cannotDecodeRe =
        Regex("""^Questo telefono non sa decodificare (.+): estrazione non possibile\.$""")

    /** Stringhe con codec variabile: template per lingua, codec preservato. */
    private fun dynamic(lang: String, it: String): String? {
        unavailableRe.matchEntire(it)?.let { m ->
            val codec = m.groupValues[1]
            return when (lang) {
                "es" -> " — no disponible para $codec, elige AAC"
                "fr" -> " — non disponible pour $codec, choisissez AAC"
                "de" -> " — für $codec nicht verfügbar, AAC wählen"
                "pt" -> " — não disponível para $codec, escolha AAC"
                else -> null
            }
        }
        codecRemuxRe.matchEntire(it)?.let { m ->
            val codec = m.groupValues[1]
            return when (lang) {
                "es" -> "El códec $codec no se puede remuxear sin recodificar: elige AAC."
                "fr" -> "Codec $codec non remuxable sans réencodage : choisissez AAC."
                "de" -> "Codec $codec ohne Neukodierung nicht remuxbar: AAC wählen."
                "pt" -> "Codec $codec não remuxável sem recodificar: escolha AAC."
                else -> null
            }
        }
        cannotDecodeRe.matchEntire(it)?.let { m ->
            val codec = m.groupValues[1]
            return when (lang) {
                "es" -> "Este teléfono no puede decodificar $codec: extracción no posible."
                "fr" -> "Ce téléphone ne peut pas décoder $codec : extraction impossible."
                "de" -> "Dieses Telefon kann $codec nicht dekodieren: Extraktion nicht möglich."
                "pt" -> "Este telemóvel não consegue descodificar $codec: extração não é possível."
                else -> null
            }
        }
        return null
    }

    private val ES: Map<String, String> = mapOf(
        "Estrai l'audio da un video. L'originale non viene mai toccato; il risultato va in Download." to
            "Extrae el audio de un vídeo. El original nunca se toca; el resultado va a Descargas.",
        "Scegli video" to "Elige un vídeo",
        "Nessun video scelto" to "Ningún vídeo elegido",
        "Originale" to "Original",
        "Estrai audio in Download" to "Extraer audio en Descargas",
        "Annulla" to "Cancelar",
        "Originale = stessa qualità, nessuna ricodifica (AAC, AMR, Opus, Vorbis, FLAC). Per MP3, AC3 e altri codec usa AAC: funziona se il telefono sa decodificarli, altrimenti te lo dico senza fingere." to
            "Original = misma calidad, sin recodificación (AAC, AMR, Opus, Vorbis, FLAC). Para MP3, AC3 y otros códecs usa AAC: funciona si el teléfono puede decodificarlos; si no, te lo diré sin fingir.",
        "Modalità: " to "Modo: ",
        "Originale senza ricodifica" to "Original sin recodificar",
        "Video non leggibile" to "Vídeo no legible",
        "Nessun video" to "Ningún vídeo",
        "Lettura tracce…" to "Leyendo pistas…",
        "Video non leggibile da questo telefono: " to "Vídeo no legible en este teléfono: ",
        "Nessuna traccia audio in questo video." to "Ninguna pista de audio en este vídeo.",
        " (originale non remuxabile, usa AAC)" to " (el original no admite remux, usa AAC)",
        "Traccia " to "Pista ",
        "Traccia scelta: " to "Pista elegida: ",
        "Estrazione in corso…" to "Extrayendo…",
        "Annullato" to "Cancelado",
        "Salvato in Download: " to "Guardado en Descargas: ",
        "Non riuscito: " to "Falló: ",
        "Estrazione in corso… " to "Extrayendo… ",
        "Nessun campione audio letto dal video." to "No se leyó ninguna muestra de audio del vídeo.",
        "Decodifica bloccata su questo telefono." to "Decodificación bloqueada en este teléfono.",
        "Nessun audio prodotto dalla decodifica." to "La decodificación no produjo audio.",
        "Risultato vuoto o troppo piccolo: non lo salvo come estratto." to
            "Resultado vacío o demasiado pequeño: no lo guardo como extraído.",
        "Risultato senza traccia audio leggibile: non lo salvo." to
            "Resultado sin pista de audio legible: no lo guardo.",
        "Download non accessibile" to "Descargas no accesible"
    )

    private val FR: Map<String, String> = mapOf(
        "Estrai l'audio da un video. L'originale non viene mai toccato; il risultato va in Download." to
            "Extrayez l'audio d'une vidéo. L'original n'est jamais modifié ; le résultat va dans Téléchargements.",
        "Scegli video" to "Choisir une vidéo",
        "Nessun video scelto" to "Aucune vidéo choisie",
        "Originale" to "Original",
        "Estrai audio in Download" to "Extraire l'audio dans Téléchargements",
        "Annulla" to "Annuler",
        "Originale = stessa qualità, nessuna ricodifica (AAC, AMR, Opus, Vorbis, FLAC). Per MP3, AC3 e altri codec usa AAC: funziona se il telefono sa decodificarli, altrimenti te lo dico senza fingere." to
            "Original = même qualité, aucun réencodage (AAC, AMR, Opus, Vorbis, FLAC). Pour le MP3, l'AC3 et les autres codecs, utilisez AAC : cela fonctionne si le téléphone peut les décoder, sinon je vous le dirai honnêtement.",
        "Modalità: " to "Mode : ",
        "Originale senza ricodifica" to "Original sans réencodage",
        "Video non leggibile" to "Vidéo illisible",
        "Nessun video" to "Aucune vidéo",
        "Lettura tracce…" to "Lecture des pistes…",
        "Video non leggibile da questo telefono: " to "Vidéo illisible sur ce téléphone : ",
        "Nessuna traccia audio in questo video." to "Aucune piste audio dans cette vidéo.",
        " (originale non remuxabile, usa AAC)" to " (original non remuxable, utilisez AAC)",
        "Traccia " to "Piste ",
        "Traccia scelta: " to "Piste choisie : ",
        "Estrazione in corso…" to "Extraction en cours…",
        "Annullato" to "Annulé",
        "Salvato in Download: " to "Enregistré dans Téléchargements : ",
        "Non riuscito: " to "Échec : ",
        "Estrazione in corso… " to "Extraction en cours… ",
        "Nessun campione audio letto dal video." to "Aucun échantillon audio lu dans la vidéo.",
        "Decodifica bloccata su questo telefono." to "Décodage bloqué sur ce téléphone.",
        "Nessun audio prodotto dalla decodifica." to "Aucun audio produit par le décodage.",
        "Risultato vuoto o troppo piccolo: non lo salvo come estratto." to
            "Résultat vide ou trop petit : je ne l'enregistre pas comme extrait.",
        "Risultato senza traccia audio leggibile: non lo salvo." to
            "Résultat sans piste audio lisible : je ne l'enregistre pas.",
        "Download non accessibile" to "Téléchargements inaccessible"
    )

    private val DE: Map<String, String> = mapOf(
        "Estrai l'audio da un video. L'originale non viene mai toccato; il risultato va in Download." to
            "Extrahiere den Ton aus einem Video. Das Original wird nie verändert; das Ergebnis landet in Downloads.",
        "Scegli video" to "Video wählen",
        "Nessun video scelto" to "Kein Video gewählt",
        "Originale" to "Original",
        "Estrai audio in Download" to "Ton in Downloads extrahieren",
        "Annulla" to "Abbrechen",
        "Originale = stessa qualità, nessuna ricodifica (AAC, AMR, Opus, Vorbis, FLAC). Per MP3, AC3 e altri codec usa AAC: funziona se il telefono sa decodificarli, altrimenti te lo dico senza fingere." to
            "Original = gleiche Qualität, keine Neukodierung (AAC, AMR, Opus, Vorbis, FLAC). Für MP3, AC3 und andere Codecs AAC verwenden: Das funktioniert, wenn das Telefon sie dekodieren kann, sonst sage ich es ehrlich.",
        "Modalità: " to "Modus: ",
        "Originale senza ricodifica" to "Original ohne Neukodierung",
        "Video non leggibile" to "Video nicht lesbar",
        "Nessun video" to "Kein Video",
        "Lettura tracce…" to "Spuren werden gelesen…",
        "Video non leggibile da questo telefono: " to "Video auf diesem Telefon nicht lesbar: ",
        "Nessuna traccia audio in questo video." to "Keine Tonspur in diesem Video.",
        " (originale non remuxabile, usa AAC)" to " (Original nicht remuxbar, AAC verwenden)",
        "Traccia " to "Spur ",
        "Traccia scelta: " to "Gewählte Spur: ",
        "Estrazione in corso…" to "Extraktion läuft…",
        "Annullato" to "Abgebrochen",
        "Salvato in Download: " to "In Downloads gespeichert: ",
        "Non riuscito: " to "Fehlgeschlagen: ",
        "Estrazione in corso… " to "Extraktion läuft… ",
        "Nessun campione audio letto dal video." to "Keine Audio-Samples aus dem Video gelesen.",
        "Decodifica bloccata su questo telefono." to "Dekodierung auf diesem Telefon hängt fest.",
        "Nessun audio prodotto dalla decodifica." to "Dekodierung hat kein Audio erzeugt.",
        "Risultato vuoto o troppo piccolo: non lo salvo come estratto." to
            "Ergebnis leer oder zu klein: Ich speichere es nicht als extrahiert.",
        "Risultato senza traccia audio leggibile: non lo salvo." to
            "Ergebnis ohne lesbare Tonspur: Ich speichere es nicht.",
        "Download non accessibile" to "Downloads nicht zugänglich"
    )

    private val PT: Map<String, String> = mapOf(
        "Estrai l'audio da un video. L'originale non viene mai toccato; il risultato va in Download." to
            "Extraia o áudio de um vídeo. O original nunca é alterado; o resultado vai para Downloads.",
        "Scegli video" to "Escolher vídeo",
        "Nessun video scelto" to "Nenhum vídeo escolhido",
        "Originale" to "Original",
        "Estrai audio in Download" to "Extrair áudio para Downloads",
        "Annulla" to "Cancelar",
        "Originale = stessa qualità, nessuna ricodifica (AAC, AMR, Opus, Vorbis, FLAC). Per MP3, AC3 e altri codec usa AAC: funziona se il telefono sa decodificarli, altrimenti te lo dico senza fingere." to
            "Original = mesma qualidade, sem recodificação (AAC, AMR, Opus, Vorbis, FLAC). Para MP3, AC3 e outros codecs, use AAC: funciona se o telemóvel conseguir descodificá-los; caso contrário, digo-lhe honestamente.",
        "Modalità: " to "Modo: ",
        "Originale senza ricodifica" to "Original sem recodificar",
        "Video non leggibile" to "Vídeo não legível",
        "Nessun video" to "Nenhum vídeo",
        "Lettura tracce…" to "A ler faixas…",
        "Video non leggibile da questo telefono: " to "Vídeo não legível neste telemóvel: ",
        "Nessuna traccia audio in questo video." to "Nenhuma faixa de áudio neste vídeo.",
        " (originale non remuxabile, usa AAC)" to " (original não remuxável, use AAC)",
        "Traccia " to "Faixa ",
        "Traccia scelta: " to "Faixa escolhida: ",
        "Estrazione in corso…" to "Extração em curso…",
        "Annullato" to "Cancelado",
        "Salvato in Download: " to "Guardado em Downloads: ",
        "Non riuscito: " to "Falhou: ",
        "Estrazione in corso… " to "Extração em curso… ",
        "Nessun campione audio letto dal video." to "Nenhuma amostra de áudio lida do vídeo.",
        "Decodifica bloccata su questo telefono." to "Descodificação bloqueada neste telemóvel.",
        "Nessun audio prodotto dalla decodifica." to "Nenhum áudio produzido pela descodificação.",
        "Risultato vuoto o troppo piccolo: non lo salvo come estratto." to
            "Resultado vazio ou demasiado pequeno: não o guardo como extraído.",
        "Risultato senza traccia audio leggibile: non lo salvo." to
            "Resultado sem faixa de áudio legível: não o guardo.",
        "Download non accessibile" to "Downloads não acessível"
    )
}
