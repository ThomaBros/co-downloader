# CO-Downloader

Android app: browse YouTube, Twitch, Dailymotion and more, and save videos as MP3 or video. Downloads continue by themselves after lost Wi-Fi or a phone restart.

Download the app: https://thomabros.co.uk/coding

Only download videos you made yourself or have permission to keep, and follow the rules of each site.

## Build
Android SDK and JDK 21, then `gradle assembleRelease` in this folder. Release builds are signed with a key that is not in this repository; without it Gradle makes an unsigned APK.

## 32-bit engine for Android 5.1
The files in app/src/main/jniLibs/armeabi-v7a are built with the scripts in engine51 from Python 3.11.6 (Chaquopy target), FFmpeg 5.1 (youtubedl-android ffmpeg 0.15.0) and QuickJS-ng 0.19.0 with NDK r27d, API 21. The 64-bit engine comes from youtubedl-android 0.18.1.

## Licence
GPL-3.0 (see LICENSE). Uses yt-dlp, youtubedl-android, FFmpeg, Python and QuickJS.
