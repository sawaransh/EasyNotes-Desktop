const {
  randomBytes,
  createHash,
  createCipheriv,
  createDecipheriv,
  X509Certificate,
} = require('node:crypto')
// Built-in hosting is opt-in. A self-hosted installation needs only a pairing code.
const { existsSync, readFileSync } = require('node:fs')
const { resolve } = require('node:path')
const { homedir } = require('node:os')
const relayFile = [
  resolve(homedir(), 'Projects', 'LilacNotes', '.private', 'endpoint'),
  resolve(__dirname, '../.private/endpoint'),
].find(p => existsSync(p))
const ENDPOINT = relayFile ? readFileSync(relayFile, 'utf8').trim() : null
const hex = () => randomBytes(32).toString('hex')
const sha = (value) => createHash('sha256').update(value).digest('hex')
function endpoint(value) {
  if (typeof value !== 'string' || !/^https:\/\/[a-z0-9-]+(?:\.[a-z0-9-]+)+(?::[0-9]{1,5})?\/api$/.test(value))
    throw Error('Expected an HTTPS relay URL ending in /api.')
  const url = new URL(value)
  if (url.port === '0' || url.href !== value) throw Error('Invalid server address.')
  return value
}
function parseCode(raw) {
  const cfg = JSON.parse(raw)
  endpoint(cfg.cloud)
  if (
    ![cfg.key, cfg.pin, cfg.token].every((x) => typeof x === 'string' && /^[a-f0-9]{64}$/.test(x))
  )
    throw Error('Invalid Lilac Notes cloud pairing code.')
  return { cloud: cfg.cloud, token: cfg.token, key: cfg.key, pin: cfg.pin }
}
function seal(key, notes) {
  const nonce = randomBytes(12)
  const cipher = createCipheriv('aes-256-gcm', Buffer.from(key, 'hex'), nonce)
  const data = Buffer.from(JSON.stringify({ schema: 1, notes }))
  if (data.length > 12 * 1024 * 1024) throw Error('Library exceeds the 12 MiB cloud limit.')
  return Buffer.concat([nonce, cipher.update(data), cipher.final(), cipher.getAuthTag()]).toString(
    'base64',
  )
}
function open(key, box) {
  const bytes = Buffer.from(box, 'base64')
  const cipher = createDecipheriv('aes-256-gcm', Buffer.from(key, 'hex'), bytes.subarray(0, 12))
  cipher.setAuthTag(bytes.subarray(-16))
  const data = JSON.parse(Buffer.concat([cipher.update(bytes.subarray(12, -16)), cipher.final()]))
  if (data.schema !== 1 || !Array.isArray(data.notes)) throw Error('Unexpected library format.')
  return data.notes
}
async function request(config, action, extra = {}) {
  const r = await fetch(endpoint(config.cloud), {
    method: 'POST',
    redirect: 'error',
    signal: AbortSignal.timeout(18000),
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ action, token: config.token, ...extra }),
  })
  if (r.status === 409) return null
  if (!r.ok)
    throw Error(
      r.status === 404
        ? 'Library unavailable. Check pairing.'
        : 'Cloud request failed (' + r.status + ').',
    )
  return r.json()
}
function equal(a, b) {
  return (
    !!a &&
    a.deleted === b.deleted &&
    (a.deleted ||
      (a.title === b.title &&
        a.body === b.body &&
        a.pinned === b.pinned &&
        (a.rank || 0) === (b.rank || 0) && a.created === b.created))
  )
}
function wire(n, rev = n.rev) {
  return n.deleted ? { id: n.id, rev, deleted: true } : { ...n, rev }
}
// Use separate local and shared revision counters. A desktop might have
// autosaved dozens of times between two writes to the relay.
function merge(notes, local, base) {
  const shared = new Map(notes.map((n) => [n.id, n]))
  let changed = false
  for (const row of local) {
    const prev = base[row.id]
    if (prev?.local === row.rev) continue
    const old = shared.get(row.id)
    if (equal(old, row)) continue
    const op = sha(
      JSON.stringify([row.id, row.rev, row.modified, row.rank, row.title, row.body, row.pinned, row.deleted]),
    )
    if (old && old.rev !== (prev?.remote || 0)) {
      if (row.deleted || shared.has(op.slice(0, 36))) continue
      const id = op.slice(0, 36)
      shared.set(id, { ...row, id, rev: 1, title: (row.title || 'Untitled') + ' (conflict copy)' })
    } else shared.set(row.id, wire(row, (old?.rev || 0) + 1))
    changed = true
  }
  return { notes: [...shared.values()], changed }
}
class Cloud {
  constructor(db, onSync = () => {}) {
    this.db = db
    this.onSync = onSync
    this.error = ''
    this.config = db.get('cloud') ? parseCode(db.get('cloud')) : null
  }
  async create(owner, server = ENDPOINT) {
    endpoint(server)
    if (this.config || typeof owner !== 'string' || !/^[a-f0-9]{64}$/.test(owner)) throw Error('Installation credential required.')
    const identity = this.db.get('identity')
    const pin = identity
      ? new X509Certificate(JSON.parse(identity).cert).fingerprint256
          .replaceAll(':', '')
          .toLowerCase()
      : hex()
    const config = { cloud: server, pin, key: hex(), token: hex() }
    const local = this.db.all()
    const result = await request(config, 'create', {
      owner,
      box: seal(
        config.key,
        local.map((n) => wire(n)),
      ),
    })
    if (!result?.version) throw Error('Unable to create library.')
    const base = Object.fromEntries(local.map((n) => [n.id, { local: n.rev, remote: n.rev }]))
    this.db.transaction(() => {
      this.db.set('cloud', JSON.stringify(config))
      this.db.set('cloudOwner', 'yes')
      if (server !== ENDPOINT) this.db.set('selfHostOwner', owner)
      this.record(base, result.version)
    })
    this.config = config
  }
  record(base, version) {
    this.db.set('cloudBase', JSON.stringify(base))
    this.db.set('cloudVersion', version)
    this.db.set('cloudLast', String(Date.now()))
  }
  async disconnect(owner) {
    if (!this.config) return
    if (this.running) await this.running
    if (this.db.get('cloudOwner') === 'yes') {
      if (this.config.cloud !== ENDPOINT) owner = this.db.get('selfHostOwner')
      if (!owner) throw Error('Original installation credential required.')
      const r = await request(this.config, 'revoke', { owner })
      if (!r?.ok) throw Error('Could not revoke access.')
    }
    this.config = null
    this.error = ''
    this.db.transaction(() => {
      for (const key of ['cloud', 'cloudOwner', 'selfHostOwner', 'cloudBase', 'cloudVersion', 'cloudLast'])
        this.db.set(key, '')
    })
  }
  async join(code) {
    if (this.config) throw Error('Already connected.')
    const cfg = parseCode(code)
    const reply = await request(cfg, 'read')
    open(cfg.key, reply.box)
    this.db.set('cloud', JSON.stringify(cfg))
    this.config = cfg
    return this.sync()
  }
  async refresh() {
    // An earlier poll can have started before this user action or the last save.
    if (this.running) await this.running
    return this.sync()
  }
  sync() {
    if (!this.config) return
    if (this.running) return this.running
    this.running = this.exchange()
      .then((changed) => {
        this.error = ''
        this.onSync(changed)
      })
      .catch((e) => {
        this.error = e.message.includes('limit')
          ? e.message
          : 'Could not sync. Changes are saved locally. Retrying automatically.'
        this.onSync(false)
      })
      .finally(() => {
        this.running = null
      })
    return this.running
  }
  async exchange() {
    const db = this.db,
      cfg = this.config
    for (let attempt = 0; attempt < 5; attempt++) {
      const base = JSON.parse(db.get('cloudBase') || '{}')
      const local = db.all()
      const pending = local.some((n) => base[n.id]?.local !== n.rev)
      const remote = await request(cfg, 'read', pending ? {} : { version: db.get('cloudVersion') })
      if (!remote?.version) throw Error('Invalid response')
      if (!remote.box) {
        db.set('cloudLast', String(Date.now()))
        return false
      }
      const merged = merge(open(cfg.key, remote.box), local, base)
      const result = merged.changed
        ? await request(cfg, 'write', { version: remote.version, box: seal(cfg.key, merged.notes) })
        : remote
      if (!result) continue
      // An edit arriving during the network round trip must be merged again.
      const rows = new Map(local.map((n) => [n.id, n]))
      const now = db.all()
      if (now.length !== local.length || now.some((n) => rows.get(n.id)?.rev !== n.rev)) continue
      let refreshed = false
      db.transaction(() => {
        for (const item of merged.notes) {
          let n = rows.get(item.id)
          if (item.deleted && !n) continue
          if (!equal(n, item)) {
            n = db.save({ ...n, ...item, rank: item.rank || 0, rev: n?.rev || 0 }, true)
            refreshed = true
          }
          base[n.id] = { local: n.rev, remote: item.rev }
        }
        this.record(base, result.version)
      })
      return refreshed
    }
    throw Error('Library busy')
  }
}
module.exports = { Cloud, seal, open, merge, request, parseCode, endpoint, ENDPOINT }
