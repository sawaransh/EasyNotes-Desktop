const {
  app,
  BrowserWindow,
  ipcMain,
  dialog,
  shell,
  Menu,
  nativeTheme,
  nativeImage,
} = require('electron')
const { join } = require('node:path')
const fs = require('node:fs')
const { Library } = require('./library.cjs')
const { Host, addresses } = require('./sync.cjs')
const QRCode = require('qrcode')
const { Cloud, parseCode } = require('./cloud.cjs')
const { resolve } = require('node:path')

process.umask(0o077)
app.setName('Lilac Notes')
if (!app.requestSingleInstanceLock()) app.quit()
else app.whenReady().then(launch)

async function launch() {
  const library = new Library(join(app.getPath('userData'), 'library.db'))
  const win = new BrowserWindow({
    width: 1030,
    height: 766,
    minWidth: 390,
    minHeight: 470,
    titleBarStyle: process.platform === 'darwin' ? 'hiddenInset' : 'default',
    trafficLightPosition: { x: 16, y: 13 },
    backgroundColor: nativeTheme.shouldUseDarkColors ? '#17141d' : '#faf8fc',
    webPreferences: {
      preload: join(__dirname, 'preload.cjs'),
      sandbox: true,
      contextIsolation: true,
      nodeIntegration: false,
    },
  })
  app.on('second-instance', () => {
    win.restore()
    win.show()
  })
  app.on('window-all-closed', () => app.quit())
  win.webContents.on('will-navigate', (event) => event.preventDefault())
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }))
  win.webContents.session.setPermissionRequestHandler((_, __, cb) => cb(false))
  const send = (command) => {
    if (!win.isDestroyed()) win.webContents.send('command', command)
  }
  require('./updates.cjs').register({app,dialog,ipcMain},win)
  const host = new Host(library, (n) => send(n ? 'received' : 'synced'))
  const cloud = new Cloud(library, (changed) => send(changed ? 'received' : 'synced'))
  const setupPaths = [
    join(app.getPath('home'), 'Projects', 'LilacNotes', '.private', 'owner'),
    app.isPackaged
      ? resolve(process.resourcesPath, '../../../../../.private/owner')
      : resolve(__dirname, '../.private/owner'),
  ]
  const setup = () => setupPaths.find((p) => fs.existsSync(p))
  // Only the original owner can revoke a preconfigured legacy pairing.
  const owner = () => {
    if (library.get('selfHostOwner') || !setup()) return null
    const address = resolve(setup(), '../endpoint')
    if (!fs.existsSync(address) || fs.readFileSync(address, 'utf8').trim() !== cloud.config?.cloud) return null
    return fs.readFileSync(setup(), 'utf8').trim()
  }
  let delayed,
    changing = false,
    draining = false
  function queue(ms = 800) {
    if (!cloud.config) return
    clearTimeout(delayed)
    delayed = setTimeout(() => {
      if (!changing) {
        delayed = null
        cloud.sync()
      }
    }, ms)
  }
  const poll = setInterval(() => {
    if (!changing) cloud.sync()
  }, 15000)
  win.on('focus', () => queue(100))
  app.on('before-quit', () => {
    clearInterval(poll)
    clearTimeout(delayed)
    host.stop()
  })
  // The renderer flushes on beforeunload. Give a final queued edit a chance
  // to reach the relay, without trapping the user on a slow/offline connection.
  app.on('will-quit', (event) => {
    if (draining || !cloud.config || changing || (!delayed && !cloud.running)) return
    event.preventDefault()
    draining = true
    clearTimeout(delayed)
    const upload = delayed ? cloud.refresh() : cloud.running
    Promise.race([upload, new Promise((done) => setTimeout(done, 4000))])
      .finally(() => app.quit())
  })
  let starting = false
  async function start(address) {
    if (starting || !addresses().includes(address)) throw Error('Select a local Wi-Fi address.')
    starting = true
    try {
      await host.start(address)
    } finally {
      starting = false
    }
  }
  const saved = library.get('address')
  if (!cloud.config && saved && addresses().includes(saved)) {
    try {
      await start(saved)
    } catch {
      /* User can retry from Device sync. */
    }
  }
  ipcMain.on('library', (event, action, note) => {
    try {
      if (action === 'list') event.returnValue = library.all()
      else if (action === 'reorder') event.returnValue = library.reorder(note)
      else if (action === 'save') event.returnValue = library.save(note)
      else if (action === 'add')
        event.returnValue = library.add({ title: '', body: '', created: Date.now(), pinned: false })
      else event.returnValue = null
      if (action === 'save' || action === 'add' || action === 'reorder') queue()
    } catch {
      event.returnValue = null
    }
  })
  ipcMain.handle('sync', async (_, action, address) => {
    if (!['status', 'show'].includes(action)) {
      if (changing) throw Error('Sync setup is busy.')
      changing = true
      try {
        if (action === 'self-create') {
          if (!address?.server) throw Error('Enter your own server.')
          await cloud.create(address.owner, address.server)
        }
        if (action === 'cloud-join') {
          const { cloud: server } = parseCode(address)
          const { response } = await dialog.showMessageBox(win, {
            type: 'question',
            buttons: ['Cancel', 'Pair and sync'],
            defaultId: 0, cancelId: 0,
            message: 'Merge regular notes with this library?',
            detail: 'Server: ' + new URL(server).host + '\nOnly pair using a code from your own device. Anyone with this code can read and edit your synced notes.',
          })
          if (response !== 1) return { canceled: true }
          await cloud.join(address)
        }
        if (action === 'cloud-stop') await cloud.disconnect(owner())
        if (action === 'cloud-now') {
          clearTimeout(delayed)
          delayed = null
          await cloud.refresh()
        }
        if (cloud.config && library.get('address')) host.stop(true)
        if (action === 'enable') {
          if (cloud.config) throw Error('Disconnect cloud sync first.')
          await start(address)
        }
      } finally {
        changing = false
      }
    }
    if (action === 'disable') host.stop(true)
    const pairing = cloud.config || host.pairing
    const code = !['status', 'cloud-now'].includes(action) && pairing ? JSON.stringify(pairing) : ''
    return {
      cloud: !!cloud.config,
      server: cloud.config && new URL(cloud.config.cloud).host,
      owner: library.get('cloudOwner') === 'yes',
      error: cloud.config ? cloud.error : '',
      addresses: addresses(),
      address: host.pairing?.address,
      configured: !!library.get('address'),
      last: Number(library.get(cloud.config ? 'cloudLast' : 'last')) || null,
      code,
      qr:
        code && action !== 'status'
          ? await QRCode.toDataURL(code, { margin: 2, width: 264 })
          : null,
    }
  })
  ipcMain.handle('import', async () => {
    const result = await dialog.showOpenDialog(win, {
      title: 'Import notes',
      properties: ['openFile', 'multiSelections'],
      filters: [
        {
          name: 'Markdown, text or Lilac Notes backup',
          extensions: ['md', 'markdown', 'txt', 'zip'],
        },
      ],
    })
    if (result.canceled) return null
    const count = library.import(result.filePaths)
    queue()
    return count
  })
  ipcMain.handle('export-all', async () => {
    const { zipSync, strToU8 } = require('fflate')
    const output = await dialog.showSaveDialog(win, {
      defaultPath: 'Lilac Notes.zip',
      filters: [{ name: 'ZIP', extensions: ['zip'] }],
    })
    if (output.canceled) return false
    const files = {}
    for (const n of library.all().filter((n) => !n.deleted)) {
      const name = (n.title || 'Untitled').replace(/[^\p{L}\p{N} _-]/gu, '_').slice(0, 80)
      let filename = name + '.md',
        index = 1
      while (files[filename]) filename = name + ' (' + ++index + ').md'
      files[filename] = strToU8(n.body)
    }
    fs.writeFileSync(output.filePath, zipSync(files))
    return true
  })
  ipcMain.handle('export', async (_, id) => {
    const note = library.all().find((n) => n.id === id)
    if (!note) return
    const name = (note.title || 'Untitled').replace(/[^\p{L}\p{N} _-]/gu, '_').slice(0, 100)
    const target = await dialog.showSaveDialog(win, {
      defaultPath: name + '.md',
      filters: [{ name: 'Markdown', extensions: ['md'] }],
    })
    if (!target.canceled) fs.writeFileSync(target.filePath, note.body)
  })
  const media = join(app.getPath('userData'), 'attachments')
  ipcMain.handle('pick-photo', async () => {
    const choice = await dialog.showOpenDialog(win, {
      properties: ['openFile'],
      filters: [{ name: 'Images', extensions: ['png', 'jpg', 'jpeg', 'webp'] }],
    })
    if (choice.canceled) return null
    return saveImage(nativeImage.createFromPath(choice.filePaths[0]))
  })
  ipcMain.handle('paste-photo', (_, bytes) => {
    if (!(bytes instanceof Uint8Array) || bytes.length > 15 * 1024 ** 2) throw Error('Invalid image')
    return saveImage(nativeImage.createFromBuffer(Buffer.from(bytes)))
  })
  function saveImage(image) {
    if (image.isEmpty()) throw Error('Cannot load image')
    fs.mkdirSync(media, { recursive: true })
    const id = require('node:crypto').randomUUID()
    fs.writeFileSync(join(media, id + '.png'), image.toPNG())
    return id
  }
  ipcMain.handle('photo', async (_, id) => {
    if (!/^[a-f0-9-]{36}$/.test(id)) return null
    const path = join(media, id + '.png')
    if (!fs.existsSync(path)) return null
    return nativeImage.createFromPath(path).toDataURL()
  })
  ipcMain.on('protection', (_, enabled) => win.setContentProtection(!!enabled))
  ipcMain.handle('link', async (_, href) => {
    const url = new URL(href)
    if (['https:', 'http:'].includes(url.protocol)) await shell.openExternal(url.href)
  })
  const item = (label, accelerator, id) => ({ label, accelerator, click: () => send(id) })
  Menu.setApplicationMenu(
    Menu.buildFromTemplate([
      ...(process.platform === 'darwin' ? [{ role: 'appMenu' }] : []),
      {
        label: 'File',
        submenu: [
          item('New Note', 'CmdOrCtrl+N', 'newNote'),
          item('Import…', 'CmdOrCtrl+O', 'importNotes'),
          item('Export Markdown…', 'CmdOrCtrl+Shift+S', 'exportNote'),
          { type: 'separator' },
          { role: 'close' },
        ],
      },
      { role: 'editMenu' },
      {
        label: 'View',
        submenu: [
          item('Refresh Notes', 'CmdOrCtrl+R', 'refresh'),
          item('Search', 'CmdOrCtrl+F', 'search'),
          item('Toggle Preview', 'CmdOrCtrl+Shift+P', 'preview'),
          item('Settings', 'CmdOrCtrl+,', 'settings'),
          item('Device Sync', 'CmdOrCtrl+Shift+,', 'sync'),
          { type: 'separator' },
          { role: 'resetZoom' },
          { role: 'zoomIn' },
          { role: 'zoomOut' },
          { role: 'togglefullscreen' },
        ],
      },
      { role: 'windowMenu' },
    ]),
  )
  await win.loadFile(join(__dirname, 'index.html'))
  queue(0)
}
