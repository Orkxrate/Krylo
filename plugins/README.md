# Krylo Manager plugins

Official optional plugins for Krylo Manager. Each plugin is a separate
APK: install only what you need, uninstall it whenever you want.
Krylo Manager itself stays small and honest.

All plugins use the same Monet UI as Krylo Manager: light/dark system colors, Krylo Manager header, rounded cards and narrow pills, in a non-immersive window with correct system insets (the header never overlaps the status bar).

Download: [plugins-v1.0.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.0.0)
Machine-readable catalog: [`catalog.json`](catalog.json)

## Available

### Krylo Image Converter 1.0.3
Convert, resize (100/75/50/25%) and compress images to JPEG, PNG or
WebP, with adjustable quality. Open it from Krylo Manager (⋮ menu on an
image → “Open with Krylo Manager plugin”) or from the launcher.
No permissions, no internet. The original is never touched; the result
is saved to Download.

- Package: `it.spaziolibero.plugin.imageconverter`
- APK: `Krylo-Image-Converter-1.0.3.apk`
- SHA-256: `edf18653becefc6adca11edc2187e8e1eb9269ecd283eb6bfc9f7c0f72decd43`

### Krylo Text Editor 1.0.2
Advanced text and code editor: line numbers, find/replace, stats,
word wrap, undo/redo and light syntax highlighting. Open it from
Krylo Manager (⋮ menu on a text/code file → “Open with Krylo Manager
plugin”) or from the launcher. No permissions, no internet. “Save
copy” goes to Download; the original is never overwritten silently.

- Package: `it.spaziolibero.plugin.texteditor`
- APK: `Krylo-Text-Editor-1.0.2.apk`
- SHA-256: `e5b2f616df6039723b476086e5264d0a577ccbe86034f16852cdd35bf9c4d15c`

### Krylo Batch Rename 1.0.2
Batch rename files in a folder: find/replace, prefix/suffix and
numbering, with mandatory preview. Colliding or unchanged names are
skipped, never overwritten. Open it from Krylo Manager (⋮ menu on a
file → “Open with Krylo Manager plugin”, then confirm the folder in
the system picker) or from the launcher. No permissions, no internet.

- Package: `it.spaziolibero.plugin.batchrename`
- APK: `Krylo-Batch-Rename-1.0.2.apk`
- SHA-256: `c47d761d95a1035afb0764cad7f920a0225e79ae679ed53ffd39bc852ffc4c8e`

### Krylo Audio Extractor 1.0.2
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
- APK: `Krylo-Audio-Extractor-1.0.2.apk`
- SHA-256: `59a9baed8de17e5bd7792feeafd3b073cd6b7f41e2f4c7b4874944393e9c9135`


### Krylo Folder Backup 1.0.0
Recursive folder backup to a verified ZIP in Download (compression
fast / balanced / maximum, progress and cancel; entries and CRC
verified before saving) and safe restore into a chosen folder:
existing files are skipped, never overwritten, unsafe paths are
rejected. Open it from Krylo Manager (⋮ menu on a file or ZIP → “Open
with Krylo Manager plugin”, then confirm the folder in the system
picker) or from the launcher. No permissions, no internet; the
original folder is never touched.

- Package: `it.spaziolibero.plugin.folderbackup`
- APK: `Krylo-Folder-Backup-1.0.0.apk`
- SHA-256: `2b55b7f47aed4c63ee57d09e1c7291c61c7b6398fb48fa044011e5967e0da06c`

## Planned (one at a time, after real-device testing)
Document scanner.

## Plugin contract
A Krylo Manager plugin declares an exported activity with:

- action `it.spaziolibero.app.action.PLUGIN`
- category `android.intent.category.DEFAULT`
- optional meta-data `krylo_plugin_description`

Krylo Manager passes `krylo_version`, `krylo_current_dir` and, when a
file is chosen, `krylo_file_path` plus a read-granted `content://` URI.

Support: app.krylo@gmail.com
