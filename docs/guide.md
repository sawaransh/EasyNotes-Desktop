# Lilac Notes user guide

[Downloads](../README.md#downloads) · [Screenshots](screenshots/README.md) · [Support](../SUPPORT.md) · [Release notes](../CHANGELOG.md)

[Writing](#writing-and-checklists) · [Organizing](#organizing-notes) · [Sync](#sync-across-devices) · [Backups](#backups-and-restore) · [Updates](#updates) · [Build](#building-and-testing)

## Writing and checklists

Choose **New note**, give it a name and start typing in the description. Use the checkmark or Back to return to your library. Open an existing note and use the pencil to edit or the eye to preview. On Mac, a horizontal trackpad swipe also switches modes.

With Markdown enabled in **Settings → Behavior**, focus the description to show formatting tools. Use the arrows to see more tools. Try typing the following lines.

```md
## Weekend
- [x] Pick up coffee
- [ ] Pack camera

1. Charge batteries
2. Clear memory card
```

- Press Enter to continue a numbered list or start a fresh unchecked task. Press Enter on an empty item to end the list.
- Tick a checkbox in preview. To rearrange tasks, drag a handle on Mac or hold and drag a row on Android. Checked states and indented child lines move with the parent.
- On Mac, paste an image with **⌘V** or use **Insert Image**. The attachment stays in the local profile. Another device can receive its reference without the image file.

## Portable Markdown

Both apps use a local SQLite database for editing, identity and sync. A Markdown folder gives you a readable file per regular note. Files use the initial title and a stable ID to distinguish notes with the same name. The first heading carries the current title. Older standalone checkboxes become GFM tasks in the files. Fenced code examples stay intact.

| Device | How it works |
| --- | --- |
| Mac | Open **Settings → Backup → Open Markdown folder**. The app maintains `~/Library/Application Support/Lilac Notes/Markdown/` automatically, including referenced local images in `attachments/`. |
| Android | Choose **Settings → Backup → Choose folder** and select a trusted location. Android creates a **Lilac Notes** subfolder and schedules updates after saves and sync. **Refresh files** runs the export again. **Stop and keep files** disconnects the folder. |

**Editing files outside Lilac Notes**

- On Mac, save your external changes under the existing filename. Choose **Read changes from Markdown** to merge them back into the same note. A changed file waits for this action. Use **Import notes** for new files. Removing a file is not a command to delete the note.
- Android writes a one-way copy. It skips externally changed files when an update would overwrite them. To bring outside changes back, copy the text into the note or import the file as a new note. Android image files stay on the phone.
- Keep one editor active per file. Moving or renaming tracked files, or using a second folder sync tool on the same directory, can break tracking. Use the encrypted relay between devices.
- Files contain the current text. Resolve pending edits before exporting. Pins, ordering, alternative edits and other app settings stay in the database. Other editors can display emphasis, highlighting and local images differently.
- These files are **plain text** even if you encrypt an Android backup. App deletions can remove tracked files. Keep an independent backup outside the folder.

## Exporting notes

Open a regular note in preview and choose Export from its menu. On Mac you can also press **⌘⇧S**. From the library, select multiple notes and choose Export to save one ZIP with an individual file for each note. Duplicate filenames receive a number.

Choose Markdown for editing, plain text for simple sharing, HTML for a styled page or PDF for printing. The PDF writer uses Western European fonts and can replace unsupported characters with question marks. Use HTML or Markdown to preserve emoji and other scripts. Images are device-local. Mac HTML can embed available local images. Keep a separate backup of attachments.

Exports are unencrypted copies. Vault entries are excluded. Resolve pending edits before exporting.

## Organizing notes

Use **All notes**, **Pinned** or **Lists** to narrow the library, then search by title or text. Switch between grid and list in **Colors & Styles** or use the Mac toolbar.

| Order | What happens |
| --- | --- |
| Created | Orders notes by creation time. Change the direction in Colors & Styles. |
| Modified | Shows recent changes first. Older notes without an edit timestamp use their creation date. |
| Title | Sorts alphabetically. |
| Custom | Drag within the pinned or regular group. On Android, hold before dragging. |

The sorting mode stays on each device. Manual positions sync with paired devices running v1.2.0 or later. Switch back to Custom to see your arrangement.

On Mac, right-click or ⌘-click a card to select it. Click more cards to pin or delete a group. Press Escape to leave selection mode. On Android, switch out of Custom before holding a card to select it.

## Widgets

**Mac** — Choose **File → Quick Note Widget** or press **⌘⇧K**. The floating panel shows the most recently edited pinned note, falling back to the latest note when none are pinned. Click the preview to open it, or choose New note or Checklist. Close the panel to hide the preview. It runs inside Lilac Notes and closes when the app quits.

**Android** — Open **Settings → Home screen widgets**. Tap a widget and confirm placement. If your launcher requires manual placement, touch and hold an empty spot on your home screen and choose **Widgets → Lilac Notes**.

- **New Note** opens a blank editor. Save with the checkmark.
- **Note preview** shows a regular note. Tap **Select Note** on the widget if the picker does not open during setup. Tap the preview to open the note and check off items. Changes appear after saving or syncing. Long-press to resize or reconfigure on supported launchers.
- The home screen is visible to anyone using the phone. Vault notes are excluded. App lock and Screen Protection hide previews. Deleting a note or replacing your database clears its selection. Tap the widget to choose again.

## Sync across devices

New installations start with local storage. Pick one library to restore from a backup before pairing. Restoring the same backup independently on several devices can create duplicates.

1. For different networks, follow the [private relay guide](self-host.md). Open **Settings → Device sync → Set up your own relay** on Mac and choose **Create private library**. For a single network, use [local Wi-Fi](#local-wi-fi-only).
2. Choose **Show pairing code** on the Mac. On Android, open **Settings → Desktop sync → Scan QR code**. Check the server name, compare all six digits on both screens, then confirm the match and choose **Pair and sync**. Additional Macs can join the relay with **Join an existing library**.
3. Write a test note and leave the editor. Refresh on the source device, then pull down on the Android library or press **⌘R** on Mac. An offline device catches up when it reconnects.

Regular note text, pins, manual order and deletions sync. Vault entries, attachments and appearance settings stay on each device. Moving a previously shared note to the Android vault can leave the earlier copy in Mac Trash.

The running Mac app checks at startup, on focus, after edits and every 15 seconds. Android checks immediately when the library opens or resumes and every 15 seconds while visible. Relay sync also queues work after edits and on resume. Background checks use Android WorkManager with a network requirement. Editing pauses Android sync. Android may defer background work until connectivity or battery conditions improve.

### When two devices edit the same note

Update all devices first. Older clients do not understand pending reviews. The first refresh after an upgrade establishes a shared version for each note. Until then, concurrent changes can require review.

| Situation | Result |
| --- | --- |
| One device changes the title and the other edits the body | Both changes survive. |
| Devices change different lines or check different tasks | Independent changes merge when the original lines can be matched. |
| Both change 5 PM to the same time | One note with the new time. |
| One changes 5 PM to 6 PM and the other to 7 PM | The current text stays visible. The other version waits under **Review edits** inside the same note. |
| One deletes while the other edits | The edited note survives. Review it before deleting again. |
| Two devices rearrange the same note | The existing shared rank wins a simultaneous rank change. Check custom order after competing moves. |

Look for **Review edits** on the card. Open the note and tap the review control. Choose **Keep current** or **Use other edit**, or edit the final title and body yourself. **Save resolution** shares that choice at the next sync. **Later** leaves both versions intact. Repeat for any remaining edits.

A block moved across other edits, two insertions at the same position or several overlapping changes can need review. The apps compare lines and fields, without guessing based on device clocks. Automatic merges cannot tell whether two independent edits contradict each other in meaning. Independently imported copies have different IDs and remain separate notes.

## Backups and restore

- **Android** — Open **Settings → Backup**. Choose whether to encrypt the backup, then save it somewhere you can access independently. Restoring replaces the receiving library and stops its Markdown folder. Choose a folder again after restoring. Use an Android backup for Restore. Extract Markdown ZIPs before importing individual files.
- **Mac** — Open **Settings → Backup** to export regular notes as a ZIP of Markdown files. Extract the ZIP before importing those files. The importer also accepts text, Markdown and unpassworded Android v4/v5 backup ZIPs up to 32 MiB.
- **Full Mac profile** — Quit Lilac Notes before copying `~/Library/Application Support/Lilac Notes/`. The folder includes the database, attachments and pairing secrets. Keep the copy private. Regular notes and credentials have no extra app-level encryption on disk.

## Trash

Open **Settings → Trash**. Tap **Restore** on Android. On Mac, select the deleted note and choose Restore. Regular notes return to the synced library. Deleted Android vault entries remain encrypted and show only a generic label.

Each device keeps its own copy for 30 days from deletion or receipt of a synced deletion. A device that never had the note cannot recover it. Android runs periodic cleanup and checks when Trash opens. Mac checks on launch and while running. A sleeping or offline device can finish cleanup later. Sync keeps a deletion marker so an old device can catch up. Independent backups, external edits and local image files can outlive Trash.

## Support

Open **Settings → Support** for UPI, Buy Me a Coffee, the GitHub project and feedback.

## Updates

Before updating your Mac, [back up your profile](#backups-and-restore). The new app uses the same database, attachment folder and pairing details. Run only one version at a time. [Migration details](desktop-migration.md)

On Mac, open **Settings → Updates**. On Android, open **Settings → About & GitHub updates → Check now**. Versions before 1.1.0 need a [manual upgrade](../README.md#downloads) first.

On Android, **Update prompts** and **Auto-update** each enable daily checks. Disable both for manual checks only. Both apps check GitHub for stable releases at launch up to once a day. Automatic downloads are optional. Confirm installation in Android’s installer or choose **Install and restart** on Mac. Android requires the same package name and signing key. The Mac app needs a writable parent folder.

If Android installs a separate app instead of updating in place, keep the old installation until you have backed up and verified your notes. Restore a backup into an empty library before pairing.

## Relay storage and recovery

The apps use a random 256-bit AES-GCM key and fresh 12-byte nonces. The pairing code contains both the key and a separate access token. Anyone with the code can read and change the library. Keep it private and keep an offline backup. A lost key cannot be recovered from the relay. Metadata such as transfer sizes and times remains visible to the host.

For the Node.js relay, the server stores encrypted libraries in SQLite. The optional Worker in `relay/worker.mjs` stores ciphertext in a Cloudflare R2 binding called `BUCKET`. Conditional writes prevent overwrites when two devices upload simultaneously. Both clients merge independent edits and keep incompatible versions in the same note. [Review the privacy model](privacy.md). The full serialized library including deletion markers must fit within 12 MiB. Only changed snapshots need to transfer their contents. Changes may use mobile data.

No relay is selected by default. New libraries use an explicit server address and setup code. Existing devices retain their saved pairing. Before switching, sync and back up each device. Keep the original owner credential until you revoke the old library. On the owner Mac, **Delete cloud copy & revoke access** removes the hosted snapshot. Use it after synchronizing all devices. Other devices retain their local notes. Disconnecting a phone forgets that pairing only. To replace a leaked pairing code, revoke the old library, create a new one and pair devices again.

A fresh installation can join an existing library with its pairing code or [host its own private relay](self-host.md). The desktop setup screen accepts a custom HTTPS server. The QR code tells Android and additional desktops which server to use. Both clients work without a rebuild. Only pair devices you trust using your own code.

## Local Wi-Fi only

For offline use on a trusted network, choose **Device sync → Local Wi-Fi sync** with cloud mode disconnected. Keep the Mac open for this mode.

The desktop listens on the selected private IPv4 address on TCP 47321 only after opt-in. Android verifies the SHA-256 fingerprint of the desktop TLS certificate from the QR code. The code includes a shared bearer token with full library access. Treat it like a password. **Stop Wi-Fi sync** invalidates the token for every client. Disconnecting on Android only forgets that phone's credentials. Existing copies remain on the devices.

If a connection fails, make sure Wi-Fi allows devices to reach one another, the desktop firewall allows Lilac Notes, and both devices have the correct date and time. If the Mac address changes, select the new private address and enable Wi-Fi sync again. After a failed connection Android tries to locate the paired Mac via Bonjour and verifies its original certificate. If the network blocks discovery or the token changed, scan and compare the new code. Use a trusted LAN only. Do not forward the port to the internet.

## Building and testing

The local builds in `dist/` and all private data are excluded from Git. The repository contains the full source. On an Apple silicon Mac, install Xcode Command Line Tools and stable Rust with Cargo on your PATH. Tested with Node 26, JDK 17, Android SDK 36 and Apple silicon macOS.

```sh
npm ci
npm test
npm run test:web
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


For optional live tests, put your relay URL in `.private/endpoint` and the setup code in `.private/owner`. Keep both files out of Git. Run `LILAC_LIVE=1 npm test` to exercise the hosted endpoint with disposable data and revoke the test library. Use `node tests/compat.cjs` to check the Rust client against a previous desktop client on the same test relay.

For the integration test, start a disposable Android emulator, make sure `adb` is on PATH and substitute its serial below. This installs debug and test APKs on the emulator. Two in-memory Room databases exercise the real host over HTTPS.

```sh
(cd android && ./gradlew :app:assembleFdroidDebug :app:assembleFdroidDebugAndroidTest)
node tests/emulator.cjs emulator-5586
adb -s emulator-5586 shell am instrument -w -e class com.sawaransh.lilacnotes.widget.WidgetTest com.sawaransh.lilacnotes.debug.test/androidx.test.runner.AndroidJUnitRunner
QA_EMULATOR=emulator-5586 cargo test --manifest-path src-tauri/Cargo.toml --release android_round_trip -- --ignored
# From the provisioned Mac, run the same round trip on a disposable hosted library
LILAC_LIVE=1 node tests/emulator.cjs emulator-5586
LILAC_LIVE=1 QA_EMULATOR=emulator-5586 cargo test --manifest-path src-tauri/Cargo.toml --release android_round_trip -- --ignored
```

The desktop interaction suite runs in a real Tauri window with a temporary library of 1,000 notes. The previous client code in `tests/legacy` supplies compatibility checks and sample data. The Mac bundle contains no Node.js runtime. Running `npm start` opens your normal profile, so quit other copies first.

### Sync implementation

In Wi-Fi mode the host stores UUIDs and monotonic revisions in SQLite. Android stores a mapping to local Room IDs alongside the original schema. Each sync sends changed records with their base revisions and idempotent operation IDs, then downloads the full snapshot. The local host applies each batch in a transaction. Content conflicts stay in a review list inside the note. A stale delete preserves the newer note. Android rechecks its local snapshot before committing remote changes. An interrupted transfer retries on the next pass. This design targets personal libraries with a 16 MiB upload limit per batch.

### Preparing later versions

Update the versions in package.json, package-lock.json and src-tauri/Cargo.toml, regenerate Cargo.lock, and increase the Android version name and version code. Use matching stable GitHub tags such as `v1.1.0`. Build LilacNotes.apk with the original package name and signing key. Keep the filenames above. Run `npm run package` to create the locally signed Mac app and `dist/LilacNotes-macOS-arm64.zip`. Run `node scripts/sign-update.cjs` and include the resulting ZIP signature alongside the ZIP. Keep the private signing key in `.private/update.pem` backed up outside Git. The desktop updater pins its public key. Upload all assets before publishing the release.

### Updating this guide

The [gallery](screenshots/README.md) uses the PNGs in `docs/`. Capture sample views with a test library that contains no personal notes. After replacing the PNGs, regenerate the [tour](showcase/tour.svg) with `node docs/showcase/tour.mjs`.
