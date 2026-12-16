# Krylo Document Scanner

Official Krylo Manager plugin (Step 6): document scanner.

- Open from Krylo Manager (⋮ menu on an image → “Open with Krylo
  Manager plugin”) or from the launcher.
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
  following the theme, language and background chosen in Krylo Manager,
  including launcher starts, non-immersive window with correct system
  insets (header never overlaps the status bar).

Package: `it.spaziolibero.plugin.documentscanner` · Version 1.0.1
Source: `app/src/main/java/it/spaziolibero/plugin/documentscanner/MainActivity.kt`
APK: `Krylo-Document-Scanner-1.0.1.apk`
SHA-256: `e8b3816f096920b0df86fffa547a62001f4fb89ebab976ba62b7925a78bdd37c`

Support: app.krylo@gmail.com
