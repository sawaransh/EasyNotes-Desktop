const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const { spawn, execFile } = require('node:child_process')
const run = require('node:util').promisify(execFile)
const repo = 'sawaransh/LilacNotes'
const asset = 'LilacNotes-macOS-arm64.zip'
const key = fs.readFileSync(path.join(__dirname,'../../desktop/update.pub'))
const version = /^v(\d{1,6})\.(\d{1,6})\.(\d{1,6})$/
function newer(tag, installed) {
  if (!version.test(tag)) throw Error('Invalid release')
  const parts = installed.split('.').map(Number)
  for (const [i,n] of tag.slice(1).split('.').map(Number).entries())
    if (n !== parts[i]) return n > parts[i]
  return false
}
async function get(url) {
  const response = await fetch(url,{signal:AbortSignal.timeout(180000),headers:{'User-Agent':'LilacNotes-macOS'}})
  if (!response.ok || !response.url.startsWith('https://')) throw Error('Download failed')
  return response
}
async function latest(installed) {
  const r = await (await get('https://api.github.com/repos/'+repo+'/releases/latest')).json()
  if (r.draft || r.prerelease || !newer(r.tag_name,installed)) return null
  const url = 'https://github.com/'+repo+'/releases/download/'+r.tag_name+'/'+asset
  const file = r.assets.find(a => a.browser_download_url === url)
  if (!file || !/^sha256:[a-f0-9]{64}$/.test(file.digest) || !r.assets.some(a=>a.browser_download_url===url+'.sig'))
    throw Error('No compatible release')
  return {tag:r.tag_name,url,digest:file.digest}
}
async function stage(release,dir) {
  const signature = Buffer.from(await (await get(release.url+'.sig')).arrayBuffer())
  const message = Buffer.from(release.tag+' '+release.digest)
  if (!crypto.verify(null,message,key,signature)) throw Error('Untrusted release')
  const zip = path.join(dir,'update.zip')
  const hash = crypto.createHash('sha256')
  const handle = await fs.promises.open(zip,'wx')
  try {
    let total = 0
    for await(const chunk of (await get(release.url)).body) {
      if ((total += chunk.length) > 400*1024*1024) throw Error('Unexpected download size')
      hash.update(chunk)
      await handle.writeFile(chunk)
    }
  } finally { await handle.close() }
  if ('sha256:'+hash.digest('hex') !== release.digest) throw Error('Checksum mismatch')
  await run('/usr/bin/ditto',['-x','-k',zip,dir])
  const bundle = path.join(dir,'Lilac Notes.app')
  await run('/usr/bin/codesign',['--verify','--deep','--strict',bundle])
  const info = path.join(bundle,'Contents/Info.plist')
  for(const [field,expected] of [['CFBundleIdentifier','com.sawaransh.lilacnotes'],['CFBundleShortVersionString',release.tag.slice(1)]]) {
    const {stdout} = await run('/usr/bin/plutil',['-extract',field,'raw',info])
    if (stdout.trim() !== expected) throw Error('Wrong app or version')
  }
}
// Run outside Electron after the window has flushed its edits. All moves
// stay on one volume. Restore the old bundle if replacement or open fails.
const swap = `
for i in {1..120}; do kill -0 "$1" 2>/dev/null || break; sleep .25; done
kill -0 "$1" 2>/dev/null && exit 1
cd / || exit 1
/bin/mv "$2" "$3/previous.app" || exit 1
if /bin/mv "$3/Lilac Notes.app" "$2"; then
  if /usr/bin/open "$2"; then
    /bin/rm -rf "$3/previous.app" "$3/update.zip"
    /bin/rmdir "$3"
    exit 0
  fi
  /bin/mv "$2" "$3/failed.app"
fi
/bin/mv "$3/previous.app" "$2" && /usr/bin/open "$2"
`
function register({app,dialog,ipcMain},win) {
  let busy = false
  ipcMain.handle('updates',async (_,manual,automatic)=>{
    if (busy) return 'An update check is already running.'
    if (!app.isPackaged || process.platform!=='darwin' || process.arch!=='arm64') return 'Use the packaged Apple silicon app to update.'
    busy = true
    let dir
    try {
      const release = await latest(app.getVersion())
      if (!release) return 'Lilac Notes '+app.getVersion()+' is up to date.'
      const ask = async (message,label) => (await dialog.showMessageBox(win,{
        message,buttons:[label,'Later'],cancelId:1,defaultId:0
      })).response === 0
      if (!automatic && !await ask('Lilac Notes '+release.tag+' is available.','Download')) return
      const bundle = path.resolve(process.execPath,'../../..')
      if (!bundle.endsWith('.app')) throw Error()
      dir = fs.mkdtempSync(path.join(path.dirname(bundle),'.lilac-update-'))
      win.webContents.send('command','downloading')
      await stage(release,dir)
      if (!await ask('Update verified. Restart Lilac Notes to install '+release.tag+'?', 'Install and restart')) return
      const child = spawn('/bin/bash',['-c',swap,'lilac',String(process.pid),bundle,dir],{detached:true,stdio:'ignore',cwd:'/'})
      await require('node:events').once(child,'spawn')
      child.unref()
      dir = null
      app.quit()
    } catch {
      return 'Could not check or verify the update. Check your connection and ensure the app is in a writable folder.'
    } finally {
      busy = false
      if(dir) await fs.promises.rm(dir,{recursive:true,force:true})
    }
  })
}
module.exports = {register,latest,stage,newer,swap}
