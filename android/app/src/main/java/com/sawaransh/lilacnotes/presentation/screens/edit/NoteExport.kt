package com.sawaransh.lilacnotes.presentation.screens.edit

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawaransh.lilacnotes.presentation.Status
import com.sawaransh.lilacnotes.presentation.components.material.MaterialText
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.shapeManager
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.settingsSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.floor

enum class ExportFormat(
    val ext: String,
    val mimeType: String,
    val displayName: String,
    val label: String,
    val description: String,
) {
    MARKDOWN("md", "text/markdown", "Markdown", "Markdown (.md)", "Keep formatting, checklists, and links"),
    TEXT("txt", "text/plain", "Plain Text", "Plain Text (.txt)", "Clean text readable in any editor"),
    PDF("pdf", "application/pdf", "PDF", "PDF (.pdf)", "Best for Western European text. Use HTML for other scripts or emoji."),
    HTML("html", "text/html", "HTML", "HTML (.html)", "Standalone web page with styling"),
}

private val legacyTaskRegex = Regex("""^([ \t]*)\[([ xX])\]($|\s.*)$""")
private val desktopImageRegex = Regex("""!\(desktop:([0-9a-f-]{36})\)""")
private val unsafeFileChars = Regex("""[^\p{L}\p{N} _-]""")

object NoteExport {
    fun safeFileName(title: String): String =
        title.replace('\r', ' ').replace('\n', ' ').trim()
            .ifEmpty { "Untitled" }
            .take(80)
            .replace(unsafeFileChars, "_")

    fun render(title: String, body: String, format: ExportFormat): ByteArray = when (format) {
        ExportFormat.MARKDOWN -> renderMarkdown(title, body).toByteArray(StandardCharsets.UTF_8)
        ExportFormat.TEXT -> renderText(title, body).toByteArray(StandardCharsets.UTF_8)
        ExportFormat.HTML -> renderHtml(title, body).toByteArray(StandardCharsets.UTF_8)
        ExportFormat.PDF -> renderPdf(title, body)
    }

    fun renderZip(notes: List<Pair<String, String>>, format: ExportFormat): ByteArray {
        val out = ByteArrayOutputStream()
        val used = HashSet<String>()
        ZipOutputStream(out).use { zip ->
            for ((title, body) in notes) {
                val base = safeFileName(title)
                var filename = "$base.${format.ext}"
                var index = 1
                while (!used.add(filename.lowercase(Locale.ROOT))) {
                    index++
                    filename = "$base ($index).${format.ext}"
                }
                zip.putNextEntry(ZipEntry(filename))
                zip.write(render(title, body, format))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun cleanTitle(title: String): String =
        title.replace('\r', ' ').replace('\n', ' ').trim()

    private fun normalizeBody(raw: String): String {
        var fence: String? = null
        return raw.split('\n').joinToString("\n") { line ->
            val value = line.trim()
            val task = legacyTaskRegex.matchEntire(line)?.groupValues
            val photo = desktopImageRegex.matchEntire(value)
            when {
                fence != null -> line.also { if (value == fence) fence = null }
                value.startsWith("```") || value.startsWith("~~~") -> line.also { fence = value.take(3) }
                task != null -> task[1] + "- [" + task[2].lowercase(Locale.ROOT) + "]" + task[3]
                photo != null -> "![Image](attachments/" + photo.groupValues[1] + ".png)"
                value.startsWith("!(/") && value.endsWith(')') -> "![Image](" + value.substring(2)
                else -> line
            }
        }
    }

    fun renderMarkdown(title: String, body: String): String {
        val t = cleanTitle(title)
        val content = normalizeBody(body)
        return if (t.isEmpty()) content else "# $t\n\n$content"
    }

    private fun stripInlineMarkdown(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '`') {
                val end = input.indexOf('`', i + 1)
                if (end != -1) {
                    out.append(input, i + 1, end)
                    i = end + 1
                    continue
                }
            }
            if (c == '[') {
                val mid = input.indexOf("](", i + 1)
                if (mid != -1) {
                    val close = input.indexOf(')', mid + 2)
                    if (close != -1) {
                        val label = input.substring(i + 1, mid)
                        val url = input.substring(mid + 2, close)
                        if (label.isNotEmpty() && url.isNotEmpty() && !label.contains('\n')) {
                            out.append(stripInlineMarkdown(label))
                            if (url != label) out.append(" (").append(url).append(')')
                            i = close + 1
                            continue
                        }
                    }
                }
            }
            var matched = false
            for (delim in arrayOf("**", "~~", "==")) {
                if (input.startsWith(delim, i)) {
                    val end = input.indexOf(delim, i + 2)
                    if (end > i + 2) {
                        out.append(stripInlineMarkdown(input.substring(i + 2, end)))
                        i = end + 2
                        matched = true
                        break
                    }
                }
            }
            if (matched) continue
            if (c == '*' || c == '_') {
                val startOk = c == '*' || i == 0 || !input[i - 1].isLetterOrDigit()
                if (startOk) {
                    val end = input.indexOf(c, i + 1)
                    if (end > i + 1) {
                        val inner = input.substring(i + 1, end)
                        val afterIdx = end + 1
                        val endOk = c == '*' || afterIdx >= input.length || !input[afterIdx].isLetterOrDigit()
                        if (!inner.startsWith(' ') && !inner.endsWith(' ') && endOk) {
                            out.append(stripInlineMarkdown(inner))
                            i = afterIdx
                            continue
                        }
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private data class ParsedTask(val indent: String, val checked: Boolean, val text: String)

    private fun parseTask(line: String): ParsedTask? {
        val trimmed = line.trimStart()
        val indent = line.substring(0, line.length - trimmed.length)
        val rest = when {
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") ->
                trimmed.substring(2).trimStart()
            else -> trimmed
        }
        val (checked, tail) = when {
            rest.startsWith("[ ]") -> false to rest.substring(3)
            rest.startsWith("[x]") || rest.startsWith("[X]") -> true to rest.substring(3)
            else -> return null
        }
        if (tail.isNotEmpty() && !tail[0].isWhitespace()) return null
        return ParsedTask(indent, checked, tail.trimStart())
    }

    private fun parseHeading(line: String): Pair<Int, String>? {
        var hashes = 0
        while (hashes < line.length && line[hashes] == '#') hashes++
        if (hashes !in 1..6) return null
        val rest = line.substring(hashes)
        if (rest.isNotEmpty() && !rest[0].isWhitespace()) return null
        return hashes to rest.trim()
    }

    private fun isPhoto(line: String): Boolean {
        val t = line.trim()
        return (t.startsWith("![Image](") || t.startsWith("!(")) && t.endsWith(')')
    }

    private fun stripBullet(trimmed: String): String? = when {
        trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ") -> trimmed.substring(2)
        else -> null
    }

    fun renderText(title: String, body: String): String {
        val t = cleanTitle(title)
        val normalized = normalizeBody(body)
        val lines = mutableListOf<String>()
        if (t.isNotEmpty()) {
            lines.add(t)
            if (normalized.isNotBlank()) lines.add("")
        }
        var inFence = false
        for (raw in normalized.split('\n')) {
            val trimmed = raw.trimStart()
            if (trimmed.startsWith("```")) {
                inFence = !inFence
                continue
            }
            if (inFence) {
                lines.add(raw)
                continue
            }
            val task = parseTask(raw)
            val heading = parseHeading(raw)
            val bullet = stripBullet(trimmed)
            when {
                task != null -> {
                    val mark = if (task.checked) "[x]" else "[ ]"
                    val clean = stripInlineMarkdown(task.text)
                    lines.add(if (clean.isEmpty()) "${task.indent}$mark" else "${task.indent}$mark $clean")
                }
                isPhoto(raw) -> lines.add("[Image]")
                heading != null -> lines.add(stripInlineMarkdown(heading.second))
                trimmed == "---" -> lines.add("----------------------------------------")
                trimmed.startsWith(">") -> lines.add("> " + stripInlineMarkdown(trimmed.substring(1).trim()))
                bullet != null -> {
                    val indent = raw.substring(0, raw.length - trimmed.length)
                    lines.add("$indent- " + stripInlineMarkdown(bullet))
                }
                else -> lines.add(stripInlineMarkdown(raw))
            }
        }
        return lines.joinToString("\n")
    }

    private fun escapeHtml(s: String): String {
        val out = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&#39;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    private fun renderInlineHtml(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '`') {
                val end = input.indexOf('`', i + 1)
                if (end != -1) {
                    out.append("<code>").append(escapeHtml(input.substring(i + 1, end))).append("</code>")
                    i = end + 1
                    continue
                }
            }
            if (c == '[') {
                val mid = input.indexOf("](", i + 1)
                if (mid != -1) {
                    val close = input.indexOf(')', mid + 2)
                    if (close != -1) {
                        val label = input.substring(i + 1, mid)
                        val url = input.substring(mid + 2, close)
                        if (label.isNotEmpty() && (url.startsWith("http://") || url.startsWith("https://"))) {
                            out.append("<a href=\"").append(escapeHtml(url)).append("\">")
                                .append(renderInlineHtml(label)).append("</a>")
                            i = close + 1
                            continue
                        }
                    }
                }
            }
            var matched = false
            for ((delim, open, close) in listOf(
                Triple("**", "<strong>", "</strong>"),
                Triple("~~", "<del>", "</del>"),
                Triple("==", "<mark>", "</mark>"),
            )) {
                if (input.startsWith(delim, i)) {
                    val end = input.indexOf(delim, i + 2)
                    if (end > i + 2) {
                        out.append(open).append(renderInlineHtml(input.substring(i + 2, end))).append(close)
                        i = end + 2
                        matched = true
                        break
                    }
                }
            }
            if (matched) continue
            if (c == '*' || c == '_') {
                val open = if (c == '_') "<u>" else "<em>"
                val close = if (c == '_') "</u>" else "</em>"
                val startOk = c == '*' || i == 0 || !input[i - 1].isLetterOrDigit()
                if (startOk) {
                    val end = input.indexOf(c, i + 1)
                    if (end > i + 1) {
                        val inner = input.substring(i + 1, end)
                        val afterIdx = end + 1
                        val endOk = c == '*' || afterIdx >= input.length || !input[afterIdx].isLetterOrDigit()
                        if (!inner.startsWith(' ') && !inner.endsWith(' ') && endOk) {
                            out.append(open).append(renderInlineHtml(inner)).append(close)
                            i = afterIdx
                            continue
                        }
                    }
                }
            }
            when (c) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&#39;")
                else -> out.append(c)
            }
            i++
        }
        return out.toString()
    }

    fun renderHtml(title: String, body: String): String {
        val t = cleanTitle(title)
        val docTitle = t.ifEmpty { "Untitled" }
        val lines = normalizeBody(body).split('\n')
        val html = StringBuilder()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                val code = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    code.add(lines[i])
                    i++
                }
                html.append("<pre><code>").append(escapeHtml(code.joinToString("\n"))).append("</code></pre>\n")
                i++
                continue
            }
            val task = parseTask(line)
            val heading = parseHeading(line)
            val bullet = stripBullet(trimmed)
            when {
                task != null -> {
                    val pad = (task.indent.length * 8).coerceAtMost(80)
                    val checkedAttr = if (task.checked) " checked" else ""
                    html.append("<div class=\"task\" style=\"margin-left:${pad}px\"><input type=\"checkbox\" disabled$checkedAttr><span>")
                        .append(renderInlineHtml(task.text)).append("</span></div>\n")
                }
                isPhoto(line) -> html.append("<p>[Image]</p>\n")
                heading != null -> html.append("<h${heading.first}>").append(renderInlineHtml(heading.second))
                    .append("</h${heading.first}>\n")
                line.trim() == "---" -> html.append("<hr>\n")
                line.trim().startsWith(">") -> html.append("<blockquote>")
                    .append(renderInlineHtml(line.trim().substring(1).trim())).append("</blockquote>\n")
                bullet != null -> {
                    val indent = line.substring(0, line.length - trimmed.length)
                    html.append("<p>").append(escapeHtml(indent)).append("&bull; ")
                        .append(renderInlineHtml(bullet)).append("</p>\n")
                }
                line.isEmpty() -> html.append("<p><br></p>\n")
                else -> html.append("<p>").append(renderInlineHtml(line)).append("</p>\n")
            }
            i++
        }
        val headingHtml = if (t.isEmpty()) "" else "<h1 class=\"note-title\">${escapeHtml(t)}</h1>\n"
        return """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${escapeHtml(docTitle)}</title>
<style>
:root { color-scheme: light dark; }
body { margin: 0; padding: 32px 20px; font: 16px/1.6 -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #faf8fc; color: #201c29; }
article { max-width: 760px; margin: 0 auto; background: #fff; padding: 32px 36px; border-radius: 20px; box-shadow: 0 1px 4px rgba(33,17,53,.08); }
.note-title { margin: 0 0 18px; padding-bottom: 12px; border-bottom: 1px solid #ece7f2; font-size: 1.75em; }
h1, h2, h3, h4, h5, h6 { margin: 16px 0 6px; line-height: 1.3; }
p { margin: 0 0 6px; white-space: pre-wrap; overflow-wrap: anywhere; }
pre { margin: 10px 0; padding: 14px 16px; background: #f4f1f8; border-radius: 10px; overflow-x: auto; }
code { font: 0.92em/1.5 ui-monospace, SFMono-Regular, Menlo, monospace; background: #f4f1f8; padding: 2px 5px; border-radius: 5px; }
pre code { background: none; padding: 0; }
blockquote { margin: 8px 0; padding: 2px 0 2px 14px; border-left: 4px solid #c9bae0; color: #544d63; }
hr { border: 0; border-top: 1px solid #d9d2e3; margin: 16px 0; }
mark { background: #f5eb85; padding: 1px 3px; border-radius: 3px; }
.task { display: flex; align-items: flex-start; gap: 10px; margin: 4px 0; }
.task input { margin-top: 5px; accent-color: #70538f; }
a { color: #70538f; }
@media (prefers-color-scheme: dark) { body { background: #17141d; color: #edeaf3; } article { background: #25222b; box-shadow: none; } .note-title { border-color: #363041; } pre, code { background: #1c1824; } blockquote { border-color: #6d598a; color: #c9c3d2; } a { color: #d5bced; } }
@media print { body { background: #fff; padding: 0; } article { box-shadow: none; padding: 0; max-width: none; } }
</style>
</head>
<body>
<article>
$headingHtml$html</article>
</body>
</html>
"""
    }

    private fun toWinAnsi(text: String): ByteArray {
        val out = ByteArrayOutputStream(text.length)
        for (ch in text) {
            val code = ch.code
            when {
                code in 0x20..0x7E || code in 0xA0..0xFF -> out.write(code)
                ch == '\u2022' -> out.write(0x95)
                ch == '\u2013' -> out.write(0x96)
                ch == '\u2014' -> out.write(0x97)
                ch == '\u2018' -> out.write(0x91)
                ch == '\u2019' -> out.write(0x92)
                ch == '\u201C' -> out.write(0x93)
                ch == '\u201D' -> out.write(0x94)
                ch == '\u2026' -> out.write(0x85)
                ch == '\u20AC' -> out.write(0x80)
                ch == '\t' -> out.write("    ".toByteArray(StandardCharsets.US_ASCII))
                else -> out.write('?'.code)
            }
        }
        return out.toByteArray()
    }

    private fun pdfEscape(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size + 8)
        out.write('('.code)
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            when (b) {
                '('.code, ')'.code, '\\'.code -> {
                    out.write('\\'.code)
                    out.write(b)
                }
                in 0x20..0x7E -> out.write(b)
                else -> out.write(String.format(Locale.US, "\\%03o", b).toByteArray(StandardCharsets.US_ASCII))
            }
        }
        out.write(')'.code)
        return out.toByteArray()
    }

    private fun wrapText(text: String, maxCharsRaw: Int): List<String> {
        val maxChars = maxCharsRaw.coerceAtLeast(12)
        if (text.isEmpty()) return listOf("")
        val lines = mutableListOf<String>()
        val current = StringBuilder()
        for (word in text.split(' ')) {
            if (current.isEmpty()) {
                if (word.length <= maxChars) current.append(word)
                else {
                    for (ch in word) {
                        if (current.length >= maxChars) {
                            lines.add(current.toString())
                            current.clear()
                        }
                        current.append(ch)
                    }
                }
            } else if (current.length + 1 + word.length <= maxChars) {
                current.append(' ').append(word)
            } else {
                lines.add(current.toString())
                current.clear()
                if (word.length <= maxChars) current.append(word)
                else {
                    for (ch in word) {
                        if (current.length >= maxChars) {
                            lines.add(current.toString())
                            current.clear()
                        }
                        current.append(ch)
                    }
                }
            }
        }
        lines.add(current.toString())
        return lines
    }

    private class PdfBuilder {
        companion object {
            const val PAGE_W = 612f
            const val PAGE_H = 792f
            const val MARGIN_X = 54f
            const val TOP_Y = 738f
            const val BOTTOM_Y = 58f
        }

        val pages = mutableListOf(ByteArrayOutputStream())
        var y = TOP_Y

        fun stream(): ByteArrayOutputStream = pages.last()

        fun ensure(height: Float) {
            if (y - height < BOTTOM_Y) {
                pages.add(ByteArrayOutputStream())
                y = TOP_Y
            }
        }

        fun writeRaw(s: String) {
            stream().write(s.toByteArray(StandardCharsets.US_ASCII))
        }

        fun drawText(font: String, size: Float, x: Float, yPos: Float, r: Float, g: Float, b: Float, text: String) {
            val encoded = pdfEscape(toWinAnsi(text))
            val s = stream()
            s.write(String.format(Locale.US, "BT /%s %.1f Tf %.3f %.3f %.3f rg %.1f %.1f Td ", font, size, r, g, b, x, yPos).toByteArray(StandardCharsets.US_ASCII))
            s.write(encoded)
            s.write(" Tj ET\n".toByteArray(StandardCharsets.US_ASCII))
        }

        fun writeWrapped(font: String, size: Float, leading: Float, x: Float, r: Float, g: Float, b: Float, text: String) {
            val usable = (PAGE_W - MARGIN_X - x).coerceAtLeast(100f)
            val charW = if (font == "F3") size * 0.60f else size * 0.51f
            val maxChars = floor((usable / charW).toDouble()).toInt()
            for (line in wrapText(text, maxChars)) {
                ensure(leading)
                drawText(font, size, x, y, r, g, b, line)
                y -= leading
            }
        }

        fun drawCheckbox(x: Float, baselineY: Float, checked: Boolean) {
            val cy = baselineY + 0.5f
            if (checked) {
                writeRaw(
                    String.format(
                        Locale.US,
                        "q 0.439 0.325 0.561 rg %.1f %.1f 8.5 8.5 re f 1 1 1 RG 1.2 w %.1f %.1f m %.1f %.1f l %.1f %.1f l S Q\n",
                        x, cy, x + 1.8f, cy + 4.2f, x + 3.6f, cy + 2.2f, x + 6.9f, cy + 6.5f
                    )
                )
            } else {
                writeRaw(String.format(Locale.US, "q 0.439 0.325 0.561 RG 0.9 w %.1f %.1f 8.5 8.5 re S Q\n", x, cy))
            }
        }

        fun finish(): ByteArray {
            val total = pages.size
            if (total > 1) {
                for (idx in pages.indices) {
                    val label = "Page ${idx + 1} of $total"
                    val encoded = pdfEscape(toWinAnsi(label))
                    pages[idx].write("BT /F1 9.0 Tf 0.45 0.42 0.50 rg 276.0 30.0 Td ".toByteArray(StandardCharsets.US_ASCII))
                    pages[idx].write(encoded)
                    pages[idx].write(" Tj ET\n".toByteArray(StandardCharsets.US_ASCII))
                }
            }
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf('%'.code.toByte(), 'P'.code.toByte(), 'D'.code.toByte(), 'F'.code.toByte(), '-'.code.toByte(), '1'.code.toByte(), '.'.code.toByte(), '4'.code.toByte(), '\n'.code.toByte(), '%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
            val offsets = mutableListOf(0)
            fun writeObj(id: Int, body: ByteArray) {
                offsets.add(out.size())
                out.write("$id 0 obj\n".toByteArray(StandardCharsets.US_ASCII))
                out.write(body)
                out.write("\nendobj\n".toByteArray(StandardCharsets.US_ASCII))
            }
            writeObj(1, "<< /Type /Catalog /Pages 2 0 R >>".toByteArray(StandardCharsets.US_ASCII))
            val kids = (0 until total).joinToString(" ") { "${6 + it * 2} 0 R" }
            writeObj(2, "<< /Type /Pages /Kids [$kids] /Count $total >>".toByteArray(StandardCharsets.US_ASCII))
            writeObj(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>".toByteArray(StandardCharsets.US_ASCII))
            writeObj(4, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>".toByteArray(StandardCharsets.US_ASCII))
            writeObj(5, "<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>".toByteArray(StandardCharsets.US_ASCII))
            for (i in 0 until total) {
                val pageId = 6 + i * 2
                val contentId = pageId + 1
                val content = pages[i].toByteArray()
                val pageDict = String.format(
                    Locale.US,
                    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.0f %.0f] /Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R >> >> /Contents %d 0 R >>",
                    PAGE_W, PAGE_H, contentId
                )
                writeObj(pageId, pageDict.toByteArray(StandardCharsets.US_ASCII))
                val streamObj = ByteArrayOutputStream()
                streamObj.write("<< /Length ${content.size} >>\nstream\n".toByteArray(StandardCharsets.US_ASCII))
                streamObj.write(content)
                streamObj.write("endstream".toByteArray(StandardCharsets.US_ASCII))
                writeObj(contentId, streamObj.toByteArray())
            }
            val xrefOffset = out.size()
            out.write("xref\n0 ${offsets.size}\n0000000000 65535 f \n".toByteArray(StandardCharsets.US_ASCII))
            for (idx in 1 until offsets.size) {
                out.write(String.format(Locale.US, "%010d 00000 n \n", offsets[idx]).toByteArray(StandardCharsets.US_ASCII))
            }
            out.write("trailer\n<< /Size ${offsets.size} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n".toByteArray(StandardCharsets.US_ASCII))
            return out.toByteArray()
        }
    }

    fun renderPdf(title: String, body: String): ByteArray {
        val pdf = PdfBuilder()
        val t = cleanTitle(title)
        val fgR = 0.125f; val fgG = 0.110f; val fgB = 0.161f
        val subR = 0.384f; val subG = 0.365f; val subB = 0.420f

        if (t.isNotEmpty()) {
            pdf.writeWrapped("F2", 19f, 24f, PdfBuilder.MARGIN_X, fgR, fgG, fgB, t)
            pdf.y -= 2f
            val ruleY = pdf.y
            pdf.writeRaw(String.format(Locale.US, "q 0.85 0.82 0.90 RG 0.8 w %.1f %.1f m %.1f %.1f l S Q\n", PdfBuilder.MARGIN_X, ruleY, PdfBuilder.PAGE_W - PdfBuilder.MARGIN_X, ruleY))
            pdf.y -= 16f
        }

        val lines = normalizeBody(body).split('\n')
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val trimmed = raw.trimStart()
            if (trimmed.startsWith("```")) {
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                val leading = 13.5f
                for (code in codeLines) {
                    for (seg in wrapText(code, 78)) {
                        pdf.ensure(leading + 4f)
                        val cy = pdf.y
                        pdf.writeRaw(String.format(Locale.US, "q 0.957 0.945 0.973 rg %.1f %.1f %.1f %.1f re f Q\n", PdfBuilder.MARGIN_X, cy - 3.5f, PdfBuilder.PAGE_W - 2f * PdfBuilder.MARGIN_X, leading))
                        pdf.drawText("F3", 9.5f, PdfBuilder.MARGIN_X + 8f, cy, fgR, fgG, fgB, seg)
                        pdf.y -= leading
                    }
                }
                pdf.y -= 6f
                i++
                continue
            }
            val task = parseTask(raw)
            val heading = parseHeading(raw)
            val bullet = stripBullet(trimmed)
            when {
                task != null -> {
                    val pad = (task.indent.length * 6f).coerceAtMost(60f)
                    val boxX = PdfBuilder.MARGIN_X + pad
                    val textX = boxX + 15f
                    val clean = stripInlineMarkdown(task.text)
                    val maxChars = floor(((PdfBuilder.PAGE_W - PdfBuilder.MARGIN_X - textX) / (11f * 0.51f)).toDouble()).toInt()
                    wrapText(clean, maxChars).forEachIndexed { idx, seg ->
                        pdf.ensure(16f)
                        val cy = pdf.y
                        if (idx == 0) pdf.drawCheckbox(boxX, cy, task.checked)
                        pdf.drawText("F1", 11f, textX, cy, fgR, fgG, fgB, seg)
                        pdf.y -= 16f
                    }
                }
                isPhoto(raw) -> pdf.writeWrapped("F1", 10.5f, 16f, PdfBuilder.MARGIN_X, subR, subG, subB, "[Image]")
                heading != null -> {
                    pdf.y -= 4f
                    val (size, leading) = when (heading.first) {
                        1 -> 16f to 22f
                        2 -> 14f to 20f
                        else -> 12f to 18f
                    }
                    pdf.writeWrapped("F2", size, leading, PdfBuilder.MARGIN_X, fgR, fgG, fgB, stripInlineMarkdown(heading.second))
                    pdf.y -= 2f
                }
                raw.trim() == "---" -> {
                    pdf.ensure(14f)
                    val ry = pdf.y + 4f
                    pdf.writeRaw(String.format(Locale.US, "q 0.80 0.77 0.85 RG 0.8 w %.1f %.1f m %.1f %.1f l S Q\n", PdfBuilder.MARGIN_X, ry, PdfBuilder.PAGE_W - PdfBuilder.MARGIN_X, ry))
                    pdf.y -= 14f
                }
                raw.trim().startsWith(">") -> {
                    val clean = stripInlineMarkdown(raw.trim().substring(1).trim())
                    val textX = PdfBuilder.MARGIN_X + 14f
                    val maxChars = floor(((PdfBuilder.PAGE_W - PdfBuilder.MARGIN_X - textX) / (11f * 0.51f)).toDouble()).toInt()
                    for (seg in wrapText(clean, maxChars)) {
                        pdf.ensure(16f)
                        val cy = pdf.y
                        pdf.writeRaw(String.format(Locale.US, "q 0.78 0.72 0.86 RG 2.2 w %.1f %.1f m %.1f %.1f l S Q\n", PdfBuilder.MARGIN_X + 4f, cy - 3f, PdfBuilder.MARGIN_X + 4f, cy + 10.5f))
                        pdf.drawText("F1", 11f, textX, cy, subR, subG, subB, seg)
                        pdf.y -= 16f
                    }
                }
                bullet != null -> {
                    val indentLen = raw.length - trimmed.length
                    val pad = (indentLen * 6f).coerceAtMost(60f)
                    val clean = "\u2022 " + stripInlineMarkdown(bullet)
                    pdf.writeWrapped("F1", 11f, 16f, PdfBuilder.MARGIN_X + pad, fgR, fgG, fgB, clean)
                }
                raw.isEmpty() -> pdf.y -= 10f
                else -> pdf.writeWrapped("F1", 11f, 16f, PdfBuilder.MARGIN_X, fgR, fgG, fgB, stripInlineMarkdown(raw))
            }
            i++
        }
        return pdf.finish()
    }
}

private fun ExportFormat.icon(): ImageVector = when (this) {
    ExportFormat.MARKDOWN -> Icons.Rounded.Description
    ExportFormat.TEXT -> Icons.AutoMirrored.Rounded.Notes
    ExportFormat.PDF -> Icons.Rounded.PictureAsPdf
    ExportFormat.HTML -> Icons.Rounded.Code
}

@Composable
fun rememberNoteExporter(
    onSuccess: () -> Unit = {},
): (List<Pair<String, String>>, ExportFormat) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingNotes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var pendingFormat by remember { mutableStateOf(ExportFormat.MARKDOWN) }

    fun writeToUri(uri: Uri?) {
        val notes = pendingNotes
        pendingNotes = emptyList()
        if (uri == null || notes.isEmpty()) return
        val format = pendingFormat
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = if (notes.size == 1) {
                        NoteExport.render(notes[0].first, notes[0].second, format)
                    } else {
                        NoteExport.renderZip(notes, format)
                    }
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                }.isSuccess
            }
            if (ok) {
                Status.show("Exported as ${format.displayName}.")
                onSuccess()
            } else {
                Status.show("Could not export the note.", true)
            }
        }
    }

    val mdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.MARKDOWN.mimeType)) { writeToUri(it) }
    val txtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.TEXT.mimeType)) { writeToUri(it) }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.PDF.mimeType)) { writeToUri(it) }
    val htmlLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.HTML.mimeType)) { writeToUri(it) }
    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { writeToUri(it) }

    return { notes, format ->
        if (notes.isNotEmpty()) {
            pendingNotes = notes
            pendingFormat = format
            if (notes.size > 1) {
                zipLauncher.launch("Lilac Notes (${format.ext}).zip")
            } else {
                val filename = "${NoteExport.safeFileName(notes[0].first)}.${format.ext}"
                when (format) {
                    ExportFormat.MARKDOWN -> mdLauncher.launch(filename)
                    ExportFormat.TEXT -> txtLauncher.launch(filename)
                    ExportFormat.PDF -> pdfLauncher.launch(filename)
                    ExportFormat.HTML -> htmlLauncher.launch(filename)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportFormatSheet(
    title: String,
    cornerRadius: Int,
    onDismiss: () -> Unit,
    onSelect: (ExportFormat) -> Unit,
) {
    ModalBottomSheet(
        containerColor = MaterialTheme.colorScheme.background,
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.padding(20.dp, 0.dp, 20.dp, 24.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp, bottom = 14.dp),
            )
            val formats = ExportFormat.entries
            formats.forEachIndexed { idx, format ->
                val shape = shapeManager(
                    isFirst = idx == 0,
                    isLast = idx == formats.lastIndex,
                    radius = cornerRadius,
                )
                Box(
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .clip(shape)
                        .background(settingsSurface())
                        .clickable {
                            onDismiss()
                            onSelect(format)
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .heightIn(min = 58.dp)
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Icon(
                                imageVector = format.icon(),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(13.dp))
                            MaterialText(
                                title = format.label,
                                description = format.description,
                                titleSize = 15.sp,
                                descriptionSize = 13.sp
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                            contentDescription = null,
                            modifier = Modifier.scale(0.6f),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
