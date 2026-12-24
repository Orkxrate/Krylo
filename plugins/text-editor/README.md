# Krylo Text Editor

Official Krylo Manager plugin (Step 2): advanced text and code editor.

- Open from Krylo Manager (⋮ menu on a text/code file → “Open with
  Krylo Manager plugin”), or via “Open with” for text/JSON/XML files.
- Line numbers, monospace font, font size, word wrap toggle.
- Find next, replace, replace all, match-case option.
- Line/word/character stats, undo/redo, unsaved-changes warning.
- Light syntax highlighting for small code files.
- No permissions, no internet. “Save copy” goes to Download.
  Saving over the original asks for confirmation and only works when
  the file/URI is really writable; from Krylo Manager the grant is
  read-only, so use “Save copy” there.
- Binary files and files over 5 MB are refused honestly, not opened halfway.

- Coherent Krylo Manager Monet UI (header, rounded cards, pills), following the theme, language, background and animation setting chosen in Krylo Manager, including already-open plugin screens, non-immersive window with correct system insets (header never overlaps the status bar).

Package: `it.spaziolibero.plugin.texteditor` · Version 1.0.7
Source: `app/src/main/java/it/spaziolibero/plugin/texteditor/MainActivity.kt`
APK: `Krylo-Text-Editor-1.0.7.apk`
SHA-256: to be recomputed after building this version (not built yet; do not publish the previous hash for the new APK)

Support: app.krylo@gmail.com
