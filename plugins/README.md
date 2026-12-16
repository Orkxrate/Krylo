# Krylo Manager plugins

Official optional plugins for Krylo Manager. Each plugin is a separate
APK: install only what you need, uninstall it whenever you want.
Krylo Manager itself stays small and honest.

All plugins use the same Monet UI as Krylo Manager: light/dark system colors, Krylo Manager header, rounded cards and narrow pills.

Download: [plugins-v1.0.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.0.0)
Machine-readable catalog: [`catalog.json`](catalog.json)

## Available

### Krylo Image Converter 1.0.2
Convert, resize (100/75/50/25%) and compress images to JPEG, PNG or
WebP, with adjustable quality. Open it from Krylo Manager (⋮ menu on an
image → “Open with Krylo Manager plugin”) or from the launcher.
No permissions, no internet. The original is never touched; the result
is saved to Download.

- Package: `it.spaziolibero.plugin.imageconverter`
- APK: `Krylo-Image-Converter-1.0.2.apk`
- SHA-256: `8ed8839af9e08fa80fedd60d5bf97488a1c3e3ad0d78829dc54aa89e6ab0b253`

### Krylo Text Editor 1.0.1
Advanced text and code editor: line numbers, find/replace, stats,
word wrap, undo/redo and light syntax highlighting. Open it from
Krylo Manager (⋮ menu on a text/code file → “Open with Krylo Manager
plugin”) or from the launcher. No permissions, no internet. “Save
copy” goes to Download; the original is never overwritten silently.

- Package: `it.spaziolibero.plugin.texteditor`
- APK: `Krylo-Text-Editor-1.0.1.apk`
- SHA-256: `2cddda914be832e9b37ea04bd6c82810894887dbfe8606badbb9ac23f327c163`

### Krylo Batch Rename 1.0.1
Batch rename files in a folder: find/replace, prefix/suffix and
numbering, with mandatory preview. Colliding or unchanged names are
skipped, never overwritten. Open it from Krylo Manager (⋮ menu on a
file → “Open with Krylo Manager plugin”, then confirm the folder in
the system picker) or from the launcher. No permissions, no internet.

- Package: `it.spaziolibero.plugin.batchrename`
- APK: `Krylo-Batch-Rename-1.0.1.apk`
- SHA-256: `b9f7b4c18e10f80a3e429ca076c4d30747d01e5554e374aa89759b4da140e0b0`

### Krylo Audio Extractor 1.0.1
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
- APK: `Krylo-Audio-Extractor-1.0.1.apk`
- SHA-256: `d1a3978e4d31656012127e64e9e09f751428ee2cc67d1d05177ceef0a170cfe7`

## Planned (one at a time, after real-device testing)
Folder backup, document scanner.

## Plugin contract
A Krylo Manager plugin declares an exported activity with:

- action `it.spaziolibero.app.action.PLUGIN`
- category `android.intent.category.DEFAULT`
- optional meta-data `krylo_plugin_description`

Krylo Manager passes `krylo_version`, `krylo_current_dir` and, when a
file is chosen, `krylo_file_path` plus a read-granted `content://` URI.

Support: app.krylo@gmail.com
