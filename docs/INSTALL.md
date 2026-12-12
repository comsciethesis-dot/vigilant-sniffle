# Installing VEDIT Studio on the phone

1. On the phone, open the repository's **Releases** page and choose **debug-latest**.
2. Download `vedit-studio-debug.apk`. The notes on that release show which commit it was built from and the test results.
3. Open the downloaded file. If Android asks, allow your browser or file manager to install unknown apps (Settings → Apps → Special app access → Install unknown apps).
4. Install. If Play Protect warns about an unknown developer, choose to install anyway; the app is debug-signed.

## Updating

Install the newer `vedit-studio-debug.apk` over the old one. **Do not uninstall first.** Projects live in the app's private storage, and Android deletes that storage on uninstall. Every build is signed with the same project keystore, so an update installs in place and keeps your projects.

To keep copies that survive an uninstall:
- In **Settings → Backup folder**, tap **Choose folder**, or
- Export a project as a `.vedit` file from its menu on the Projects screen.

## Permissions

The app has no internet access: the merged manifest has no `INTERNET` permission, and a build check fails if one appears. It reads media only through the system photo picker and file picker, keeps read access to the files you pick, and never modifies, moves or deletes them. No storage permission is asked for.

| Permission | When Android asks | What for |
|---|---|---|
| Microphone (`RECORD_AUDIO`) | The first time you tap **Record** for a voiceover | Recording a voiceover. Refusing it only turns off recording. |
| Notifications (`POST_NOTIFICATIONS`) | The first time you tap **Export** | The progress notification with **Cancel** while an export (and, once allowed, an AI job) runs. Refusing it hides the notification; the job still runs and shows its progress in the app. |
| Foreground service (media processing, microphone), wake lock | Never (granted at install) | Keeping an export, proxy, AI job or recording running when the screen is off or you switch apps. |

## Logs

**Settings → Diagnostics → Export log file** saves the local log as a text file you choose. Nothing is ever uploaded.

## Using the editor

See [EDITOR.md](EDITOR.md) for the timeline, gestures, buttons and what each message means.
