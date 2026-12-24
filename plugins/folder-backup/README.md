# Krylo Folder Backup

Official Krylo Manager plugin (Step 5): recursive folder backup and
safe restore.

- Open from Krylo Manager (⋮ menu on a file or ZIP → “Open with Krylo
  Manager plugin”, then confirm the folder in the system picker).
  No launcher icon: open it from Krylo Manager (Plugins in the
  bottom bar when installed, catalog or file menu) or with
  Open with/Share.
- Backup: choose a folder with the system picker (SAF); files and
  subfolders are scanned recursively with count and total size shown.
  Compression fast / balanced / maximum, progress bar and cancel.
  The ZIP is verified (entries and CRC) before saving to Download as
  `Krylo-backup-<folder>-<date-time>.zip`. The original is never touched.
- Restore: choose a ZIP backup and a destination folder. Existing
  files are skipped, never overwritten; unsafe paths (`..`, absolute
  paths) are rejected. Summary shows restored / skipped / errors.
- No permissions, no internet: folder access is only the grant you
  give in the system picker.

- Coherent Krylo Manager Monet UI (header, rounded cards, pills),
  following the theme, language, background and animation setting chosen in Krylo Manager,
  including already-open plugin screens, non-immersive
  window with correct system insets (header never overlaps the
  status bar).

Package: `it.spaziolibero.plugin.folderbackup` · Version 1.0.6
Source: `app/src/main/java/it/spaziolibero/plugin/folderbackup/MainActivity.kt`
APK: `Krylo-Folder-Backup-1.0.6.apk`
SHA-256: to be recomputed after building this version (not built yet; do not publish the previous hash for the new APK)

Support: app.krylo@gmail.com
