const test = require('node:test')
const assert = require('node:assert/strict')
const {newer,latest,stage} = require('../desktop/updates.cjs')
const fs = require('node:fs')
const path = require('node:path')
test('updates compare numeric releases and reject malformed tags',()=>{
  assert.ok(newer('v1.10.0','1.9.0'))
  assert.ok(!newer('v1.1.0','1.1.0'))
  assert.ok(!newer('v1.0.9','1.1.0'))
  assert.throws(()=>newer('v1.1.0-beta','1.0.0'))
})
test('a release with no matching signature cannot be installed', async t=>{
  t.mock.method(global,'fetch',async url=>({ok:true,url,json:async()=>({tag_name:'v1.2.0',assets:[]})}))
  await assert.rejects(latest('1.1.0'),/compatible/)
})
test('validate the signed Mac archive in a temporary folder',{skip:!process.env.LILAC_ZIP},async t=>{
  const file=process.env.LILAC_ZIP
  const dir=fs.mkdtempSync(path.join(require('node:os').tmpdir(),'lilac-check-'))
  t.after(()=>fs.rmSync(dir,{recursive:true,force:true}))
  const digest='sha256:'+require('node:crypto').createHash('sha256').update(fs.readFileSync(file)).digest('hex')
  const release={url:'https://github.com/archive',tag:'v'+require('../package.json').version,digest}
  t.mock.method(global,'fetch',async url=>({ok:true,url,arrayBuffer:async()=>fs.readFileSync(file+'.sig'),get body(){return fs.createReadStream(file)}}))
  await assert.rejects(stage({...release,digest:'invalid'},dir),/Untrusted/)
  await stage(release,dir)
})
