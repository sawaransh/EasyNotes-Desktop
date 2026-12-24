const root = document.documentElement
const systemDark = matchMedia('(prefers-color-scheme: dark)')
let syncLabel = 'Set up sync'
const palette = [
  '',
  '#d4b4f5',
  '#fbd9d4',
  '#fce38a',
  '#fbffb1',
  '#f08a5d',
  '#ea5455',
  '#ff2e63',
  '#609966',
  '#557153',
  '#00adb5',
  '#3f72af',
  '#950101',
  '#222831',
]
$('layoutToggle').onclick = () => {
  change('grid', !prefs.grid)
  layout()
}
function appearance() {
  $('layoutToggle').firstChild.textContent = prefs.grid ? 'view_list' : 'grid_view'
  $('layoutToggle').title = prefs.grid ? 'Switch to list' : 'Switch to grid'
  const dark = prefs.system ? systemDark.matches : prefs.dark
  root.classList.toggle('mac', api.mac)
  root.classList.toggle('dark', dark)
  root.classList.toggle('amoled', !!prefs.amoled)
  root.classList.toggle('black', !!(prefs.amoled && prefs.black))
  root.style.setProperty('--radius', prefs.radius + 'px')
  root.style.setProperty('--font', prefs.font + 'px')
  root.style.setProperty('--note', prefs.mono ? 'ui-monospace,monospace' : 'Roboto,sans-serif')
  $('editor').classList.toggle('minimal', !!prefs.minimal)
  $('home').classList.toggle('wide', !!prefs.wide)
  const tint = prefs.accent
  for (const key of ['primary', 'on', 'card', 'bg', 'low', 'high'])
    root.style.removeProperty('--' + key)
  if (tint) {
    const base = getComputedStyle(root)
    for (const key of ['card', 'bg', 'low', 'high']) {
      if (dark && prefs.amoled && (key !== 'card' || prefs.black)) continue
      const value = base.getPropertyValue('--' + key)
      root.style.setProperty(
        '--' + key,
        'color-mix(in srgb,' + value + ',' + tint + ' ' + (key === 'bg' ? 3 : 8) + '%)',
      )
    }
    root.style.setProperty(
      '--primary',
      'color-mix(in srgb,' + tint + ',' + (dark ? 'white 57%' : 'black 45%') + ')',
    )
    if (dark) root.style.setProperty('--on', '#202129')
  }
  api.protect(!!prefs.protect)
}
function change(key, value) {
  prefs[key] = value
  remember('appearance', JSON.stringify(prefs))
  appearance()
}
systemDark.onchange = appearance
function slider(key, title, min, max) {
  const el = make('div'),
    input = make('input'),
    out = make('output')
  input.type = 'range'
  input.min = min
  input.max = max
  input.value = out.textContent = prefs[key]
  input.oninput = () => (out.textContent = input.value)
  el.append(input, out)
  modal(title, el, 'Apply', () => {
    change(key, Number(input.value))
    settingsPage('colors', true)
  })
}
function swatches() {
  const holder = make('div')
  holder.id = 'swatches'
  for (const color of palette) {
    const b = make('button')
    b.style.background = color || '#70538f'
    b.title = color || 'Default'
    if (color === (prefs.accent || '')) b.append(make('i', '', 'check'))
    b.onclick = () => {
      change('accent', color)
      $('modal').close()
    }
    holder.append(b)
  }
  modal('Accent Color', holder)
}
function information() {
  const el = make('div')
  const img = make('img')
  img.id = 'aboutIcon'
  img.src = 'mark.svg'
  const link = make('button', '', 'Support')
  link.onclick = () => { link.closest('dialog')?.close(); settingsPage('support') }
  el.append(
    img,
    make('p', '', 'Lilac Notes ' + boot.version),
    make(
      'p',
      '',
      'GPL-3.0-or-later',
    ),
    link,
  )
  const credits = make('button', '', 'Open-source notices')
  credits.onclick = () => api.link('https://github.com/sawaransh/LilacNotes/blob/main/NOTICE.md')
  el.append(credits)
  modal('About', el)
}
function settingsPage(page = 'settings', keep = false) {
  screen('preferences')
  const content = $('options')
  const scroll = content.scrollTop
  content.replaceChildren()
  $('return').onclick = () => (page === 'settings' ? home() : settingsPage())
  const headings = {
    settings: 'Settings',
    updates: 'Updates',
    colors: 'Colors & Styles',
    behavior: 'Behavior',
    support: 'Support Lilac Notes',
    privacy: 'Privacy',
    backup: 'Backup',
  }
  $('heading').textContent = headings[page]
  const group = (...items) => {
    const block = make('div', 'block')
    for (const entry of items.filter(Boolean)) {
      const [icon, title, description, action] = entry
      const b = make('button', 'setting')
      const text = make('span', 'text', title)
      const glyph = make('i', '', icon)
      if (description)
        text.append(make('small', title === 'Device sync' ? 'sync-label' : '', description))
      if (page === 'settings') b.append(glyph, text, make('i','','chevron_right'))
      else {
        b.classList.add('sub')
        b.append(glyph, text)
        if (typeof action === 'string') {
          b.setAttribute('role', 'switch')
          b.setAttribute('aria-checked', String(!!prefs[action]))
          b.append(make('span', 'switch'))
        } else b.append(make('i', '', 'chevron_right'))
      }
      b.onclick = () => {
        if (typeof action === 'function') return action()
        const next = !prefs[action]
        change(action, next)
        b.setAttribute('aria-checked', String(next))
        if (action === 'system' || action === 'amoled') {
          settingsPage(page, true)
          const replacement = [...content.querySelectorAll('.setting')].find(el => el.querySelector('.text')?.firstChild?.textContent === title)
          replacement?.focus({preventScroll:true})
        }
      }
      block.append(b)
    }
    content.append(block)
  }
  if (page === 'settings') {
    const brand = make('div','identity')
    const img = make('img')
    img.src = 'mark.svg'
    img.alt = ''
    const buttons = make('div','identity-actions')
    for (const [label, icon, url] of [
      ['Support', 'favorite_border', null],
      ['Feedback', 'chat_bubble_outline', 'https://github.com/sawaransh/LilacNotes/issues/new'],
    ]) {
      const b = make('button')
      b.append(make('i','',icon),label)
      b.onclick = () => url ? api.link(url) : settingsPage('support')
      buttons.append(b)
    }
    brand.append(img,make('strong','','Lilac Notes'),buttons)
    content.append(brand)
    content.append(make('h2','sectionTitle','Settings'))
    group(
      ['palette', 'Colors & Styles', 'Themes • Size • Font', () => settingsPage('colors')],
      ['text_fields', 'Behavior', 'Markdown • Editing • Preview', () => settingsPage('behavior')],
    )
    content.append(make('h2','sectionTitle','Data & backup'))
    group(
      ['cloud', 'Device sync', syncLabel, showSync],
      ['backup', 'Backup', 'Import • Export', () => settingsPage('backup')],
      ['privacy_tip', 'Privacy', 'Screen protection', () => settingsPage('privacy')],
      ['delete_outline', 'Trash', 'Automatically deleted after 30 days', async () => {
        notes = await api.list()
        inTrash = true
        home(true)
      }],
      ['widgets', 'Quick note widget', 'Keep a note and quick actions on top', () => invoke('widget')],
    )
    content.append(make('h2','sectionTitle','About & updates'))
    group(['system_update_alt', 'Updates', 'Check for a new version', () => settingsPage('updates')],
      ['info', 'About', 'Version • Support • License', information])
  } else if (page === 'updates') {
    group(['refresh','Check for updates','Installed version ' + boot.version,()=>checkUpdates(true)],
      ['schedule','Check daily on launch','Check GitHub for stable releases','updateChecks'],
      ['download','Download updates automatically','Ask before installing','autoDownload'])
  } else if (page === 'colors') {
    group(['filter_none', 'Minimalistic Mode', 'Use a compact editor toolbar', 'minimal'])
    group(
      ['brightness_auto', 'System Theme', 'Adapt app theme based on system settings', 'system'],
      !prefs.system && ['dark_mode', 'Dark Theme', 'Use dark colors', 'dark'],
      ['palette', 'Accent Color', 'Choose a custom accent color for the theme', swatches],
      ['brightness_3', 'Amoled Colors', 'Use black color for background', 'amoled'],
      prefs.amoled && [
        'contrast',
        'Extreme Amoled Mode',
        'Use black note cards with outlines',
        'black',
      ],
    )
    group(
      [
        'rounded_corner',
        'Radius',
        'Customize border radius',
        () => slider('radius', 'Radius', 0, 40),
      ],
      ['grid_view', 'Grid view', 'Switch between grid and single column', 'grid'],
      ['sort', 'Sort Descending', 'Sort notes by their creation time', 'descending'],
    )
    group(
      ['search', 'Scale Search Bar Width', 'Make search bar match width of notes', 'wide'],
      [
        'text_fields',
        'Font Size',
        'Change the size of text in notes',
        () => slider('font', 'Font Size', 12, 28),
      ],
      ['font_download', 'Monospace Font', 'Use fixed-width text in notes', 'mono'],
    )
  } else if (page === 'behavior') {
    group(
      ['text_fields', 'Markdown', 'Format notes and show the editing toolbar', 'markdown'],
      ['edit', 'Always open in edit mode', 'Start editing when you open a note', 'edit'],
      ['title', 'Show only title', 'Hide descriptions on cards with a title', 'onlyTitle'],
      [
        'swipe',
        'Disable swipe in edit mode',
        'Use the pencil and eye buttons to switch views',
        'noSwipe',
      ],
    )
  } else if (page === 'support') {
    const box = make('div','identity')
    const qr = make('img')
    qr.src = 'support_qr.png'
    qr.alt = 'UPI code for Sawaransh Mittal'
    qr.style.cssText = 'width:200px;height:200px;border-radius:0'
    box.append(make('strong','','Your support helps keep Lilac Notes free.'),qr,
      make('p','','Scan with a UPI app and verify the recipient is Sawaransh Mittal.'))
    content.append(box)
    group(['content_copy','Copy UPI ID','mittal.sawaransh@okicici',async () => {
      await api.copy('mittal.sawaransh@okicici')
      toast('UPI ID copied')
    }],['open_in_new','Buy Me a Coffee','Support development',()=>api.link('https://buymeacoffee.com/sawaransh')])
    content.append(make('h2','sectionTitle','Other ways to help'))
    group(['star','Star the project on GitHub','Lilac Notes',()=>api.link('https://github.com/sawaransh/LilacNotes')],
      ['edit','Share feedback','Open a GitHub issue',()=>api.link('https://github.com/sawaransh/LilacNotes/issues/new')])
  } else if (page === 'privacy') {
    group([
      'security',
      'Screen Protection',
      'Request screen capture protection from the operating system',
      'protect',
    ])
    content.append(
      make(
        'p',
        '',
        'Screen capture protection depends on macOS and the recording app. Android vault entries stay on your phone.',
      ),
    )
  } else if (page === 'backup') {
    group(
      ['folder_open', 'Open Markdown folder', 'One readable .md file per note. Files follow deletions. Keep a separate backup.', async () => {
        try { await api.markdownFolder() } catch { toast('Could not open the Markdown folder.') }
      }],
      ['sync', 'Read changes from Markdown', 'Merge edits from existing files. Keep the original filenames.', async () => {
        try {
          if (!await flush()) return
          const changed = await api.readMarkdown()
          if (changed) { notes = await api.list(); render(); scheduleSync(0) }
          toast(changed ? 'Updated ' + changed + ' notes.' : 'No file edits found.')
        } catch { toast('Could not read the Markdown folder.') }
      }],
      [
        'cloud_download',
        'Import notes',
        'Markdown, text or unpassworded Android v4/v5 backup ZIP',
        importNotes,
      ],
      [
        'file_download',
        'Export notes',
        'Markdown ZIP, single .md file or JSON archive',
        () => openExportSheet(null),
      ],
    )
    content.append(
      make(
        'p',
        '',
        'The ZIP includes Markdown files and referenced Mac images. Review pending edits before exporting. Keep a separate backup of your profile.',
      ),
    )
  }
  content.scrollTop = keep ? scroll : 0
  if (!keep && effects())
    content.animate([{ opacity: 0, transform: 'translateX(30px)' }, {}], {
      duration: 190,
      easing: 'ease-out',
    })
}
$('settings').onclick = () => settingsPage()
const dialog = $('syncDialog')
let pairing = ''
let syncState,
  revealing = false
function selectSyncTab(name) {
  const tabs = [...$('syncTabs').querySelectorAll('[data-tab]')]
  const idx = Math.max(0, tabs.findIndex(t => t.dataset.tab === name))
  $('syncTabs').dataset.active = String(idx)
  for (const tab of tabs) {
    tab.setAttribute('aria-selected', String(tab.dataset.tab === name))
  }
  for (const pane of dialog.querySelectorAll('.sync-pane')) {
    pane.hidden = pane.dataset.pane !== name
  }
}
for (const tab of $('syncTabs').querySelectorAll('[data-tab]')) {
  tab.onclick = () => selectSyncTab(tab.dataset.tab)
}
async function status(action = 'status') {
  const state = await api.sync(
    action,
    action === 'self-create'
      ? { server: $('serverUrl').value.trim(), owner: $('serverOwner').value.trim() }
      : action === 'gdrive-connect'
        ? { clientId: $('gdriveClientId').value.trim(), clientSecret: $('gdriveClientSecret').value.trim() }
        : action === 'cloud-join' ? $('joinCode').value.trim() : $('address').value,
  )
  if (state.canceled) return state
  $('refresh').hidden = true
  const remote = !!(state.cloud || state.gdrive)
  updateSyncBadge(remote ? (state.error ? 'error' : 'synced') : 'idle', state.error || '')
  const time = state.last ? new Date(state.last).toLocaleString() : 'Waiting for first sync'
  syncLabel = state.gdrive
    ? state.error
      ? 'Google Drive • Retry pending'
      : 'Google Drive • ' + (state.gdriveEmail || time)
    : state.cloud
      ? state.error
        ? 'Relay • Retry pending'
        : 'Relay • ' + time
      : state.address
        ? state.last
          ? 'Wi-Fi • ' + time
          : 'Waiting for device'
        : state.configured
          ? 'Reconnect Wi-Fi'
          : 'Set up sync'
  const sub = $('options').querySelector('.sync-label')
  if (sub) sub.textContent = syncLabel
  $('cloudStatus').textContent = state.error || 'Last synced ' + time
  if (action === 'status' || action === 'cloud-now' || action === 'gdrive-now') return state
  syncState = state
  $('cloudActions').hidden = !remote
  $('syncTabs').hidden = remote
  $('cloudDescription').hidden = !remote
  $('cloudDescription').textContent = state.gdrive
    ? 'Syncing seamlessly via Google Drive' + (state.gdriveEmail ? ' (' + state.gdriveEmail + ')' : '') + '. Press ' + (api.mac ? '⌘R' : 'Ctrl+R') + ' anytime to refresh.'
    : state.cloud
      ? 'Encrypted sync via ' + state.server + '. Press ' + (api.mac ? '⌘R' : 'Ctrl+R') + ' anytime to refresh.'
      : ''
  $('gdriveCreds').hidden = !!state.gdriveHasDefault
  if (remote) {
    $('gdriveSection').hidden = true
    $('selfSection').hidden = true
    $('local').hidden = true
  } else {
    selectSyncTab(state.configured ? 'wifi' : ($('syncTabs').querySelector('[aria-selected="true"]')?.dataset.tab || 'gdrive'))
  }
  $('address').replaceChildren(...state.addresses.map((ip) => new Option(ip, ip)))
  if (state.address) $('address').value = state.address
  $('enable').hidden = !!state.address
  $('enable').disabled = !state.addresses.length
  $('disable').hidden = !remote && !state.configured
  $('disable').textContent = state.gdrive
    ? 'Sign out of Google Drive'
    : state.cloud
      ? state.owner
        ? 'Delete cloud copy & revoke'
        : 'Disconnect this Mac'
      : 'Stop Wi-Fi sync'
  $('showCode').hidden = state.gdrive || (!state.cloud && !state.address)
  $('verification').textContent = state.verification
  pairing = state.code
  if (state.qr) $('qr').src = state.qr
  revealing = !!pairing
  reveal()
  $('syncInfo').textContent =
    state.error ||
    (!remote && !state.addresses.length ? 'Local Wi-Fi sync requires a private Wi-Fi network.' : '')
}
let hideCodeTimer
function reveal() {
  clearTimeout(hideCodeTimer)
  if (revealing) hideCodeTimer = setTimeout(() => {revealing=false;reveal()},90000)
  else {
    pairing = ''
    $('qr').removeAttribute('src')
    $('verification').textContent = ''
    if (syncState) {syncState.code = ''; syncState.qr = null}
  }
  $('pair').hidden = !revealing || !pairing
  $('showCode').textContent = revealing ? 'Hide pairing code' : 'Show pairing code'
}
$('showCode').onclick = () => {
  if (!revealing) return status('reveal')
  revealing = false
  reveal()
}
$('address').onchange = () => {
  $('pair').hidden = true
  $('enable').hidden = false
}
const showSync = async () => {
  await status('show')
  dialog.showModal()
}
$('close').onclick = () => dialog.close()
dialog.onclose = () => {
  pairing = ''
  revealing = false
  clearTimeout(hideCodeTimer)
  syncState = null
  $('serverOwner').value = ''
  $('joinCode').value = ''
  $('qr').removeAttribute('src')
}
$('copy').onclick = async () => {
  await api.copy(pairing)
  $('syncInfo').textContent = 'Private pairing code copied.'
}
async function perform(action) {
  const buttons = [...dialog.querySelectorAll('button:not(#close)')]
  buttons.forEach((b) => (b.disabled = true))
  $('syncInfo').textContent = 'Connecting…'
  try {
    const result = await status(action)
    if (action === 'cloud-now' || result?.canceled)
      $('syncInfo').textContent = ''
    $('serverOwner').value = ''
    $('joinCode').value = ''
  } catch {
    $('syncInfo').textContent =
      'Connection failed. Check your network and pairing code, then retry. Local notes are unchanged.'
  } finally {
    buttons.forEach((b) => (b.disabled = false))
    $('enable').disabled = !$('address').options.length
  }
}
async function refreshNotes() {
  const button = $('refresh')
  const pill = $('syncPill')
  if (button.disabled || pill.disabled || !await flush()) return
  if (!cloudEnabled) return showSync()
  button.disabled = pill.disabled = true
  updateSyncBadge('syncing')
  try {
    const state = await status('cloud-now')
    if (!state.error && current && !reading && !dirty && current.rev) {
      const fresh = (await api.list()).find((n) => n.id === current.id)
      if (fresh?.deleted) home()
      else if (fresh && fresh.rev !== current.rev) openNote(fresh)
    }
    toast(state.error || 'Notes synced')
  } catch {
    updateSyncBadge('error', 'Offline · retrying automatically')
    toast('Could not refresh. Try again.')
  } finally {
    button.disabled = pill.disabled = false
  }
}
$('refresh').onclick = refreshNotes
$('gdriveConnect').onclick = () => perform('gdrive-connect')
$('selfCreate').onclick = () => perform('self-create')
$('joinCloud').onclick = () => perform('cloud-join')
$('syncNow').onclick = () => perform('cloud-now')
$('enable').onclick = () => perform('enable')
$('disable').onclick = () => {
  if (syncState?.gdrive) return perform('gdrive-stop')
  if (!syncState?.cloud) return perform('disable')
  if (!syncState.owner) return perform('cloud-stop')
  modal(
    'Delete the cloud copy?',
    'This stops cloud sync for all paired devices. Notes already on your devices stay there. Changes you have not downloaded may be lost.',
    'Delete',
    () => perform('cloud-stop'),
  )
}
appearance()
await home()
await status().catch(() => toast('Sync settings unavailable. Local notes are still available.'))
await invoke('ready')
scheduleSync(0)

async function checkUpdates(manual) {
  if (manual) toast('Checking GitHub…')
  remember('lastUpdateCheck',String(Date.now()))
  const result = await api.updates(manual,!!prefs.autoDownload)
  if (manual && result) toast(result)
}
if (prefs.updateChecks === undefined) prefs.updateChecks = true
if (prefs.updateChecks && Date.now()-Number(boot.lastUpdateCheck)>86400000)
  checkUpdates(false)
