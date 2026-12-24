# Lilac Notes Sync Relay

Lilac Notes never relies on a central company database. Your notes are **encrypted on your devices with AES-256-GCM** before leaving them. Anyone using Lilac Notes can choose between:

1. **Local Wi-Fi Sync (zero setup):** Open **Settings → Device sync → Wi-Fi sync** on Mac, scan the QR code on Android. Uses pinned TLS + automatic Bonjour discovery.
2. **Your own Cloudflare Worker (free, always-on, ~2 minutes):**
   ```sh
   cd relay
   npx wrangler login
   npx wrangler r2 bucket create lilac-notes-sync
   # Generate your private setup code + SHA-256 hash:
   node -e "const c=require('crypto'),o=c.randomBytes(32).toString('hex');console.log('SAVE SETUP CODE:',o,'\nOWNER_SHA256:',c.createHash('sha256').update(o).digest('hex'))"
   npx wrangler secret put OWNER_SHA256   # paste OWNER_SHA256
   npx wrangler deploy
   ```
   Paste `https://<your-worker>.workers.dev/api` and your saved **setup code** into **Settings → Device sync → Self-hosted relay** on Mac.
3. **Your own Node.js server:** See [docs/self-host.md](../docs/self-host.md).
