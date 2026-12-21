# Lilac Notes privacy

Notes live on your devices. Regular notes, local pairing secrets and desktop attachments are stored in the app profile. Protect your devices and backups. Android vault notes stay local. Moving a synced note into the vault can leave an earlier copy in desktop Trash.

Sync is optional. Pairing merges regular notes, pins and deletions. Cloud sync encrypts the library on your devices before sending it over HTTPS to the configured relay. The relay receives an access token and can see connection metadata, transfer sizes and timing. The pairing code gives full access to the library, including the decryption key. The camera is used to scan this code. Local network sync exchanges regular notes directly with the paired desktop over TLS.

Disconnecting a device leaves its local copies intact. The owner can delete the hosted snapshot from Device sync. That does not remove offline copies or independent backups. Keep your own backup because sync propagates deletions. The app does not provide key recovery.

Report issues on [GitHub](https://github.com/sawaransh/LilacNotes/issues). Keep notes, pairing codes and credentials out of public reports.

When enabled, the app checks GitHub for stable versions at launch up to once a day. Manual checks and downloads also contact GitHub. GitHub receives network metadata such as your IP address. Update requests contain no notes or pairing codes. Automatic downloads are off by default.
