const { contextBridge, ipcRenderer } = require('electron')
contextBridge.exposeInMainWorld('notesAPI', {
  mac: process.platform === 'darwin',
  updates: (manual,automatic) => ipcRenderer.invoke('updates',manual,automatic),
  list: () => ipcRenderer.sendSync('library', 'list'),
  add: () => ipcRenderer.sendSync('library', 'add'),
  reorder: rows => ipcRenderer.sendSync("library", "reorder", rows),
  save: (note) => ipcRenderer.sendSync('library', 'save', note),
  pastePhoto: bytes => ipcRenderer.invoke('paste-photo', bytes),
  pickPhoto: () => ipcRenderer.invoke('pick-photo'),
  photo: (id) => ipcRenderer.invoke('photo', id),
  protect: (enabled) => ipcRenderer.send('protection', enabled),
  sync: (action, address) => ipcRenderer.invoke('sync', action, address),
  importFiles: () => ipcRenderer.invoke('import'),
  exportAll: () => ipcRenderer.invoke('export-all'),
  exportFile: (id) => ipcRenderer.invoke('export', id),
  link: (href) => ipcRenderer.invoke('link', href),
  command: (callback) => ipcRenderer.on('command', (_, id) => callback(id)),
})
