// Usage: node tests/emulator.cjs emulator-5586  (fresh test emulator only)
const { Library } = require('./legacy/library.cjs')
const { readFileSync } = require('node:fs')
const { Cloud } = require('./legacy/cloud.cjs')
const { Host } = require('./legacy/sync.cjs')
const { promisify } = require('node:util')
const exec = promisify(require('node:child_process').execFile)
const assert = require('node:assert/strict')
const serial = process.argv[2]
assert.match(serial, /^emulator-\d+$/)
async function adb(...args) {
  const {stdout} = await exec('adb',['-s',serial,...args])
  return stdout
}
async function test() {
  const db = new Library(':memory:')
  db.add({title:'Desktop',body:'test',created:Date.now(),pinned:false})
  const cloud = process.env.LILAC_LIVE ? new Cloud(db) : null
  const owner = cloud ? readFileSync('.private/owner','utf8').trim() : null
  const host = new Host(db)
  try {
    if (cloud) await cloud.create(owner, readFileSync('.private/endpoint','utf8').trim())
    const pairing = cloud ? cloud.config : {...await host.start('127.0.0.1',0),address:'10.0.2.2'}
    const config = Buffer.from(JSON.stringify(pairing)).toString('base64')
    for (const path of ['fdroid/debug/app-fdroid-debug','androidTest/fdroid/debug/app-fdroid-debug-androidTest']) {
      await adb('install','-r','android/app/build/outputs/apk/'+path+'.apk')
    }
    const result = await adb('shell','am','instrument','-w','-e','class','com.sawaransh.lilacnotes.sync.SyncTest','-e','pairing',config,
      'com.sawaransh.lilacnotes.debug.test/androidx.test.runner.AndroidJUnitRunner')
    console.log(result)
    assert.match(result,/OK \(1 test\)/)
    if (cloud) {
      const reopened = new Cloud(db)
      await reopened.refresh()
      assert.equal(reopened.error, '')
    }
    assert.equal(db.all().length,2)
    assert.ok(db.all().find(x=>x.title==='Desktop').deleted)
    assert.ok(db.all().find(x=>x.title==='Android').pinned)
  } finally { host.stop(); if (cloud?.config) await cloud.disconnect(owner) }
}
test().catch(e=>{console.error(e.code || e.name);process.exitCode=1})
