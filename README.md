# Real Music Player
Native Android offline music player (Kotlin / Compose / Media3). Import the repository into Android Studio or upload its contents to GitHub. Actions → Android build → Run workflow. Download the debug APK and unsigned release AAB from Artifacts. Release signing is required before Play submission. Gradle 8.9 / JDK 17 / SDK 35. No Gradle wrapper is included; CI installs Gradle.

Features: local MediaStore library, album/artist/folder grouping, search, favorites, custom playlists, playback queue, background media session, sleep timer while app UI is active, four player styles, four waveform modes, light/dark and Arabic/English labels. Live waveform uses Android Visualizer with optional audio permission; device support varies. No microphone recording or upload is implemented. No network permission.

Limitations: initial source version, not compiled or device-tested in the authoring environment. Player covers use generated UI shapes rather than embedded album artwork. Equalizer, backup/export, persistent playback restoration and full RTL localization are not implemented. The timer is UI-scoped. The package name is provisional. The AAB is unsigned.
