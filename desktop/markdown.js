// Lilac Notes treats each description row as a Markdown block. Keep the
// original line number on tasks so identical labels can be toggled independently.
const md = window.markdownit({ html: false, linkify: true })
const escapeText = md.utils.escapeHtml
md.renderer.rules.image = (tokens, i) => escapeText(tokens[i].content || 'Image')
md.renderer.rules.em_open = (tokens, i) => (tokens[i].markup === '_' ? '<u>' : '<em>')
md.renderer.rules.em_close = (tokens, i) => (tokens[i].markup === '_' ? '</u>' : '</em>')
md.renderer.rules.text = (tokens, i) =>
  escapeText(tokens[i].content).replace(/==(.+?)==/g, '<mark>$1</mark>')

function renderNote(element, value, field, compact = false) {
  element.dataset.field = field
  element.replaceChildren()
  if (!prefs.markdown) {
    element.innerText = value
    return
  }
  const lines = value.split('\n')
  const html = []
  for (let n = 0; n < lines.length && (!compact || n < 18); n++) {
    const line = lines[n]
    if (line.startsWith('```')) {
      const code = []
      while (++n < lines.length && !lines[n].startsWith('```')) code.push(lines[n])
      html.push('<pre><code>' + escapeText(code.join('\n')) + '</code></pre>')
      continue
    }
    const task = line.match(/^\s*(?:[-+*]\s+)?\[([ xX])\](?:\s(.*))?$/)
    const heading = line.match(/^(#{1,6})\s*(.*)/)
    const photo = line.trim().match(/^!(?:\[Image\])?\((.*)\)$/)
    if (task) {
      html.push(
        '<div class="task" data-indent="' + Math.min(80,line.search(/\S/)*8) + '">' +
          (!compact && field === 'body' && !inTrash ? '<button class="grip" draggable="true" title="Drag to reorder · Option + ↑ / ↓" aria-label="Move task"><i>drag_indicator</i></button>' : '') +
          '<input type="checkbox" aria-label="Toggle task" data-line="' +
          n +
          '" ' +
          (task[1] !== ' ' ? 'checked' : '') +
          '><span>' +
          md.renderInline(task[2] || '') +
          '</span></div>',
      )
    } else if (photo) {
      const match = photo[1].match(/^(?:desktop:|attachments\/)([a-f0-9-]{36})(?:\.png)?$/)
      html.push(
        match
          ? '<img data-photo="' + match[1] + '" alt="Image unavailable on this device">'
          : '<p>Image on Android</p>',
      )
    } else if (heading) {
      const h = 'h' + heading[1].length
      html.push('<' + h + '>' + md.renderInline(heading[2]) + '</' + h + '>')
    } else if (line.trim() === '---') html.push('<hr>')
    else if (line.trim().startsWith('>'))
      html.push('<blockquote>' + md.renderInline(line.trim().slice(1)) + '</blockquote>')
    else
      html.push('<p>' + (md.renderInline(line.replace(/^(\s*)[-*+] /, '$1• ')) || '<br>') + '</p>')
  }
  element.innerHTML = html.join('')
  for (const row of element.querySelectorAll('.task[data-indent]'))
    row.style.marginInlineStart = row.dataset.indent + 'px'
  for (const img of element.querySelectorAll('img[data-photo]')) {
    api.photo(img.dataset.photo).then((data) => {
      if (data && img.isConnected) img.src = data
    })
  }
}
