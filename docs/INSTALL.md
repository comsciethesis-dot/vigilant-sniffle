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

The app requests no permissions at install time and has no internet access. It reads media only through the system file picker, and keeps read access to the files you pick. It never modifies, moves or deletes those files.

## Logs

**Settings → Diagnostics → Export log file** saves the local log as a text file you choose. Nothing is ever uploaded.

## Using the editor

See [EDITOR.md](EDITOR.md) for the timeline, gestures, buttons and what each message means.
