package it.spaziolibero.plugin.documentscanner

import java.util.Locale

/** Traduzioni plugin nelle 6 lingue di Krylo (es/fr/de/pt qui). */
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
            return placeholder.replace(template) { m ->
                match.groupValues.getOrElse(m.groupValues[1].toInt()) { "" }
            }
        }
        return en
    }
    // \} escapata: su Android (ICU) una } non escapata e' PatternSyntaxException
    // e faceva crashare il plugin all'avvio (ExceptionInInitializerError).
    private val placeholder = Regex("""\{(\d+)\}""")
    private fun t(es: String, fr: String, de: String, pt: String) =
        listOf(es, fr, de, pt)

    private val static: Map<String, List<String>> = mapOf(
        "Scansiona documenti con la fotocamera o da immagini: pagine multiple, filtri, PDF o JPG in Download. Niente OCR." to t("Escanea documentos con la cámara o desde imágenes: varias páginas, filtros, PDF o JPG en Descargas. Sin OCR.", "Scanne des documents avec l'appareil photo ou depuis des images : plusieurs pages, filtres, PDF ou JPG dans Téléchargements. Pas d'OCR.", "Dokumente mit Kamera oder aus Bildern scannen: mehrere Seiten, Filter, PDF oder JPG in Downloads. Kein OCR.", "Digitalize documentos com a câmara ou a partir de imagens: várias páginas, filtros, PDF ou JPG em Downloads. Sem OCR."),
        "Scansione" to t("Escaneo", "Numérisation", "Scannen", "Digitalização"),
        "Fotografa un documento o scegli immagini esistenti. Puoi aggiungere piu' pagine prima di salvare." to t("Fotografía un documento o elige imágenes existentes. Puedes añadir más páginas antes de guardar.", "Photographie un document ou choisis des images existantes. Tu peux ajouter d'autres pages avant d'enregistrer.", "Fotografiere ein Dokument oder wähle vorhandene Bilder. Du kannst vor dem Speichern weitere Seiten hinzufügen.", "Fotografe um documento ou escolha imagens existentes. Pode adicionar mais páginas antes de guardar."),
        "Fotocamera" to t("Cámara", "Appareil photo", "Kamera", "Câmara"),
        "Scegli immagini" to t("Elegir imágenes", "Choisir des images", "Bilder wählen", "Escolher imagens"),
        "Pagine" to t("Páginas", "Pages", "Seiten", "Páginas"),
        "Anteprima pagina" to t("Vista previa de la página", "Aperçu de la page", "Seitenvorschau", "Pré-visualização da página"),
        "Indietro" to t("Anterior", "Précédent", "Zurück", "Anterior"),
        "Ruota" to t("Girar", "Pivoter", "Drehen", "Rodar"),
        "Elimina pagina" to t("Eliminar página", "Supprimer la page", "Seite löschen", "Eliminar página"),
        "Avanti" to t("Siguiente", "Suivant", "Weiter", "Seguinte"),
        "Filtro" to t("Filtro", "Filtre", "Filter", "Filtro"),
        "Originale" to t("Original", "Original", "Original", "Original"),
        "Documento" to t("Documento", "Document", "Dokument", "Documento"),
        "Grigio" to t("Gris", "Gris", "Grau", "Cinzento"),
        "Bianco e nero" to t("Blanco y negro", "Noir et blanc", "Schwarz-Weiß", "Preto e branco"),
        "Salva" to t("Guardar", "Enregistrer", "Speichern", "Guardar"),
        "Il PDF contiene tutte le pagine con il filtro scelto. I JPG vengono salvati uno per pagina. Tutto va in Download, gli originali non vengono toccati." to t("El PDF contiene todas las páginas con el filtro elegido. Los JPG se guardan uno por página. Todo va a Descargas, los originales no se tocan.", "Le PDF contient toutes les pages avec le filtre choisi. Les JPG sont enregistrés un par page. Tout va dans Téléchargements, les originaux ne sont pas touchés.", "Die PDF enthält alle Seiten mit dem gewählten Filter. JPGs werden einzeln pro Seite gespeichert. Alles kommt in Downloads, Originale werden nicht verändert.", "O PDF contém todas as páginas com o filtro escolhido. Os JPG são guardados um por página. Tudo vai para Downloads, os originais não são alterados."),
        "Salva PDF" to t("Guardar PDF", "Enregistrer le PDF", "PDF speichern", "Guardar PDF"),
        "Salva JPG" to t("Guardar JPG", "Enregistrer les JPG", "JPG speichern", "Guardar JPG"),
        "Nessuna pagina" to t("Sin páginas", "Aucune page", "Keine Seiten", "Sem páginas"),
        "Annulla" to t("Cancelar", "Annuler", "Abbrechen", "Cancelar"),
        "Elimina" to t("Eliminar", "Supprimer", "Löschen", "Eliminar"),
        "Fotocamera non disponibile" to t("Cámara no disponible", "Appareil photo non disponible", "Kamera nicht verfügbar", "Câmara não disponível"),
        "Selettore immagini non disponibile" to t("Selector de imágenes no disponible", "Sélecteur d'images non disponible", "Bildauswahl nicht verfügbar", "Seletor de imagens não disponível"),
        "Caricamento pagine…" to t("Cargando páginas…", "Chargement des pages…", "Seiten werden geladen…", "A carregar páginas…"),
        "Immagine non leggibile" to t("Imagen no legible", "Image illisible", "Bild nicht lesbar", "Imagem ilegível"),
        "Prima aggiungi almeno una pagina" to t("Primero añade al menos una página", "Ajoute d'abord au moins une page", "Füge zuerst mindestens eine Seite hinzu", "Adicione primeiro pelo menos uma página"),
        "Creazione PDF…" to t("Creando el PDF…", "Création du PDF…", "PDF wird erstellt…", "A criar o PDF…"),
        "Salvataggio PDF non riuscito" to t("No se pudo guardar el PDF", "Échec de l'enregistrement du PDF", "PDF-Speichern fehlgeschlagen", "Falha ao guardar o PDF"),
        "Salvataggio JPG…" to t("Guardando los JPG…", "Enregistrement des JPG…", "JPGs werden gespeichert…", "A guardar os JPG…"),
        "Salvataggio JPG non riuscito" to t("No se pudieron guardar los JPG", "Échec de l'enregistrement des JPG", "JPG-Speichern fehlgeschlagen", "Falha ao guardar os JPG")
    )
    private val dynamic: List<Pair<Regex, List<String>>> = listOf(
        Regex("^Pagina (\\d+) di (\\d+)$") to t("Página {1} de {2}", "Page {1} sur {2}", "Seite {1} von {2}", "Página {1} de {2}"),
        Regex("^Eliminare la pagina (\\d+)\\? L'originale non viene toccato\\.$") to t("¿Eliminar la página {1}? El original no se toca.", "Supprimer la page {1} ? L'original n'est pas touché.", "Seite {1} löschen? Das Original wird nicht verändert.", "Eliminar a página {1}? O original não é alterado."),
        Regex("^Pagine pronte: (\\d+)\\. Aggiungine altre o salva in PDF/JPG\\.$") to t("Páginas listas: {1}. Añade más o guarda en PDF/JPG.", "Pages prêtes : {1}. Ajoute-en d'autres ou enregistre en PDF/JPG.", "Seiten bereit: {1}. Füge weitere hinzu oder speichere als PDF/JPG.", "Páginas prontas: {1}. Adicione mais ou guarde em PDF/JPG."),
        Regex("^Aggiunte (\\d+) pagine, (\\d+) non leggibili\\.$") to t("Añadidas {1} páginas, {2} no legibles.", "{1} pages ajoutées, {2} illisibles.", "{1} Seiten hinzugefügt, {2} nicht lesbar.", "Adicionadas {1} páginas, {2} ilegíveis."),
        Regex("^PDF salvato in Download: (.+) \\((\\d+) pagine\\)$") to t("PDF guardado en Descargas: {1} ({2} páginas)", "PDF enregistré dans Téléchargements : {1} ({2} pages)", "PDF in Downloads gespeichert: {1} ({2} Seiten)", "PDF guardado em Downloads: {1} ({2} páginas)"),
        Regex("^Salvati (\\d+) JPG in Download$") to t("Guardados {1} JPG en Descargas", "{1} JPG enregistrés dans Téléchargements", "{1} JPGs in Downloads gespeichert", "Guardados {1} JPG em Downloads")
    )
}
