# 𝑴𝑶𝑨𝑻𝑨𝑺𝑬𝑬𝑴 — Ultimate Sticker Studio

Arabic-first Android app for creating WhatsApp sticker packs.

- Friend-style creation flow with separate static, animated, and audio-attachment paths.
- Custom pack name and publisher.
- Multiple static or animated packs; static and animated stickers are kept in separate packs.
- Static images are cropped and converted to 512×512 WebP.
- Import pre-encoded Animated WebP for animated packs.
- Attach optional OPUS or M4A audio to each sticker.
- WhatsApp official third-party sticker ContentProvider and add-pack intent.
- GitHub Actions builds a debug APK on every push.

Limits enforced: 3–30 stickers per pack; static image 100KB; animated image 500KB; audio 256KB and 10 seconds. Audio stickers require WhatsApp for Android 2.26.48.10 or newer. M4A files are cleaned of MP4 edit lists before export.

Animated packs currently accept Animated WebP files; video-to-animated-WebP editing is a planned next step.

APK artifact: Actions → latest workflow run → MOATASEEM-debug.