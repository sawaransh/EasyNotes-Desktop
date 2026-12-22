// Personal relay. Terminate HTTPS at a reverse proxy on the same machine.
import { createServer } from 'node:http'
import { DatabaseSync } from 'node:sqlite'
import { randomBytes, createHash } from 'node:crypto'
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import relay from './worker.mjs'

// Provide the subset of the bucket API used by the hosted relay. SQLite
// checks the version and updates it in one statement, even across processes.
function bucket(db) {
  db.exec('CREATE TABLE IF NOT EXISTS libraries (id TEXT PRIMARY KEY, version TEXT NOT NULL, box TEXT NOT NULL)')
  const create = db.prepare('INSERT OR IGNORE INTO libraries VALUES (?, ?, ?)')
  const update = db.prepare('UPDATE libraries SET version=?, box=? WHERE id=? AND version=?')
  const read = db.prepare('SELECT version, CASE WHEN version <> ? THEN box END AS box FROM libraries WHERE id=?')
  const remove = db.prepare('DELETE FROM libraries WHERE id=?')
  return {
    get(id, options) {
      const row = read.get(options.onlyIf?.etagDoesNotMatch ?? '', id)
      if (!row) return null
      return { etag: row.version, body: !!row.box, text: () => row.box }
    },
    put(id, box, { onlyIf }) {
      const etag = randomBytes(16).toString('hex')
      const result = onlyIf instanceof Headers
        ? create.run(id, etag, box)
        : update.run(etag, box, id, onlyIf.etagMatches)
      return result.changes ? { etag } : null
    },
    delete(id) { remove.run(id) },
  }
}

export function createRelay(path, ownerHash) {
  if (!/^[0-9a-f]{64}$/.test(ownerHash)) throw Error('Missing or invalid owner hash.')
  const db = new DatabaseSync(path)
  db.exec('PRAGMA busy_timeout=5000; PRAGMA secure_delete=ON')
  const env = { BUCKET: bucket(db), OWNER_SHA256: ownerHash }
  const server = createServer(async (req, res) => {
    res.setHeader('Cache-Control','no-store')
    res.setHeader('X-Content-Type-Options','nosniff')
    try {
      if (req.method !== 'POST' || req.url !== '/api') return res.writeHead(404).end()
      if (req.headers['content-type']?.split(';')[0] !== 'application/json')
        return res.writeHead(415).end()
      const chunks = []
      let size = 0
      for await (const chunk of req) {
        size += chunk.length
        if (size > 18 * 1024 * 1024) return res.writeHead(413).end()
        chunks.push(chunk)
      }
      const request = new Request('http://localhost/api', { method: 'POST', headers: {'Content-Type':'application/json'}, body: Buffer.concat(chunks) })
      const response = await relay.fetch(request, env)
      res.writeHead(response.status, Object.fromEntries(response.headers))
      res.end(await response.text())
    } catch {
      res.writeHead(400).end()
    }
  })
  server.requestTimeout = 30000
  server.headersTimeout = 10000
  server.keepAliveTimeout = 5000
  server.maxConnections = 16
  server.on('close', () => db.close())
  return server
}

if (import.meta.main) {
  process.umask(0o077)
  const dir = process.env.LILAC_DATA || '.private/relay'
  const hashFile = join(dir, 'owner.sha256')
  if (process.argv[2] === 'init') {
    mkdirSync(dir, { recursive: true, mode: 0o700 })
    const owner = randomBytes(32).toString('hex')
    writeFileSync(hashFile, createHash('sha256').update(owner).digest('hex'), { flag: 'wx' })
    console.log('Save this server setup code privately. It is displayed only once.')
    console.log(owner)
  } else {
    const hash = readFileSync(hashFile, 'utf8').trim()
    const server = createRelay(join(dir, 'notes.db'), hash)
    server.listen(8787, '127.0.0.1', () => console.log('Lilac Notes listening on 127.0.0.1:8787'))
  }
}
