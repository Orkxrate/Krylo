# Krylo Manager plugins

Official optional plugins for Krylo Manager. Each plugin is a separate
APK: install only what you need, uninstall it whenever you want.
Krylo Manager itself stays small and honest.

All plugins use the same Monet UI as Krylo Manager: Krylo Manager header, rounded cards and narrow pills, in a non-immersive window with correct system insets (the header never overlaps the status bar). They follow the theme, language and background chosen in Krylo Manager (system/light/dark, Italian/English/Spanish/French/German/Portuguese and background color), including already-open plugin screens and already-open plugin screens. The in-app catalog compares the installed version with the official one and offers the update instead of just opening an old plugin.

Plugins have no launcher icon: open them from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share.

Download: [plugins-v1.1.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.1.0)
Machine-readable catalog: [`catalog.json`](catalog.json)

> **Pending rebuild (source-only version bump):** plugin versions in
> source, manifests and `catalog.json` were bumped (image-converter
> 1.0.8/9, text-editor 1.0.7/8, batch-rename 1.0.8/9, audio-extractor
> 1.0.7/8, folder-backup 1.0.6/7, document-scanner 1.0.4/5) but the
> new APKs have **not** been built yet. The `sha256` and `size`
> values in `catalog.json` still refer to the previous APKs
> (including the duplicated size `845750` for text-editor,
> batch-rename and audio-extractor, which cannot be corrected
> without the built APK files) and the download URLs will only
> work once the new APKs are built and uploaded. Recompute
> `sha256`/`size` from the built APKs before publishing the
> catalog; do not invent them.

## Available

### Krylo Image Converter 1.0.8
Convert, resize (100/75/50/25%) and compress images to JPEG, PNG or
WebP, with adjustable quality. Open it from Krylo Manager (⋮ menu on an
image → “Open with Krylo Manager plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share.
No permissions, no internet. The original is never touched; the result
is saved to Download.

- Package: `it.spaziolibero.plugin.imageconverter`
- APK: `Krylo-Image-Converter-1.0.8.apk`
- SHA-256: to be recomputed after building this version (not built yet)

### Krylo Text Editor 1.0.7
Advanced text and code editor: line numbers, find/replace, stats,
word wrap, undo/redo and light syntax highlighting. Open it from
Krylo Manager (⋮ menu on a text/code file → “Open with Krylo Manager
plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet. “Save
copy” goes to Download; the original is never overwritten silently.

- Package: `it.spaziolibero.plugin.texteditor`
- APK: `Krylo-Text-Editor-1.0.7.apk`
- SHA-256: to be recomputed after building this version (not built yet)

### Krylo Batch Rename 1.0.8
Batch rename files in a folder: find/replace, prefix/suffix and
numbering, with mandatory preview. Colliding or unchanged names are
skipped, never overwritten. Open it from Krylo Manager (⋮ menu on a
file → “Open with Krylo Manager plugin”, then confirm the folder in
the system picker). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet.

- Package: `it.spaziolibero.plugin.batchrename`
- APK: `Krylo-Batch-Rename-1.0.8.apk`
- SHA-256: to be recomputed after building this version (not built yet)

### Krylo Audio Extractor 1.0.7
Extract the audio track from a video: original track without
re-encoding (AAC, AMR, Opus, Vorbis, FLAC) for identical quality, or
AAC .m4a transcoding (96/128/192 kbps) for codecs that cannot be
remuxed such as MP3 or AC3, when the phone can decode them. Multiple
audio tracks are listed and selectable. Open it from Krylo Manager
(⋮ menu on a video → “Open with Krylo Manager plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet. The result is verified
(readable audio track, non-empty) before saving to Download; the
original is never touched.

- Package: `it.spaziolibero.plugin.audioextractor`
- APK: `Krylo-Audio-Extractor-1.0.7.apk`
- SHA-256: to be recomputed after building this version (not built yet)


### Krylo Folder Backup 1.0.6
Recursive folder backup to a verified ZIP in Download (compression
fast / balanced / maximum, progress and cancel; entries and CRC
verified before saving) and safe restore into a chosen folder:
existing files are skipped, never overwritten, unsafe paths are
rejected. Open it from Krylo Manager (⋮ menu on a file or ZIP → “Open
with Krylo Manager plugin”, then confirm the folder in the system
picker). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet; the
original folder is never touched.

- Package: `it.spaziolibero.plugin.folderbackup`
- APK: `Krylo-Folder-Backup-1.0.6.apk`
- SHA-256: to be recomputed after building this version (not built yet)


### Krylo Document Scanner 1.0.4
Scan documents with the system camera (full-resolution photo in the
plugin cache, no camera permission) or from picked images. Multiple
pages, rotate, delete page, and Original / Document / Gray /
Black-and-white filters. Save a multi-page PDF or one JPG per page to
Download; originals are never touched. No permissions, no internet.
Honest limit: no OCR and no automatic edge detection/cropping.

- Package: `it.spaziolibero.plugin.documentscanner`
- APK: `Krylo-Document-Scanner-1.0.4.apk`
- SHA-256: to be recomputed after building this version (not built yet)


## Plugin contract
A Krylo Manager plugin declares an exported activity with:

- action `it.spaziolibero.app.action.PLUGIN`
- category `android.intent.category.DEFAULT`
- optional meta-data `krylo_plugin_description`

Krylo Manager passes `krylo_version`, `krylo_current_dir`,
`krylo_theme_mode` (`sistema`/`chiaro`/`scuro`), `krylo_theme_dark`,
`krylo_bg_color`, `krylo_language_mode`, `krylo_language` and, when a file is chosen, `krylo_file_path` plus
a read-granted `content://` URI.

Support: app.krylo@gmail.com
