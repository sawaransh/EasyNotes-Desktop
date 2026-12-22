# Host your own Lilac Notes sync relay

This proof of concept is for one person and their trusted devices. Use an always-on machine with a domain name, persistent storage, Node.js 26 and a reverse proxy such as Caddy. Your laptop and phone can connect over different networks. Neither client has to stay on. The server must be online to exchange updates.

## Set up the server

1. Copy only `relay/server.mjs` and `relay/worker.mjs` to the same directory on your server. Run them as an unprivileged user. There are no npm dependencies.
2. From that directory, initialize the data directory once and save the printed setup code in a password manager.

   ```sh
   export LILAC_DATA="$HOME/lilacnotes-data"
   node server.mjs init
   node server.mjs
   ```

   The server stores a hash of the setup code in `owner.sha256` and encrypted libraries in `notes.db`. It listens only on `127.0.0.1:8787`. Run the last command under a service manager for automatic restarts. Keep the same user and absolute LILAC_DATA path on each start. Do not run initialization as part of startup.
3. Point a DNS name at the server. Configure HTTPS with a certificate trusted by both devices. For example, use this Caddyfile with your own domain on the same host.

   ```caddyfile
   sync.example.com {
       reverse_proxy /api 127.0.0.1:8787
   }
   ```

   Allow HTTPS from the internet. Keep port 8787 private. Avoid logging request bodies. Allow POST bodies up to 18 MiB. The clients reject redirects. Use the exact lower-case URL ending in `/api`. The root path has no web interface.

## Pair devices

1. Back up your regular notes. On a desktop without an existing cloud connection, open **Settings → Device sync → Set up your own relay**. Enter `https://sync.example.com/api` and your server setup code, then choose **Create private library**. The desktop generates a random encryption key and access token. The setup code stays separate from the pairing code.
2. On the Mac choose **Show pairing code** if needed. On Android open **Settings → Desktop sync → Scan QR code**. Verify the server name and the six digits on both devices. Confirm the match before tapping **Pair and sync**. Additional desktops can use **Join an existing library**. Never scan a stranger’s code. Pairing merges the contents of both libraries.
3. Save a test note on the desktop. Refresh there, then pull down on the phone over mobile data. Close the desktop app, edit and save on the phone, and pull down again. Reopen the desktop to see the edit.
4. Keep an independent backup of your notes and a private copy of the pairing code. Test recovery on an empty profile. Copy the data directory while the server is stopped for a consistent server backup. A server backup alone cannot recover the encryption key.

The setup code authorizes creation and revocation. The owner desktop stores it in its local database for this server. A pairing code grants full read and write access to one library. Anyone with it can decrypt that library. Revocation removes the hosted copy for all devices. It does not erase local copies. To switch servers, first sync and back up every device. Avoid connecting independently restored duplicate copies to a new library.

## Operating the relay

To update the Node relay, stop the service, back up its data directory, replace both JavaScript files and restart with the same `LILAC_DATA`. Keep the original owner hash and database. Existing pairings still work at the same URL.

The optional Worker deployment requires a persistent R2 binding named `BUCKET` and your own `OWNER_SHA256` value containing the lowercase SHA-256 digest of the 64-character setup credential as UTF-8 text without a newline. Creation and revocation fail without the hash. Keep the original setup credential on the owner Mac.

Both variants limit incoming requests, reject unexpected top-level fields and use conditional writes. Neither can check the plaintext or authenticate changes on behalf of a client. Devices verify the encrypted content. [What a compromised server can do](privacy.md#limits-of-that-protection).

## Limits

Regular notes, pins and deletions sync. Vault entries and media files stay local. The encrypted snapshot covers the entire library, up to 12 MiB before encoding including deletion markers. Update all clients to 1.4 or later for [in-note conflict review](guide.md#when-two-devices-edit-the-same-note). The server sees access tokens, sizes and timing. This is a private prototype without public signup, billing, per-device revocation or an independent security audit. Keep the service private to your own devices and apply rate limits at your proxy.
