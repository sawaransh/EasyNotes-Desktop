# EasyNotes Desktop

An offline Markdown notebook for desktop and a companion Android fork of [Kin69/EasyNotes](https://github.com/Kin69/EasyNotes). Pair Android devices and desktops through an encrypted, always-on [sync relay](https://sync.example.com). A local Wi-Fi-only option is also available.

![EasyNotes desktop with sample notes in dark mode](docs/notes-dark.png)

[Light mode](docs/notes-light.png) · [Editor](docs/editor.png) · [Settings](docs/settings.png)

## Use the local builds

1. On Apple silicon, open **dist/EasyNotes-darwin-arm64/EasyNotes.app**. The app is locally signed and is not notarized for distribution.
2. Transfer **dist/EasyNotes-Sync.apk** to Android 8 or later and open it to install **Easy Notes Sync**. It uses a separate application ID and can coexist with the official app. The APK is a personal build signed with the local Android debug key. Keep that key if you plan to install updates over this build.
3. To migrate an existing library, first back up the original app. In the original app, use **Settings → Backup**. In a fresh copy of Easy Notes Sync, open **Settings → Backup → Restore** and choose that file. Match the backup encryption setting and password. Restore replaces the receiving app's local library. Check your notes before continuing and retain your original backup.
4. On the original Mac, choose **Settings → Device sync → Enable cloud sync**. This uploads the regular notes as one encrypted library. Switching from local Wi-Fi turns off the local listener. Finish a local sync first if possible.
5. Update the companion APK in place and open **Settings → Desktop sync → Scan QR code** on Android. Scan the new cloud code and tap **Pair and sync** once on each device. If you already use the companion, skip the restore step above. Cloud mode preserves note identities from the same Wi-Fi host.
6. For another desktop choose **Device sync → Join an existing library**. Transfer the pairing code privately. Use an empty installation to avoid duplicates from independent imports.

For an alternative migration, import an unpassworded EasyNotes v4 backup ZIP on desktop and pair an empty Android library. Use one migration path per backup. Restoring the same original backup independently on multiple devices can duplicate notes. The unmodified Android app has no live sync client.

## Everyday use

- Click the floating pencil to write a note. Use the checkmark or Back to return to the grid. Existing notes open in preview by default. Switch between the pencil and eye with a click or a horizontal trackpad swipe.
- Click in Description to show the Android formatting toolbar. Page through it with the arrows. Toggle tasks directly on a card or in preview. Images inserted on desktop live in the local attachments directory.
- Hold a note, right-click it or use ⌘-click to enter selection mode. Select more cards, then pin or delete the group. Press Escape to exit. Restore deleted notes under **Settings → Tools → Trash**.
- Open the search bar gear or press **⌘,** for Settings. Colors & Styles controls the accent, grid, system appearance, AMOLED, corner radius and typography. Behavior controls Markdown, opening in edit mode, title-only cards and swiping. Use Backup to import or export all regular notes as a ZIP of Markdown files. Extract that ZIP before importing the Markdown files.
- The desktop follows the Android visual design with a responsive grid, Material icons and Roboto. Its light and dark defaults are based on the emulator theme. Android wallpaper colors, biometric lock, vault access, widgets and device-local media are platform-specific.


- **Refresh now** by pulling down from the top of the regular notes list on Android, or using the refresh icon next to Settings on desktop (⌘R on Mac, Ctrl+R elsewhere). A refresh sends local changes and fetches changes already uploaded by other devices. Finish editing and let the source device sync first. A powered-off device catches up later.
- New notes, edits, pin changes and deletions sync both ways. The Android notes list syncs on return and every 15 seconds while visible. The editor pauses sync. Use **Sync now** in Android settings for a manual check. Cloud mode also requests Android background sync after saves and periodically when online. Android may defer it for battery, data or app restrictions. Reopen the app after a force-stop. A running desktop checks on startup, focus, after edits and every 15 seconds. The Mac can be off while phones sync. It catches up the next time EasyNotes opens. Changes made offline stay local until the next successful sync.
- Search titles and bodies with **⌘F**. Use **⌘N** for a new note, **⌘⇧P** to switch between writing and preview, **⌘O** to import and **⌘⇧S** to export Markdown. The desktop app supports text, Markdown and unpassworded v4 ZIP import up to 32 MiB. The filename becomes the title for Markdown and text.
- Vault entries are excluded from transfers and desktop imports. Moving a previously shared note to the vault leaves its previous plaintext in desktop Trash. Trash retains content until restored. Image references remain text. Device-local attachments, settings and vault credentials do not transfer.
- The desktop database is stored under the app's user data directory, normally `~/Library/Application Support/EasyNotes/library.db`. Regular notes and pairing secrets are stored locally without an extra app-level encryption layer. Quit the app before copying the data directory for backup. Sync propagates deletions, so keep independent backups.

## Cloud sync and recovery

The apps use a random 256-bit AES-GCM key and fresh 12-byte nonces. The pairing code contains both the key and a separate access token. Anyone with the code can read and change the library. Keep it private and keep an offline backup. A lost key cannot be recovered from the relay. Metadata such as transfer sizes and times remains visible to the host.

The Worker in `relay/worker.mjs` stores ciphertext in a Cloudflare R2 binding called `BUCKET`. Conditional writes prevent overwrites when two devices upload simultaneously. Conflicting edits create a separate note and stale deletes preserve newer edits. The full serialized library including deletion markers must fit within 12 MiB. Only changed snapshots need to transfer their contents. Changes may use mobile data.

Keep the original Mac's installation credential at `.private/owner` private. It is excluded from source control and the app bundle. It authorizes creating and deleting libraries at this deployment. It cannot decrypt notes. On this Mac, **Delete cloud copy & revoke access** removes the hosted snapshot. Use it after synchronizing all devices. Other devices retain their local notes. Disconnecting a phone forgets that pairing only. To replace a leaked pairing code, revoke the old library, create a new one and pair devices again.

A fresh installation can join an existing library with its pairing code or [host its own private relay](docs/self-host.md). The desktop setup screen accepts a custom HTTPS server. The QR code tells Android and additional desktops which server to use. Both clients work without a rebuild. Only pair devices you trust using your own code.

## Local Wi-Fi only

For offline use on a trusted network, choose **Device sync → Local Wi-Fi sync** with cloud mode disconnected. Keep the Mac open for this mode.

The desktop listens on the selected private IPv4 address on TCP 47321 only after opt-in. Android verifies the SHA-256 fingerprint of the desktop TLS certificate from the QR code. The code includes a shared bearer token with full library access. Treat it like a password. **Stop sync and revoke access** invalidates the token for every client. Disconnecting on Android only forgets that phone's credentials. Existing copies remain on the devices.

If a connection fails, make sure Wi-Fi allows devices to reach one another, the desktop firewall allows EasyNotes, and both devices have the correct date and time. After an IP change, select the new address, enable sync and scan again. Use a trusted LAN only. Do not forward the port to the internet.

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
cp android/app/build/outputs/apk/fdroid/release/app-fdroid-release.apk dist/EasyNotes-Sync.apk
```

Run `EASY_LIVE=1 npm test` from the provisioned project to exercise the hosted endpoint with disposable data and revoke the test library.

For the integration test, start a disposable Android emulator, make sure `adb` is on PATH and substitute its serial below. This installs debug and test APKs on the emulator. Two in-memory Room databases exercise the real host over HTTPS.

```sh
(cd android && ./gradlew :app:assembleFdroidDebug :app:assembleFdroidDebugAndroidTest)
node tests/emulator.cjs emulator-5586
# From the provisioned Mac, run the same round trip on a disposable hosted library
EASY_LIVE=1 node tests/emulator.cjs emulator-5586
```

For the desktop interaction suite, install Playwright in your development environment and run `node tests/desktop.cjs` on macOS after packaging. This uses a disposable profile and sample notes. Set `EASY_LIVE=1` on the provisioned Mac to exercise the desktop refresh controls against a temporary library.

### Sync implementation

In Wi-Fi mode the host stores UUIDs and monotonic revisions in SQLite. Android stores a mapping to local Room IDs alongside the original schema. Each sync sends changed records with their base revisions and idempotent operation IDs, then downloads the full snapshot. The local host applies each batch in a transaction. Content conflicts create a separate copy. A stale delete preserves the newer note. Android rechecks its local snapshot before committing remote changes. An interrupted transfer retries on the next pass. This design targets personal libraries with a 16 MiB upload limit per batch.

### Credits and license

GPL-3.0-or-later. The Android code includes Easy Notes, copyright © 2026 kin69 and contributors, from [b242f98](https://github.com/Kin69/EasyNotes/tree/b242f98aadd936b16d1b0fa222c718c36ea5318f). The desktop icon uses the pencil path and colors from the Android splash drawable. The desktop bundles Roboto and Material Icons with their package licenses. This independent fork adds the desktop app, Android sync, pairing and tests. The upstream README under `android/` describes the original app. This fork adds network access, Android background work and camera access for QR scanning. See [LICENSE](LICENSE).
