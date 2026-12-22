// Only the hash of the installation credential is deployed. The worker never
// receives the note encryption key. Access tokens address independent objects.
const digest = async text => Array.from(new Uint8Array(await crypto.subtle.digest(
  'SHA-256',new TextEncoder().encode(text))), x=>x.toString(16).padStart(2,'0')).join('')
const secret = s => typeof s==='string' && /^[0-9a-f]{64}$/.test(s)
const reply=(data,status=200)=>Response.json(data,{status,headers:{
  'Cache-Control':'no-store','X-Content-Type-Options':'nosniff'
}})
export default {
  async fetch(req,env) {
    const path=new URL(req.url).pathname
    if(req.method==='GET' && path==='/')return new Response(`<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Lilac Notes · Sync</title><style>body{font:17px/1.55 system-ui;background:#faf8fc;color:#201c29;display:grid;place-content:center;min-height:100svh;margin:0}main{max-width:440px;padding:32px}h1{font-size:32px;font-weight:600;letter-spacing:-1px;margin:16px 0}p{color:#625d6b}strong{color:#70538f}@media(prefers-color-scheme:dark){body{background:#17141d;color:#edeaf3}strong{color:#d5bced}p{color:#c9c3d2}}</style><main><svg width="78" height="78" aria-hidden="true" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">
  <circle cx="54" cy="54" r="54" fill="#321352"/>
  <path fill="#F2E6FF" d="M31,27 C43,27 51.8,34 52,48.8 Q52,52 48.8,52 C34,51.8 27,43 27,31 Q27,27 31,27 Z"/>
  <path fill="#E4CEFF" d="M81,31 C81,43 74,51.8 59.2,52 Q56,52 56,48.8 C56.2,34 65,27 77,27 Q81,27 81,31 Z"/>
  <path fill="#D4B4F5" d="M77,81 C65,81 56.2,74 56,59.2 Q56,56 59.2,56 C74,56.2 81,65 81,77 Q81,81 77,81 Z"/>
  <path fill="#E4CEFF" d="M27,77 C27,65 34,56.2 48.8,56 Q52,56 52,59.2 C51.8,74 43,81 31,81 Q27,81 27,77 Z"/>
</svg>
<h1>Lilac Notes</h1><p>To pair your phone, open <strong>Settings → Device sync</strong> on your Mac and show your pairing code. On Android, open <strong>Settings → Desktop sync</strong> and scan the code.</p><p>Keep your code private. Anyone with it can read and edit your synced notes.</p></main></html>`,{headers:{'Content-Type':'text/html;charset=utf-8','Content-Security-Policy':"default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'"}})
    if(path!=='/api' || req.method!=='POST')return reply({},404)
    if (new URL(req.url).search || req.headers.get('content-type')?.split(';')[0] !== 'application/json')
      return reply({},415)
    const limit=18*1024*1024
    if (Number(req.headers.get('content-length'))>limit) return reply({},413)
    let input
    try {
      const reader = req.body.getReader()
      const decoder = new TextDecoder('utf-8',{fatal:true})
      let raw='', size=0
      for (;;) {
        const {value,done}=await reader.read()
        if(done) break
        size+=value.byteLength
        if(size>limit) { await reader.cancel(); return reply({},413) }
        raw+=decoder.decode(value,{stream:true})
      }
      input=JSON.parse(raw+decoder.decode())
    } catch { return reply({},400) }
    // Never accept plaintext fields or a pairing key as part of the relay protocol.
    if(!input || Object.keys(input).some(k=>!['action','version','token','box','owner'].includes(k)))return reply({},400)
    if(input.version && !/^[a-f0-9]{32}$/.test(input.version))return reply({},400)
    if(!secret(input?.token))return reply({},403)
    const key='notes/'+await digest(input.token)
    const bucket=env.BUCKET
    const {action,version,box}=input
    if(action==='create'||action==='revoke'){
      if(!secret(env.OWNER_SHA256)||!secret(input.owner)||await digest(input.owner)!==env.OWNER_SHA256)return reply({},403)
      if(action==='revoke'){
        await bucket.delete(key)
        return reply({ok:true})
      }
    }
    if(action==='read'){
      const found=await bucket.get(key,version?{onlyIf:{etagDoesNotMatch:version}}:{})
      if(!found)return reply({},404)
      if(!found.body)return reply({version:found.etag})
      return reply({version:found.etag,box:await found.text()})
    }
    if(action!=='write'&&action!=='create')return reply({},400)
    if(typeof box!=='string'||box.length<40||box.length>4*Math.ceil((12*1024*1024+28)/3)||box.length%4!==0||!/^[A-Za-z0-9+/]+={0,2}$/.test(box))return reply({},400)
    if(action==='write' && !/^[a-f0-9]{32}$/.test(version))return reply({},400)
    const onlyIf=action==='create'?new Headers({'If-None-Match':'*'}):{etagMatches:version}
    const saved=await bucket.put(key,box,{onlyIf})
    return saved?reply({version:saved.etag}):reply({},409)
  }
}
