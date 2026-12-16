# Krylo Manager plugins

Official optional plugins for Krylo Manager. Each plugin is a separate
APK: install only what you need, uninstall it whenever you want.
Krylo Manager itself stays small and honest.

All plugins use the same Monet UI as Krylo Manager: Krylo Manager header, rounded cards and narrow pills, in a non-immersive window with correct system insets (the header never overlaps the status bar). They follow the theme, language and background chosen in Krylo Manager (system/light/dark, Italian/English/Spanish/French/German/Portuguese and background color), including already-open plugin screens and already-open plugin screens. The in-app catalog compares the installed version with the official one and offers the update instead of just opening an old plugin.

Plugins have no launcher icon: open them from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share.

Download: [plugins-v1.0.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.0.0)
Machine-readable catalog: [`catalog.json`](catalog.json)

## Available

### Krylo Image Converter 1.0.6
Convert, resize (100/75/50/25%) and compress images to JPEG, PNG or
WebP, with adjustable quality. Open it from Krylo Manager (⋮ menu on an
image → “Open with Krylo Manager plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share.
No permissions, no internet. The original is never touched; the result
is saved to Download.

- Package: `it.spaziolibero.plugin.imageconverter`
- APK: `Krylo-Image-Converter-1.0.6.apk`
- SHA-256: `f055eee6e46e2cfae681ac3ed7a2d32754b4c956bac7e747a8b1f13a32976706`

### Krylo Text Editor 1.0.5
Advanced text and code editor: line numbers, find/replace, stats,
word wrap, undo/redo and light syntax highlighting. Open it from
Krylo Manager (⋮ menu on a text/code file → “Open with Krylo Manager
plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet. “Save
copy” goes to Download; the original is never overwritten silently.

- Package: `it.spaziolibero.plugin.texteditor`
- APK: `Krylo-Text-Editor-1.0.5.apk`
- SHA-256: `0ac634b61adcf45695fabbe969bd34de5b49ab774fd1bd1479f24d72a5cde031`

### Krylo Batch Rename 1.0.6
Batch rename files in a folder: find/replace, prefix/suffix and
numbering, with mandatory preview. Colliding or unchanged names are
skipped, never overwritten. Open it from Krylo Manager (⋮ menu on a
file → “Open with Krylo Manager plugin”, then confirm the folder in
the system picker). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet.

- Package: `it.spaziolibero.plugin.batchrename`
- APK: `Krylo-Batch-Rename-1.0.6.apk`
- SHA-256: `0342d0fd8b6baa3cff849977bd07b082e80a83997f19872c9192ca989da1e804`

### Krylo Audio Extractor 1.0.5
Extract the audio track from a video: original track without
re-encoding (AAC, AMR, Opus, Vorbis, FLAC) for identical quality, or
AAC .m4a transcoding (96/128/192 kbps) for codecs that cannot be
remuxed such as MP3 or AC3, when the phone can decode them. Multiple
audio tracks are listed and selectable. Open it from Krylo Manager
(⋮ menu on a video → “Open with Krylo Manager plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet. The result is verified
(readable audio track, non-empty) before saving to Download; the
original is never touched.

- Package: `it.spaziolibero.plugin.audioextractor`
- APK: `Krylo-Audio-Extractor-1.0.5.apk`
- SHA-256: `d06a0839650f2c373af93ce22b860526394951121aabf42dbaee54c885666bd1`


### Krylo Folder Backup 1.0.4
Recursive folder backup to a verified ZIP in Download (compression
fast / balanced / maximum, progress and cancel; entries and CRC
verified before saving) and safe restore into a chosen folder:
existing files are skipped, never overwritten, unsafe paths are
rejected. Open it from Krylo Manager (⋮ menu on a file or ZIP → “Open
with Krylo Manager plugin”, then confirm the folder in the system
picker). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share. No permissions, no internet; the
original folder is never touched.

- Package: `it.spaziolibero.plugin.folderbackup`
- APK: `Krylo-Folder-Backup-1.0.4.apk`
- SHA-256: `1015c2e62cf4a5029dcca6b362f9234037d84c732055b17be4d37bcb1b9ff91d`


### Krylo Document Scanner 1.0.2
Scan documents with the system camera (full-resolution photo in the
plugin cache, no camera permission) or from picked images. Multiple
pages, rotate, delete page, and Original / Document / Gray /
Black-and-white filters. Save a multi-page PDF or one JPG per page to
Download; originals are never touched. No permissions, no internet.
Honest limit: no OCR and no automatic edge detection/cropping.

- Package: `it.spaziolibero.plugin.documentscanner`
- APK: `Krylo-Document-Scanner-1.0.2.apk`
- SHA-256: `9dc4bca710930caed35874dd9d2267f284e3871d643f1aba811605f8ec926a0b`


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
