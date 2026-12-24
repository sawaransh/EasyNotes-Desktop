# Lilac Notes release notes

[Latest downloads](README.md#downloads) · [Update instructions](docs/guide.md#updates) · [All releases](https://github.com/sawaransh/LilacNotes/releases)

## [1.7.1](https://github.com/sawaransh/LilacNotes/releases/tag/v1.7.1) · 25 December 2026

- **Fluid, GPU-accelerated Desktop UI & animations.** Switched masonry card positioning to GPU `translate3d` transforms so resizing and Grid/List toggles glide smoothly without layout reflows. Removed dead ripple DOM mutations on click and fixed Settings switches to animate cleanly in place without rebuilding the DOM.
- **Thoughtful Desktop interactions.** Added floating hover quick-actions (Pin / Delete) on note cards, a single-row frosted formatting bar (replacing 4-page pagination arrows), animated sliding pill indicators on the Edit/Preview and Sync method switchers, strikethrough completion feedback on checklist tasks, frosted glass dropdown menus, custom subtle macOS scrollbars, and `⌘K` / `⌘F` search shortcut hints.
- **Bug fix.** Removed a duplicate export button in the desktop multi-select bar.
- **Android parity release.** Ships matching version `1.7.1` (`versionCode 30`) with Google Drive, Wi-Fi, and Private Relay sync and seamless conflict-free merging.

## [1.7.0](https://github.com/sawaransh/LilacNotes/releases/tag/v1.7.0) · 25 December 2026

- **One-tap Google Drive sync (`appDataFolder`).** Sign in with Google on Mac and Android to sync seamlessly through your own private hidden Drive app folder — works over any network even when your Mac is off, with zero server setup. Users now have three clean sync options: **Google Drive**, **Local Wi-Fi**, and **Private Relay**.
- **Google Keep–style seamless merging (zero manual conflict popups).** Independent line edits and concurrent list appends merge automatically, and same-line offline edits silently resolve via deterministic Last-Write-Wins without interrupting you with conflict dialogs.
- **Zero duplicate notes on re-pair or provider switch.** Added content-fingerprint deduplication across Mac and Android so switching between Google Drive, Wi-Fi, and Private Relay never duplicates existing notes.
- **Optimized sync.** Lightweight Drive `headRevisionId` metadata checks avoid downloading unchanged libraries (~200 bytes when idle).

## [1.6.0](https://github.com/sawaransh/LilacNotes/releases/tag/v1.6.0) · 25 December 2026

- **Removed legacy relay traces completely.** Removed all references and fallbacks to the old hosted endpoint from the codebase, local configuration, and git history. Added `relay/wrangler.toml` and `relay/README.md` so any user can deploy their own free Cloudflare Worker or Node.js relay in ~2 minutes, alongside zero-setup local Wi-Fi sync.
- **Redesigned Sync & visual Conflict Resolution.** Replaced raw `<details>` tags on Mac with a clean tabbed **Wi-Fi / Self-hosted / Join** modal. Upgraded conflict resolution on both Mac and Android with line-level diff highlighting, **This device** vs **Other device** cards, and one-click **Keep mine**, **Keep theirs**, or **Keep both**.
- **Butter-smooth Desktop performance & zero note-open jitter.** Reused a persistent SQLite connection across IPC calls instead of reopening the database on every request, moved Markdown mirroring to a background thread after saves, eliminated double `flush()` calls when opening notes, removed software `-webkit-mask-image` card layers in favor of pure CSS fades, and switched card layouts to `requestAnimationFrame`-batched reads with `contain: layout style`.
- **Refined Desktop UI matching Mobile.** Rebuilt `desktop/style.css` cleanly around Android's exact Lilac palette, rounded surfaces, calm spacing, subtle card elevation, pill filters, crisp settings rows, and unified typography.
- **Updater improvements.** Added clear rate-limit (`403`/`429`) and macOS App Translocation detection messages in the desktop updater.

## [1.5.1](https://github.com/sawaransh/LilacNotes/releases/tag/v1.5.1) · 24 December 2026

- **More reliable, instant cross-device sync.** Fixed dropped follow-up syncs when editing during an active check on Mac, added immediate foreground sync on save/resume/reconnect on Android (backed up by WorkManager offline), added retry with jittered backoff for version races and transient relay errors, and upgraded 3-way merging so concurrent appends at the same list boundary merge cleanly without spurious conflict reviews.
- **One-click Export notes & JSON archives.** Added a quick Export dialog (Markdown ZIP, single combined `.md`, or portable JSON archive) from the Mac toolbar, editor bar, `⌘⇧E` shortcut, and Settings → Backup, plus **Settings → Export notes** and **Share Markdown** on Android — alongside the existing Markdown, Plain Text, PDF, and HTML note exports from `1.5.0`.
- **Refreshed UI on Mac and Android.** Added live sync status pills (`Synced` / `Syncing…` / `Retry`), filter chip counts (`All`, `Pinned`, `Lists`), pinned badges, checklist progress pills and progress bars, relative timestamps, an editor save/word-count indicator on Mac, and a quick Grid/List toggle on Android.
- **Bug fixes.** Fixed an Android editor cursor positioning bug on load, ensured pinning immediately saves and syncs on Android, and removed a stray Markdown folder control from the backup password dialog.

## [1.5.0](https://github.com/sawaransh/LilacNotes/releases/tag/v1.5.0) · 24 December 2026

- Export notes on Mac and Android in Markdown (`.md`), Plain Text (`.txt`), PDF (`.pdf`), or self-contained HTML (`.html`) from the note menu (`⌘⇧S` on Mac) or the library selection bar (exporting multiple selected notes as a ZIP).
- Scroll long note tiles directly in read-only mode on Mac without opening the editor, with smooth top and bottom fade cues replacing cut-off text.
- Removing a line in a numbered list automatically renumbers the following items on Mac and Android while preserving separators, zero-padding, nested lists, and Undo.
- Fixed top-row note tiles clipping their upper border when hovered on Mac.

## [1.4.1](https://github.com/sawaransh/LilacNotes/releases/tag/v1.4.1)

- Open Trash directly from Settings on Android and Mac. Each device keeps deleted notes for 30 days.
- Support and Feedback sit together in Settings. The Android About screen groups release highlights and GitHub update controls.
- Android now has a single download, `LilacNotes.apk`.

## [1.4.0](https://github.com/sawaransh/LilacNotes/releases/tag/v1.4.0) · 22 December 2026

- Compare six digits when pairing. The Mac hides credentials after 90 seconds. Android moves saved pairing credentials into Keystore-protected storage.
- The relay limits request size and rejects unexpected fields. Clients authenticate encrypted snapshots and check known revisions. [Security and limitations](docs/privacy.md)
- Independent edits merge automatically. Overlapping edits stay inside the original note for review. Update every paired device before editing offline.
- Open a Markdown folder on Mac or choose one on Android. New tasks use GFM syntax. Mac Markdown ZIPs include referenced local images. Android checks the archive before restoring a database.
- Android checks sync when the library opens. Direct Wi-Fi pairing can rediscover a known Mac with Bonjour while still requiring the pinned certificate.

## [1.3.1](https://github.com/sawaransh/LilacNotes/releases/tag/v1.3.1) · 22 December 2026

- Android settings now use grouped rows, leading icons, full-row switches and shortcuts to add home screen widgets.
- Sync, backup and import results use an animated in-app message. Errors stay visible longer.
- Add **New Note** or **Note preview** from **Settings → Home screen widgets**. The preview follows saved edits, checklist changes and sync. A deleted note returns to the picker.
- App lock and Screen Protection hide previews. Vault notes are excluded from the picker.
- Fixed an Android editor crash when the open note was deleted.
- The Mac build carries the matching release version. Desktop behavior is unchanged.

## [1.3.0](https://github.com/sawaransh/LilacNotes/releases/tag/v1.3.0) · 22 December 2026

- The Mac app uses Rust and Tauri. It opens the existing library in place and loads cards in batches. [Migration and performance](docs/desktop-migration.md)
- Open **File → Quick Note Widget** to keep a pinned or recent note visible and start a note or checklist.
- Mac settings now group related controls and use Lilac Files styling. Status messages have icons, clearer spacing and longer display times for warnings.
- Android keeps the existing interface and behavior. The APK carries the matching version for in-app updates.

## [1.2.0](https://github.com/sawaransh/LilacNotes/releases/tag/v1.2.0) · 21 December 2026

- Sort by creation date, last change or title. Drag cards in Custom mode and sync their order.
- Reorder checklist rows and continue numbered lists or checkboxes with Enter.
- Paste images into the Mac editor and change the library layout from the toolbar.
- Use a relay you choose or local Wi-Fi when setting up sync. Existing pairings keep working.
- Find project links and update controls in the revised settings screens.

Android upgrades the notes database to v5. Back up first and update all paired devices before using custom order.

## [1.1.1](https://github.com/sawaransh/LilacNotes/tree/v1.1.1) · 21 December 2026

The page and petal icon distinguishes Lilac Notes from Lilac Files in the Dock, Android launcher and app headers.

## [1.1.0](https://github.com/sawaransh/LilacNotes/tree/v1.1.0) · 21 December 2026

Added in-app update checks, optional automatic downloads and package verification for Android and Apple silicon Macs.
