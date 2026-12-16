package it.spaziolibero.plugin.texteditor

import java.util.Locale

/**
 * Traduzioni del plugin nelle 6 lingue di Krylo Manager
 * (it/en/es/fr/de/pt). La lingua arriva da KryloUi.language, che
 * segue la scelta fatta in Krylo Manager (o il sistema se Krylo
 * e' impostato su sistema), non piu' solo Locale.getDefault().
 * Chiave della mappa esatta: la coppia (it, en), perche' la stessa
 * parola italiana puo' avere due sensi (es. "Annulla" = Cancel /
 * Undo). Le stringhe con valori interpolati (conteggi, nomi file)
 * sono gestite da dynamic() con regex sul testo inglese gia'
 * composto, conservando i valori.
 */
object PluginStrings {

    fun translate(language: String, it: String, en: String): String {
        val lang = language.lowercase(Locale.ROOT)
            .substringBefore('-').substringBefore('_')
        return when (lang) {
            "it" -> it
            "es", "fr", "de", "pt" ->
                exact[it to en]?.get(index(lang))
                    ?: dynamic(lang, en)
                    ?: en
            else -> en
        }
    }

    private fun index(lang: String) = when (lang) {
        "es" -> 0
        "fr" -> 1
        "de" -> 2
        else -> 3 // pt
    }

    // listOf(es, fr, de, pt)
    private val exact: Map<Pair<String, String>, List<String>> = mapOf(
        ("Modifiche non salvate" to "Unsaved changes") to listOf(
            "Cambios sin guardar",
            "Modifications non enregistrées",
            "Nicht gespeicherte Änderungen",
            "Alterações não salvas"),
        ("Hai modifiche non salvate. Vuoi davvero continuare e perderle?" to
            "You have unsaved changes. Continue and lose them?") to listOf(
            "Tienes cambios sin guardar. ¿Continuar y perderlos?",
            "Vous avez des modifications non enregistrées. Continuer et les perdre ?",
            "Du hast nicht gespeicherte Änderungen. Fortfahren und sie verwerfen?",
            "Você tem alterações não salvas. Continuar e perdê-las?"),
        ("Annulla" to "Cancel") to listOf(
            "Cancelar", "Annuler", "Abbrechen", "Cancelar"),
        ("Continua" to "Continue") to listOf(
            "Continuar", "Continuer", "Fortfahren", "Continuar"),
        ("Testo e codice: cerca/sostituisci, statistiche, a capo, annulla. L'originale non viene mai sovrascritto in silenzio." to
            "Text and code: find/replace, stats, wrap, undo. The original is never overwritten silently.") to listOf(
            "Texto y código: buscar/reemplazar, estadísticas, ajuste de línea, deshacer. El original nunca se sobrescribe en silencio.",
            "Texte et code : rechercher/remplacer, statistiques, retour à la ligne, annuler. L'original n'est jamais écrasé en silence.",
            "Text und Code: Suchen/Ersetzen, Statistiken, Zeilenumbruch, Rückgängig. Das Original wird nie stillschweigend überschrieben.",
            "Texto e código: localizar/substituir, estatísticas, quebra de linha, desfazer. O original nunca é sobrescrito em silêncio."),
        ("Nessun file aperto. Apri un file o scrivi e salva una copia in Download." to
            "No file open. Open a file, or type and save a copy to Download.") to listOf(
            "Ningún archivo abierto. Abre un archivo o escribe y guarda una copia en Download.",
            "Aucun fichier ouvert. Ouvrez un fichier, ou écrivez et enregistrez une copie dans Download.",
            "Keine Datei geöffnet. Öffne eine Datei oder schreibe und speichere eine Kopie in Download.",
            "Nenhum arquivo aberto. Abra um arquivo ou escreva e salve uma cópia em Download."),
        ("Apri" to "Open") to listOf(
            "Abrir", "Ouvrir", "Öffnen", "Abrir"),
        ("Nuovo" to "New") to listOf(
            "Nuevo", "Nouveau", "Neu", "Novo"),
        ("Salva" to "Save") to listOf(
            "Guardar", "Enregistrer", "Speichern", "Salvar"),
        ("Salva copia" to "Save copy") to listOf(
            "Guardar copia", "Enregistrer une copie",
            "Kopie speichern", "Salvar cópia"),
        ("A capo" to "Wrap") to listOf(
            "Ajuste", "Retour ligne", "Umbruch", "Quebra"),
        ("Ritorno a capo attivo" to "Word wrap on") to listOf(
            "Ajuste de línea activado",
            "Retour à la ligne activé",
            "Zeilenumbruch ein",
            "Quebra de linha ativada"),
        ("Ritorno a capo disattivo" to "Word wrap off") to listOf(
            "Ajuste de línea desactivado",
            "Retour à la ligne désactivé",
            "Zeilenumbruch aus",
            "Quebra de linha desativada"),
        ("Annulla" to "Undo") to listOf(
            "Deshacer", "Annuler", "Rückgängig", "Desfazer"),
        ("Ripeti" to "Redo") to listOf(
            "Rehacer", "Rétablir", "Wiederholen", "Refazer"),
        ("Cerca…" to "Find…") to listOf(
            "Buscar…", "Rechercher…", "Suchen…", "Localizar…"),
        ("Sostituisci con…" to "Replace with…") to listOf(
            "Reemplazar con…", "Remplacer par…",
            "Ersetzen durch…", "Substituir por…"),
        ("Maiuscole/minuscole" to "Match case") to listOf(
            "Coincidir mayúsculas/minúsculas",
            "Respecter la casse",
            "Groß-/Kleinschreibung beachten",
            "Diferenciar maiúsculas/minúsculas"),
        ("Trova" to "Find next") to listOf(
            "Buscar siguiente", "Rechercher suivant",
            "Weitersuchen", "Localizar próximo"),
        ("Sostituisci" to "Replace") to listOf(
            "Reemplazar", "Remplacer", "Ersetzen", "Substituir"),
        ("Sostituisci tutto" to "Replace all") to listOf(
            "Reemplazar todo", "Tout remplacer",
            "Alle ersetzen", "Substituir tudo"),
        ("Scrivi qui…" to "Type here…") to listOf(
            "Escribe aquí…", "Écrivez ici…",
            "Hier schreiben…", "Escreva aqui…"),
        ("Salva copia va sempre in Download. Salva sull'originale chiede conferma e funziona solo se il file è scrivibile; da Krylo il grant è di sola lettura, quindi usa Salva copia." to
            "Save copy always goes to Download. Saving over the original asks first and only works if the file is writable; from Krylo the grant is read-only, so use Save copy.") to listOf(
            "Guardar copia siempre va a Download. Guardar sobre el original pide confirmación y solo funciona si el archivo es escribible; desde Krylo el permiso es de solo lectura, así que usa Guardar copia.",
            "Enregistrer une copie va toujours dans Download. Enregistrer sur l'original demande confirmation et ne fonctionne que si le fichier est modifiable ; depuis Krylo l'autorisation est en lecture seule, utilisez donc Enregistrer une copie.",
            "Kopie speichern geht immer in Download. Speichern über das Original fragt zuerst nach und funktioniert nur, wenn die Datei beschreibbar ist; von Krylo ist die Berechtigung schreibgeschützt, verwende also Kopie speichern.",
            "Salvar cópia sempre vai para Download. Salvar sobre o original pede confirmação e só funciona se o arquivo for gravável; pelo Krylo a permissão é somente leitura, então use Salvar cópia."),
        ("Caricamento…" to "Loading…") to listOf(
            "Cargando…", "Chargement…", "Lädt…", "Carregando…"),
        ("File troppo grande per l'editor (oltre 5 MB). Non lo apro a metà." to
            "File too large for the editor (over 5 MB). I will not open it halfway.") to listOf(
            "Archivo demasiado grande para el editor (más de 5 MB). No lo abriré a medias.",
            "Fichier trop volumineux pour l'éditeur (plus de 5 Mo). Je ne l'ouvrirai pas à moitié.",
            "Datei zu groß für den Editor (über 5 MB). Ich öffne sie nicht halb.",
            "Arquivo grande demais para o editor (mais de 5 MB). Não vou abri-lo pela metade."),
        ("Questo sembra un file binario, non testo. Non lo modifico." to
            "This looks like a binary file, not text. I will not edit it.") to listOf(
            "Esto parece un archivo binario, no texto. No lo modificaré.",
            "Ceci semble être un fichier binaire, pas du texte. Je ne le modifierai pas.",
            "Das scheint eine Binärdatei zu sein, kein Text. Ich bearbeite sie nicht.",
            "Isso parece um arquivo binário, não texto. Não vou editá-lo."),
        ("Impossibile leggere il file. Controlla che esista ancora e riprova." to
            "Cannot read the file. Check it still exists and try again.") to listOf(
            "No se puede leer el archivo. Comprueba que aún existe e inténtalo de nuevo.",
            "Impossible de lire le fichier. Vérifiez qu'il existe encore et réessayez.",
            "Datei kann nicht gelesen werden. Prüfe, ob sie noch existiert, und versuche es erneut.",
            "Não foi possível ler o arquivo. Verifique se ele ainda existe e tente novamente."),
        ("Niente da annullare" to "Nothing to undo") to listOf(
            "Nada que deshacer", "Rien à annuler",
            "Nichts rückgängig zu machen", "Nada para desfazer"),
        ("Niente da ripetere" to "Nothing to redo") to listOf(
            "Nada que rehacer", "Rien à rétablir",
            "Nichts zu wiederholen", "Nada para refazer"),
        ("Scrivi cosa cercare" to "Type what to find") to listOf(
            "Escribe qué buscar",
            "Saisissez le texte à rechercher",
            "Gib ein, was gesucht werden soll",
            "Digite o que localizar"),
        ("Non trovato" to "Not found") to listOf(
            "No encontrado", "Introuvable",
            "Nicht gefunden", "Não encontrado"),
        ("Nessun file originale: usa Salva copia in Download." to
            "No original file: use Save copy to Download.") to listOf(
            "Sin archivo original: usa Guardar copia en Download.",
            "Aucun fichier original : utilisez Enregistrer une copie dans Download.",
            "Keine Originaldatei: Verwende Kopie speichern in Download.",
            "Nenhum arquivo original: use Salvar cópia em Download."),
        ("Salva sull'originale?" to "Save over the original?") to listOf(
            "¿Guardar sobre el original?",
            "Enregistrer sur l'original ?",
            "Über das Original speichern?",
            "Salvar sobre o original?"),
        ("Originale non scrivibile da qui (grant di sola lettura o permessi). Usa Salva copia in Download." to
            "Original is not writable from here (read-only grant or permissions). Use Save copy to Download.") to listOf(
            "El original no es escribible desde aquí (permiso de solo lectura o permisos). Usa Guardar copia en Download.",
            "L'original n'est pas modifiable depuis ici (autorisation en lecture seule ou permissions). Utilisez Enregistrer une copie dans Download.",
            "Das Original ist von hier aus nicht beschreibbar (schreibgeschützte Berechtigung oder Rechte). Verwende Kopie speichern in Download.",
            "O original não é gravável daqui (permissão somente leitura ou permissões). Use Salvar cópia em Download."),
        ("Salvataggio copia non riuscito." to "Save copy failed.") to listOf(
            "No se pudo guardar la copia.",
            "Échec de l'enregistrement de la copie.",
            "Kopie konnte nicht gespeichert werden.",
            "Falha ao salvar a cópia.")
    )

    /**
     * Stringhe con valori interpolati: il testo inglese arriva gia'
     * composto (es. "Saved: note.txt"), quindi si riconosce la
     * forma con una regex e si ricompone nella lingua scelta
     * conservando i valori catturati.
     */
    private fun dynamic(lang: String, en: String): String? {
        Regex("""\A(\d+) lines · (\d+) words · (\d+) characters\z""")
            .matchEntire(en)?.let { m ->
                val (lines, words, chars) = m.destructured
                return when (lang) {
                    "es" -> "$lines líneas · $words palabras · $chars caracteres"
                    "fr" -> "$lines lignes · $words mots · $chars caractères"
                    "de" -> "$lines Zeilen · $words Wörter · $chars Zeichen"
                    else -> "$lines linhas · $words palavras · $chars caracteres"
                }
            }
        Regex("""\AReplaced (\d+) occurrences\z""")
            .matchEntire(en)?.let { m ->
                val count = m.groupValues[1]
                return when (lang) {
                    "es" -> "Se reemplazaron $count ocurrencias"
                    "fr" -> "$count occurrences remplacées"
                    "de" -> "$count Vorkommen ersetzt"
                    else -> "$count ocorrências substituídas"
                }
            }
        Regex("""(?s)\AOverwrite (.+) with the current text\?\z""")
            .matchEntire(en)?.let { m ->
                val name = m.groupValues[1]
                return when (lang) {
                    "es" -> "¿Sobrescribir $name con el texto actual?"
                    "fr" -> "Remplacer $name par le texte actuel ?"
                    "de" -> "$name mit dem aktuellen Text überschreiben?"
                    else -> "Substituir $name pelo texto atual?"
                }
            }
        Regex("""(?s)\ACopy saved to Download: (.+)\z""")
            .matchEntire(en)?.let { m ->
                val name = m.groupValues[1]
                return when (lang) {
                    "es" -> "Copia guardada en Download: $name"
                    "fr" -> "Copie enregistrée dans Download : $name"
                    "de" -> "Kopie in Download gespeichert: $name"
                    else -> "Cópia salva em Download: $name"
                }
            }
        Regex("""(?s)\ASaved: (.+)\z""")
            .matchEntire(en)?.let { m ->
                val name = m.groupValues[1]
                return when (lang) {
                    "es" -> "Guardado: $name"
                    "fr" -> "Enregistré : $name"
                    "de" -> "Gespeichert: $name"
                    else -> "Salvo: $name"
                }
            }
        return null
    }
}
