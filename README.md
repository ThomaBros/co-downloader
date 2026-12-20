# CO-Downloader

Android app: browse YouTube, Twitch, Dailymotion and more, and save videos as MP3 or video. Downloads continue by themselves after lost Wi-Fi or a phone restart.

Download the app: https://thomabros.co.uk/coding

Only download videos you made yourself or have permission to keep, and follow the rules of each site.

## Build
Android SDK and JDK 21, then `gradle assembleRelease` in this folder. Release builds are signed with a key that is not in this repository; without it Gradle makes an unsigned APK.

## Licence
GPL-3.0 (see LICENSE). Uses yt-dlp, youtubedl-android, FFmpeg, Python and QuickJS.
