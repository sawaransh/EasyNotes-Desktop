const fs = require('node:fs')
const path = require('node:path')
const {execFileSync:run} = require('node:child_process')
const {version} = require('../package.json')
if (process.platform !== 'darwin' || process.arch !== 'arm64') throw Error('Build on an Apple silicon Mac')
if (!fs.readFileSync('src-tauri/Cargo.toml','utf8').includes('version = "'+version+'"')) throw Error('Release version mismatch')
const env = { ...process.env }
if (fs.existsSync('.private/gdrive.json')) {
 const g = JSON.parse(fs.readFileSync('.private/gdrive.json','utf8'))
 if (g.clientId) env.LILAC_GDRIVE_CLIENT_ID = g.clientId
 if (g.clientSecret) env.LILAC_GDRIVE_CLIENT_SECRET = g.clientSecret
}
run('cargo',['build','--release','--locked','--manifest-path','src-tauri/Cargo.toml'],{stdio:'inherit', env})
const app = path.resolve('dist/tauri/Lilac Notes.app')
const contents = path.join(app,'Contents')
fs.mkdirSync(contents+'/MacOS',{recursive:true})
fs.mkdirSync(contents+'/Resources',{recursive:true})
fs.copyFileSync('src-tauri/target/release/lilac-notes',contents+'/MacOS/Lilac Notes')
fs.copyFileSync('desktop/LilacNotes.icns',contents+'/Resources/LilacNotes.icns')
for (const dep of ['material-icons','markdown-it','@fontsource-variable/roboto']) {
 fs.copyFileSync('node_modules/'+dep+'/LICENSE',contents+'/Resources/'+dep.split('/').pop()+'-LICENSE.txt')
}
for (const file of ['LICENSE','NOTICE.md','LilacFiles-LICENSE.txt']) fs.copyFileSync(file,contents+'/Resources/'+file)
const info = contents+'/Info.plist'
fs.copyFileSync('scripts/Info.plist', info)
for (const [key,value] of Object.entries({
 CFBundleName:'Lilac Notes', CFBundleDisplayName:'Lilac Notes',
 CFBundleIdentifier:'com.sawaransh.lilacnotes',CFBundleExecutable:'Lilac Notes',
 CFBundleIconFile:'LilacNotes.icns',CFBundleShortVersionString:version,CFBundleVersion:version,
 CFBundlePackageType:'APPL',NSPrincipalClass:'NSApplication', LSMinimumSystemVersion:'12.0',
 NSLocalNetworkUsageDescription:'Allow paired Lilac Notes devices to sync your notes on your local Wi-Fi network.'
})) run('/usr/bin/plutil',['-replace',key,'-string',value,info])
run('/usr/bin/codesign',['--force','--sign','-',app],{stdio:'inherit'})
run('/usr/bin/codesign',['--verify','--deep','--strict',app])
run('/usr/bin/ditto',['-c','-k','--keepParent',app,'dist/LilacNotes-macOS-arm64.zip'])
