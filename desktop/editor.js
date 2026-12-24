const tools = [
  [
    ['format_list_bulleted', 'Bullet List', '- '],
    ['check_box', 'Checkbox', '- [ ] '],
    ['image', 'Insert Image'],
  ],
  [
    ['format_bold', 'Bold', '**', '**'],
    ['title', 'Header', '# '],
    ['format_italic', 'Italic', '*', '*'],
  ],
  [
    ['strikethrough_s', 'Strikethrough', '~~', '~~'],
    ['highlight', 'Highlight', '==', '=='],
    ['code', 'Code Block', '```\n', '\n```'],
  ],
  [
    ['format_underlined', 'Underline', '_', '_'],
    ['format_quote', 'Quote', '> '],
  ],
]
async function insert([icon, , prefix, suffix]) {
  const id = current.id
  if (icon === 'image') {
    try {
      const key = await api.pickPhoto()
      if (!key || id !== current?.id) return
      prefix = '![Image](attachments/' + key + '.png)'
    } catch {
      toast('Unable to read image.')
      return
    }
  }
  body.focus()
  const start = body.selectionStart,
    end = body.selectionEnd
  const selection = body.value.slice(start, end)
  if (!suffix && start && body.value[start - 1] !== '\n' && start === end) prefix = '\n' + prefix
  document.execCommand('insertText', false, prefix + selection + (suffix || ''))
  if (suffix) body.setSelectionRange(start + prefix.length, end + prefix.length)
}
function toolbar() {
  const active = document.activeElement === body && !reading && current
  $('undo').hidden = $('redo').hidden = !active
  $('format').hidden = !active || !prefs.markdown
  if (!active) return
  $('undo').disabled = !document.queryCommandEnabled('undo')
  $('redo').disabled = !document.queryCommandEnabled('redo')
  if ($('format').dataset.page === String(formatPage)) return
  $('format').dataset.page = formatPage
  $('format').replaceChildren()
  function tool(icon, title, fn, disabled) {
    const b = make('button')
    b.append(make('i', '', icon))
    b.title = title
    b.onmousedown = (e) => e.preventDefault()
    b.onclick = fn
    b.disabled = !!disabled
    $('format').append(b)
  }
  tool(
    'arrow_back_ios_new',
    'Previous',
    () => {
      formatPage--
      toolbar()
    },
    formatPage === 0,
  )
  for (const item of tools[formatPage]) tool(item[0], item[1], () => insert(item))
  tool(
    'arrow_forward_ios',
    'Next',
    () => {
      formatPage++
      toolbar()
    },
    formatPage === tools.length - 1,
  )
}
for (const key of ['undo', 'redo']) {
  $(key).onmousedown = (e) => e.preventDefault()
  $(key).onclick = () => {
    body.focus()
    document.execCommand(key)
    toolbar()
  }
}
body.onfocus = body.onblur = () => requestAnimationFrame(toolbar)
let beforeBody = null,
  beforeId = null,
  renumbering = false
body.addEventListener('beforeinput', () => {
  if (!renumbering) {
    beforeBody = body.value
    beforeId = current?.id
  }
})
body.oninput = (e) => {
  const prev = beforeBody !== null && beforeId === current?.id ? beforeBody : current?.body
  beforeBody = beforeId = null
  if (
    !renumbering &&
    prefs.markdown &&
    !e?.isComposing &&
    e?.inputType !== 'historyUndo' &&
    e?.inputType !== 'historyRedo' &&
    typeof prev === 'string'
  ) {
    const op = renumberList(prev, body.value, body.selectionStart)
    if (op) {
      renumbering = true
      try {
        body.setSelectionRange(op.start, op.end)
        if (!document.execCommand('insertText', false, op.replace)) body.value = op.text
        body.setSelectionRange(op.cursor, op.cursor)
      } finally {
        renumbering = false
      }
    }
  }
  edit()
}
body.onkeydown = (e) => {
  if (!prefs.markdown) return
  if (e.key === 'Enter' && !e.isComposing && !e.shiftKey && !e.metaKey && !e.ctrlKey && !e.altKey &&
      body.selectionStart === body.selectionEnd) {
    const op = listEdit(body.value, body.selectionStart)
    if (!op) return
    e.preventDefault()
    body.setSelectionRange(op.start, body.selectionStart)
    document.execCommand(op.insert ? 'insertText' : 'delete', false, op.insert)
  }
  if (e.metaKey || e.ctrlKey) {
    const item = { b: tools[1][0], i: tools[1][2], u: tools[3][0] }[e.key.toLowerCase()]
    if (item) {
      e.preventDefault()
      insert(item)
    }
  }
}
let dx = 0,
  last = 0,
  locked = false
$('page').addEventListener(
  'wheel',
  (e) => {
    if (inTrash || prefs.noSwipe || Math.abs(e.deltaX) <= Math.abs(e.deltaY) || e.ctrlKey) return
    if (e.target.closest('pre')?.scrollWidth > e.target.clientWidth) return
    if (e.timeStamp - last > 250) {
      dx = 0
      locked = false
    }
    last = e.timeStamp
    if (locked) return
    dx += e.deltaX
    if ((dx > 90 && !reading) || (dx < -90 && reading)) {
      locked = true
      mode(!reading)
    }
  },
  { passive: true },
)

function escape() {
  if (!$('menu').hidden) {
    $('menu').hidden = true
    return
  }
  if (current) {
    home()
    return
  }
  if (!$('preferences').hidden) {
    $('return').click()
    return
  }
  if (selected.size || inTrash) {
    $('cancel').click()
    return
  }
  if ($('search').value) $('clear').click()
  else $('search').blur()
}
document.addEventListener('keydown', (e) => {
  if (document.querySelector('dialog[open]')) return
  if (e.key === 'Escape') {
    e.preventDefault()
    escape()
    return
  }
  if (!current && !$('home').hidden && document.activeElement !== $('search')) {
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'a') {
      e.preventDefault()
      $('all').click()
    }
    if (selected.size && !inTrash && ['Backspace', 'Delete'].includes(e.key)) $('trash').click()
  }
  if (current && (e.ctrlKey || e.metaKey)) {
    if (e.key === 'Enter') {
      e.preventDefault()
      home()
    }
    if (e.key.toLowerCase() === 's' && !e.shiftKey) {
      e.preventDefault()
      flush()
    }
  }
})
let zoom = 1
await api.command(async (id) => {
  if (id === 'quit' || id === 'install') return quit(id)
  if (id === 'widget') return invoke('widget')
  if (id.startsWith('jump:')) {
    if (!await flush()) return
    notes = await api.list()
    inTrash = false
    await openNote(notes.find(n => !n.deleted && n.id === id.slice(5)))
    if (id === 'jump:list' && current) {
      body.value = '- [ ] '
      body.focus()
      body.setSelectionRange(6,6)
    }
    return
  }
  if (['zoomIn','zoomOut','resetZoom'].includes(id)) {
    zoom = id === 'resetZoom' ? 1 : Math.max(.7,Math.min(1.8,zoom + (id === 'zoomIn' ? .1 : -.1)))
    document.documentElement.style.zoom = zoom
    return layout()
  }
  if (id === 'downloading') return toast('Downloading and verifying update…')
  if (id === 'received' || id === 'synced') {
    status()
    if (id === 'synced' || !await flush()) return
    notes = await api.list()
    if (current && (reading || !dirty && !writing)) {
      const fresh = notes.find((n) => n.id === current.id)
      if (fresh && fresh.deleted !== inTrash) home()
      else if (fresh && fresh.rev !== current.rev) { const wasReading = reading; await openNote(fresh); if (!wasReading) await mode(false,false) }
    } else if (!$('home').hidden) render()
    return
  }
  if (document.querySelector('dialog[open]')) return
  switch (id) {
    case 'refresh':
      refreshNotes()
      break
    case 'search':
      if (await flush()) {
        inTrash = false
        await home()
        $('search').focus()
      }
      break
    case 'newNote':
      $('newNote').click()
      break
    case 'exportAll':
      openExportSheet(null)
      break
    case 'exportNote':
      if (current) $('exportNote').click()
      break
    case 'preview':
      if (current && !inTrash) mode(!reading)
      break
    case 'sync':
      showSync()
      break
    case 'settings':
      if (await flush()) {
        current = null
        inTrash = false
        settingsPage()
      }
      break
    case 'importNotes':
      importNotes()
  }
})

// Material touch feedback follows the press origin, including on the card grid.
document.addEventListener(
  'pointerdown',
  (event) => {
    const target = event.target.closest('button,.card')
    if (!target || !effects() || event.button !== 0 || event.target.matches('input')) return
    const rect = target.getBoundingClientRect()
    const x = event.clientX - rect.left,
      y = event.clientY - rect.top
    const radius = Math.hypot(Math.max(x, rect.width - x), Math.max(y, rect.height - y))
    const wave = make('span', 'ripple')
    wave.setAttribute('aria-hidden', 'true')
    wave.style.cssText =
      'left:' + x + 'px;top:' + y + 'px;width:' + 2 * radius + 'px;height:' + 2 * radius + 'px'
    target.append(wave)
    wave.animate(
      [
        { opacity: 0.13, transform: 'translate(-50%,-50%) scale(0)' },
        { opacity: 0, transform: 'translate(-50%,-50%) scale(1)' },
      ],
      { duration: 380, easing: 'ease-out' },
    ).onfinish = () => wave.remove()
  },
  true,
)

body.addEventListener('paste', async event => {
  if (!prefs.markdown || !current || reading || inTrash) return
  const file = Array.from(event.clipboardData.files).find(f => f.type.startsWith('image/'))
  if (!file) return
  event.preventDefault()
  if (file.size > 15 * 1024 ** 2) return toast('Images must be 15 MB or smaller.')
  const { id } = current
  const { selectionStart: start, selectionEnd: end, value } = body
  try {
    const key = await api.pastePhoto(new Uint8Array(await file.arrayBuffer()))
    if (current?.id !== id || reading || body.value !== value || document.activeElement !== body)
      return toast('Editor changed. Paste the image again.')
    body.setSelectionRange(start, end)
    const before = start && value[start - 1] !== '\n' ? '\n' : ''
    const after = value[end] === '\n' ? '' : '\n'
    document.execCommand('insertText', false, before + '![Image](attachments/' + key + '.png)' + after)
  } catch {
    toast('Unable to paste this image.')
  }
})

const tasks = $('readBody')
const taskIndex = row => Number(row.querySelector('input').dataset.line)
let movingTask
async function reorderTask(from, to) {
  if (!reading || inTrash || !current || !await flush()) return
  const text = moveTask(current.body, from, to)
  if (text === current.body) return
  body.value = text
  edit()
  if (await flush()) renderNote(tasks, current.body, 'body')
}
tasks.addEventListener('dragstart', e => {
  if (!e.target.closest('.grip')) return
  movingTask = e.target.closest('.task')
  e.dataTransfer.setData('text/plain', String(taskIndex(movingTask)))
  e.dataTransfer.effectAllowed = 'move'
})
tasks.addEventListener('dragover', e => {
  const target = e.target.closest('.task')
  if (!movingTask || !target) return
  e.preventDefault()
  tasks.querySelector('.drop')?.classList.remove('drop')
  target.classList.add('drop')
})
tasks.addEventListener('dragend', () => {
  movingTask = null
  tasks.querySelector('.drop')?.classList.remove('drop')
})
tasks.addEventListener('drop', e => {
  if (!movingTask) return
  e.preventDefault()
  const target = e.target.closest('.task')
  const source = movingTask
  movingTask = null
  tasks.querySelector('.drop')?.classList.remove('drop')
  if (target) reorderTask(taskIndex(source), taskIndex(target))
})
tasks.addEventListener('keydown', e => {
  if (!e.altKey || !e.target.closest('.grip') || !['ArrowUp','ArrowDown'].includes(e.key)) return
  e.preventDefault()
  const rows = [...tasks.querySelectorAll('.task')]
  const i = rows.indexOf(e.target.closest('.task'))
  const j = i + (e.key === 'ArrowUp' ? -1 : 1)
  if (rows[j]) {
    reorderTask(taskIndex(rows[i]), taskIndex(rows[j]))
    tasks.querySelectorAll('.grip')[j]?.focus()
  }
})
