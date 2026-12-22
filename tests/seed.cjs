const {Library}=require('./legacy/library.cjs')
const dir=process.env.QA_PROFILE
if(!dir?.startsWith('/private/tmp/lilac-run.')) throw Error('Test profile required')
const db=new Library(dir+'/library.db')
db.transaction(()=>{for(let i=0;i<1000;i++)db.add({created:Date.now()-i,pinned:false,title:'Meeting notes '+i,body:'Follow up with the team on project plans for Friday.\n- [ ] Schedule review\n- [x] Send report'})})
db.db.close()
