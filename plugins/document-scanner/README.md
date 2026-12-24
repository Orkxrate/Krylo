# Krylo Document Scanner

Official Krylo Manager plugin (Step 6): document scanner.

- Open from Krylo Manager (⋮ menu on an image → “Open with Krylo
  Manager plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share.
- Scan with the system camera (full-resolution photo stored in the
  plugin cache through its own provider, no camera permission) or
  pick existing images with the system picker (multiple selection).
- Multiple pages with preview, previous/next, rotate and delete page.
  Filters: Original, Document (gray + contrast), Gray, Black and white.
- Save a multi-page PDF (A4 pages, image fitted) or one JPG per page
  to Download via MediaStore, verified non-empty. Originals are never
  touched.
- Honest limits: no OCR, no automatic edge detection or perspective
  cropping.
- No permissions, no internet.
- Coherent Krylo Manager Monet UI (header, rounded cards, pills),
  following the theme, language, background and animation setting chosen in Krylo Manager,
  including already-open plugin screens, non-immersive window with correct system
  insets (header never overlaps the status bar).

Package: `it.spaziolibero.plugin.documentscanner` · Version 1.0.4
Source: `app/src/main/java/it/spaziolibero/plugin/documentscanner/MainActivity.kt`
APK: `Krylo-Document-Scanner-1.0.4.apk`
SHA-256: to be recomputed after building this version (not built yet; do not publish the previous hash for the new APK)

Support: app.krylo@gmail.com
