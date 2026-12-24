<div align="center">
  <p><img src="docs/showcase/banner.svg" width="100%" alt="Lilac Notes — offline notes for Android and macOS"></p>
  <p><strong>Android 8+</strong> · <strong>Apple silicon Macs</strong> · <strong>Rust + Tauri desktop</strong> · Works offline · <a href="LICENSE">GPL-3.0-or-later</a></p>
  <p>
    <a href="#downloads"><img src="docs/showcase/download.svg" height="43" alt="Downloads"></a>
    <a href="docs/guide.md"><img src="docs/showcase/guide.svg" height="43" alt="User guide"></a>
    <a href="https://github.com/sawaransh/LilacNotes/issues"><img src="docs/showcase/feedback.svg" height="43" alt="Feedback"></a>
    <a href="SUPPORT.md"><img src="docs/showcase/support.svg" height="43" alt="Support"></a>
  </p>
  <p><a href="docs/screenshots/README.md">Screenshots</a> · <a href="CHANGELOG.md">Release notes</a> · <a href="docs/self-host.md">Host a relay</a> · <a href="docs/guide.md#building-and-testing">Build</a></p>
</div>

Write offline on Android and Apple silicon Macs. Keep readable Markdown files and sync over any network through a relay you can host yourself. No account required.

**[Private sync in 1.4](docs/privacy.md)** · Notes are encrypted on your devices. Verify a new pairing with a QR code and matching digits. When offline edits overlap, [review them in one note](docs/guide.md#when-two-devices-edit-the-same-note).

<a href="docs/screenshots/README.md"><img src="docs/showcase/tour.svg" width="100%" alt="Lilac Notes on Mac and Android in light and dark mode, with the editor and settings. Open the screenshot gallery."></a>

<p align="center"><a href="docs/screenshots/README.md"><strong>Browse all 11 screenshots →</strong></a></p>

<a name="downloads"></a>
## <img src="docs/showcase/start.svg" width="28" align="top" alt=""> Downloads

| Device | Download | Installation |
| --- | --- | --- |
| Android 8 or later | [LilacNotes.apk](https://github.com/sawaransh/LilacNotes/releases/latest/download/LilacNotes.apk) | Install the APK or update your existing installation. |
| Mac with Apple silicon | [LilacNotes-macOS-arm64.zip](https://github.com/sawaransh/LilacNotes/releases/latest/download/LilacNotes-macOS-arm64.zip) | Unzip and move the app to a writable Applications folder. The build is locally signed and has no Apple notarization. |

**Already using Lilac Notes?** From v1.1.0, check **Settings → Updates** on Mac or **Settings → About & GitHub updates → Check now** on Android. [Update guide →](docs/guide.md#updates)

## <img src="docs/showcase/organize.svg" width="28" align="top" alt=""> Everyday tools

**Restore a note.** Open **Settings → Trash** within 30 days and choose Restore. [How Trash works](docs/guide.md#trash)

**Export one note or a selection.** Choose Markdown, plain text, PDF or HTML. Multiple notes download together in a ZIP. [Export guide](docs/guide.md#exporting-notes)

**Write and preview.** Use the pencil to edit and the eye to preview Markdown. On Mac, paste an image with **⌘V**. Images stay on the device where you added them.

**Keep a running list.** Press Enter to continue a numbered list or add an unchecked task. Press Enter on an empty item to finish. Delete a numbered line and the following items renumber automatically. In preview, drag a task by its handle on Mac or hold and drag on Android. [Editing tips →](docs/guide.md#writing-and-checklists)

**Put important notes first.** Pin a note, sort by title or date, or choose **Custom** and drag cards into place. Choose Custom on each paired device to see the same order.

**Keep a note in view.** On Mac, press **⌘⇧K** for the floating Quick Note panel. Open a pinned note or start a checklist. On Android, choose **Settings → Home screen widgets** to add New Note or a [live preview](docs/guide.md#widgets).

**Find a note.** Search titles and text, or switch to **Pinned** or **Lists**. Change the grid, colors and typography in **Settings → Colors & Styles**.

<details>
<summary><strong>Mac shortcuts</strong></summary>

| Action | Shortcut |
| --- | --- |
| New note | ⌘N |
| Quick Note widget | ⌘⇧K |
| Search | ⌘F |
| Switch between writing and preview | ⌘⇧P |
| Refresh synced notes | ⌘R |
| Import | ⌘O |
| Choose an export format for the open note | ⌘⇧S |
| Settings | ⌘, |

</details>

## <img src="docs/showcase/storage.svg" width="28" align="top" alt=""> Sync and backups

**Your notes as files.** Open **Settings → Backup** to find the [Markdown folder](docs/guide.md#portable-markdown). Checklists use ordinary GitHub Flavored Markdown, so `- [x] Pick up coffee` is readable in other editors.

**Private by design.** Your devices encrypt the library with AES-256-GCM before upload. The relay sees access tokens, traffic sizes and timing. The key travels in the private pairing code. [See the full security model and its limits](docs/privacy.md).

**One note after a conflict.** Edits to different lines can merge automatically. If two people change the same time to different values, both versions stay inside the original note. Choose one or combine the text. [See examples](docs/guide.md#when-two-devices-edit-the-same-note).

| Where you work | How to connect |
| --- | --- |
| One device | Start writing. No setup required. |
| Same Wi-Fi | [Pair directly](docs/guide.md#local-wi-fi-only) while the Mac app is running. |
| Different networks | [Host a private relay](docs/self-host.md) to exchange encrypted notes even when the Mac is off. |

> [!IMPORTANT]
> Update all paired devices before editing offline. Earlier clients can create conflict copies or drop pending reviews. Sync also sends deletions. [Back up your notes](docs/guide.md#backups-and-restore) before pairing or restoring. Keep pairing codes private. Anyone with the code can read and edit the shared library.

[What syncs](docs/guide.md#sync-across-devices) · [Privacy](docs/privacy.md) · [Troubleshooting](SUPPORT.md)

## <img src="docs/showcase/code.svg" width="28" align="top" alt=""> Build

**Future platforms** include Windows and Linux. There are no builds or release dates for either yet.

The [Android app](android/) uses Kotlin and Jetpack Compose. The [Mac app](src-tauri/) uses Rust, Tauri, SQLite and the [Lilac interface](desktop/) in macOS WebKit. [See the migration and measurements](docs/desktop-migration.md). The optional [relay](relay/) runs on Node.js.

```sh
# Apple silicon Mac with Rust, Cargo, Xcode Command Line Tools and Node 26
npm ci
npm test
npm start

# Android
(cd android && ./gradlew :app:assembleFdroidDebug)
```

[Build and test guide](docs/guide.md#building-and-testing) · [License](LICENSE) · [Open-source notices](NOTICE.md)

## Credits

- Inspired by [Easy Notes](https://github.com/Kin69/EasyNotes) by [Kin69](https://github.com/Kin69).
- Support Easy Notes: [Ko-fi](https://ko-fi.com/kin69_) · [Telegram](https://t.me/EasyApps69) · [Discord](https://discord.gg/ZrP4G8z23H) · [EasyApps](https://easyapps.me)

---

<p align="center">
  <img src="desktop/mark.svg" width="44" alt=""><br>
  <strong>Made by <a href="https://github.com/sawaransh">Sawaransh Mittal</a></strong><br>
  <a href="https://github.com/sawaransh/LilacNotes/issues/new">Suggest a feature or report a bug</a> · <a href="SUPPORT.md">Get help</a> · <a href="https://github.com/sawaransh/LilacFiles">Lilac Files</a>
</p>
