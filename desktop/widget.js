const call = (op,arg=null) => window.__TAURI__.core.invoke('run',{op,arg})
const el = id => document.getElementById(id)
async function refreshWidget() {
  const note = await call('summary')
  el('quickLabel').textContent = !note ? 'Lilac Notes' : note.pinned ? 'Pinned' : 'Most recent'
  el('quickName').textContent = note ? note.title || 'Untitled' : 'Start a note'
  el('quickBody').textContent = (note?.body || '').replace(/^\s*(?:[-+*] )?\[([ xX])\]/gm, (_,check) => check === ' ' ? '☐' : '☑')
  el('quickOpen').onclick = () => call('jump',note?.id || '')
}
el('quickNew').onclick = () => call('jump','')
el('quickList').onclick = () => call('jump','list')
const theme = matchMedia('(prefers-color-scheme: dark)')
function appearance() { document.documentElement.classList.toggle('dark', theme.matches) }
theme.onchange = appearance
appearance()
window.__TAURI__.event.listen('refresh',refreshWidget)
window.__TAURI__.event.listen('command',({payload}) => {if(payload==='received') refreshWidget()})
refreshWidget()
