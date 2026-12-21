const { createServer } = require('node:https')
const { networkInterfaces } = require('node:os')
const { randomBytes, X509Certificate, timingSafeEqual } = require('node:crypto')
const { generate } = require('selfsigned')

const addresses = () => Object.values(networkInterfaces()).flat()
  .filter(x => x.family === 'IPv4' && !x.internal && /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(x.address))
  .map(x => x.address)

class Host {
  constructor(library, onSync = () => {}) {
    this.library = library
    this.onSync = onSync
  }
  async start(address, port = 47321) {
    this.stop()
    const db = this.library
    if (!db.get('identity')) {
      const {private:key, cert} = await generate([{name:'commonName',value:'Lilac Notes'}], {
        keySize:2048, algorithm:'sha256', notAfterDate:new Date(Date.now()+10*365*86400000),
        extensions:[{name:'basicConstraints', cA:false},{name:'extKeyUsage',serverAuth:true}]
      })
      db.set('identity', JSON.stringify({key,cert}))
    }
    const identity = JSON.parse(db.get('identity'))
    const token = db.get('token') || randomBytes(32).toString('hex')
    const auth = Buffer.from('Bearer ' + token)
    const server = createServer({...identity,minVersion:'TLSv1.2'}, async (req,res) => {
      res.setHeader('Cache-Control','no-store')
      const fail = status => { res.writeHead(status, {Connection:'close'}); res.end() }
      const got = Buffer.from(req.headers.authorization || '')
      if (req.method !== 'POST' || req.url !== '/v1/sync' ||
          got.length !== auth.length || !timingSafeEqual(got,auth)) return fail(403)
      try {
        const chunks = []
        let size = 0
        for await (const chunk of req) {
          size += chunk.length
          if (size > 16*1024*1024) return fail(413)
          chunks.push(chunk)
        }
        if (server !== this.server) return fail(403)
        const changes = JSON.parse(Buffer.concat(chunks).toString()).changes
        const notes = db.exchange(changes)
        db.set('last',String(Date.now()))
        res.writeHead(200, {'Content-Type':'application/json'})
        res.end(JSON.stringify({notes}))
        this.onSync(changes.length)
      } catch {
        if (!res.headersSent) fail(400)
      }
    })
    server.requestTimeout = 20000
    await new Promise((resolve,reject) => server.once('error', reject).listen(port,address,resolve))
    this.server = server
    this.pairing = { address, port:server.address().port, token,
      pin:new X509Certificate(identity.cert).fingerprint256.replaceAll(':','').toLowerCase() }
    db.set('token',token)
    db.set('address',address)
    return this.pairing
  }
  stop(revoke=false) {
    this.server?.close()
    this.server?.closeAllConnections()
    this.server = this.pairing = null
    if (revoke) for (const k of ['token','last','address']) this.library.set(k,'')
  }
}
module.exports = { Host, addresses }
