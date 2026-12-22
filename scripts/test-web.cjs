const {execFileSync:run,spawnSync}=require('node:child_process')
const fs=require('node:fs')
const profile=fs.mkdtempSync('/private/tmp/lilac-run.')
const env={...process.env, QA_PROFILE:profile}
try {
  run('node',['tests/seed.cjs'],{env})
  run('node',['scripts/web.cjs','--qa'])
  run('cargo',['build','--release','--locked','--manifest-path','src-tauri/Cargo.toml','--features','qa'],{stdio:'inherit'})
  const result=spawnSync('src-tauri/target/release/lilac-notes',[],{env,encoding:'utf8',timeout:25000})
  console.log(result.stdout)
  if(result.status!==0 || !result.stdout.includes('QA "PASS"')) throw Error(result.stderr||'WebView check failed')
}finally{
  run('node',['scripts/web.cjs'])
  fs.rmSync(profile,{recursive:true,force:true})
}
