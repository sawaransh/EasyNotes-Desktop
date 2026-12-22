# Moving to Lilac Notes 1.3 on Mac

[Download](../README.md#downloads) · [Back up your profile](guide.md#backups-and-restore) · [Build and test](guide.md#building-and-testing)

## Upgrade in place

1. Finish editing and refresh any paired devices. Quit Lilac Notes and make a private backup of `~/Library/Application Support/Lilac Notes/`.
2. Reopen the app and choose **Settings → Updates**. If installing manually, quit the app before replacing it in Applications.
3. Check a recent note, a local attachment and **Settings → Device sync**. Press **⌘R** to refresh a paired library. There is no need to import your own notes again.

The new app uses the same SQLite database, note IDs, revisions, sync credentials and attachment folder. It reads appearance settings from a temporary copy of the old browser storage on first use. If that storage is unavailable, you may need to set your preferences again.

If you need to go back, save a separate copy of your current profile first. Quit 1.3 and replace the application with [1.2.0](https://github.com/sawaransh/LilacNotes/releases/tag/v1.2.0). Avoid running both versions together. Restoring an older database can lose newer edits. Keep both copies until you have checked the result.

## What changed

Rust handles storage, local HTTPS pairing, encrypted relay sync, file dialogs, backups, menus and update verification. Tauri hosts the existing Lilac editor, Markdown preview, checklist and settings interface in macOS WebKit. The library renders the first 36 cards and adds more in batches. The Android client and relay keep their previous protocols.

| Area | Checks during migration |
| --- | --- |
| Existing library | Opened an Electron profile with 1,000 sample notes and a custom corner radius. |
| Editor and library | Exercised note creation, search, preview, checklist reordering, numbered lists, local PNG storage, trash and restore in WebKit. |
| Quick Note | Checked that a newly pinned note appeared, opened from the panel and could be followed by a new checklist. |
| Storage | Tested Android backup import, revision checks, conflicting edits and stale deletes. |
| Sync | Exchanged changes with an Android emulator over local HTTPS and with the previous desktop client through a disposable hosted library. |
| Updates | Checked the signed archive against the existing verification key and installed both Android variants over their respective 1.2 builds on an emulator. |

## Measurements

These are local observations on an Apple M5 Mac with 16 GB of memory. The test library contained 1,000 short Markdown notes with two tasks each.

| Measure | 1.2.0 Electron | 1.3.0 Tauri |
| --- | ---: | ---: |
| Mac download | 119 MiB | 5.2 MiB |
| Installed app | 267 MiB | 13 MiB |
| Combined resident memory near launch | 546–604 MiB | 192–193 MiB |
| Combined CPU time near launch | 0.95–1.13 s | 0.41 s |
| Page startup marker | 126–158 ms | 46–74 ms |
| One-note relay pull, latest check | 233 ms | 261 ms |

For two launch comparisons, the packaged Electron client ran first, then an optimized Tauri test build opened the same profile. Process samples were taken about 1.15 seconds after starting each harness. They include newly launched helpers and WebKit processes. Shared pages can count more than once. These figures do not measure steady-state energy use.

The page markers differ. Electron reported the end of DOMContentLoaded and WebKit reported the start of the interaction test after the first batch rendered. Neither measures a full cold launch. In the second paired run, 12 search events matching the entire library took a median of 13.5 ms each in WebKit, excluding later card batches and paint. Rendering changes also contribute to responsiveness.

The network sample measures compatibility under real network conditions. It shows no clear sync speed improvement. The strongest gains here are download size, disk usage and memory near launch.
