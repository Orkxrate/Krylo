package it.spaziolibero.plugin.folderbackup

import java.util.Locale

/**
 * Traduzioni del plugin nelle 6 lingue di Krylo Manager.
 * MainActivity passa sempre la coppia (italiano, inglese) a s():
 * italiano e inglese restano quelli scritti sul posto, qui ci sono
 * spagnolo, francese, tedesco e portoghese per OGNI stringa.
 * Le stringhe dinamiche (nomi, percorsi, conteggi, dimensioni,
 * errori) sono riconosciute con regex sul testo italiano e i
 * valori catturati vengono reinseriti tali e quali nei segnaposto
 * {1}, {2}, ... della traduzione: nomi e numeri non si traducono.
 * Lingua sconosciuta o stringa non riconosciuta: inglese.
 */
object PluginStrings {

    fun translate(language: String, it: String, en: String): String {
        val index = when (language.lowercase(Locale.ROOT)
            .substringBefore('-').substringBefore('_')) {
            "it" -> return it
            "es" -> 0
            "fr" -> 1
            "de" -> 2
            "pt" -> 3
            else -> return en
        }
        static[it]?.getOrNull(index)?.let { return it }
        for ((regex, templates) in dynamic) {
            val match = regex.matchEntire(it) ?: continue
            val template = templates.getOrNull(index) ?: continue
            // Sostituzione in un solo passaggio sul modello: un nome
            // che contiene "{2}" resta intatto, non viene riespanso.
            return placeholder.replace(template) { m ->
                match.groupValues.getOrElse(m.groupValues[1].toInt()) { "" }
            }
        }
        return en
    }

    // \} escapata: su Android (ICU) una } non escapata e' PatternSyntaxException
    // e faceva crashare il plugin all'avvio (ExceptionInInitializerError).
    private val placeholder = Regex("""\{(\d+)\}""")

    /** Ordine fisso: spagnolo, francese, tedesco, portoghese. */
    private fun t(es: String, fr: String, de: String, pt: String) =
        listOf(es, fr, de, pt)

    private val static: Map<String, List<String>> = mapOf(
        "Backup ZIP ricorsivo di una cartella in Download, con verifica. Ripristino sicuro, mai sovrascrittura." to t(
            "Copia de seguridad ZIP recursiva de una carpeta en Descargas, con verificación. Restauración segura, nunca sobrescribe.",
            "Sauvegarde ZIP récursive d'un dossier dans Téléchargements, avec vérification. Restauration sûre, sans jamais écraser.",
            "Rekursive ZIP-Sicherung eines Ordners in Downloads, mit Prüfung. Sichere Wiederherstellung, überschreibt nie.",
            "Backup ZIP recursivo de uma pasta em Downloads, com verificação. Restauro seguro, nunca substitui."),
        "Backup" to t(
            "Copia de seguridad", "Sauvegarde", "Sicherung", "Backup"),
        "Scegli una cartella: includo file e sottocartelle, l'originale non viene mai toccato." to t(
            "Elige una carpeta: incluyo archivos y subcarpetas, el original nunca se toca.",
            "Choisis un dossier : j'inclus les fichiers et les sous-dossiers, l'original n'est jamais touché.",
            "Wähle einen Ordner: Ich schließe Dateien und Unterordner ein, das Original wird nie angerührt.",
            "Escolha uma pasta: incluo ficheiros e subpastas, o original nunca é alterado."),
        "Compressione" to t(
            "Compresión", "Compression", "Komprimierung", "Compressão"),
        "Veloce" to t(
            "Rápida", "Rapide", "Schnell", "Rápida"),
        "Bilanciata" to t(
            "Equilibrada", "Équilibrée", "Ausgewogen", "Equilibrada"),
        "Massima" to t(
            "Máxima", "Maximale", "Maximal", "Máxima"),
        "Crea backup" to t(
            "Crear copia", "Créer la sauvegarde", "Sicherung erstellen", "Criar backup"),
        "Scegli cartella" to t(
            "Elegir carpeta", "Choisir un dossier", "Ordner wählen", "Escolher pasta"),
        "Ripristino" to t(
            "Restauración", "Restauration", "Wiederherstellung", "Restauro"),
        "Scegli un backup ZIP e la cartella di destinazione. I file gia' presenti vengono saltati, mai sovrascritti." to t(
            "Elige una copia de seguridad ZIP y la carpeta de destino. Los archivos ya presentes se omiten, nunca se sobrescriben.",
            "Choisis une sauvegarde ZIP et le dossier de destination. Les fichiers déjà présents sont ignorés, jamais écrasés.",
            "Wähle eine ZIP-Sicherung und den Zielordner. Bereits vorhandene Dateien werden übersprungen, nie überschrieben.",
            "Escolha um backup ZIP e a pasta de destino. Os ficheiros já existentes são ignorados, nunca substituídos."),
        "Ripristina" to t(
            "Restaurar", "Restaurer", "Wiederherstellen", "Restaurar"),
        "Scegli ZIP" to t(
            "Elegir ZIP", "Choisir un ZIP", "ZIP wählen", "Escolher ZIP"),
        "Destinazione" to t(
            "Destino", "Destination", "Ziel", "Destino"),
        "Annulla" to t(
            "Cancelar", "Annuler", "Abbrechen", "Cancelar"),
        "Selettore cartelle non disponibile" to t(
            "Selector de carpetas no disponible",
            "Sélecteur de dossiers non disponible",
            "Ordnerauswahl nicht verfügbar",
            "Seletor de pastas não disponível"),
        "Selettore file non disponibile" to t(
            "Selector de archivos no disponible",
            "Sélecteur de fichiers non disponible",
            "Dateiauswahl nicht verfügbar",
            "Seletor de ficheiros não disponível"),
        "nessuno" to t(
            "ninguno", "aucun", "keine", "nenhum"),
        "non scelta" to t(
            "no elegida", "non choisi", "nicht gewählt", "não escolhida"),
        "Lettura cartella…" to t(
            "Leyendo la carpeta…", "Lecture du dossier…",
            "Ordner wird gelesen…", "A ler a pasta…"),
        "Cartelle troppo annidate" to t(
            "Carpetas demasiado anidadas", "Dossiers trop imbriqués",
            "Ordner zu tief verschachtelt", "Pastas demasiado aninhadas"),
        "Prima scegli una cartella" to t(
            "Primero elige una carpeta", "Choisis d'abord un dossier",
            "Wähle zuerst einen Ordner", "Escolha primeiro uma pasta"),
        "Backup in corso…" to t(
            "Copia de seguridad en curso…", "Sauvegarde en cours…",
            "Sicherung läuft…", "Backup em curso…"),
        "Verifica ZIP fallita" to t(
            "Verificación del ZIP fallida", "Échec de la vérification du ZIP",
            "ZIP-Prüfung fehlgeschlagen", "Verificação do ZIP falhou"),
        "Backup creato e verificato" to t(
            "Copia de seguridad creada y verificada",
            "Sauvegarde créée et vérifiée",
            "Sicherung erstellt und geprüft",
            "Backup criado e verificado"),
        "Backup annullato, nessun file salvato." to t(
            "Copia de seguridad cancelada, no se guardó ningún archivo.",
            "Sauvegarde annulée, aucun fichier enregistré.",
            "Sicherung abgebrochen, keine Datei gespeichert.",
            "Backup cancelado, nenhum ficheiro guardado."),
        "Scegli ZIP e destinazione" to t(
            "Elige ZIP y destino", "Choisis le ZIP et la destination",
            "Wähle ZIP und Ziel", "Escolha o ZIP e o destino"),
        "Ripristina backup" to t(
            "Restaurar copia de seguridad", "Restaurer la sauvegarde",
            "Sicherung wiederherstellen", "Restaurar backup"),
        "Ripristino in corso…" to t(
            "Restauración en curso…", "Restauration en cours…",
            "Wiederherstellung läuft…", "Restauro em curso…"),
        "ZIP non leggibile" to t(
            "ZIP no legible", "ZIP illisible",
            "ZIP nicht lesbar", "ZIP ilegível"),
        "Download non accessibile" to t(
            "Descargas no accesible", "Téléchargements non accessible",
            "Downloads nicht zugänglich", "Downloads não acessível")
    )

    private val dynamic: List<Pair<Regex, List<String>>> = listOf(
        Regex("""^Backup da Krylo: (.+)\nScegli la cartella di destinazione e tocca Ripristina\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Copia de seguridad de Krylo: {1}\nElige la carpeta de destino y toca Restaurar.",
            "Sauvegarde depuis Krylo : {1}\nChoisis le dossier de destination et touche Restaurer.",
            "Sicherung von Krylo: {1}\nWähle den Zielordner und tippe auf Wiederherstellen.",
            "Backup do Krylo: {1}\nEscolha a pasta de destino e toque em Restaurar."),
        Regex("""^Cartella da Krylo: (.+)\nTocca «Scegli cartella» e confermala nel selettore di sistema: senza quel permesso il plugin non puo' leggerla \(nessun permesso storage\)\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Carpeta de Krylo: {1}\nToca «Elegir carpeta» y confírmala en el selector del sistema: sin ese permiso el plugin no puede leerla (sin permiso de almacenamiento).",
            "Dossier depuis Krylo : {1}\nTouche « Choisir un dossier » et confirme-le dans le sélecteur du système : sans cette autorisation, le plugin ne peut pas le lire (aucune autorisation de stockage).",
            "Ordner von Krylo: {1}\nTippe auf „Ordner wählen“ und bestätige ihn im Systemauswahldialog: Ohne diese Berechtigung kann das Plugin ihn nicht lesen (keine Speicherberechtigung).",
            "Pasta do Krylo: {1}\nToque em «Escolher pasta» e confirme-a no seletor do sistema: sem essa permissão, o plugin não consegue lê-la (sem permissão de armazenamento)."),
        Regex("""^ZIP: (.+)\nDestinazione: (.+)$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "ZIP: {1}\nDestino: {2}",
            "ZIP : {1}\nDestination : {2}",
            "ZIP: {1}\nZiel: {2}",
            "ZIP: {1}\nDestino: {2}"),
        Regex("""^Lettura non riuscita: (.*)$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "No se pudo leer la carpeta: {1}",
            "Impossible de lire le dossier : {1}",
            "Ordner konnte nicht gelesen werden: {1}",
            "Não foi possível ler a pasta: {1}"),
        Regex("""^(.+): (\d+) file, (\d+) sottocartelle, (.+)\.\nTocca «Crea backup»: lo ZIP va in Download\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "{1}: {2} archivos, {3} subcarpetas, {4}.\nToca «Crear copia»: el ZIP va a Descargas.",
            "{1} : {2} fichiers, {3} sous-dossiers, {4}.\nTouche « Créer la sauvegarde » : le ZIP va dans Téléchargements.",
            "{1}: {2} Dateien, {3} Unterordner, {4}.\nTippe auf „Sicherung erstellen“: Die ZIP-Datei kommt in Downloads.",
            "{1}: {2} ficheiros, {3} subpastas, {4}.\nToque em «Criar backup»: o ZIP vai para Downloads."),
        Regex("""^Creare lo ZIP di (.+) \((\d+) file, (.+)\) in Download\? L'originale non viene toccato\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "¿Crear el ZIP de {1} ({2} archivos, {3}) en Descargas? El original no se toca.",
            "Créer le ZIP de {1} ({2} fichiers, {3}) dans Téléchargements ? L'original n'est pas touché.",
            "ZIP von {1} ({2} Dateien, {3}) in Downloads erstellen? Das Original wird nicht verändert.",
            "Criar o ZIP de {1} ({2} ficheiros, {3}) em Downloads? O original não é alterado."),
        Regex("""^Backup: (.+)$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Copia de seguridad: {1}",
            "Sauvegarde : {1}",
            "Sicherung: {1}",
            "Backup: {1}"),
        // Con file non leggibili saltati: va prima della variante senza.
        Regex("""^Backup creato in Download: (.+)\n(\d+) file, (.+), verificato\. (\d+) file non leggibili saltati\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Copia de seguridad creada en Descargas: {1}\n{2} archivos, {3}, verificada. {4} archivos no legibles omitidos.",
            "Sauvegarde créée dans Téléchargements : {1}\n{2} fichiers, {3}, vérifiée. {4} fichiers illisibles ignorés.",
            "Sicherung in Downloads erstellt: {1}\n{2} Dateien, {3}, geprüft. {4} nicht lesbare Dateien übersprungen.",
            "Backup criado em Downloads: {1}\n{2} ficheiros, {3}, verificado. {4} ficheiros ilegíveis ignorados."),
        Regex("""^Backup creato in Download: (.+)\n(\d+) file, (.+), verificato\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Copia de seguridad creada en Descargas: {1}\n{2} archivos, {3}, verificada.",
            "Sauvegarde créée dans Téléchargements : {1}\n{2} fichiers, {3}, vérifiée.",
            "Sicherung in Downloads erstellt: {1}\n{2} Dateien, {3}, geprüft.",
            "Backup criado em Downloads: {1}\n{2} ficheiros, {3}, verificado."),
        Regex("""^Backup non riuscito: (.*)$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "La copia de seguridad falló: {1}",
            "Échec de la sauvegarde : {1}",
            "Sicherung fehlgeschlagen: {1}",
            "O backup falhou: {1}"),
        Regex("""^Ripristinare (.+) in (.+)\? I file gia' presenti vengono saltati, mai sovrascritti\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "¿Restaurar {1} en {2}? Los archivos ya presentes se omiten, nunca se sobrescriben.",
            "Restaurer {1} dans {2} ? Les fichiers déjà présents sont ignorés, jamais écrasés.",
            "{1} in {2} wiederherstellen? Bereits vorhandene Dateien werden übersprungen, nie überschrieben.",
            "Restaurar {1} em {2}? Os ficheiros já existentes são ignorados, nunca substituídos."),
        Regex("""^Ripristino: (.+)$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Restauración: {1}",
            "Restauration : {1}",
            "Wiederherstellung: {1}",
            "Restauro: {1}"),
        Regex("""^Ripristino finito in (.+): (\d+) file ripristinati, (\d+) saltati \(gia' presenti o percorsi non sicuri\), (\d+) errori\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Restauración terminada en {1}: {2} archivos restaurados, {3} omitidos (ya presentes o rutas no seguras), {4} errores.",
            "Restauration terminée dans {1} : {2} fichiers restaurés, {3} ignorés (déjà présents ou chemins non sûrs), {4} erreurs.",
            "Wiederherstellung in {1} abgeschlossen: {2} Dateien wiederhergestellt, {3} übersprungen (bereits vorhanden oder unsichere Pfade), {4} Fehler.",
            "Restauro concluído em {1}: {2} ficheiros restaurados, {3} ignorados (já existentes ou caminhos inseguros), {4} erros."),
        Regex("""^(\d+) file ripristinati$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "{1} archivos restaurados",
            "{1} fichiers restaurés",
            "{1} Dateien wiederhergestellt",
            "{1} ficheiros restaurados"),
        Regex("""^Ripristino annullato\. Gia' ripristinati: (\d+) file \(non vengono cancellati\)\.$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "Restauración cancelada. Ya restaurados: {1} archivos (no se eliminan).",
            "Restauration annulée. Déjà restaurés : {1} fichiers (ils ne sont pas supprimés).",
            "Wiederherstellung abgebrochen. Bereits wiederhergestellt: {1} Dateien (sie werden nicht gelöscht).",
            "Restauro cancelado. Já restaurados: {1} ficheiros (não são eliminados)."),
        Regex("""^Ripristino non riuscito: (.*)$""",
            RegexOption.DOT_MATCHES_ALL) to t(
            "La restauración falló: {1}",
            "Échec de la restauration : {1}",
            "Wiederherstellung fehlgeschlagen: {1}",
            "O restauro falhou: {1}")
    )
}
