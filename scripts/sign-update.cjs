const fs = require('node:fs')
const crypto = require('node:crypto')
const zip = 'dist/LilacNotes-macOS-arm64.zip'
const tag = 'v'+require('../package.json').version
const hash = crypto.createHash('sha256').update(fs.readFileSync(zip)).digest('hex')
const data = Buffer.from(tag+' sha256:'+hash)
const signature = crypto.sign(null,data,fs.readFileSync('.private/update.pem'))
if(!crypto.verify(null,data,fs.readFileSync('desktop/update.pub'),signature)) throw Error('Incorrect signing key')
fs.writeFileSync(zip+'.sig',signature)
