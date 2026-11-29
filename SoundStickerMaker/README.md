# Sound Sticker Maker

Android app (Kotlin) that turns videos/images into WhatsApp sticker packs.

* Animated pack: pick a video, it is converted on-device to a 512x512 animated WebP (max 6 s, <500 KB).
* Static pack: pick an image, converted to 512x512 WebP (<100 KB).
* Each sticker can have a sound attached (plays inside this app when you tap it).
* "Add pack to WhatsApp" uses WhatsApp's official ENABLE_STICKER_PACK intent + ContentProvider.

## Get the APK (no Android Studio needed)
1. Create a new GitHub repository and upload everything in this folder
   (keep the `.github/workflows/build.yml` file; it is a hidden folder).
2. Open the repo's **Actions** tab -> **Build APK** -> wait for the green tick
   (starts automatically on push, or press "Run workflow").
3. Open the finished run -> **Artifacts** -> download `SoundStickerMaker-debug-apk`, unzip,
   copy `app-debug.apk` to your phone and install it (allow "install unknown apps").
