// Only the hash of the installation credential is deployed. The worker never
// receives the note encryption key. Access tokens address independent objects.
const OWNER = 'ea11973c983f44ff8201f357a411f2e7d0442944683953cd8bf5ff7a93c14498'
const digest = async text => Array.from(new Uint8Array(await crypto.subtle.digest(
  'SHA-256',new TextEncoder().encode(text))), x=>x.toString(16).padStart(2,'0')).join('')
const secret = s => typeof s==='string' && /^[0-9a-f]{64}$/.test(s)
const reply=(data,status=200)=>Response.json(data,{status,headers:{
  'Cache-Control':'no-store','X-Content-Type-Options':'nosniff'
}})
export default {
  async fetch(req,env) {
    const path=new URL(req.url).pathname
    if(req.method==='GET' && path==='/')return new Response(`<!doctype html><html lang="en"><meta name="viewport" content="width=device-width,initial-scale=1"><title>EasyNotes Sync</title><style>body{font:17px/1.55 system-ui;background:#121316;color:#e4e5f0;display:grid;place-content:center;min-height:95vh;margin:0;padding:0 24px}main{max-width:440px}svg{width:72px}h1{font-size:32px;margin:16px 0}p{color:#c1c6de}strong{color:#e4e5f0}</style><main><svg viewBox="0 0 72 72"><rect width="72" height="72" rx="16" fill="#332f2f"/><path fill="#fddbd6" d="M48 17q-4-3-7 2l-2 3 10 7 2-4q3-4-3-8M37 25 22 47l-1 9 9-4 17-21z"/></svg><h1>EasyNotes Sync</h1><p>Open <strong>Settings → Device sync</strong> on your Mac. Enable cloud sync and scan the private code from <strong>Settings → Desktop sync</strong> in Easy Notes Sync on Android.</p><p>Your notes are encrypted on your devices. Keep your pairing code private.</p></main></html>`,{headers:{'Content-Type':'text/html;charset=utf-8','Content-Security-Policy':"default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'"}})
    if(path!=='/api' || req.method!=='POST')return reply({},404)
    if(Number(req.headers.get('content-length'))>18*1024*1024)return reply({},413)
    let input
    try{ input=await req.json() }catch{return reply({},400)}
    if(!secret(input?.token))return reply({},403)
    const key='notes/'+await digest(input.token)
    const bucket=env.BUCKET
    const {action,version,box}=input
    if(action==='create'||action==='revoke'){
      if(!secret(input.owner)||await digest(input.owner)!==(env.OWNER_SHA256 ?? OWNER))return reply({},403)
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
    if(typeof box!=='string'||box.length<40||box.length>17*1024*1024||!/^[A-Za-z0-9+/=]+$/.test(box))return reply({},400)
    if(action==='write' && !/^[a-f0-9]{32}$/.test(version))return reply({},400)
    const onlyIf=action==='create'?new Headers({'If-None-Match':'*'}):{etagMatches:version}
    const saved=await bucket.put(key,box,{onlyIf})
    return saved?reply({version:saved.etag}):reply({},409)
  }
}
