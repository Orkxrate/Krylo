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
- **Stable**: tested releases. The current stable is **2.0.9**; it has no internet permission and no in-app update checker, and official plugin downloads open in your browser.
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

## Building from a clean checkout
The release build does not need Gradle or network access. You need
JDK 17+, the Kotlin compiler and the Android SDK (platform
android-34 plus build-tools with `aapt2`, `apksigner`, `zipalign`
and `d8`), either on `PATH`, in `./toolchain/`, in `../toolchain/`,
or pointed to by the environment overrides documented at the top of
`build.sh` (`KRYLO_TOOLCHAIN`, `JAVA_BIN`, `KOTLINC_BIN`,
`AAPT2_BIN`, `APKSIGNER_BIN`, `ZIPALIGN_BIN`, `D8_BIN`,
`ANDROID_JAR`).

- Version: `version.properties` is the single source of truth
  (stable and beta versionCode/versionName); `app/build.gradle`
  reads the same file. A release build that disagrees with the
  declared stable version is refused.
- Stable: `./build-release.sh` builds the declared stable version
  (no internet permission, verified in the final APK) and signs it
  with a keystore kept outside the repository
  (`KRYLO_KEYSTORE` / `KRYLO_KEYSTORE_PASSWORD_FILE`, default
  `../release-key/`). Output goes to `build/outputs/` unless
  `KRYLO_OUT_DIR` is set.
- Beta/canary: `./build.sh` builds the declared beta version with
  the internet permission injected only into the staging manifest
  for GitHub update checks, signed with a separate key outside the
  repository. Beta and stable use different signing keys.
- Bundled jars in `libs/` are verified against `libs/SHA256SUMS`
  before compiling.
- Logic tests (JVM, no device): `./tests/run-tests.sh`.

## Third-party
Krylo Manager bundles these third-party libraries; full license
texts are in `libs/` and inside the app under
Settings > About > Third-party licenses.

- Shizuku API 13.1.5 (api/aidl/provider/shared) for the optional
  Shizuku/Sui privileged access: MIT License,
  Copyright (c) 2021 RikkaW (see `libs/LICENSE-Shizuku-MIT.txt`).
- XZ for Java 1.9 (`org.tukaani:xz`) for XZ entries inside
  archives: public domain (see
  `libs/LICENSE-XZ-public-domain.txt`).
- PDFBox Android 2.0.27.0 for PDF viewing and annotations:
  Apache License 2.0 (see `libs/LICENSE-Apache-2.0.txt`).
- ZXing core 3.5.3 for QR/barcode decoding: Apache License 2.0
  (see `libs/LICENSE-Apache-2.0.txt`).
