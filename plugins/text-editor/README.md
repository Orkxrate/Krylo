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

Package: `it.spaziolibero.plugin.texteditor` · Version 1.0.0
Source: `app/src/main/java/it/spaziolibero/plugin/texteditor/MainActivity.kt`
APK: `Krylo-Text-Editor-1.0.0.apk`
SHA-256: `41cfb3ffb592c4bfc89f2c01932dde07176418ca2fa38dcc297bbd8d736b7a7a`

Support: app.krylo@gmail.com
