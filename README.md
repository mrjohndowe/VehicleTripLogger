# Vehicle Trip Logger

Android starter app for passenger-vehicle trip logging and interactive inspection.

Includes trip logging, odometer tracking, passenger vehicle inspection, pass/fail/N/A controls, notes, camera/gallery photo attachments, and local persistence.

See `GITHUB_BUILD.md` for GitHub Actions APK build instructions.

## Android appearance and Motorlog2

Open the gear icon in the Android app to choose **System**, **Light**, or **Dark**.

1. In Motorlog2, add the target vehicle and generate an API token under **Settings**.
2. In the Android app, open the gear icon, enter the site address and API key, and tap **Sync drivers and vehicles**. After a successful connection, the app saves the address and encrypts the key on the device. Use **Forget saved API key** to remove it.
3. Select the vehicles, then tap **Upload pending logs**. The app sends pending logs by date and then odometer. If a log has no matching vehicle, you can assign the unassigned group to a selected vehicle or leave it pending. A failed upload stops the batch and previously confirmed logs stay marked as sent. Trips appear under **Trips** and fill-ups under **Expenses** as fuel purchases. Inspections appear as drafts under **Inspections**, with results, notes, and photos attached to their matching questions. Review the Motorlog checklist before submitting the draft. After the website confirms the upload, the app marks the record with a green border and **Sent to Motorlog**. Editing the local record clears that mark. Uploading the edited record sends a new copy.

The default address is `http://127.0.0.1/motorlog2/`. For a USB-connected Android phone with USB debugging enabled, run this on the PC running XAMPP, using the XAMPP HTTP port if it differs from 80.

```powershell
$adb = 'C:\Users\MrJohnDowe\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb devices -l
& $adb reverse tcp:80 tcp:80


```

For an Android Studio emulator on that PC, use `http://10.0.2.2/motorlog2/`. For wireless access, use an HTTPS Motorlog URL reachable by the phone with a trusted certificate.

Sending the same record and vehicle again retries the previous submission. Editing an inspection on Android and sending it again creates a new draft snapshot. Sending an inspection with photos can stop after the draft is created if a photo fails to upload. Retry the same record to resume.

### Install the shared inspection questions on Motorlog2

From this repository, run the installer against the Motorlog2 site folder. It reads the 76 questions from the Android source and backs up the four website files it updates to a sibling folder. Existing inspections retain their original questions. New website inspections and Android uploads use the mobile questions.

```powershell
python tools/install_motorlog_checklist.py B:\htdocs\motorlog2

```
