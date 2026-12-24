# Krylo Audio Extractor

Official Krylo Manager plugin (Step 4): extract audio from video.

- Open from Krylo Manager (⋮ menu on a video → “Open with Krylo
  Manager plugin”). No launcher icon: open it from Krylo Manager (Plugins in the bottom bar when installed, catalog or file menu) or with Open with/Share.
- **Original (no re-encode)**: the audio track is remuxed as-is,
  identical quality, for AAC (.m4a), AMR (.3gp), Opus/Vorbis/FLAC
  (.ogg). 
- **AAC .m4a**: decode + re-encode at 96/128/192 kbps, for codecs
  that cannot be remuxed (MP3, AC3, ...) when the phone can decode
  them. If it cannot, the plugin says so honestly.
- Multiple audio tracks are listed with language/channels/sample
  rate and can be selected. Progress and cancel during extraction.
- The result is verified (readable audio track, non-empty) before
  saving to Download; an empty result is never saved as "extracted".
  The original video is never touched.
- No permissions, no internet.

- Coherent Krylo Manager Monet UI (header, rounded cards, pills), following the theme, language, background and animation setting chosen in Krylo Manager, including already-open plugin screens, non-immersive window with correct system insets (header never overlaps the status bar).

Package: `it.spaziolibero.plugin.audioextractor` · Version 1.0.7
Source: `app/src/main/java/it/spaziolibero/plugin/audioextractor/MainActivity.kt`
APK: `Krylo-Audio-Extractor-1.0.7.apk`
SHA-256: to be recomputed after building this version (not built yet; do not publish the previous hash for the new APK)

Support: app.krylo@gmail.com
