<div align="center">
  <img src="desktop/mark.svg" width="84" alt="">
  <h1>Lilac Notes</h1>
  <p>Markdown notes for Android and macOS · Offline editing · Encrypted sync</p>
  <a href="docs/self-host.md">Host a relay</a> · <a href="docs/privacy.md">Privacy</a> · <a href="NOTICE.md">Credits</a>
</div>

Write on your phone and pick up on your Mac. Use the pinned and checklist views, search inside notes, or keep everything local. The interface shares the petal motif, plum tones and pastel surfaces of [Lilac Files](https://github.com/sawaransh/LilacFiles).

![Lilac Notes with sample notes](docs/notes-light.png)

[Dark mode](docs/notes-dark.png) · [Editor](docs/editor.png) · [Settings](docs/settings.png)

<p align="center">
  <img src="docs/android.png" width="30%" alt="Android notes grid">
  <img src="docs/android-dark.png" width="30%" alt="Android dark mode">
  <img src="docs/android-settings.png" width="30%" alt="Lilac Notes settings">
</p>

## Downloads and updates

[Mac · Apple silicon](https://github.com/sawaransh/LilacNotes/releases/latest/download/LilacNotes-macOS-arm64.zip) · [Android · new installation](https://github.com/sawaransh/LilacNotes/releases/latest/download/LilacNotes.apk) · [Android · original companion upgrade](https://github.com/sawaransh/LilacNotes/releases/latest/download/LilacNotes-Update.apk)

For versions before 1.1.0, install the latest release manually once. Unzip on macOS and place the app in a writable Applications folder. This build is locally signed and has no Apple notarization. On Android use the same package you originally installed. Do not uninstall to upgrade. Back up first.

From 1.1.0, open **Settings → Updates** on Mac or **Settings → About → Check for updates** on Android. Both apps check stable GitHub releases at launch up to once a day. Automatic downloads are optional. Confirm installation in Android’s installer, or choose **Install and restart** on Mac.

### Preparing later versions

Increase the package version, Android version name and Android version code. Use matching stable GitHub tags such as `v1.1.0`. Build both APKs with their original IDs and signing key. Keep the filenames above. Archive the signed Mac app using `ditto -c -k --keepParent "dist/Lilac Notes-darwin-arm64/Lilac Notes.app" dist/LilacNotes-macOS-arm64.zip`. Run `node scripts/sign-update.cjs` and include the resulting ZIP signature alongside the ZIP. Keep the private signing key in `.private/update.pem` backed up outside Git. The desktop updater pins its public key. Upload all assets before publishing the release.

## Get started

1. Build the Android and desktop apps using the instructions below. The local APK uses the Android debug signing key and the Apple silicon build is locally signed. Keep the signing key for future upgrades. [Releases](https://github.com/sawaransh/LilacNotes/releases) lists published builds when available.
2. Back up each device before migrating. To import, use **Settings → Backup** on one device and pair an empty second device. Restoring a backup replaces the receiving library. Importing the same data separately can cause duplicates.
3. For cloud sync, [host a private HTTPS relay](docs/self-host.md). Open **Settings → Device sync → Use your own server** on the desktop and create a library. Existing paired devices can keep using their configured relay.
4. Open **Settings → Desktop sync** on the phone and scan the desktop pairing code. Check the server name and choose **Pair and sync**. Never share this code. Other desktops can join using **Join an existing library**.

## Everyday use

- Click the floating pencil to write a note. Use the checkmark or Back to return to the grid. Existing notes open in preview by default. Switch between the pencil and eye with a click or a horizontal trackpad swipe.
- Click in Description to show the Android formatting toolbar. Page through it with the arrows. Toggle tasks directly on a card or in preview. Images inserted on desktop live in the local attachments directory.
- Hold a note, right-click it or use ⌘-click to enter selection mode. Select more cards, then pin or delete the group. Press Escape to exit. Restore deleted notes under **Settings → Tools → Trash**.
- Open the search bar gear or press **⌘,** for Settings. Colors & Styles controls the accent, grid, system appearance, AMOLED, corner radius and typography. Behavior controls Markdown, opening in edit mode, title-only cards and swiping. Use Backup to import or export all regular notes as a ZIP of Markdown files. Extract that ZIP before importing the Markdown files.
- The desktop follows the Android visual design with a responsive grid, Material icons and Roboto. Light and dark themes follow your system by default. Android wallpaper colors, biometric lock, vault access, widgets and device-local media are platform-specific.


- **Refresh now** by pulling down from the top of the regular notes list on Android, or using the refresh icon next to Settings on desktop (⌘R on Mac, Ctrl+R elsewhere). A refresh sends local changes and fetches changes already uploaded by other devices. Finish editing and let the source device sync first. A powered-off device catches up later.
- New notes, edits, pin changes and deletions sync both ways. The Android notes list syncs on return and every 15 seconds while visible. The editor pauses sync. Use **Sync now** in Android settings for a manual check. Cloud mode also requests Android background sync after saves and periodically when online. Android may defer it for battery, data or app restrictions. Reopen the app after a force-stop. A running desktop checks on startup, focus, after edits and every 15 seconds. The Mac can be off while phones sync. It catches up the next time Lilac Notes opens. Changes made offline stay local until the next successful sync.
- Search titles and bodies with **⌘F**. Use **⌘N** for a new note, **⌘⇧P** to switch between writing and preview, **⌘O** to import and **⌘⇧S** to export Markdown. The desktop app supports text, Markdown and unpassworded v4/v5 ZIP import up to 32 MiB. The filename becomes the title for Markdown and text.
- Vault entries are excluded from transfers and desktop imports. Moving a previously shared note to the vault leaves its previous plaintext in desktop Trash. Trash retains content until restored. Image references remain text. Device-local attachments, settings and vault credentials do not transfer.
- The desktop database is stored under the app's user data directory, normally `~/Library/Application Support/Lilac Notes/library.db`. Regular notes and pairing secrets are stored locally without an extra app-level encryption layer. Quit the app before copying the data directory for backup. Sync propagates deletions, so keep independent backups.

### Organizing and editing

- Choose Created, Modified, Title or Custom above the notes. Use Custom on each device to see the shared order. Drag cards on Mac or hold and drag on Android within the pinned or regular group. Switch out of Custom for Android long-press selection. Older notes without an edit timestamp use their creation date.
- With Markdown enabled, Enter continues numbered lists and checkboxes. Press Enter on an empty item to finish. Drag a checklist row by its handle in Mac preview or hold and drag in Android preview. Indented children travel with their parent.
- Paste a clipboard image into the Mac Markdown editor with **⌘V**. As with imported images, the attachment stays on that Mac.

## Cloud sync and recovery

The apps use a random 256-bit AES-GCM key and fresh 12-byte nonces. The pairing code contains both the key and a separate access token. Anyone with the code can read and change the library. Keep it private and keep an offline backup. A lost key cannot be recovered from the relay. Metadata such as transfer sizes and times remains visible to the host.

The Worker in `relay/worker.mjs` stores ciphertext in a Cloudflare R2 binding called `BUCKET`. Conditional writes prevent overwrites when two devices upload simultaneously. Conflicting edits create a separate note and stale deletes preserve newer edits. The full serialized library including deletion markers must fit within 12 MiB. Only changed snapshots need to transfer their contents. Changes may use mobile data.

No relay is selected by default. New libraries use an explicit server address and setup code. Existing devices retain their saved pairing. Before switching, sync and back up each device. Keep the original owner credential until you revoke the old library. On this Mac, **Delete cloud copy & revoke access** removes the hosted snapshot. Use it after synchronizing all devices. Other devices retain their local notes. Disconnecting a phone forgets that pairing only. To replace a leaked pairing code, revoke the old library, create a new one and pair devices again.

A fresh installation can join an existing library with its pairing code or [host its own private relay](docs/self-host.md). The desktop setup screen accepts a custom HTTPS server. The QR code tells Android and additional desktops which server to use. Both clients work without a rebuild. Only pair devices you trust using your own code.

## Local Wi-Fi only

For offline use on a trusted network, choose **Device sync → Local Wi-Fi sync** with cloud mode disconnected. Keep the Mac open for this mode.

The desktop listens on the selected private IPv4 address on TCP 47321 only after opt-in. Android verifies the SHA-256 fingerprint of the desktop TLS certificate from the QR code. The code includes a shared bearer token with full library access. Treat it like a password. **Stop sync and revoke access** invalidates the token for every client. Disconnecting on Android only forgets that phone's credentials. Existing copies remain on the devices.

If a connection fails, make sure Wi-Fi allows devices to reach one another, the desktop firewall allows Lilac Notes, and both devices have the correct date and time. After an IP change, select the new address, enable sync and scan again. Use a trusted LAN only. Do not forward the port to the internet.

## Development

The local builds in `dist/` and all private data are excluded from Git. The repository contains the full source. Tested with Node 26, JDK 17, Android SDK 36 and Apple silicon macOS.

```sh
npm ci
npx install-electron
npm test
npm start
npm run package
```

Set `JAVA_HOME` to JDK 17 and `ANDROID_HOME` to the SDK directory. Build the Android project with its Gradle wrapper.

```sh
cd android
./gradlew :app:assembleFdroidRelease
cd ..
mkdir -p dist
cp android/app/build/outputs/apk/fdroid/release/app-fdroid-release.apk dist/LilacNotes.apk
```

For an in-place update of a personal Android installation with a different application ID, use the original signing key and add `-PinstallId=your.previous.package` to the release build. Keep this identifier for future updates. A fresh installation uses `com.sawaransh.lilacnotes`.

Run `LILAC_LIVE=1 npm test` from the provisioned project to exercise the hosted endpoint with disposable data and revoke the test library.

For the integration test, start a disposable Android emulator, make sure `adb` is on PATH and substitute its serial below. This installs debug and test APKs on the emulator. Two in-memory Room databases exercise the real host over HTTPS.

```sh
(cd android && ./gradlew :app:assembleFdroidDebug :app:assembleFdroidDebugAndroidTest)
node tests/emulator.cjs emulator-5586
# From the provisioned Mac, run the same round trip on a disposable hosted library
LILAC_LIVE=1 node tests/emulator.cjs emulator-5586
```

For the desktop interaction suite, install Playwright in your development environment and run `node tests/desktop.cjs` on macOS after packaging. This uses a disposable profile and sample notes. Set `LILAC_LIVE=1` on the provisioned Mac to exercise the desktop refresh controls against a temporary library.

### Sync implementation

In Wi-Fi mode the host stores UUIDs and monotonic revisions in SQLite. Android stores a mapping to local Room IDs alongside the original schema. Each sync sends changed records with their base revisions and idempotent operation IDs, then downloads the full snapshot. The local host applies each batch in a transaction. Content conflicts create a separate copy. A stale delete preserves the newer note. Android rechecks its local snapshot before committing remote changes. An interrupted transfer retries on the next pass. This design targets personal libraries with a 16 MiB upload limit per batch.

## License

[GPL-3.0-or-later](LICENSE) · [Open-source notices and changes](NOTICE.md)
