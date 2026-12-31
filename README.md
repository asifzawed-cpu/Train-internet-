# Speed Monitor (Android)

A small Android app that:
- Shows your current network (Wi-Fi or mobile data, and 5G/4G when the phone allows it)
- Runs a download/upload speed test on demand, or every 60 seconds
- Shows a warning when download speed drops below 5 Mbps

**Note:** Android does not let apps switch networks or change 5G/4G in the background. This app monitors and warns only. To keep 5G as your preferred network, set it in phone settings (Network mode: 5G/LTE/3G/2G (auto)).

## Build the APK with GitHub

1. Create a new repository on GitHub and upload all files and folders from this project (including the `.github` folder).
2. Open the **Actions** tab. The "Build APK" workflow starts automatically on upload.
3. When it finishes (about 3 to 5 minutes), open the run and download **SpeedMonitor-debug-apk** from the Artifacts section.
4. Unzip it and copy `app-debug.apk` to your phone.
5. Open the file on the phone. Allow installs from that source if asked.

## Notes

- The speed test uses Cloudflare's public speed test servers (speed.cloudflare.com).
- Phone permission (READ_PHONE_STATE) is needed only to show 5G/4G. The app works without it.
- This is a debug build for personal use. It is not signed for the Play Store.
