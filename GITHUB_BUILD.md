# Vehicle Trip Logger: GitHub APK Build

Repository: https://github.com/mrjohndowe/VehicleTripLogger

## Upload
1. Open the repository on GitHub.
2. Choose **Add file → Upload files**.
3. Upload the **contents of this folder**, not this ZIP itself.
4. Commit to `main`.

The repository root must contain `app/`, `.github/`, `build.gradle.kts`, `settings.gradle.kts`, and `gradle.properties`.

## Build
GitHub Actions will automatically run **Build Android APK** after the commit.

You can also use **Actions → Build Android APK → Run workflow**.

## Download
Open the completed workflow run. Under **Artifacts**, download `VehicleTripLogger-debug-apk`.

Extract it to get `app-debug.apk`.

## Install
Copy `app-debug.apk` to your Android phone, open it, allow installation from that source if Android asks, and install.

This is a debug APK for personal/testing use. A production release should use a release signing key and a release workflow.
