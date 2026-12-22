const fs=require('node:fs')
const dest='dist/web/'
fs.mkdirSync(dest,{recursive:true})
const copy=(path,name)=>fs.copyFileSync(path,dest+name)
for(const file of ['index.html','mark.svg','support_qr.png','petals.svg','widget.html','widget.js']) if(fs.existsSync('desktop/'+file)) copy('desktop/'+file,file)
copy('node_modules/markdown-it/dist/browser/markdown-it.umd.min.js','markdown-it.js')
const css=fs.readFileSync('desktop/style.css','utf8').replace(/url\(\.\.\/(node_modules\/[^)]+)\)/g,(_,path)=>{
 const name=path.split('/').pop()
 copy(path,name)
 return 'url('+name+')'
})
fs.writeFileSync(dest+'style.css',css)
const source=['bridge','lists','markdown','renderer','editor','settings'].map(file=>fs.readFileSync('desktop/'+file+'.js','utf8')).join('\n;\n')
const qa=process.argv.includes('--qa')?fs.readFileSync('tests/webview.js','utf8'):''
fs.writeFileSync(dest+'app.js',`(async()=>{\n${source}\n;${qa}\n})().catch(error=>{
 console.error(error)
 window.__TAURI__.core.invoke('run',{op:'ready',arg:null})
 const status=document.getElementById('toast')
 status.hidden=false
 status.textContent='Could not load Lilac Notes. Please restart.'
 ${qa?"window.__TAURI__.core.invoke('run',{op:'report',arg:String(error)+error.stack})":''}
})`)
