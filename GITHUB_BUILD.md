# Vehicle Trip Logger APK releases

## Motorlog2 website releases

The website has its own version in `motorlog2/VERSION`. When releasing a website update, bump that file and the fallback version in `motorlog2/desktop/motorlog.py` together. A version bump pushed to the release branch runs **Release Motorlog2 website**, which publishes a `motorlog-vX.Y.Z` release with a `Motorlog2-XAMPP-vX.Y.Z.zip` download. The workflow also supports manual runs from the release branch.

In Motorlog2, set the GitHub repository under **Settings → Release updates**. For a private repository, set `MOTORLOG_GITHUB_TOKEN` in the PHP server environment to a fine-grained GitHub token scoped to the repository with read-only Contents permission. Keep it out of Git and the web root. The browser will need a GitHub session with repository access to download a private release asset.

The ZIP contains the website and the desktop bundle. Back up the installed application and its private data before copying the files from the ZIP's `motorlog/` folder over the existing installation. The release checker only offers a download.

## Android APK releases

Each push to `main` or `master` builds a signed Android release APK and publishes it under [GitHub Releases](https://github.com/mrjohndowe/VehicleTripLogger/releases). The workflow builds the tip of the push, so a push containing multiple commits produces one release.

The version uses `1.1.<code>`, where the Android version code is the workflow run number plus one. This makes the first release code higher than the original debug APK's code of 1. Rerunning the same workflow run reuses its version and release tag. Starting a new run from **Actions → Build VehicleTripLogger mobile apps → Run workflow** on the release branch assigns a new version.

## Configure signing once

Generate a PKCS12 keystore with the expected alias. Run this from a secure directory outside the repository and enter a strong password at the prompt.

```powershell
keytool -genkeypair -keystore vehicletriplogger-release.p12 -storetype PKCS12 -alias vehicletriplogger -keyalg RSA -keysize 3072 -validity 10000
[Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path -LiteralPath 'vehicletriplogger-release.p12').Path)) | Set-Clipboard

```

Under the repository's **Settings → Secrets and variables → Actions**, add these repository secrets.

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | The Base64 keystore copied to the clipboard |
| `ANDROID_KEYSTORE_PASSWORD` | The password entered when generating the keystore |

Keep a secure backup of the keystore and password. Android requires the same signing key to install future updates over the existing release app.

## Download and install

Open the version you want under **Releases** and download `VehicleTripLogger-v1.1.<code>.apk` from **Assets**. Open the APK on your Android phone and allow installs from that source if prompted.

If you previously installed a debug APK signed with a different key, back up any trip or inspection data you need before uninstalling it. Android requires that uninstall before installing the first release APK signed with the new key.

## Motorlog2 roles and live view

Upgrade existing Motorlog2 databases to schema 6 after backing up the private data. Run
`php tools/console.php migrate --backed-up` from the Motorlog2 installation with the
same private-data configuration as Apache. Existing accounts retain administrator access.

Administrators manage accounts under **User accounts**. A User can add trips, work
with inspections, and view trip and live maps. Use a personal API token from the
account's Settings to connect the Android app. User accounts cannot upload fuel.

On Android, sync the workspace, select the Motorlog vehicle in the trip form, and
enable **Share live location with Motorlog users** before starting a recording.
The phone sends its latest GPS sample while recording. The website's **Live view**
and the Android live view in **Settings** show the location and speed. A sample
expires from the live view after 45 seconds.

The live map can orient to true north, estimated magnetic north, the vehicle's
course, or a manually entered angle. The updated Android client sends GPS
course and a magnetic declination estimate. Older clients can still share
location and speed, and the website estimates course from successive samples
when enough movement is recorded.

Under **User accounts**, admins can assign one or more vehicles to each User.
Users see their assigned fleet on the website and after syncing the Android app.
An account with one assigned vehicle uses it for website GPS by default.

## iPhone and iPad builds

The **Build VehicleTripLogger mobile apps** workflow builds the iOS 17+ SwiftUI
app on macOS and uploads **VehicleTripLogger-iOS-Simulator** under Actions
artifacts. On a Mac, run `brew install xcodegen`, then `xcodegen generate` from
the `ios` folder and open `ios/VehicleTripLogger.xcodeproj`. The simulator ZIP
is for Xcode Simulator. It cannot be installed on a physical iPhone.

For TestFlight, register the bundle ID `com.mrjohndowe.VehicleTripLogger` on
your Apple Developer team, create the app record in App Store Connect, and
configure `IOS_TEAM_ID`, `IOS_APP_STORE_KEY_ID`, `IOS_APP_STORE_ISSUER_ID`,
and `IOS_APP_STORE_KEY_BASE64` as GitHub Actions secrets. The last secret
contains the base64 encoding of the App Store Connect API key file. Use a team
key with access to the app and signing operations. Then manually run the
workflow with **upload_ios** enabled and distribute the processed build in
TestFlight. App Store publication is managed in App Store Connect.

## Installing and updating the mobile apps

Open **Install mobile app** from the Motorlog2 sign-in page or sidebar.
Android downloads use the GitHub release page and Android's APK installer.
The Android app checks for updates when it starts with a saved Motorlog
connection. It also has a manual check in Settings. For the private repository,
Motorlog needs its read-only GitHub token to find the latest APK automatically.

Set `MOTORLOG_IOS_TESTFLIGHT_URL` on the PHP server to a published public
TestFlight invitation, or `MOTORLOG_IOS_APP_STORE_ID` to the numeric ID of a
published App Store listing. The listing takes priority when both are set.
The iOS app checks the App Store version after connecting. TestFlight and the
App Store handle device installation and automatic updates according to the
device's settings.

The iOS app uses a personal Motorlog API token and an HTTPS workspace.
It records GPS in the foreground and saves its current trip draft locally
until upload. Existing trips and vehicle assignments come from Motorlog.
Inspection forms open in the Motorlog website.
