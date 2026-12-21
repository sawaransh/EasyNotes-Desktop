const test = require('node:test')
const assert = require('node:assert/strict')
const { randomUUID } = require('node:crypto')
const { DatabaseSync } = require('node:sqlite')
const fs = require('node:fs')
const path = require('node:path')
const os = require('node:os')
const { zipSync } = require('fflate')
const { Library } = require('../desktop/library.cjs')
const { Host } = require('../desktop/sync.cjs')

function fixture() {
  const db = new Library(':memory:')
  const note = db.add({title:'Read',body:'Moby Dick',pinned:false,created:123})
  return {db,note}
}

test('duplicate delivery and divergent edits',()=>{
  const {db,note}=fixture()
  db.save({...note,body:'desktop'})
  const changes=[{...note,op:randomUUID(),body:'phone'}]
  db.exchange(changes)
  const rows=db.exchange(changes)
  assert.equal(rows.length,2)
  assert.equal(rows[0].body,'desktop')
  assert.equal(rows[1].body,'phone')
  assert.match(rows[1].title,/conflict copy/)
})

test('stale deletes cannot discard newer changes and a valid delete is reversible',()=>{
  const {db,note}=fixture()
  const updated=db.save({...note,pinned:true})
  const tombstone={...note,body:'',title:'',deleted:true,op:randomUUID()}
  assert.deepEqual(db.exchange([tombstone]),[updated])
  assert.deepEqual(db.exchange([{...tombstone,rev:updated.rev,op:randomUUID()}]),[{id:note.id,rev:3,deleted:true}])
  const restored=db.save({...db.all()[0],deleted:false})
  assert.equal(restored.body,note.body)
  assert.equal(restored.pinned,true)
})

test('a bad change rolls the entire batch back',()=>{
  const {db,note}=fixture()
  const good={...note,body:'edited',op:randomUUID()}
  assert.throws(()=>db.exchange([good,{}]))
  assert.deepEqual(db.all(),[note])
  assert.equal(db.exchange([good])[0].body,'edited')
})

test('LilacNotes ZIP migration skips encrypted rows and reimports',t=>{
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'lilac-fixture-'))
  t.after(()=>fs.rmSync(dir,{recursive:true,force:true}))
  const p=path.join(dir,'note-list.db')
  const sql=new DatabaseSync(p)
  sql.exec(`CREATE TABLE "notes-table" (id INTEGER PRIMARY KEY,"note-name" TEXT,
    "note-description" TEXT,pinned INTEGER,encrypted INTEGER,created_at INTEGER);
    INSERT INTO "notes-table" VALUES (1,'Tea','茶',1,0,42),(2,'vault','private',0,1,45);`)
  sql.close()
  const zip=path.join(dir,'backup.zip')
  fs.writeFileSync(zip,zipSync({'note-list.db':fs.readFileSync(p)}))
  const db=new Library(':memory:')
  assert.equal(db.import([zip]),1)
  assert.equal(db.import([zip]),0)
  assert.equal(db.all()[0].body,'茶')
  assert.equal(db.all()[0].pinned,true)
})

test('TLS host requires a valid token and revocation rotates it',async t=>{
  const {db}=fixture()
  const host=new Host(db)
  t.after(()=>host.stop())
  const config=await host.start('127.0.0.1',0)
  const request = token => new Promise((resolve,reject)=>{
    const req=require('node:https').request({
      host:config.address,port:config.port,path:'/v1/sync',method:'POST',
      ca:JSON.parse(db.get('identity')).cert,headers:{Authorization:'Bearer '+token},
      checkServerIdentity:(_,cert)=>cert.fingerprint256.replaceAll(':','').toLowerCase()===config.pin ? undefined : Error('pin')
    },res=>{ res.resume();resolve(res.statusCode) })
    req.on('error',reject)
    req.end('{"changes":[]}')
  })
  assert.equal(await request('bad'),403)
  assert.equal(await request(config.token),200)
  host.stop(true)
  assert.notEqual((await host.start('127.0.0.1',0)).token,config.token)
})
test('reorder is atomic, syncs rank, and preserves last edit time', () => {
  const db = new Library(':memory:')
  const a = db.add({title:'One',body:'',created:1,pinned:false})
  const b = db.add({title:'Two',body:'',created:2,pinned:false})
  assert.throws(() => db.reorder([{...a,rank:1},{...b,rev:0,rank:2}]))
  assert.equal(db.all()[0].rank,0)
  db.reorder([{...a,rank:1},{...b,rank:2}])
  const row = db.exchange([]).find(n => n.id === a.id)
  assert.equal(row.rank,1)
  assert.equal(row.modified,a.modified)
  assert.equal(row.rev,a.rev+1)
})
