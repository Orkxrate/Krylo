# Krylo Manager plugins

Official optional plugins for Krylo Manager. Each plugin is a separate
APK: install only what you need, uninstall it whenever you want.
Krylo Manager itself stays small and honest.

Download: [plugins-v1.0.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.0.0)
Machine-readable catalog: [`catalog.json`](catalog.json)

## Available

### Krylo Image Converter 1.0.1
Convert, resize (100/75/50/25%) and compress images to JPEG, PNG or
WebP, with adjustable quality. Open it from Krylo Manager (⋮ menu on an
image → “Open with Krylo Manager plugin”) or from the launcher.
No permissions, no internet. The original is never touched; the result
is saved to Download.

- Package: `it.spaziolibero.plugin.imageconverter`
- APK: `Krylo-Image-Converter-1.0.1.apk`
- SHA-256: `25982e1fb8f7f9848e1567ea48a6007b76a08b03ddf8319f4560a1926451d63a`

### Krylo Text Editor 1.0.0
Advanced text and code editor: line numbers, find/replace, stats,
word wrap, undo/redo and light syntax highlighting. Open it from
Krylo Manager (⋮ menu on a text/code file → “Open with Krylo Manager
plugin”) or from the launcher. No permissions, no internet. “Save
copy” goes to Download; the original is never overwritten silently.

- Package: `it.spaziolibero.plugin.texteditor`
- APK: `Krylo-Text-Editor-1.0.0.apk`
- SHA-256: `41cfb3ffb592c4bfc89f2c01932dde07176418ca2fa38dcc297bbd8d736b7a7a`

### Krylo Batch Rename 1.0.0
Batch rename files in a folder: find/replace, prefix/suffix and
numbering, with mandatory preview. Colliding or unchanged names are
skipped, never overwritten. Open it from Krylo Manager (⋮ menu on a
file → “Open with Krylo Manager plugin”, then confirm the folder in
the system picker) or from the launcher. No permissions, no internet.

- Package: `it.spaziolibero.plugin.batchrename`
- APK: `Krylo-Batch-Rename-1.0.0.apk`
- SHA-256: `2dfc5873b5db8ba0697a57dfb9573c8d34ab14f01206899924cbf8e5ecf7073d`

### Krylo Audio Extractor 1.0.0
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
- APK: `Krylo-Audio-Extractor-1.0.0.apk`
- SHA-256: `f738b27e1c048b833be079ec92a65b5a7c7329577426704d5bf9b095b27dfc07`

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
