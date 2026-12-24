const $ = (id) => document.getElementById(id)
const make = (tag, cls, text) => {
  const el = document.createElement(tag)
  if (cls) el.className = cls
  if (text !== undefined) el.textContent = text
  return el
}
const prefs = {
  system: true,
  dark: false,
  grid: true,
  descending: true,
  markdown: true,
  radius: 32,
  font: 16,
  ...initialPreferences,
}
let notes = boot.notes,
  current = null,
  dirty = false,
  reading = false,
  inTrash = false
let saveTimer,
  toastTimer,
  formatPage = 0
let activeFilter = 'all'
const checklist = /^\s*(?:[-*]\s+)?\[[ xX]\]/m
function filterNotes(mode) {
  activeFilter = mode
  for (const b of $('filters').querySelectorAll('[data-filter]')) b.setAttribute('aria-pressed', b.dataset.filter === mode)
}
for (const b of $('filters').querySelectorAll('[data-filter]')) b.onclick = () => {
  filterNotes(b.dataset.filter)
  $('collection').scrollTop = 0
  render()
}
const selected = new Set()
const body = $('body')
const effects = () => !matchMedia('(prefers-reduced-motion: reduce)').matches
function toast(text) {
  clearTimeout(toastTimer)
  const warn = /could not|unable|failed|retry|limit|conflict/i.test(text)
  const icon = warn ? 'error_outline' : /checking|downloading/i.test(text) ? 'sync' :
    /synced/i.test(text) ? 'cloud_done' : 'check_circle_outline'
  const panel = $('toast')
  panel.classList.toggle('warning', warn)
  panel.replaceChildren(make('i','',icon),make('span','',text))
  $('toast').hidden = false
  if (effects()) panel.animate([{opacity:0,translate:'0 8px'},{}],{duration:165,easing:'ease-out'})
  toastTimer = setTimeout(() => (panel.hidden = true), warn ? 5400 : 2700)
}
function screen(id) {
  $('menu').hidden = true
  $('toast').hidden = true
  for (const main of document.querySelectorAll('main')) main.hidden = main.id !== id
}
function modal(title, content, action, fn) {
  const dialog = $('modal')
  dialog.classList.toggle('info-sheet', title === 'Information')
  $('dialogTitle').textContent = title
  $('content').replaceChildren(content)
  $('dismiss').textContent = action ? 'Cancel' : 'Close'
  $('dismiss').onclick = () => dialog.close()
  $('accept').hidden = !action
  $('accept').classList.toggle('danger', action === 'Delete')
  $('accept').textContent = action || ''
  $('accept').onclick = () => {
    dialog.close()
    fn?.()
  }
  dialog.showModal()
}
function confirmDelete(fn) {
  modal(
    'Delete notes?',
    'These notes will move to Trash for 30 days. Deletions sync to paired devices.',
    'Delete',
    fn,
  )
}
$('sortNotes').value = prefs.sort || 'created'
$('sortNotes').onchange = () => {
  prefs.sort = $('sortNotes').value
  remember('appearance', JSON.stringify(prefs))
  render()
  if (prefs.sort === 'custom') toast('Drag notes within Pinned or Others to reorder.')
}
const manualOrder = (a,b) => (a.rank || Infinity) - (b.rank || Infinity) || b.created - a.created || a.id.localeCompare(b.id)
function compareNotes(a,b) {
  if (!inTrash) {
    if (prefs.sort === 'custom') return manualOrder(a,b)
    if (prefs.sort === 'modified') return (b.modified || b.created) - (a.modified || a.created)
    if (prefs.sort === 'title') return a.title.localeCompare(b.title, undefined, {numeric:true, sensitivity:'base'})
  }
  return (prefs.descending ? -1 : 1) * (a.created - b.created)
}
let sourceCard
function enableMove(card, note) {
  card.draggable = true
  card.title = 'Drag to reorder'
  card.ondragstart = e => {
    if (selected.size || e.target !== card) return e.preventDefault()
    sourceCard = note
    e.dataTransfer.setData('text/plain', note.id)
    e.dataTransfer.effectAllowed = 'move'
    card.classList.add('moving')
  }
  card.ondragend = () => {
    sourceCard = null
    card.classList.remove('moving')
    document.querySelector('.card.drop')?.classList.remove('drop')
  }
  card.ondragover = e => {
    if (!sourceCard || sourceCard.pinned !== note.pinned || sourceCard.id === note.id) return
    e.preventDefault()
    document.querySelector('.card.drop')?.classList.remove('drop')
    card.classList.add('drop')
  }
  card.ondragleave = () => card.classList.remove('drop')
  card.ondrop = async e => {
    e.preventDefault()
    if (!sourceCard || sourceCard.pinned !== note.pinned) return
    const group = notes.filter(n => !n.deleted && n.pinned === note.pinned).sort(manualOrder)
    const a = group.findIndex(n => n.id === sourceCard.id), b = group.findIndex(n => n.id === note.id)
    sourceCard = null
    if (a < 0 || b < 0 || a === b) return
    group.splice(b, 0, group.splice(a, 1)[0])
    const updates = group.flatMap(({id,rev,rank},i) => rank === i+1 ? [] : [{id,rev,rank:i+1}])
    if (!await api.reorder(updates)) toast('Notes changed. Drag again to reorder.')
    notes = await api.list()
    render(true)
  }
}
function filtered() {
  const query = $('search').value.trim().toLowerCase()
  return notes
    .filter((n) => n.deleted === inTrash &&
      (inTrash || activeFilter === 'all' || (activeFilter === 'lists' ? checklist.test(n.body) : n.pinned)) &&
      (!query || (n.title + '\n' + n.body).toLowerCase().includes(query)))
    .sort(compareNotes)
}
function syncScrollFade(
  el,
  overflow = el.scrollHeight > el.clientHeight + 1,
  top = el.scrollTop,
  ch = el.clientHeight,
  sh = el.scrollHeight,
) {
  el.classList.toggle('scrollable', overflow)
  el.classList.toggle('fade-top', overflow && top > 2)
  el.classList.toggle('fade-bottom', overflow && top + ch < sh - 2)
}
function layout(instant = false) {
  if ($('home').hidden) return
  for (const grid of document.querySelectorAll('.grid')) {
    const width = grid.clientWidth
    const count = prefs.grid ? Math.max(2, Math.min(5, Math.floor((width + 14) / 272))) : 1
    const gap = 14
    const columns = Array(count).fill(0)
    const w = (width - (count - 1) * gap) / count
    if (instant) grid.classList.add('no-anim')
    for (const el of grid.children) el.style.width = w + 'px'
    // Batch all DOM measurements before writing GPU transforms to eliminate reflow thrash.
    const metrics = Array.from(grid.children, (el) => [
      el.offsetHeight,
      Array.from(el.querySelectorAll('.md'), (md) => [
        md,
        md.scrollHeight > md.clientHeight + 1,
        md.scrollTop,
        md.clientHeight,
        md.scrollHeight,
      ]),
    ])
    let index = 0
    for (const el of grid.children) {
      const [height, parts] = metrics[index++]
      const column = columns.indexOf(Math.min(...columns))
      const x = Math.round((w + gap) * column)
      const y = Math.round(columns[column])
      el.style.setProperty('--x', x + 'px')
      el.style.setProperty('--y', y + 'px')
      columns[column] += height + gap
      for (const [md, overflow, top, ch, sh] of parts) syncScrollFade(md, overflow, top, ch, sh)
    }
    grid.style.height = Math.max(0, ...columns) + 'px'
    if (instant) {
      grid.offsetHeight
      grid.classList.remove('no-anim')
    }
  }
}
let layoutRaf = 0
function scheduleLayout() {
  if (layoutRaf) return
  layoutRaf = requestAnimationFrame(() => {
    layoutRaf = 0
    layout()
    fillCards()
  })
}
new ResizeObserver(scheduleLayout).observe($('collection'))
document.fonts.ready.then(scheduleLayout)
$('cards').addEventListener('load', scheduleLayout, true)
$('cards').addEventListener(
  'scroll',
  (e) => {
    if (e.target.matches?.('.card .md')) syncScrollFade(e.target)
  },
  { capture: true, passive: true },
)

function selection() {
  const active = selected.size > 0
  $('selection').hidden = !active && !inTrash
  $('mast').hidden = $('filters').hidden = active || inTrash
  $('newNote').hidden = inTrash || active
  $('count').textContent = active ? selected.size : 'Trash'
  $('cancel').firstChild.textContent = active ? 'close' : 'arrow_back'
  $('pin').hidden = $('trash').hidden = $('exportSelected').hidden = inTrash || !active
  $('restore').hidden = !inTrash || !active
  $('all').disabled = active && selected.size === filtered().length
  const pinned = notes.filter((n) => selected.has(n.id)).every((n) => n.pinned)
  $('pin').title = pinned ? 'Unpin' : 'Pin'
  $('pin').firstChild.classList.toggle('outline', !pinned)
  for (const card of document.querySelectorAll('.card')) {
    card.classList.toggle('selected', selected.has(card.dataset.id))
    card.setAttribute('aria-pressed', selected.has(card.dataset.id))
  }
}
function select(id, force = false) {
  if (!force && selected.has(id)) selected.delete(id)
  else selected.add(id)
  selection()
}
function formatRelative(ts) {
  if (!ts) return ''
  const diff = Math.max(0, Date.now() - ts)
  const mins = Math.floor(diff / 60000)
  if (mins < 1) return 'Just now'
  if (mins < 60) return mins + 'm ago'
  const hours = Math.floor(mins / 60)
  if (hours < 24) return hours + 'h ago'
  const days = Math.floor(hours / 24)
  if (days < 7) return days + 'd ago'
  return new Date(ts).toLocaleDateString(undefined, { month: 'short', day: 'numeric' })
}
function taskStats(text) {
  const matches = text.match(/^\s*(?:[-+*]\s+)?\[[ xX]\](?:\s|$)/gm)
  if (!matches) return null
  const done = matches.filter(m => /\[[xX]\]/.test(m)).length
  return { done, total: matches.length }
}
function updateFilterCounts() {
  const live = notes.filter(n => !n.deleted)
  const counts = {
    all: live.length,
    pinned: live.filter(n => n.pinned).length,
    lists: live.filter(n => checklist.test(n.body)).length,
  }
  for (const b of $('filters').querySelectorAll('[data-filter]')) {
    let badge = b.querySelector('.chip-count')
    if (!badge) {
      badge = make('span', 'chip-count')
      b.append(badge)
    }
    const c = counts[b.dataset.filter] || 0
    badge.textContent = c
    badge.hidden = c === 0
  }
}
function updateEditorMeta() {
  const meta = $('editorMeta')
  if (!meta || !current) return
  if (inTrash) { meta.hidden = true; return }
  const words = current.body.match(/\S+/g)?.length || 0
  const state = dirty ? 'Saving…' : 'Saved'
  meta.textContent = state + ' · ' + words + (words === 1 ? ' word' : ' words')
  meta.hidden = false
}
function updateSyncBadge(phase, errorText = '') {
  const pill = $('syncPill')
  const banner = $('syncBanner')
  if (!pill) return
  const active = cloudEnabled
  pill.hidden = !active
  pill.dataset.state = phase
  const label = phase === 'syncing' ? 'Syncing…' : phase === 'error' ? 'Retry sync' : 'Synced'
  $('syncPillText').textContent = label
  pill.title = errorText || (phase === 'syncing' ? 'Syncing encrypted library…' : 'Synced across devices · Click to refresh')
  if (banner) {
    banner.hidden = !active
    banner.dataset.state = phase
    $('syncBannerTitle').textContent = phase === 'syncing' ? 'Syncing…' : phase === 'error' ? 'Retry pending' : 'Up to date'
  }
}
function openExportSheet(ids = null) {
  const available = notes.filter(n => !n.deleted && (!ids || ids.includes(n.id)))
  if (!available.length) return toast('No notes to export.')
  $('exportTitle').textContent = ids ? 'Export ' + ids.length + ' selected' : 'Export notes'
  $('exportSubtitle').textContent = available.length + (available.length === 1 ? ' regular note' : ' regular notes') + ' ready to save in a portable format.'
  const dialog = $('exportDialog')
  dialog.querySelectorAll('.export-card').forEach(btn => {
    btn.onclick = async () => {
      dialog.close()
      try {
        const count = await api.exportNotes(btn.dataset.format, ids)
        if (count) toast('Exported ' + count + (count === 1 ? ' note.' : ' notes.'))
      } catch {
        toast('Could not export notes.')
      }
    }
  })
  dialog.showModal()
}
$('exportClose').onclick = () => $('exportDialog').close()
$('exportToolbar').onclick = () => openExportSheet(null)
$('exportSelected').onclick = () => openExportSheet([...selected])
$('exportBar').onclick = () => $('exportNote').click()
$('syncPill').onclick = () => refreshNotes()

function cardFor(n) {
  const card = make('div', 'card')
  card.dataset.id = n.id
  if (!inTrash && prefs.sort === "custom") enableMove(card,n)
  if (n.pinned) card.classList.add('pin-card')
  else if (checklist.test(n.body)) card.classList.add('list-card')
  card.tabIndex = 0
  card.setAttribute('role', 'button')
  const stats = !inTrash ? taskStats(n.body) : null
  const when = formatRelative(n.modified || n.created)
  if (!inTrash) {
    const quick = make('div', 'card-actions')
    const pinBtn = make('button', 'card-act')
    pinBtn.type = 'button'
    pinBtn.title = n.pinned ? 'Unpin' : 'Pin'
    pinBtn.setAttribute('aria-label', pinBtn.title)
    pinBtn.append(make('i', n.pinned ? '' : 'outline', 'push_pin'))
    pinBtn.onclick = async (e) => {
      e.stopPropagation()
      const saved = await api.save({ ...n, base: n, pinned: !n.pinned })
      if (!saved) return toast('Could not update note.')
      notes = await api.list()
      render()
      toast(saved.pinned ? 'Pinned' : 'Unpinned')
    }
    const delBtn = make('button', 'card-act danger')
    delBtn.type = 'button'
    delBtn.title = 'Delete'
    delBtn.setAttribute('aria-label', 'Delete')
    delBtn.append(make('i', 'outline', 'delete'))
    delBtn.onclick = (e) => {
      e.stopPropagation()
      confirmDelete(async () => {
        const saved = await api.save({ ...n, base: n, deleted: true })
        if (!saved) return toast('Could not delete note.')
        notes = await api.list()
        render()
        toast('Moved to Trash')
      })
    }
    quick.append(pinBtn, delBtn)
    card.append(quick)
  }
  if (inTrash || n.reviews?.length || n.pinned || stats) {
    const meta = make('div', 'card-meta')
    if (inTrash) meta.append(make('small', 'pending', 'Expires ' + new Date(n.modified + 30 * 86400000).toLocaleDateString()))
    if (n.reviews?.length) meta.append(make('small', 'pending', 'Review edits'))
    if (!inTrash && n.pinned) {
      const pin = make('span', 'meta-pill')
      pin.append(make('i', '', 'push_pin'))
      meta.append(pin)
    }
    if (stats) {
      const chip = make('span', 'meta-pill tasks' + (stats.done === stats.total ? ' done' : ''))
      chip.append(make('i', '', stats.done === stats.total ? 'task_alt' : 'check_box'), stats.done + '/' + stats.total)
      meta.append(chip)
    }
    card.append(meta)
  }
  function part(field, content) {
    const el = make('div', field === 'title' ? 'name md' : 'md')
    renderNote(el, content, field, true)
    card.append(el)
  }
  if (n.title.trim()) part('title', n.title.charAt(0).toUpperCase() + n.title.slice(1))
  if (n.body.trim() && (!prefs.onlyTitle || !n.title.trim())) part('body', n.body)
  if (!card.querySelector('.md')) part('title', 'Untitled')
  if (stats || when) {
    const foot = make('div', 'card-foot')
    if (stats) {
      const track = make('div', 'task-bar')
      const fill = make('span')
      fill.style.width = Math.round((stats.done / stats.total) * 100) + '%'
      track.append(fill)
      foot.append(track)
    }
    if (when && !inTrash) foot.append(make('span', 'card-time', when))
    card.append(foot)
  }
  let hold,
    long = false,
    pressing = false,
    scrolled = false
  function onScrollbar(e) {
    const md = e.target.closest('.md.scrollable')
    return !!(md && e.clientX >= md.getBoundingClientRect().left + md.clientWidth)
  }
  card.addEventListener(
    'scroll',
    () => {
      if (pressing) scrolled = true
    },
    true,
  )
  card.onpointerdown = (e) => {
    long = scrolled = false
    pressing = true
    if (e.button !== 0 || e.target.closest('a,input,button') || onScrollbar(e)) {
      if (onScrollbar(e)) scrolled = true
      return
    }
    if (card.draggable) return
    hold = setTimeout(() => {
      long = true
      select(n.id, true)
    }, 460)
  }
  card.onpointerleave = card.onpointercancel = card.onpointerup = () => {
    clearTimeout(hold)
    pressing = false
  }
  card.oncontextmenu = (e) => {
    e.preventDefault()
    select(n.id, true)
  }
  card.onclick = (e) => {
    if (long || scrolled || e.target.closest('a,input,button') || onScrollbar(e)) {
      scrolled = false
      return
    }
    if (selected.size || e.metaKey || e.ctrlKey || e.shiftKey) select(n.id)
    else openNote(n)
  }
  card.onkeydown = (e) => {
    if (e.target !== card) return
    if (e.key === 'Enter') card.click()
    if (e.key === ' ') {
      e.preventDefault()
      select(n.id)
    }
  }
  return card
}
let pendingCards = []
function fillCards() {
  const scroller = $('collection')
  if ($('home').hidden || !pendingCards.length) return
  const {grid, items} = pendingCards[0]
  if (grid.getBoundingClientRect().bottom > scroller.getBoundingClientRect().bottom + 480) return
  for (const n of items.splice(0, 36)) grid.append(cardFor(n))
  if (!items.length) pendingCards.shift()
  layout()
  selection()
  requestAnimationFrame(fillCards)
}
$('collection').addEventListener('scroll', fillCards)
function render(animate = false) {
  pendingCards = []
  updateFilterCounts()
  const root = $('cards'),
    list = filtered()
  const search = $('search').value.trim()
  for (const id of selected) if (!list.some((n) => n.id === id)) selected.delete(id)
  $('settings').hidden = !!search
  $('clear').hidden = !search
  $('empty').hidden = !!list.length
  $('empty').firstChild.textContent = inTrash ? 'delete' : search ? 'search' : 'notes'
  $('empty').lastChild.textContent = inTrash
    ? 'Trash is empty.'
    : search
      ? 'No notes found.'
      : activeFilter === 'pinned' ? 'No pinned notes' : activeFilter === 'lists' ? 'No checklists' : 'Your notes will appear here'
  root.replaceChildren()
  const pinned = list.filter((n) => n.pinned)
  function group(items, label) {
    if (!items.length) return
    if (label) root.append(make('div', 'group', label))
    const grid = make('div', 'grid')
    const initial = 36 + Math.ceil($('collection').scrollTop / 45) * (prefs.grid ? 4 : 1)
    for (const n of items.slice(0,initial)) grid.append(cardFor(n))
    if (items.length > initial) pendingCards.push({grid,items:items.slice(initial)})
    root.append(grid)
  }
  if (inTrash) group(list)
  else {
    group(pinned, 'Pinned')
    group(
      list.filter((n) => !n.pinned),
      pinned.length ? 'Others' : '',
    )
  }
  layout(true)
  selection()
  requestAnimationFrame(fillCards)
  if (animate && effects())
    root.animate(
      [
        { opacity: 0, transform: 'translate3d(0, 8px, 0)' },
        { opacity: 1, transform: 'translate3d(0, 0, 0)' },
      ],
      { duration: 220, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' },
    )
}
async function home(clear = false) {
  if (!await flush()) return
  current = null
  selected.clear()
  if (clear) {
    filterNotes('all')
    $('search').value = ''
    $('collection').scrollTop = 0
  }
  screen('home')
  render(true)
}
$('search').oninput = () => {
  $('collection').scrollTop = 0
  render()
}
$('search').onkeydown = (e) => {
  if (e.key === 'Enter' && filtered().length) openNote(filtered()[0])
}
$('clear').onclick = () => {
  $('search').value = ''
  render()
  $('search').focus()
}
$('cancel').onclick = () => {
  if (selected.size) {
    selected.clear()
    selection()
  } else if (inTrash) {
    inTrash = false
    settingsPage()
  }
}
$('all').onclick = () => {
  for (const n of filtered()) selected.add(n.id)
  selection()
}
async function bulk(update, remove = false) {
  const targets = notes.filter((n) => selected.has(n.id))
  if (remove && effects())
    await Promise.all(
      [...document.querySelectorAll('.selected.card')].map(
        (el, i) =>
          el.animate([{}, { opacity: 0, transform: 'translateX(' + (i % 2 ? 45 : -45) + 'px)' }], {
            duration: 170,
          }).finished,
      ),
    )
  if (update.deleted && targets.some(n => n.reviews?.length)) return toast('Review conflicting edits before deleting.')
  for (const n of targets)
    if (!await api.save({ ...n, base: n, ...update })) {
      toast('Could not save all changes.')
      break
    }
  notes = await api.list()
  selected.clear()
  render(true)
}
$('pin').onclick = () =>
  bulk({ pinned: !notes.filter((n) => selected.has(n.id)).every((n) => n.pinned) })
$('trash').onclick = () => confirmDelete(() => bulk({ deleted: true }, true))
$('restore').onclick = () => bulk({ deleted: false }, true)

let writing, editorBase
async function flush() {
  clearTimeout(saveTimer)
  if (writing && !await writing) return false
  if (!current || !dirty) return true
  const draft = current
  dirty = false
  writing = (async () => {
    const saved = await api.save({ ...draft, base: editorBase })
    if (!saved) {
      dirty = true
      toast('Could not save. Copy your text before closing.')
      return false
    }
    const differs = saved.title !== draft.title || saved.body !== draft.body
    if (differs && !dirty && current === draft) {
      draft.body = body.value = saved.body
      draft.title = $('title').value = saved.title
      toast(saved.reviews?.length ? 'Conflicting edits saved. Review both versions.' : 'Edits merged.')
    }
    editorBase = saved
    draft.reviews = saved.reviews
    draft.pinned = saved.pinned
    draft.rank = saved.rank
    $('review').hidden = !saved.reviews?.length
    draft.rev = saved.rev
    draft.modified = saved.modified
    if (current === draft) $('exportBar').hidden = inTrash || !draft.rev
    const i = notes.findIndex(n => n.id === saved.id)
    if (i === -1) notes.push(saved)
    else notes[i] = saved
    updateEditorMeta()
    return true
  })()
  const result = await writing
  writing = null
  return result && (!dirty || flush())
}
function edit() {
  current.title = $('title').value
  current.body = body.value
  dirty = !!(current.rev || current.title || current.body.trim())
  updateEditorMeta()
  clearTimeout(saveTimer)
  saveTimer = setTimeout(flush, 300)
  toolbar()
}
async function openNote(note) {
  if (current && dirty && !await flush()) return
  editorBase = note
  current = note
    ? { ...note }
    : {
        id: crypto.randomUUID?.() || 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => {
          const byte = crypto.getRandomValues(new Uint8Array(1))[0]
          return (c === 'x' ? byte & 15 : (byte & 3) | 8).toString(16)
        }),
        rev: 0,
        created: Date.now(),
        title: '',
        body: '',
        pinned: false,
        deleted: false,
      }
  $('review').hidden = !current.reviews?.length
  formatPage = 0
  $('title').value = current.title
  body.value = current.body
  body.scrollTop = 0
  const startReading = !!note && (!prefs.edit || inTrash)
  // Paint the editor in a single atomic frame to eliminate opening jitter.
  applyMode(startReading)
  screen('editor')
  if (!startReading) requestAnimationFrame(() => $('title').focus({ preventScroll: true }))
}
function applyMode(preview) {
  reading = preview
  $('menu').hidden = true
  $('title').hidden = body.hidden = $('done').hidden = reading
  $('readTitle').hidden = !reading || !current.title.trim()
  $('readBody').hidden = !reading
  $('more').hidden = !reading || inTrash
  $('exportBar').hidden = inTrash || !current.rev
  $('modes').hidden = inTrash
  updateEditorMeta()
  $('write').classList.toggle('active', !reading)
  $('preview').classList.toggle('active', reading)
  $('modes').dataset.mode = reading ? 'preview' : 'write'
  if (reading) {
    renderNote($('readTitle'), current.title, 'title')
    renderNote($('readBody'), current.body, 'body')
    $('readBody').scrollTop = 0
    for (const input of $('page').querySelectorAll('[type=checkbox]')) input.disabled = inTrash
  }
  toolbar()
}
async function mode(preview, animate = true) {
  if (dirty && !await flush()) return
  applyMode(preview)
  if (!preview && animate) requestAnimationFrame(() => body.focus({ preventScroll: true }))
  if (animate && effects())
    $('page').animate(
      [{ opacity: 0.72, transform: 'translate3d(' + (reading ? 18 : -18) + 'px,0,0)' }, { opacity: 1, transform: 'translate3d(0,0,0)' }],
      { duration: 150, easing: 'cubic-bezier(0.2, 0.8, 0.2, 1)' },
    )
}
$('newNote').onclick = () => {
  inTrash = false
  openNote()
}
$('back').onclick = $('done').onclick = () => home()
$('write').onclick = () => mode(false)
$('preview').onclick = () => mode(true)
$('title').oninput = body.oninput = edit
$('title').onkeydown = (e) => {
  if (e.key === 'Enter') body.focus()
}
$('more').onclick = () => {
  $('menu').hidden = !$('menu').hidden
  $('togglePin').querySelector('span').textContent = current.pinned ? 'Unpin' : 'Pin'
  $('togglePin').firstChild.classList.toggle('outline', !current.pinned)
  for (const b of $('menu').children) b.disabled = !current.rev
}
document.addEventListener('pointerdown', (e) => {
  if (!e.target.closest('#menu,#more')) $('menu').hidden = true
})
$('menu').onclick = () => ($('menu').hidden = true)
$('remove').onclick = () =>
  confirmDelete(() => {
    current.deleted = dirty = true
    home()
  })
$('togglePin').onclick = async () => {
  current.pinned = !current.pinned
  dirty = true
  if (await flush()) toast(current.pinned ? 'Pinned' : 'Unpinned')
}
$('copyText').onclick = async () => {
  await api.copy(current.body)
  toast('Copied')
}
$('info').onclick = () => {
  const items = document.createDocumentFragment()
  for (const [label, value] of [
    ['Created Time', new Date(current.created).toLocaleString()],
    ['Words', current.body.match(/\S+/g)?.length || 0],
    ['Characters', current.body.length],
  ]) {
    const row = make('p', '', label)
    row.append(make('strong', '', value))
    items.append(row)
  }
  modal('Information', items)
}
const exportFormats = [
  ['md', 'Markdown (.md)', 'Keep formatting, checklists, and links', 'description'],
  ['txt', 'Plain Text (.txt)', 'Clean text readable in any editor', 'notes'],
  ['pdf', 'PDF (.pdf)', 'Best for Western European text. Use HTML for other scripts or emoji.', 'picture_as_pdf'],
  ['html', 'HTML (.html)', 'Standalone web page with styling and images', 'code'],
]
function openExportDialog(heading, runExport) {
  const list = make('div', 'export-options')
  for (const [format, label, detail, icon] of exportFormats) {
    const b = make('button')
    b.type = 'button'
    b.dataset.format = format
    const meta = make('span', 'export-meta')
    meta.append(make('strong', '', label), make('small', '', detail))
    b.append(make('i', '', icon), meta)
    b.onclick = async () => {
      $('modal').close()
      try {
        if (await runExport(format)) toast('Exported as ' + label.split(' (')[0] + '.')
      } catch {
        toast('Could not export the note.')
      }
    }
    list.append(b)
  }
  modal(heading, list)
}
$('exportSelected').onclick = () => {
  const ids = [...selected]
  if (!ids.length) return
  openExportDialog(
    ids.length === 1 ? 'Export note' : 'Export ' + ids.length + ' notes (ZIP)',
    async (format) => {
      const ok = await api.exportSelected(ids, format)
      if (ok) {
        selected.clear()
        selection()
      }
      return ok
    },
  )
}
$('exportNote').onclick = async () => {
  if (!current || !await flush() || !current.rev) return
  const id = current.id
  openExportDialog('Export note', (format) => api.exportFile(id, format))
}
async function importNotes() {
  if (!await flush()) return
  try {
    const count = await api.importFiles()
    if (count === null) return
    notes = await api.list()
    inTrash = false
    home(true)
    toast(count + ' imported. Vault notes and duplicates are skipped.')
  } catch {
    toast('Use Markdown, text, or an unpassworded v4 or v5 ZIP up to 32 MB.')
  }
}
window.addEventListener('blur', flush)


document.addEventListener('click', (event) => {
  const a = event.target.closest('.md a')
  if (a) {
    event.preventDefault()
    if (!selected.size) api.link(a.href)
  }
})
document.addEventListener('change', async (event) => {
  const input = event.target
  if (!input.matches('input[data-line]') || inTrash) return
  const card = input.closest('.card')
  const n = card ? notes.find((item) => item.id === card.dataset.id) : current
  const field = input.closest('.md').dataset.field
  const lines = n[field].split('\n')
  const i = Number(input.dataset.line)
  lines[i] = lines[i].replace(/\[[ xX]\]/, input.checked ? '[X]' : '[ ]')
  input.disabled = true
  const saved = await api.save({ ...n, base: n, [field]: lines.join('\n') })
  input.disabled = false
  if (!saved) {
    input.checked = !input.checked
    toast('Unable to save task.')
    return
  }
  notes = await api.list()
  if (card) render()
  else if (current?.id === n.id && reading && !dirty) {
    editorBase = saved
    current = { ...saved }
    $(field).value = saved[field]
  }
})

$('reviewLater').onclick = () => $('reviewSheet').close()
$('review').onclick = async () => {
  if (dirty && !await flush()) return
  if (!current?.reviews?.length) return
  const note = current
  const alternate = note.reviews[0]
  const total = note.reviews.length
  $('reviewHeading').textContent = total === 1 ? 'Resolve conflict' : 'Resolve conflict'
  $('reviewBadge').textContent = total === 1 ? '1 conflict' : '1 of ' + total
  const title = $('reviewTitle')
  const text = $('reviewBody')
  const combined = {
    title: note.title.trim() ? note.title : alternate.title,
    body: [note.body.trimEnd(), alternate.body.trimEnd()].filter(Boolean).filter((v, i, a) => a.indexOf(v) === i).join('\n\n---\n\n'),
  }
  const choose = (v, which) => {
    title.value = v.title
    text.value = v.body
    for (const card of $('choices').querySelectorAll('.diff-card')) {
      card.classList.toggle('picked', card.dataset.side === which)
    }
  }
  const buildDiffCard = (side, label, version, other) => {
    const card = make('button', 'diff-card')
    card.type = 'button'
    card.dataset.side = side
    const head = make('div', 'diff-head')
    head.append(make('strong', '', label), make('span', 'diff-tag', side === 'mine' ? 'Keep' : 'Use'))
    card.append(head)
    if (version.title || other.title) {
      const t = make('div', 'diff-title' + (version.title !== other.title ? ' changed' : ''), version.title || '(Untitled)')
      card.append(t)
    }
    const otherSet = new Set(other.body.replace(/\r\n/g, '\n').split('\n'))
    const pre = make('div', 'diff-lines')
    for (const line of version.body.replace(/\r\n/g, '\n').split('\n')) {
      const row = make('div', 'diff-line' + (line && !otherSet.has(line) ? ' added-' + side : ''), line || ' ')
      pre.append(row)
    }
    card.append(pre)
    card.onclick = () => choose(version, side)
    return card
  }
  const choices = $('choices')
  choices.className = 'diff-grid'
  choices.replaceChildren(
    buildDiffCard('mine', 'This device', note, alternate),
    buildDiffCard('theirs', 'Other device', alternate, note),
  )
  $('pickMine').onclick = () => choose(note, 'mine')
  $('pickTheirs').onclick = () => choose(alternate, 'theirs')
  $('pickBoth').onclick = () => choose(combined, 'both')
  choose(note, 'mine')
  $('applyReview').onclick = async () => {
    $('reviewSheet').close()
    const fresh = (await api.list()).find(n => n.id === note.id)
    if (fresh?.rev !== note.rev || current !== note) return toast('This note changed. Review it again.')
    const saved = await api.save({ ...note, base: note, title: title.value, body: text.value, reviews: note.reviews.slice(1) })
    if (!saved) return toast('Could not save. Try again.')
    notes = await api.list()
    await openNote(saved)
    toast(saved.reviews?.length ? 'More edits to review' : 'Edits resolved')
  }
  $('reviewSheet').showModal()
}
