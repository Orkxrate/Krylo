# Krylo Folder Backup

Official Krylo Manager plugin (Step 5): recursive folder backup and
safe restore.

- Open from Krylo Manager (⋮ menu on a file or ZIP → “Open with Krylo
  Manager plugin”, then confirm the folder in the system picker) or
  from the launcher.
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
  following the theme chosen in Krylo Manager (system/light/dark
  and background, remembered for launcher starts), non-immersive
  window with correct system insets (header never overlaps the
  status bar).

Package: `it.spaziolibero.plugin.folderbackup` · Version 1.0.1
Source: `app/src/main/java/it/spaziolibero/plugin/folderbackup/MainActivity.kt`
APK: `Krylo-Folder-Backup-1.0.1.apk`
SHA-256: `d4943ad4f6cd06ad0f6ffbc6942b9ab9f088507a01ead48f963e2bbbfbde9744`

Support: app.krylo@gmail.com
