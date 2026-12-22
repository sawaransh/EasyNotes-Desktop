# How Lilac Notes protects your notes

[Set up a private relay](self-host.md) · [Resolve edits](guide.md#when-two-devices-edit-the-same-note) · [Portable files](guide.md#portable-markdown)

You can write offline without an account. Sync is optional. With relay sync, your devices encrypt the contents of your library before upload. Your relay can keep a copy available while your Mac is off. It never needs the key that reads your notes.

## What goes where

| Location | What it holds or can observe |
| --- | --- |
| Paired devices | Regular notes, the last shared versions used for merging, pending edits and pairing credentials. Each trusted device can read, change and delete the shared library. |
| Encrypted snapshot | Titles, text, attachment references, pins, manual order, timestamps, revisions, unresolved edits and deletion markers. |
| Relay storage | A library identifier derived from the access token, a version and an encrypted snapshot. The Node server also stores a hash of the installation setup code. |
| Relay and HTTPS proxy | Client IP addresses, request timing, sizes, actions, bearer tokens and the setup credential during creation or revocation. Disable request body logging. |
| Only on the original device | Android vault entries, actual image files and appearance settings. A reference to a local image can appear in a synced note. |
| Markdown folder and exports | Readable text, outside the protection of relay encryption. Other apps or a cloud folder provider with access can read it. Mac ZIP exports include referenced Mac images. |

## Pairing and key handling

The owner Mac generates a random 256-bit library key and a separate random 256-bit access token. The owner setup credential authorizes library creation and revocation. It is separate from the QR code.

1. Display the QR on a Mac you control. Check the relay address and compare the six digits on both devices before accepting.
2. The QR transfers the credentials directly. The digits are a short fingerprint of the pairing details. They help catch a wrong scan or pasted code. They cannot unlock a library by themselves. A malicious relay cannot enroll a reader just by changing a server-side device list. There is no such list.
3. Treat the **whole QR or copied pairing text** as a reusable master key. Hiding the screen after 90 seconds does not expire the key. Avoid screenshots, shared clipboards and sending the code through chat. Only accept a code directly from a trusted device. Anyone who persuades you to pair with their library can receive your regular notes.
4. Android encrypts the saved pairing with an Android Keystore key and migrates the previous private configuration on read. The Mac stores credentials in its local profile. Protect that profile, your device logins and your backups. Regular notes and merge history are readable locally. A screen lock alone does not encrypt those files.

## What happens during refresh

The [Mac](../src-tauri/src/cloud.rs) and [Android](../android/app/src/main/java/com/sawaransh/lilacnotes/sync/CloudRelay.kt) clients use AES-256-GCM with a fresh random 12-byte nonce per encrypted snapshot. They transmit the nonce, ciphertext and authentication tag together over HTTPS. The key stays on paired devices. Clients reject an invalid authentication tag before applying data.

An unchanged library can return just a version. On a change, a client downloads and authenticates the full snapshot, compares it with local state, and uploads a merged encrypted snapshot if needed. The [relay](../relay/worker.mjs) accepts an update only against the expected version. After a version race the client downloads again and retries, up to five attempts. Large libraries use more bandwidth. The serialized snapshot is limited to **12 MiB**, including pending edits and deletion markers.

### Limits of that protection

- A compromised host can block, delay, discard or replay encrypted data. Clients check previously recorded note revisions and reject missing IDs, lower revisions and changed text at a known revision. A new device has no trusted history. A server can still hide updates or present separate valid histories to different devices.
- A compromised paired device or leaked pairing code exposes the library. Every device shares the same key. There is no individual device revocation or forward secrecy for snapshots encrypted under a leaked key.
- To replace a compromised pairing, back up a trusted copy. On the owner Mac choose **Settings → Device sync → Delete cloud copy & revoke access**. Create a new library and pair trusted devices again. Replace a compromised server setup credential separately. Deleting the hosted snapshot cannot erase copies kept by devices, backups or a malicious host.
- The relay cannot recover a lost key. Keep independent backups. Moving a previously shared note to the vault cannot recall earlier copies, including local Trash, outstanding edits and old exports.
- This personal sync implementation has not undergone an independent security audit.

## Other connections

**Local Wi-Fi** is a separate opt-in mode. The Mac advertises a Bonjour service with a short public certificate fingerprint prefix. Nearby devices can observe the service. Android can look up a previously paired Mac with network service discovery. It still verifies the pinned TLS certificate before sending the bearer token and note changes. No pairing secrets are broadcast. Keep TCP 47321 off the public internet.

**Updates** use GitHub for manual checks, downloads and optional daily startup checks. GitHub can see network metadata such as IP addresses. Update requests contain no notes or pairing credentials.

Keep private data, setup credentials, pairing text and QR codes out of [public reports](https://github.com/sawaransh/LilacNotes/issues).
