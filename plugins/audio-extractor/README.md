# Krylo Audio Extractor

Official Krylo Manager plugin (Step 4): extract audio from video.

- Open from Krylo Manager (⋮ menu on a video → “Open with Krylo
  Manager plugin”) or from the launcher.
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

- Coherent Krylo Manager Monet UI (header, rounded cards, pills), following the theme chosen in Krylo Manager (system/light/dark and background, remembered for launcher starts), non-immersive window with correct system insets (header never overlaps the status bar).

Package: `it.spaziolibero.plugin.audioextractor` · Version 1.0.3
Source: `app/src/main/java/it/spaziolibero/plugin/audioextractor/MainActivity.kt`
APK: `Krylo-Audio-Extractor-1.0.3.apk`
SHA-256: `1cb99173ece6b814bf3cd7d21c1c1d51e4e1221a9939fe6590a1a4294af568a8`

Support: app.krylo@gmail.com
