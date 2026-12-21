const { DatabaseSync } = require('node:sqlite')
const { randomUUID } = require('node:crypto')
const { mkdtempSync, writeFileSync, readFileSync, rmSync, statSync } = require('node:fs')
const { tmpdir } = require('node:os')
const { join, basename, extname } = require('node:path')
const { unzipSync } = require('fflate')

function readImport(file) {
  if (statSync(file).size > 32 * 1024 ** 2) throw Error('File exceeds 32 MB')
  const ext = extname(file)
  if (ext.toLowerCase() !== '.zip') return [{
    title: basename(file, ext), body: readFileSync(file, 'utf8'), pinned: false, created: Date.now()
  }]
  const dir = mkdtempSync(join(tmpdir(), 'lilacnotes-'))
  let db
  try {
    const bytes = unzipSync(readFileSync(file), {
      filter: f => f.name === 'note-list.db' && f.originalSize <= 32 * 1024 ** 2
    })['note-list.db']
    if (!bytes) throw Error('Missing note-list.db')
    const path = join(dir, 'notes.db')
    writeFileSync(path, bytes)
    db = new DatabaseSync(path, { readOnly: true })
    db.exec('PRAGMA trusted_schema=OFF')
    return db.prepare('SELECT "note-name" title, "note-description" body, pinned, created_at created FROM "notes-table" WHERE encrypted=0')
      .all().map(n => ({ ...n, pinned: !!n.pinned }))
  } finally {
    db?.close()
    rmSync(dir, {recursive:true, force:true})
  }
}

function validate(n) {
  if (!n || !/^[a-f0-9-]{36}$/.test(n.id) || !Number.isSafeInteger(n.rev) || n.rev < 0 ||
      typeof n.deleted !== 'boolean' || typeof n.title !== 'string' || typeof n.body !== 'string' ||
      typeof n.pinned !== 'boolean' || !Number.isSafeInteger(n.created) || n.created < 0 ||
      n.created > 8640000000000000) throw Error('Invalid note')
}

class Library {
  constructor(path) {
    this.db = new DatabaseSync(path)
    this.db.exec(`PRAGMA journal_mode=WAL;
      CREATE TABLE IF NOT EXISTS notes (id TEXT PRIMARY KEY, revision INTEGER, data TEXT);
      CREATE TABLE IF NOT EXISTS applied (op TEXT PRIMARY KEY);
      CREATE TABLE IF NOT EXISTS settings (key TEXT PRIMARY KEY, value TEXT);`)
  }
  get(key) { return this.db.prepare('SELECT value FROM settings WHERE key=?').get(key)?.value }
  set(key, value) { this.db.prepare('INSERT OR REPLACE INTO settings VALUES (?,?)').run(key, value) }
  all() { return this.db.prepare('SELECT data FROM notes').all().map(row => JSON.parse(row.data)) }
  transaction(fn) {
    this.db.exec('BEGIN IMMEDIATE')
    try {
      const result = fn()
      this.db.exec('COMMIT')
      return result
    } catch(e) {
      this.db.exec('ROLLBACK')
      throw e
    }
  }
  add(note) {
    return this.save({ ...note, deleted:false, id:randomUUID(), rev:0 })
  }
  reorder(rows) {
    return this.transaction(() => {
      for (const {id, rev, rank} of rows) {
        const data = this.db.prepare('SELECT data FROM notes WHERE id=?').get(id)?.data
        const note = data && JSON.parse(data)
        if (!note || note.deleted || note.rev !== rev || !Number.isSafeInteger(rank)) throw Error('Stale order')
        this.save({...note, rank}, true)
      }
      return true
    })
  }
  save(note, remote = false) {
    validate(note)
    let {id, rev, title, body, created, pinned, deleted} = note
    const row = this.db.prepare('SELECT data FROM notes WHERE id=?').get(id)
    const old = row && JSON.parse(row.data)
    if ((old?.rev ?? 0) !== rev) {
      // Never let a stale delete erase a newer edit.
      if (old && (deleted || (!old.deleted && title === old.title && body === old.body && pinned === old.pinned))) return old
      id = randomUUID()
      title = (title || 'Untitled') + ' (conflict copy)'
      rev = 0
    }
    // Android sends a tombstone without the original content. Retain it for Restore.
    if (deleted && old) ({title, body, pinned, created} = old)
    const rank = Number.isSafeInteger(note.rank) ? note.rank : old?.rank || 0
    const modified = remote && Number.isSafeInteger(note.modified) && note.modified > 0 ? note.modified : Date.now()
    const result = { id, rev:rev+1, title, body, created, pinned, deleted, rank, modified }
    this.db.prepare('INSERT OR REPLACE INTO notes VALUES (?,?,?)').run(id, result.rev, JSON.stringify(result))
    return result
  }
  exchange(changes) {
    if (!Array.isArray(changes)) throw Error('Invalid request')
    return this.transaction(() => {
      for (const note of changes) {
        if (typeof note.op !== 'string' || !/^[a-f0-9-]{36,64}$/.test(note.op)) throw Error('Invalid operation')
        if (this.db.prepare('INSERT OR IGNORE INTO applied VALUES (?)').run(note.op).changes) this.save(note, true)
      }
      return this.all().map(n => n.deleted ? {id:n.id, rev:n.rev, deleted:true} : n)
    })
  }
  import(files) {
    const notes = files.flatMap(readImport)
    return this.transaction(() => {
      let count = 0
      const key = n => JSON.stringify([n.created,n.title,n.body])
      const seen = new Set(this.all().filter(n => !n.deleted).map(key))
      for (const n of notes) {
        if (seen.has(key(n))) continue
        this.add(n)
        seen.add(key(n))
        count++
      }
      return count
    })
  }
}
module.exports = { Library }
