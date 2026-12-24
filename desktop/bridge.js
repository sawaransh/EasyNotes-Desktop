// This entry point and the UI modules share one scope in the packaged WebView.
const invoke = (op, arg = null) => window.__TAURI__.core.invoke('run', { op, arg })
const boot = await invoke('boot')
let initialPreferences = {}
try { initialPreferences = JSON.parse(boot.appearance || '{}') } catch { /* keep defaults */ }
let cloudEnabled = false, pendingSync, syncing, resyncPending = false, closing = false, syncFailures = 0, syncTimer
let syncPhase = 'idle' // 'idle' | 'syncing' | 'synced' | 'error'
let syncLastError = ''
function emitSyncIndicator() {
  if (typeof updateSyncBadge === 'function') updateSyncBadge(syncPhase, syncLastError)
}
async function poll() {
  if (!cloudEnabled || closing) return
  if (syncing) {
    resyncPending = true
    return syncing
  }
  syncPhase = 'syncing'
  emitSyncIndicator()
  syncing = (async () => {
    do {
      resyncPending = false
      try {
        const state = await status('cloud-now')
        if (state?.error) {
          syncFailures++
          syncPhase = 'error'
          syncLastError = state.error
        } else {
          syncFailures = 0
          syncPhase = 'synced'
          syncLastError = ''
        }
      } catch {
        syncFailures++
        syncPhase = 'error'
        syncLastError = 'Offline · retrying automatically'
      }
      emitSyncIndicator()
    } while (resyncPending && cloudEnabled && !closing)
  })().finally(() => {
    syncing = null
    schedulePollLoop()
  })
  return syncing
}
function schedulePollLoop() {
  clearTimeout(syncTimer)
  if (!cloudEnabled || closing) return
  const hidden = document.visibilityState === 'hidden'
  const base = hidden ? 30000 : 10000
  const delay = syncFailures ? Math.min(60000, base * Math.pow(1.5, Math.min(syncFailures, 4))) : base
  syncTimer = setTimeout(poll, delay)
}
function scheduleSync(delay = 650) {
  clearTimeout(pendingSync)
  pendingSync = setTimeout(poll, delay)
}
async function write(op, data) {
  try {
    const result = await invoke(op, data)
    scheduleSync()
    return result
  } catch { return null }
}
const operations = new Set()
function track(operation) {
  operations.add(operation)
  operation.finally(() => operations.delete(operation))
  return operation
}
let preferences = Promise.resolve()
function remember(key, value) {
  preferences = preferences.then(() => invoke('preference', [key, value]))
    .catch(() => toast('Could not save preferences.'))
}
const api = {
  mac: true,
  list: () => invoke('list'),
  save: n => track(write('save', n)),
  reorder: rows => track(write('reorder', rows)),
  importFiles: async () => {
    const count = await invoke('import')
    if (count) scheduleSync()
    return count
  },
  markdownFolder: () => invoke('markdownFolder'),
  readMarkdown: () => invoke('readMarkdown'),
  exportAll: () => invoke('exportAll'),
  exportFile: (id, format = 'md') => invoke('exportFile', { id, format }),
  exportSelected: (ids, format = 'md') => invoke('exportSelected', { ids, format }),
  exportNotes: (format, ids = null) => invoke('exportNotes', { format, ids }),
  link: href => invoke('link', href),
  copy: text => invoke('copy', text),
  protect: value => invoke('protect', value),
  updates: (_, auto) => invoke('updates', auto),
  photo: id => invoke('photo', id).catch(() => null),
  pickPhoto: () => invoke('pickPhoto'),
  pastePhoto: bytes => new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(invoke('pastePhoto', reader.result.split(',')[1]))
    reader.onerror = reject
    reader.readAsDataURL(new Blob([bytes]))
  }),
  sync: async (action, address) => {
    const state = await invoke('sync', [action, address])
    cloudEnabled = !!(state.cloud || state.gdrive)
    if (cloudEnabled && !syncTimer) schedulePollLoop()
    if (!cloudEnabled) clearTimeout(syncTimer)
    return state
  },
  command: handler => window.__TAURI__.event.listen('command', ({payload}) => handler(payload))
}
async function quit(op) {
  if (closing) return
  closing = true
  clearTimeout(pendingSync)
  clearTimeout(syncTimer)
  try {
    if (!await flush()) { closing = false; return }
    await Promise.all([preferences, ...operations])
    if (cloudEnabled) {
      await Promise.race([
        (async () => {
          if (syncing) await syncing
          await invoke('sync', ['cloud-now', null]).catch(() => {})
        })(),
        new Promise(r => setTimeout(r, 5000))
      ])
    }
    await invoke(op)
  } catch { closing = false; toast('Could not exit safely. Please try again.') }
}
document.addEventListener('mousedown', e => {
  if (e.button === 0 && e.target.closest('#drag,#mast,.bar,#selection') && !e.target.closest('button,input,select,#searchBar'))
    window.__TAURI__.window.getCurrentWindow().startDragging()
})
window.addEventListener('focus', () => { syncFailures = 0; scheduleSync(150) })
window.addEventListener('online', () => { syncFailures = 0; scheduleSync(250) })
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible') { syncFailures = 0; scheduleSync(200) }
  else schedulePollLoop()
})
setInterval(async () => {
  if (notes.some(n => n.deleted && n.modified <= Date.now()-30*86400000)) {
    notes = await api.list()
    if (inTrash && current && !notes.some(n=>n.id===current.id)) await home()
    else if (inTrash && !current) render()
  }
}, 60000)
