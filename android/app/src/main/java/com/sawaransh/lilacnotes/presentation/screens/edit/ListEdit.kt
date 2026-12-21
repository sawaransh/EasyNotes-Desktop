package com.sawaransh.lilacnotes.presentation.screens.edit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

private val listMarker = Regex("""^([ \t]*)(?:(\d{1,9})([.)])|([-*+][ \t]+)?\[[ xX]\])([ \t]+|$)(.*)$""")

internal fun continueList(old: TextFieldValue, next: TextFieldValue): TextFieldValue {
    val i = old.selection.start
    if (!old.selection.collapsed || next.selection != TextRange(i + 1) ||
        next.text.length != old.text.length + 1 || next.text.getOrNull(i) != '\n' ||
        next.text.removeRange(i, i + 1) != old.text) return next
    val before = old.text.take(i)
    val row = before.substringAfterLast('\n')
    val (indent, number, separator, bullet, gap, content) = listMarker.matchEntire(row)?.destructured ?: return next
    if (number.isNotEmpty() && gap.isEmpty()) return next
    if (before.lineSequence().count { it.trimStart().startsWith("\u0060\u0060\u0060") } % 2 != 0) return next
    if (content.isBlank() && old.text.drop(i).substringBefore('\n').isBlank())
        return TextFieldValue(old.text.removeRange(i - row.length, i), TextRange(i - row.length))
    val marker = if (number.isEmpty()) bullet + "[ ]" else
        (number.toInt() + 1).toString().padStart(number.length, '0') + separator
    val prefix = indent + marker + gap.ifEmpty { " " }
    return TextFieldValue(before + "\n" + prefix + old.text.drop(i), TextRange(i + 1 + prefix.length))
}
