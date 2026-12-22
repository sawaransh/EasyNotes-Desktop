// Only run against a configured test relay. Every invocation creates a fresh token.
const {Library}=require('./legacy/library.cjs')
const {Cloud}=require('./legacy/cloud.cjs')
const fs=require('fs')
const assert=require('assert/strict')
const {execFileSync}=require('child_process')
const path=fs.mkdtempSync('/private/tmp/lilac-run.')
const keys=k=>fs.readFileSync('.private/'+k,'utf8').trim()
const owner=keys('owner')
const a=new Library(':memory:'), peer=new Cloud(a)
;(async()=>{
 try {
  const db=new Library(path+'/library.db')
  a.add({title:'Electron',body:'[X] First',pinned:true,created:20})
  await peer.create(owner,keys('endpoint'))
  db.set('cloud',JSON.stringify(peer.config))
  db.db.close()
  execFileSync('cargo',['test','--release','--manifest-path','src-tauri/Cargo.toml','relay_compatibility','--','--ignored','--nocapture'],{stdio:'inherit',env:{...process.env,QA_PROFILE:path}})
  const start=performance.now()
  await peer.refresh()
  console.log('Legacy pull',Math.round(performance.now()-start),'ms')
  assert.equal(a.all()[0].title,'Tauri')
  assert.equal(a.all()[0].rank,88)
 }finally{
  if(peer.config) await peer.disconnect(owner)
  fs.rmSync(path,{recursive:true,force:true})
 }
})()
