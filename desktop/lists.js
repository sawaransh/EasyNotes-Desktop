function listEdit(text, cursor) {
  const before = text.slice(0, cursor)
  if ((before.match(/^[ \t]*\x60{3}/gm) || []).length % 2) return
  const row = before.slice(before.lastIndexOf('\n') + 1)
  const m = row.match(/^([ \t]*)(?:(\d{1,9})([.)])|([-*+][ \t]+)?\[[ xX]\])([ \t]+|$)(.*)$/)
  if (!m || (!m[4] && !m[5] && m[2])) return
  if (!m[6].trim() && !text.slice(cursor).split('\n', 1)[0].trim())
    return { start: cursor - row.length, insert: '' }
  const marker = m[2] ? String(Number(m[2]) + 1).padStart(m[2].length, '0') + m[3] : (m[4] || '') + '[ ]'
  return { start: cursor, insert: '\n' + m[1] + marker + (m[5] || ' ') }
}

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

const orderedItem = /^([ \t]*)(\d{1,9})([.)])([ \t]+)(.*)$/

function renumberList(oldText, newText, cursor = newText.length) {
  if (oldText === newText) return null
  const oldLines = oldText.split('\n')
  const newLines = newText.split('\n')
  if (newLines.length >= oldLines.length) return null

  let prefix = 0
  while (prefix < newLines.length && oldLines[prefix] === newLines[prefix]) prefix++
  let suffix = 0
  while (
    suffix < newLines.length - prefix &&
    oldLines[oldLines.length - 1 - suffix] === newLines[newLines.length - 1 - suffix]
  ) suffix++

  const afterIdx = newLines.length - suffix
  if (afterIdx >= newLines.length) return null
  const removedOld = oldLines.slice(prefix, oldLines.length - suffix)
  const pureRemoval = prefix === afterIdx

  function findPreceding(index, indent, sep) {
    for (let i = index - 1; i >= 0; i--) {
      const line = newLines[i]
      if (!line.trim()) return null
      const lineIndent = line.match(/^[ \t]*/)[0]
      if (lineIndent.length > indent.length) continue
      if (lineIndent !== indent) return null
      const m = line.match(orderedItem)
      return m && m[3] === sep ? m : null
    }
    return null
  }

  function resolveTarget(index) {
    const startMatch = newLines[index]?.match(orderedItem)
    if (!startMatch) return null
    const indent = startMatch[1]
    const sep = startMatch[3]
    const prev = findPreceding(index, indent, sep)
    let expected, padWidth = 0
    if (prev) {
      expected = Number(prev[2]) + 1
      if (/^0\d+$/.test(prev[2])) padWidth = prev[2].length
    } else if (pureRemoval) {
      const rm = removedOld.map(l => l.match(orderedItem)).find(m => m && m[1] === indent && m[3] === sep)
      if (!rm) return null
      expected = Number(rm[2])
      if (/^0\d+$/.test(rm[2])) padWidth = rm[2].length
    } else {
      return null
    }
    if (!(Number(startMatch[2]) > expected)) return null
    return { startIdx: index, startMatch, indent, sep, expected, padWidth }
  }

  let target = resolveTarget(afterIdx)
  if (!target && pureRemoval) {
    const rm = removedOld.map(l => l.match(orderedItem)).find(Boolean)
    if (rm) {
      for (let i = afterIdx; i < newLines.length; i++) {
        const line = newLines[i]
        if (!line.trim()) break
        const lineIndent = line.match(/^[ \t]*/)[0]
        if (lineIndent.length > rm[1].length) continue
        if (lineIndent === rm[1]) target = resolveTarget(i)
        break
      }
    }
  }
  if (!target) return null

  const { startIdx, startMatch, indent, sep, expected, padWidth } = target
  let fences = 0
  for (let i = 0; i < startIdx; i++) if (/^[ \t]*\x60{3}/.test(newLines[i])) fences++
  if (fences % 2) return null

  const updated = newLines.slice()
  let prevOld = Number(startMatch[2])
  let nextNum = expected

  for (let i = startIdx; i < updated.length; i++) {
    const line = updated[i]
    if (!line.trim() || /^[ \t]*\x60{3}/.test(line)) break
    const lineIndent = line.match(/^[ \t]*/)[0]
    if (lineIndent.length > indent.length) continue
    if (lineIndent !== indent) break
    const m = line.match(orderedItem)
    if (!m || m[3] !== sep) break
    const curNum = Number(m[2])
    if (i > startIdx && curNum !== prevOld + 1) break
    const width = padWidth || (/^0\d+$/.test(m[2]) ? m[2].length : 0)
    const formatted = width ? String(nextNum).padStart(width, '0') : String(nextNum)
    updated[i] = m[1] + formatted + m[3] + m[4] + m[5]
    prevOld = curNum
    nextNum++
  }

  const text = updated.join('\n')
  if (text === newText) return null
  let start = 0
  while (start < newText.length && start < text.length && newText[start] === text[start]) start++
  let end = newText.length
  let endNew = text.length
  while (end > start && endNew > start && newText[end - 1] === text[endNew - 1]) {
    end--
    endNew--
  }
  const replace = text.slice(start, endNew)
  let nextCursor = cursor
  if (nextCursor >= end) nextCursor += replace.length - (end - start)
  else if (nextCursor > start) nextCursor = start + replace.length
  return { text, start, end, replace, cursor: nextCursor }
}

if (typeof module !== 'undefined') module.exports = { listEdit, moveTask, renumberList }
