package com.sawaransh.lilacnotes.presentation.screens.edit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

private val listMarker = Regex("""^([ \t]*)(?:(\d{1,9})([.)])|([-*+][ \t]+)?\[[ xX]\])([ \t]+|$)(.*)$""")
private val orderedItem = Regex("""^([ \t]*)(\d{1,9})([.)])([ \t]+)(.*)$""")
private val zeroPadded = Regex("""^0\d+$""")
private val leadingIndent = Regex("""^[ \t]*""")

internal fun continueList(old: TextFieldValue, next: TextFieldValue): TextFieldValue {
    val i = old.selection.start
    if (old.selection.collapsed && next.selection == TextRange(i + 1) &&
        next.text.length == old.text.length + 1 && next.text.getOrNull(i) == '\n' &&
        next.text.removeRange(i, i + 1) == old.text
    ) {
        val before = old.text.take(i)
        val row = before.substringAfterLast('\n')
        val (indent, number, separator, bullet, gap, content) = listMarker.matchEntire(row)?.destructured ?: return next
        if (number.isNotEmpty() && gap.isEmpty()) return next
        if (before.lineSequence().count { it.trimStart().startsWith("```") } % 2 != 0) return next
        if (content.isBlank() && old.text.drop(i).substringBefore('\n').isBlank())
            return TextFieldValue(old.text.removeRange(i - row.length, i), TextRange(i - row.length))
        val marker = if (number.isEmpty()) bullet + "[ ]" else
            (number.toInt() + 1).toString().padStart(number.length, '0') + separator
        val prefix = indent + marker + gap.ifEmpty { " " }
        return TextFieldValue(before + "\n" + prefix + old.text.drop(i), TextRange(i + 1 + prefix.length))
    }
    return renumberList(old, next)
}

internal fun renumberList(old: TextFieldValue, next: TextFieldValue): TextFieldValue {
    val oldText = old.text
    val newText = next.text
    if (oldText == newText) return next
    val oldLines = oldText.split('\n')
    val newLines = newText.split('\n')
    if (newLines.size >= oldLines.size) return next

    var prefix = 0
    while (prefix < newLines.size && oldLines[prefix] == newLines[prefix]) prefix++
    var suffix = 0
    while (
        suffix < newLines.size - prefix &&
        oldLines[oldLines.size - 1 - suffix] == newLines[newLines.size - 1 - suffix]
    ) suffix++

    val afterIdx = newLines.size - suffix
    if (afterIdx >= newLines.size) return next
    val removedOld = oldLines.subList(prefix, oldLines.size - suffix)
    val pureRemoval = prefix == afterIdx

    fun findPreceding(index: Int, indent: String, sep: String): MatchResult? {
        for (idx in index - 1 downTo 0) {
            val line = newLines[idx]
            if (line.isBlank()) return null
            val lineIndent = leadingIndent.find(line)?.value ?: ""
            if (lineIndent.length > indent.length) continue
            if (lineIndent != indent) return null
            val m = orderedItem.matchEntire(line)
            return if (m != null && m.groupValues[3] == sep) m else null
        }
        return null
    }

    data class Target(
        val startIdx: Int,
        val startMatch: MatchResult,
        val indent: String,
        val sep: String,
        val expected: Int,
        val padWidth: Int,
    )

    fun resolveTarget(index: Int): Target? {
        val startMatch = orderedItem.matchEntire(newLines.getOrNull(index) ?: return null) ?: return null
        val indent = startMatch.groupValues[1]
        val sep = startMatch.groupValues[3]
        val prev = findPreceding(index, indent, sep)
        val expected: Int
        var padWidth = 0
        if (prev != null) {
            expected = prev.groupValues[2].toInt() + 1
            if (zeroPadded.matches(prev.groupValues[2])) padWidth = prev.groupValues[2].length
        } else if (pureRemoval) {
            val rm = removedOld.asSequence()
                .mapNotNull { orderedItem.matchEntire(it) }
                .firstOrNull { it.groupValues[1] == indent && it.groupValues[3] == sep }
                ?: return null
            expected = rm.groupValues[2].toInt()
            if (zeroPadded.matches(rm.groupValues[2])) padWidth = rm.groupValues[2].length
        } else {
            return null
        }
        if (startMatch.groupValues[2].toInt() <= expected) return null
        return Target(index, startMatch, indent, sep, expected, padWidth)
    }

    var target = resolveTarget(afterIdx)
    if (target == null && pureRemoval) {
        val rm = removedOld.firstNotNullOfOrNull { orderedItem.matchEntire(it) }
        if (rm != null) {
            val rmIndent = rm.groupValues[1]
            for (idx in afterIdx until newLines.size) {
                val line = newLines[idx]
                if (line.isBlank()) break
                val lineIndent = leadingIndent.find(line)?.value ?: ""
                if (lineIndent.length > rmIndent.length) continue
                if (lineIndent == rmIndent) target = resolveTarget(idx)
                break
            }
        }
    }
    if (target == null) return next

    var fences = 0
    for (idx in 0 until target.startIdx) {
        if (newLines[idx].trimStart().startsWith("```")) fences++
    }
    if (fences % 2 != 0) return next

    val updated = newLines.toMutableList()
    var prevOld = target.startMatch.groupValues[2].toInt()
    var nextNum = target.expected

    for (idx in target.startIdx until updated.size) {
        val line = updated[idx]
        if (line.isBlank() || line.trimStart().startsWith("```")) break
        val lineIndent = leadingIndent.find(line)?.value ?: ""
        if (lineIndent.length > target.indent.length) continue
        if (lineIndent != target.indent) break
        val m = orderedItem.matchEntire(line) ?: break
        if (m.groupValues[3] != target.sep) break
        val curNum = m.groupValues[2].toInt()
        if (idx > target.startIdx && curNum != prevOld + 1) break
        val width = if (target.padWidth > 0) target.padWidth else if (zeroPadded.matches(m.groupValues[2])) m.groupValues[2].length else 0
        val formatted = if (width > 0) nextNum.toString().padStart(width, '0') else nextNum.toString()
        updated[idx] = m.groupValues[1] + formatted + m.groupValues[3] + m.groupValues[4] + m.groupValues[5]
        prevOld = curNum
        nextNum++
    }

    val text = updated.joinToString("\n")
    if (text == newText) return next

    var start = 0
    while (start < newText.length && start < text.length && newText[start] == text[start]) start++
    var endOld = newText.length
    var endNew = text.length
    while (endOld > start && endNew > start && newText[endOld - 1] == text[endNew - 1]) {
        endOld--
        endNew--
    }
    val delta = (endNew - start) - (endOld - start)
    fun adjust(pos: Int): Int = when {
        pos >= endOld -> (pos + delta).coerceIn(0, text.length)
        pos > start -> endNew.coerceIn(0, text.length)
        else -> pos.coerceIn(0, text.length)
    }
    return next.copy(
        text = text,
        selection = TextRange(adjust(next.selection.start), adjust(next.selection.end))
    )
}
