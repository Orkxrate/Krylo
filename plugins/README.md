# Krylo Manager plugins

Official optional plugins for Krylo Manager. Each plugin is a separate
APK: install only what you need, uninstall it whenever you want.
Krylo Manager itself stays small and honest.

All plugins use the same Monet UI as Krylo Manager: Krylo Manager header, rounded cards and narrow pills, in a non-immersive window with correct system insets (the header never overlaps the status bar). They follow the theme chosen in Krylo Manager (system/light/dark and background color): Krylo passes it when opening a plugin and the plugin remembers it for launcher starts. The in-app catalog compares the installed version with the official one and offers the update instead of just opening an old plugin.

Download: [plugins-v1.0.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.0.0)
Machine-readable catalog: [`catalog.json`](catalog.json)

## Available

### Krylo Image Converter 1.0.4
Convert, resize (100/75/50/25%) and compress images to JPEG, PNG or
WebP, with adjustable quality. Open it from Krylo Manager (⋮ menu on an
image → “Open with Krylo Manager plugin”) or from the launcher.
No permissions, no internet. The original is never touched; the result
is saved to Download.

- Package: `it.spaziolibero.plugin.imageconverter`
- APK: `Krylo-Image-Converter-1.0.4.apk`
- SHA-256: `cb38e43fbe00ebe42defd2ba8def1e5720ddd99a06eeaf4248d9bf2366e9f8aa`

### Krylo Text Editor 1.0.3
Advanced text and code editor: line numbers, find/replace, stats,
word wrap, undo/redo and light syntax highlighting. Open it from
Krylo Manager (⋮ menu on a text/code file → “Open with Krylo Manager
plugin”) or from the launcher. No permissions, no internet. “Save
copy” goes to Download; the original is never overwritten silently.

- Package: `it.spaziolibero.plugin.texteditor`
- APK: `Krylo-Text-Editor-1.0.3.apk`
- SHA-256: `d0d7cfa6dc0348f737ca113f2e65e616290d2d2459591eeaafdf09388a60f5b1`

### Krylo Batch Rename 1.0.3
Batch rename files in a folder: find/replace, prefix/suffix and
numbering, with mandatory preview. Colliding or unchanged names are
skipped, never overwritten. Open it from Krylo Manager (⋮ menu on a
file → “Open with Krylo Manager plugin”, then confirm the folder in
the system picker) or from the launcher. No permissions, no internet.

- Package: `it.spaziolibero.plugin.batchrename`
- APK: `Krylo-Batch-Rename-1.0.3.apk`
- SHA-256: `170462a7f8e21c5517fe78ae7e158ac3e546462e30caf667c0de6d500af3ad8c`

### Krylo Audio Extractor 1.0.3
Extract the audio track from a video: original track without
re-encoding (AAC, AMR, Opus, Vorbis, FLAC) for identical quality, or
AAC .m4a transcoding (96/128/192 kbps) for codecs that cannot be
remuxed such as MP3 or AC3, when the phone can decode them. Multiple
audio tracks are listed and selectable. Open it from Krylo Manager
(⋮ menu on a video → “Open with Krylo Manager plugin”) or from the
launcher. No permissions, no internet. The result is verified
(readable audio track, non-empty) before saving to Download; the
original is never touched.

- Package: `it.spaziolibero.plugin.audioextractor`
- APK: `Krylo-Audio-Extractor-1.0.3.apk`
- SHA-256: `1cb99173ece6b814bf3cd7d21c1c1d51e4e1221a9939fe6590a1a4294af568a8`


### Krylo Folder Backup 1.0.1
Recursive folder backup to a verified ZIP in Download (compression
fast / balanced / maximum, progress and cancel; entries and CRC
verified before saving) and safe restore into a chosen folder:
existing files are skipped, never overwritten, unsafe paths are
rejected. Open it from Krylo Manager (⋮ menu on a file or ZIP → “Open
with Krylo Manager plugin”, then confirm the folder in the system
picker) or from the launcher. No permissions, no internet; the
original folder is never touched.

- Package: `it.spaziolibero.plugin.folderbackup`
- APK: `Krylo-Folder-Backup-1.0.1.apk`
- SHA-256: `d4943ad4f6cd06ad0f6ffbc6942b9ab9f088507a01ead48f963e2bbbfbde9744`

## Planned (one at a time, after real-device testing)
Document scanner.

## Plugin contract
A Krylo Manager plugin declares an exported activity with:

- action `it.spaziolibero.app.action.PLUGIN`
- category `android.intent.category.DEFAULT`
- optional meta-data `krylo_plugin_description`

Krylo Manager passes `krylo_version`, `krylo_current_dir`,
`krylo_theme_mode` (`sistema`/`chiaro`/`scuro`), `krylo_theme_dark`,
`krylo_bg_color` and, when a file is chosen, `krylo_file_path` plus
a read-granted `content://` URI.

Support: app.krylo@gmail.com
