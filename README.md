# Krylo Manager

Honest file manager and cleaner for Android. No ads, no tracking. In the public beta, internet permission is used for GitHub update checks and official plugin downloads you explicitly tap (can be turned off in Settings); canary builds are internal and never published.

## Features
- Categories with real counts, fast search, multi-select
- ZIP compress (with name/destination), extract, and hierarchical archive browser with folder-by-folder back navigation
- APK / APKS / XAPK installer with system chooser
- Precise cleanup: certain duplicates by content, big files, old screenshots, forgotten downloads
- Restorable trash with copy-verify-delete
- Material You (Monet) colors, light/dark/system theme
- 6 languages: English, Italian, Spanish, French, German, Portuguese
- Internal viewers for images, audio and PDF, plus a built-in text editor (files over 512 KB, binary or non-UTF-8 files open read-only with a warning)
- PDF annotations (highlight, underline, ink, free text, sticky notes) saved as native PDF annotations on a copy, preserving selectable text, links and forms
- Root support for Android/data and Android/obb (optional)

## Plugins
Optional official plugins are separate APKs, downloadable from the
[plugins-v1.2.0 release](https://github.com/Orkxrate/Krylo/releases/tag/plugins-v1.2.0)
and listed in [`plugins/`](plugins/README.md) with a machine-readable
[`plugins/catalog.json`](plugins/catalog.json). Plugins: Krylo Image Converter, Krylo Text Editor, Krylo Batch Rename, Krylo Audio Extractor, Krylo Folder Backup and Krylo Document Scanner (all no permissions, no internet), with the same Monet UI, header, cards and pills as Krylo Manager, following the theme, language, background and animation setting chosen in Krylo, in a non-immersive window with correct system insets. The in-app catalog compares installed plugin versions and offers updates.

## Channels
- **Stable**: tested releases. The current stable is **2.0.7**; it has no internet permission and no in-app update checker, and official plugin downloads open in your browser.
- **Beta**: public pre-releases on GitHub with automatic update checks. The current beta is **1.9.18**.
- **Canary**: internal test builds, never published

## Support
Bug reports and support: app.krylo@gmail.com

Your files stay on your device.

## License
Krylo Manager is free software, licensed under the
[GNU General Public License v3.0](LICENSE) (GPL-3.0). You may use, study,
share and modify it; if you distribute a modified version, it must remain
open source under the same license.

## Third-party
PDF editing uses PDFBox Android 2.0.27.0 (Apache License 2.0, see `libs/LICENSE-Apache-2.0.txt`). QR decoding uses ZXing core (Apache License 2.0).
