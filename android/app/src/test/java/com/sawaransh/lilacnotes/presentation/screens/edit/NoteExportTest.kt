package com.sawaransh.lilacnotes.presentation.screens.edit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

class NoteExportTest {

    @Test
    fun rendersMarkdownTextHtmlAndPdfCleanly() {
        val title = "Release Plan <v1.5>"
        val body = "## Goals\n- Ship **bold** and *italic* export\n- [x] Done task\n- [ ] Open task\n> Keep notes private\n```\nlet x = (1 + 2);\n```\nVisit [Lilac](https://example.com) and foo_bar_baz"

        val md = String(NoteExport.render(title, body, ExportFormat.MARKDOWN), StandardCharsets.UTF_8)
        assertTrue(md.startsWith("# Release Plan <v1.5>\n\n## Goals"))

        val txt = String(NoteExport.render(title, body, ExportFormat.TEXT), StandardCharsets.UTF_8)
        assertTrue(txt.startsWith("Release Plan <v1.5>\n\nGoals\n- Ship bold and italic export"))
        assertTrue(txt.contains("[x] Done task"))
        assertTrue(txt.contains("[ ] Open task"))
        assertTrue(txt.contains("Visit Lilac (https://example.com) and foo_bar_baz"))

        val html = String(NoteExport.render(title, body, ExportFormat.HTML), StandardCharsets.UTF_8)
        assertTrue(html.startsWith("<!doctype html>"))
        assertTrue(html.contains("&lt;v1.5&gt;"))
        assertTrue(html.contains("<strong>bold</strong>"))
        assertTrue(html.contains("<em>italic</em>"))
        assertTrue(html.contains("<input type=\"checkbox\" disabled checked>"))
        assertTrue(html.contains("<a href=\"https://example.com\">Lilac</a>"))
        assertTrue(html.contains("foo_bar_baz"))

        val pdf = NoteExport.render(title, body, ExportFormat.PDF)
        val pdfStr = String(pdf, StandardCharsets.ISO_8859_1)
        assertTrue(pdfStr.startsWith("%PDF-1.4\n"))
        assertTrue(pdfStr.contains("xref\n"))
        assertTrue(pdfStr.contains("%%EOF\n"))
        assertTrue(pdfStr.contains("let x = \\(1 + 2\\);"))
        assertTrue(pdfStr.contains("/BaseFont /Helvetica-Bold"))
    }

    @Test
    fun pdfPaginatesLongNotesAndZipHandlesDuplicateTitles() {
        val longBody = (1..80).joinToString("\n") { "$it. Line number $it with enough detail to span multiple pages." }
        val pdfStr = String(NoteExport.render("Long Note", longBody, ExportFormat.PDF), StandardCharsets.ISO_8859_1)
        assertTrue(pdfStr.contains("/Count 2") || pdfStr.contains("/Count 3"))
        assertTrue(pdfStr.contains("Page 1 of "))
        assertTrue(pdfStr.contains("%%EOF\n"))

        val zipBytes = NoteExport.renderZip(
            listOf("Meeting" to "First", "Meeting" to "Second"),
            ExportFormat.TEXT
        )
        val entries = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries.add(entry.name)
            }
        }
        assertEquals(listOf("Meeting.txt", "Meeting (2).txt"), entries)
    }
}
