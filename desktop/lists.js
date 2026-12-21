function listEdit(text, cursor) {
  const before = text.slice(0, cursor)
  if ((before.match(/^\s*[^\S\n]*\x60{3}/gm) || []).length % 2) return
  const row = before.slice(before.lastIndexOf('\n') + 1)
  const m = row.match(/^([ \t]*)(?:(\d{1,9})([.)])|([-*+][ \t]+)?\[[ xX]\])([ \t]+|$)(.*)$/)
  if (!m || (!m[4] && !m[5] && m[2])) return
  if (!m[6].trim() && !text.slice(cursor).split('\n', 1)[0].trim())
    return { start: cursor - row.length, insert: '' }
  const marker = m[2] ? String(Number(m[2]) + 1).padStart(m[2].length, '0') + m[3] : (m[4] || '') + '[ ]'
  return { start: cursor, insert: '\n' + m[1] + marker + (m[5] || ' ') }
}
if (typeof module !== 'undefined') module.exports = { listEdit }

// A task owns the following indented lines, including nested tasks.
function moveTask(text, from, to) {
  const lines = text.split('\n')
  const marker = /^([ \t]*)(?:[-+*]\s+)?\[[ xX]\](?:\s|$)/
  const indent = lines[from]?.match(marker)?.[1]
  if (from === to || indent == null || lines[to]?.match(marker)?.[1] !== indent) return text
  function end(i) {
    while (++i < lines.length && lines[i].trim() && lines[i].match(/^\s*/)[0].length > indent.length) {}
    return i
  }
  const at = from < to ? end(to) : to
  const block = lines.splice(from, end(from) - from)
  lines.splice(from < to ? at - block.length : at, 0, ...block)
  return lines.join('\n')
}
if (typeof module !== 'undefined') module.exports.moveTask = moveTask
