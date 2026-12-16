# Krylo Manager plugins

Official optional plugins for Krylo Manager. Each plugin is a separate
APK: install only what you need, uninstall it whenever you want.
Krylo Manager itself stays small and honest.

All plugins use the same Monet UI as Krylo Manager: Krylo Manager header, rounded cards and narrow pills, in a non-immersive window with correct system insets (the header never overlaps the status bar). They follow the theme, language and background chosen in Krylo Manager (system/light/dark, Italian/English/Spanish/French/German/Portuguese and background color), including launcher starts and already-open plugin screens. The in-app catalog compares the installed version with the official one and offers the update instead of just opening an old plugin.

Download: [plugins-v1.0.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.0.0)
Machine-readable catalog: [`catalog.json`](catalog.json)

## Available

### Krylo Image Converter 1.0.5
Convert, resize (100/75/50/25%) and compress images to JPEG, PNG or
WebP, with adjustable quality. Open it from Krylo Manager (⋮ menu on an
image → “Open with Krylo Manager plugin”) or from the launcher.
No permissions, no internet. The original is never touched; the result
is saved to Download.

- Package: `it.spaziolibero.plugin.imageconverter`
- APK: `Krylo-Image-Converter-1.0.5.apk`
- SHA-256: `91c00c6f717a1c5d0a7db7e9ecaadaac61b4bc3358c28909a2899f69b08f2f55`

### Krylo Text Editor 1.0.4
Advanced text and code editor: line numbers, find/replace, stats,
word wrap, undo/redo and light syntax highlighting. Open it from
Krylo Manager (⋮ menu on a text/code file → “Open with Krylo Manager
plugin”) or from the launcher. No permissions, no internet. “Save
copy” goes to Download; the original is never overwritten silently.

- Package: `it.spaziolibero.plugin.texteditor`
- APK: `Krylo-Text-Editor-1.0.4.apk`
- SHA-256: `6134cdb8b24aa439d1a6cc89cfca6ef5b15a411a1729549f851d52de726f3a93`

### Krylo Batch Rename 1.0.4
Batch rename files in a folder: find/replace, prefix/suffix and
numbering, with mandatory preview. Colliding or unchanged names are
skipped, never overwritten. Open it from Krylo Manager (⋮ menu on a
file → “Open with Krylo Manager plugin”, then confirm the folder in
the system picker) or from the launcher. No permissions, no internet.

- Package: `it.spaziolibero.plugin.batchrename`
- APK: `Krylo-Batch-Rename-1.0.4.apk`
- SHA-256: `f4ba85d5d7908878250e314eff631e022eaf3072b0ab3dfe676521867fdb0b91`

### Krylo Audio Extractor 1.0.4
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
- APK: `Krylo-Audio-Extractor-1.0.4.apk`
- SHA-256: `e12c25332a4b449cbe9a57c3676ee709df2bd9124d9a47dc1fb8578cb1bbab35`


### Krylo Folder Backup 1.0.3
Recursive folder backup to a verified ZIP in Download (compression
fast / balanced / maximum, progress and cancel; entries and CRC
verified before saving) and safe restore into a chosen folder:
existing files are skipped, never overwritten, unsafe paths are
rejected. Open it from Krylo Manager (⋮ menu on a file or ZIP → “Open
with Krylo Manager plugin”, then confirm the folder in the system
picker) or from the launcher. No permissions, no internet; the
original folder is never touched.

- Package: `it.spaziolibero.plugin.folderbackup`
- APK: `Krylo-Folder-Backup-1.0.3.apk`
- SHA-256: `41a72ef3652f98e99d41d35727b110a973e94deddeb006c23e2750be1ab9f778`


### Krylo Document Scanner 1.0.1
Scan documents with the system camera (full-resolution photo in the
plugin cache, no camera permission) or from picked images. Multiple
pages, rotate, delete page, and Original / Document / Gray /
Black-and-white filters. Save a multi-page PDF or one JPG per page to
Download; originals are never touched. No permissions, no internet.
Honest limit: no OCR and no automatic edge detection/cropping.

- Package: `it.spaziolibero.plugin.documentscanner`
- APK: `Krylo-Document-Scanner-1.0.1.apk`
- SHA-256: `e8b3816f096920b0df86fffa547a62001f4fb89ebab976ba62b7925a78bdd37c`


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
