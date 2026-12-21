const {execFileSync} = require('node:child_process')
if (process.platform === 'darwin') {
  const bundle = 'dist/Lilac Notes-darwin-'+process.arch+'/Lilac Notes.app'
  execFileSync('codesign',['--force','--deep','--sign','-',bundle],{stdio:'inherit'})
  execFileSync('codesign',['--verify','--deep','--strict',bundle],{stdio:'inherit'})
}
