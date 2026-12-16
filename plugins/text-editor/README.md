# Krylo Text Editor

Official Krylo Manager plugin (Step 2): advanced text and code editor.

- Open from Krylo Manager (⋮ menu on a text/code file → “Open with
  Krylo Manager plugin”), from the launcher with the system picker,
  or via “Open with” for text/JSON/XML files.
- Line numbers, monospace font, font size, word wrap toggle.
- Find next, replace, replace all, match-case option.
- Line/word/character stats, undo/redo, unsaved-changes warning.
- Light syntax highlighting for small code files.
- No permissions, no internet. “Save copy” goes to Download.
  Saving over the original asks for confirmation and only works when
  the file/URI is really writable; from Krylo Manager the grant is
  read-only, so use “Save copy” there.
- Binary files and files over 5 MB are refused honestly, not opened halfway.

- Coherent Krylo Manager Monet UI (header, rounded cards, pills), following the theme chosen in Krylo Manager (system/light/dark and background, remembered for launcher starts), non-immersive window with correct system insets (header never overlaps the status bar).

Package: `it.spaziolibero.plugin.texteditor` · Version 1.0.3
Source: `app/src/main/java/it/spaziolibero/plugin/texteditor/MainActivity.kt`
APK: `Krylo-Text-Editor-1.0.3.apk`
SHA-256: `d0d7cfa6dc0348f737ca113f2e65e616290d2d2459591eeaafdf09388a60f5b1`

Support: app.krylo@gmail.com
