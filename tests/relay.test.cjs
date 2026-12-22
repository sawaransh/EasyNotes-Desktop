const test = require('node:test')
const assert = require('node:assert/strict')
const { createHash, randomBytes } = require('node:crypto')
const { once } = require('node:events')
const { mkdtempSync, rmSync } = require('node:fs')
const { tmpdir } = require('node:os')
const { join } = require('node:path')
const { Library } = require('./legacy/library.cjs')
const { Cloud, endpoint, request } = require('./legacy/cloud.cjs')

test('server URLs require a clean HTTPS API path', () => {
  for (const url of ['http://sync.example.com/api', 'https://alice@sync.example.com/api',
    'https://sync.example.com/api?key=1', 'https://sync.example.com:70000/api']) {
    assert.throws(() => endpoint(url))
  }
  assert.equal(endpoint('https://sync.example.com/api'), 'https://sync.example.com/api')
})

test('refresh runs after an already pending automatic check', async () => {
  const client = new Cloud(new Library(':memory:'))
  client.config = {}
  let finish, count = 0
  client.exchange = async () => {
    if (++count === 1) await new Promise((resolve) => { finish = resolve })
  }
  const poll = client.sync()
  const refresh = client.refresh()
  finish()
  await Promise.all([poll,refresh])
  assert.equal(count,2)
})

test('personal server persists encrypted libraries and enforces version and owner checks', async (t) => {
  const { createRelay } = await import('../relay/server.mjs')
  const owner = randomBytes(32).toString('hex')
  const hash = createHash('sha256').update(owner).digest('hex')
  const dir = mkdtempSync(join(tmpdir(), 'notes-relay-'))
  const url = 'https://sync.example.com/api'
  let server
  async function start() {
    server = createRelay(join(dir, 'notes.db'), hash)
    server.listen(0,'127.0.0.1')
    await once(server, 'listening')
  }
  async function stop() {
    server.close()
    await once(server,'close')
  }
  await start()
  t.after(async () => {
    if (server.listening) await stop()
    rmSync(dir, {recursive:true, force:true})
  })
  // Stand in for the TLS reverse proxy on the test machine.
  const send = global.fetch
  t.mock.method(global,'fetch',(target, options) => {
    assert.equal(target,url)
    assert.equal(options.redirect,'error')
    assert.ok(!options.body.includes('secret note'))
    return send('http://127.0.0.1:' + server.address().port + '/api',options)
  })
  const a = new Cloud(new Library(':memory:'))
  const b = new Cloud(new Library(':memory:'))
  a.db.add({title:'secret note', body:'sample', pinned:false, created:123})
  await assert.rejects(a.create('0'.repeat(64),url),/403/)
  await a.create(owner,url)
  const config = a.config
  assert.ok(!JSON.stringify(config).includes(owner))
  const old = await request(config,'read')
  await stop()
  await start()
  await b.join(JSON.stringify(config))
  assert.equal(b.db.all()[0].title,'secret note')
  b.db.save({...b.db.all()[0],body:'new version'})
  await b.refresh()
  assert.equal(await request(config,'write',old),null)
  await a.refresh()
  assert.equal(a.db.all()[0].body,'new version')
  await assert.rejects(request(config,'revoke',{owner:'0'.repeat(64)}),/403/)
  await b.disconnect()
  await new Cloud(a.db).disconnect()
  await assert.rejects(request(config,'read'),/unavailable/)
})

test('worker fails closed without its own setup hash and refuses plaintext fields', async () => {
  const {default:worker} = await import('../relay/worker.mjs')
  const token=randomBytes(32).toString('hex')
  const post=data=>worker.fetch(new Request('https://example.org/api',{
    method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({token,...data})
  }),{})
  assert.equal((await post({action:'create',owner:token})).status,403)
  for (const field of ['notes','key','body','title']) {
    const r=await post({action:'write',[field]:'plain'})
    assert.equal(r.status,400)
    assert.equal(r.headers.get('cache-control'),'no-store')
  }
})
