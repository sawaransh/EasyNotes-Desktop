use crate::db::valid;
use anyhow::{bail, Result};
use base64::{engine::general_purpose::STANDARD, Engine};
use serde_json::Value as V;
use std::{fs, io::Write, path::Path};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Format {
    Markdown,
    Text,
    Html,
    Pdf,
}

impl Format {
    pub fn parse(raw: &str) -> Result<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "md" | "markdown" => Ok(Self::Markdown),
            "txt" | "text" => Ok(Self::Text),
            "html" | "htm" => Ok(Self::Html),
            "pdf" => Ok(Self::Pdf),
            other => bail!("Unsupported export format: {other}"),
        }
    }

    pub fn ext(self) -> &'static str {
        match self {
            Self::Markdown => "md",
            Self::Text => "txt",
            Self::Html => "html",
            Self::Pdf => "pdf",
        }
    }

    pub fn filter_name(self) -> &'static str {
        match self {
            Self::Markdown => "Markdown",
            Self::Text => "Plain Text",
            Self::Html => "HTML",
            Self::Pdf => "PDF",
        }
    }
}

pub fn render_note(root: &Path, note: &V, format: Format) -> Result<Vec<u8>> {
    match format {
        Format::Markdown => Ok(crate::markdown::render(note).into_bytes()),
        Format::Text => Ok(render_text(note).into_bytes()),
        Format::Html => Ok(render_html(root, note).into_bytes()),
        Format::Pdf => Ok(render_pdf(note)),
    }
}

fn note_title(note: &V) -> String {
    note["title"]
        .as_str()
        .unwrap_or("")
        .replace(['\r', '\n'], " ")
        .trim()
        .to_owned()
}

fn strip_inline_markdown(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = String::with_capacity(input.len());
    let mut i = 0;
    while i < bytes.len() {
        // Inline code: `code`
        if bytes[i] == b'`' {
            if let Some(end) = input[i + 1..].find('`') {
                out.push_str(&input[i + 1..i + 1 + end]);
                i += end + 2;
                continue;
            }
        }
        // Markdown link: [label](url)
        if bytes[i] == b'[' {
            if let Some(mid) = input[i + 1..].find("](") {
                let label_end = i + 1 + mid;
                if let Some(close) = input[label_end + 2..].find(')') {
                    let label = &input[i + 1..label_end];
                    let url = &input[label_end + 2..label_end + 2 + close];
                    if !label.is_empty() && !url.is_empty() && !label.contains('\n') {
                        out.push_str(&strip_inline_markdown(label));
                        if url != label {
                            out.push_str(" (");
                            out.push_str(url);
                            out.push(')');
                        }
                        i = label_end + 2 + close + 1;
                        continue;
                    }
                }
            }
        }
        // Paired double delimiters: **, ~~, ==
        let mut matched = false;
        for delim in ["**", "~~", "=="] {
            if input[i..].starts_with(delim) {
                if let Some(end) = input[i + 2..].find(delim) {
                    if end > 0 {
                        out.push_str(&strip_inline_markdown(&input[i + 2..i + 2 + end]));
                        i += end + 4;
                        matched = true;
                        break;
                    }
                }
            }
        }
        if matched {
            continue;
        }
        // Paired single delimiters: *italic* or _underline_ (only at word boundaries for _)
        if bytes[i] == b'*' || bytes[i] == b'_' {
            let ch = bytes[i] as char;
            let boundary_ok = ch == '*'
                || i == 0
                || !input[..i].chars().next_back().is_some_and(char::is_alphanumeric);
            if boundary_ok {
                if let Some(end) = input[i + 1..].find(ch) {
                    let inner = &input[i + 1..i + 1 + end];
                    let after_idx = i + 1 + end + 1;
                    let end_ok = ch == '*'
                        || after_idx >= input.len()
                        || !input[after_idx..]
                            .chars()
                            .next()
                            .is_some_and(char::is_alphanumeric);
                    if !inner.is_empty()
                        && !inner.starts_with(' ')
                        && !inner.ends_with(' ')
                        && end_ok
                    {
                        out.push_str(&strip_inline_markdown(inner));
                        i = after_idx;
                        continue;
                    }
                }
            }
        }
        let ch = input[i..].chars().next().unwrap();
        out.push(ch);
        i += ch.len_utf8();
    }
    out
}

fn parse_task(line: &str) -> Option<(&str, bool, &str)> {
    let trimmed = line.trim_start();
    let indent = &line[..line.len() - trimmed.len()];
    let rest = if let Some(after) = trimmed
        .strip_prefix("- ")
        .or_else(|| trimmed.strip_prefix("* "))
        .or_else(|| trimmed.strip_prefix("+ "))
    {
        after.trim_start()
    } else {
        trimmed
    };
    let (checked, tail) = if let Some(t) = rest.strip_prefix("[ ]") {
        (false, t)
    } else if let Some(t) = rest.strip_prefix("[x]").or_else(|| rest.strip_prefix("[X]")) {
        (true, t)
    } else {
        return None;
    };
    if !tail.is_empty() && !tail.starts_with(char::is_whitespace) {
        return None;
    }
    Some((indent, checked, tail.trim_start()))
}

fn parse_heading(line: &str) -> Option<(usize, &str)> {
    let hashes = line.bytes().take_while(|&b| b == b'#').count();
    if !(1..=6).contains(&hashes) {
        return None;
    }
    let rest = &line[hashes..];
    if !rest.is_empty() && !rest.starts_with(char::is_whitespace) {
        return None;
    }
    Some((hashes, rest.trim()))
}

fn parse_photo(line: &str) -> Option<&str> {
    let t = line.trim();
    let inner = t
        .strip_prefix("![Image](")
        .or_else(|| t.strip_prefix("!("))?
        .strip_suffix(')')?;
    Some(inner)
}

fn local_photo_id(reference: &str) -> Option<&str> {
    let id = reference
        .strip_prefix("desktop:")
        .or_else(|| reference.strip_prefix("attachments/"))?
        .trim_end_matches(".png");
    valid(id).then_some(id)
}

pub fn render_text(note: &V) -> String {
    let title = note_title(note);
    let normalized = crate::markdown::body(note["body"].as_str().unwrap_or(""));
    let mut lines = Vec::new();
    if !title.is_empty() {
        lines.push(title);
        if !normalized.trim().is_empty() {
            lines.push(String::new());
        }
    }
    let mut in_fence = false;
    for raw in normalized.split('\n') {
        let trimmed = raw.trim_start();
        if trimmed.starts_with("```") {
            in_fence = !in_fence;
            continue;
        }
        if in_fence {
            lines.push(raw.to_owned());
            continue;
        }
        if let Some((indent, checked, text)) = parse_task(raw) {
            let mark = if checked { "[x]" } else { "[ ]" };
            let clean = strip_inline_markdown(text);
            if clean.is_empty() {
                lines.push(format!("{indent}{mark}"));
            } else {
                lines.push(format!("{indent}{mark} {clean}"));
            }
        } else if parse_photo(raw).is_some() {
            lines.push("[Image]".into());
        } else if let Some((_, heading)) = parse_heading(raw) {
            lines.push(strip_inline_markdown(heading));
        } else if trimmed == "---" {
            lines.push("----------------------------------------".into());
        } else if let Some(quote) = trimmed.strip_prefix('>') {
            lines.push(format!("> {}", strip_inline_markdown(quote.trim())));
        } else if let Some(bullet_rest) = trimmed
            .strip_prefix("- ")
            .or_else(|| trimmed.strip_prefix("* "))
            .or_else(|| trimmed.strip_prefix("+ "))
        {
            let indent = &raw[..raw.len() - trimmed.len()];
            lines.push(format!("{indent}- {}", strip_inline_markdown(bullet_rest)));
        } else {
            lines.push(strip_inline_markdown(raw));
        }
    }
    lines.join("\n")
}

fn escape_html(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for ch in s.chars() {
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&#39;"),
            _ => out.push(ch),
        }
    }
    out
}

fn render_inline_html(input: &str) -> String {
    let bytes = input.as_bytes();
    let mut out = String::with_capacity(input.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'`' {
            if let Some(end) = input[i + 1..].find('`') {
                out.push_str("<code>");
                out.push_str(&escape_html(&input[i + 1..i + 1 + end]));
                out.push_str("</code>");
                i += end + 2;
                continue;
            }
        }
        if bytes[i] == b'[' {
            if let Some(mid) = input[i + 1..].find("](") {
                let label_end = i + 1 + mid;
                if let Some(close) = input[label_end + 2..].find(')') {
                    let label = &input[i + 1..label_end];
                    let url = &input[label_end + 2..label_end + 2 + close];
                    if !label.is_empty()
                        && (url.starts_with("http://") || url.starts_with("https://"))
                    {
                        out.push_str("<a href=\"");
                        out.push_str(&escape_html(url));
                        out.push_str("\">");
                        out.push_str(&render_inline_html(label));
                        out.push_str("</a>");
                        i = label_end + 2 + close + 1;
                        continue;
                    }
                }
            }
        }
        let mut matched = false;
        for (delim, open, close) in [
            ("**", "<strong>", "</strong>"),
            ("~~", "<del>", "</del>"),
            ("==", "<mark>", "</mark>"),
        ] {
            if input[i..].starts_with(delim) {
                if let Some(end) = input[i + 2..].find(delim) {
                    if end > 0 {
                        out.push_str(open);
                        out.push_str(&render_inline_html(&input[i + 2..i + 2 + end]));
                        out.push_str(close);
                        i += end + 4;
                        matched = true;
                        break;
                    }
                }
            }
        }
        if matched {
            continue;
        }
        if bytes[i] == b'*' || bytes[i] == b'_' {
            let ch = bytes[i] as char;
            let (open, close) = if ch == '_' {
                ("<u>", "</u>")
            } else {
                ("<em>", "</em>")
            };
            let boundary_ok = ch == '*'
                || i == 0
                || !input[..i].chars().next_back().is_some_and(char::is_alphanumeric);
            if boundary_ok {
                if let Some(end) = input[i + 1..].find(ch) {
                    let inner = &input[i + 1..i + 1 + end];
                    let after_idx = i + 1 + end + 1;
                    let end_ok = ch == '*'
                        || after_idx >= input.len()
                        || !input[after_idx..]
                            .chars()
                            .next()
                            .is_some_and(char::is_alphanumeric);
                    if !inner.is_empty()
                        && !inner.starts_with(' ')
                        && !inner.ends_with(' ')
                        && end_ok
                    {
                        out.push_str(open);
                        out.push_str(&render_inline_html(inner));
                        out.push_str(close);
                        i = after_idx;
                        continue;
                    }
                }
            }
        }
        let ch = input[i..].chars().next().unwrap();
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&#39;"),
            _ => out.push(ch),
        }
        i += ch.len_utf8();
    }
    out
}

pub fn render_html(root: &Path, note: &V) -> String {
    let title = note_title(note);
    let doc_title = if title.is_empty() {
        "Untitled".to_owned()
    } else {
        title.clone()
    };
    let normalized = crate::markdown::body(note["body"].as_str().unwrap_or(""));
    let lines: Vec<&str> = normalized.split('\n').collect();
    let mut html = String::new();
    let mut i = 0;
    while i < lines.len() {
        let line = lines[i];
        if line.trim_start().starts_with("```") {
            let mut code = Vec::new();
            i += 1;
            while i < lines.len() && !lines[i].trim_start().starts_with("```") {
                code.push(lines[i]);
                i += 1;
            }
            html.push_str("<pre><code>");
            html.push_str(&escape_html(&code.join("\n")));
            html.push_str("</code></pre>\n");
            i += 1;
            continue;
        }
        if let Some((indent, checked, text)) = parse_task(line) {
            let pad = (indent.len() * 8).min(80);
            html.push_str(&format!(
                "<div class=\"task\" style=\"margin-left:{pad}px\"><input type=\"checkbox\" disabled{}><span>{}</span></div>\n",
                if checked { " checked" } else { "" },
                render_inline_html(text)
            ));
        } else if let Some(reference) = parse_photo(line) {
            if let Some(id) = local_photo_id(reference) {
                let path = root.join("attachments").join(format!("{id}.png"));
                if path.is_file() && !path.is_symlink() {
                    if let Ok(bytes) = fs::read(path) {
                        html.push_str(&format!(
                            "<p><img src=\"data:image/png;base64,{}\" alt=\"Image\"></p>\n",
                            STANDARD.encode(bytes)
                        ));
                    } else {
                        html.push_str("<p>Image unavailable</p>\n");
                    }
                } else {
                    html.push_str("<p>Image unavailable</p>\n");
                }
            } else {
                html.push_str("<p>Image stored on another device</p>\n");
            }
        } else if let Some((level, heading)) = parse_heading(line) {
            html.push_str(&format!(
                "<h{level}>{}</h{level}>\n",
                render_inline_html(heading)
            ));
        } else if line.trim() == "---" {
            html.push_str("<hr>\n");
        } else if let Some(quote) = line.trim().strip_prefix('>') {
            html.push_str(&format!(
                "<blockquote>{}</blockquote>\n",
                render_inline_html(quote.trim())
            ));
        } else if let Some(bullet_rest) = line
            .trim_start()
            .strip_prefix("- ")
            .or_else(|| line.trim_start().strip_prefix("* "))
            .or_else(|| line.trim_start().strip_prefix("+ "))
        {
            let indent = &line[..line.len() - line.trim_start().len()];
            html.push_str(&format!(
                "<p>{}&bull; {}</p>\n",
                escape_html(indent),
                render_inline_html(bullet_rest)
            ));
        } else if line.is_empty() {
            html.push_str("<p><br></p>\n");
        } else {
            html.push_str(&format!("<p>{}</p>\n", render_inline_html(line)));
        }
        i += 1;
    }

    let heading_html = if title.is_empty() {
        String::new()
    } else {
        format!("<h1 class=\"note-title\">{}</h1>\n", escape_html(&title))
    };

    format!(
        "<!doctype html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\n<title>{}</title>\n<style>\n:root {{ color-scheme: light dark; }}\nbody {{ margin: 0; padding: 32px 20px; font: 16px/1.6 -apple-system, BlinkMacSystemFont, \"Segoe UI\", Roboto, sans-serif; background: #faf8fc; color: #201c29; }}\narticle {{ max-width: 760px; margin: 0 auto; background: #fff; padding: 32px 36px; border-radius: 20px; box-shadow: 0 1px 4px rgba(33,17,53,.08); }}\n.note-title {{ margin: 0 0 18px; padding-bottom: 12px; border-bottom: 1px solid #ece7f2; font-size: 1.75em; }}\nh1, h2, h3, h4, h5, h6 {{ margin: 16px 0 6px; line-height: 1.3; }}\np {{ margin: 0 0 6px; white-space: pre-wrap; overflow-wrap: anywhere; }}\npre {{ margin: 10px 0; padding: 14px 16px; background: #f4f1f8; border-radius: 10px; overflow-x: auto; }}\ncode {{ font: 0.92em/1.5 ui-monospace, SFMono-Regular, Menlo, monospace; background: #f4f1f8; padding: 2px 5px; border-radius: 5px; }}\npre code {{ background: none; padding: 0; }}\nblockquote {{ margin: 8px 0; padding: 2px 0 2px 14px; border-left: 4px solid #c9bae0; color: #544d63; }}\nhr {{ border: 0; border-top: 1px solid #d9d2e3; margin: 16px 0; }}\nmark {{ background: #f5eb85; padding: 1px 3px; border-radius: 3px; }}\n.task {{ display: flex; align-items: flex-start; gap: 10px; margin: 4px 0; }}\n.task input {{ margin-top: 5px; accent-color: #70538f; }}\nimg {{ max-width: 100%; height: auto; border-radius: 10px; margin: 8px 0; }}\na {{ color: #70538f; }}\n@media (prefers-color-scheme: dark) {{ body {{ background: #17141d; color: #edeaf3; }} article {{ background: #25222b; box-shadow: none; }} .note-title {{ border-color: #363041; }} pre, code {{ background: #1c1824; }} blockquote {{ border-color: #6d598a; color: #c9c3d2; }} a {{ color: #d5bced; }} }}\n@media print {{ body {{ background: #fff; padding: 0; }} article {{ box-shadow: none; padding: 0; max-width: none; }} }}\n</style>\n</head>\n<body>\n<article>\n{heading_html}{html}</article>\n</body>\n</html>\n",
        escape_html(&doc_title)
    )
}

fn to_winansi_bytes(text: &str) -> Vec<u8> {
    let mut out = Vec::with_capacity(text.len());
    for ch in text.chars() {
        let b = match ch {
            '\u{20}'..='\u{7e}' => ch as u8,
            '\u{a0}'..='\u{ff}' => ch as u8,
            '\u{2022}' => 0x95, // bullet •
            '\u{2013}' => 0x96, // en dash –
            '\u{2014}' => 0x97, // em dash —
            '\u{2018}' => 0x91, // left single quote ‘
            '\u{2019}' => 0x92, // right single quote ’
            '\u{201c}' => 0x93, // left double quote “
            '\u{201d}' => 0x94, // right double quote ”
            '\u{2026}' => 0x85, // ellipsis …
            '\u{20ac}' => 0x80, // euro €
            '\t' => {
                out.extend_from_slice(b"    ");
                continue;
            }
            _ => b'?',
        };
        out.push(b);
    }
    out
}

fn pdf_escape_bytes(bytes: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(bytes.len() + 8);
    out.push(b'(');
    for &b in bytes {
        match b {
            b'(' | b')' | b'\\' => {
                out.push(b'\\');
                out.push(b);
            }
            0x20..=0x7e => out.push(b),
            _ => {
                let _ = write!(out, "\\{:03o}", b);
            }
        }
    }
    out.push(b')');
    out
}

fn wrap_text(text: &str, max_chars: usize) -> Vec<String> {
    let max_chars = max_chars.max(12);
    if text.is_empty() {
        return vec![String::new()];
    }
    let mut lines = Vec::new();
    let mut current = String::new();
    let mut current_len = 0;
    for word in text.split(' ') {
        let word_len = word.chars().count();
        if current_len == 0 {
            if word_len <= max_chars {
                current.push_str(word);
                current_len = word_len;
            } else {
                for ch in word.chars() {
                    if current_len >= max_chars {
                        lines.push(std::mem::take(&mut current));
                        current_len = 0;
                    }
                    current.push(ch);
                    current_len += 1;
                }
            }
        } else if current_len + 1 + word_len <= max_chars {
            current.push(' ');
            current.push_str(word);
            current_len += 1 + word_len;
        } else {
            lines.push(std::mem::take(&mut current));
            current_len = 0;
            if word_len <= max_chars {
                current.push_str(word);
                current_len = word_len;
            } else {
                for ch in word.chars() {
                    if current_len >= max_chars {
                        lines.push(std::mem::take(&mut current));
                        current_len = 0;
                    }
                    current.push(ch);
                    current_len += 1;
                }
            }
        }
    }
    lines.push(current);
    lines
}

struct PdfWriter {
    pages: Vec<Vec<u8>>,
    y: f32,
}

impl PdfWriter {
    const PAGE_W: f32 = 612.0;
    const PAGE_H: f32 = 792.0;
    const MARGIN_X: f32 = 54.0;
    const TOP_Y: f32 = 738.0;
    const BOTTOM_Y: f32 = 58.0;

    fn new() -> Self {
        Self {
            pages: vec![Vec::new()],
            y: Self::TOP_Y,
        }
    }

    fn ensure(&mut self, height: f32) {
        if self.y - height < Self::BOTTOM_Y {
            self.pages.push(Vec::new());
            self.y = Self::TOP_Y;
        }
    }

    fn stream(&mut self) -> &mut Vec<u8> {
        self.pages.last_mut().unwrap()
    }

    fn draw_text(&mut self, font: &str, size: f32, x: f32, y: f32, rgb: (f32, f32, f32), text: &str) {
        let encoded = pdf_escape_bytes(&to_winansi_bytes(text));
        let buf = self.stream();
        let _ = write!(
            buf,
            "BT /{font} {size:.1} Tf {:.3} {:.3} {:.3} rg {x:.1} {y:.1} Td ",
            rgb.0, rgb.1, rgb.2
        );
        buf.extend_from_slice(&encoded);
        buf.extend_from_slice(b" Tj ET\n");
    }

    fn write_wrapped(
        &mut self,
        font: &str,
        size: f32,
        leading: f32,
        x: f32,
        rgb: (f32, f32, f32),
        text: &str,
    ) {
        let usable = (Self::PAGE_W - Self::MARGIN_X - x).max(100.0);
        let char_w = if font == "F3" { size * 0.60 } else { size * 0.51 };
        let max_chars = (usable / char_w).floor() as usize;
        for line in wrap_text(text, max_chars) {
            self.ensure(leading);
            let y = self.y;
            self.draw_text(font, size, x, y, rgb, &line);
            self.y -= leading;
        }
    }

    fn draw_checkbox(&mut self, x: f32, baseline_y: f32, checked: bool) {
        let buf = self.stream();
        let y = baseline_y + 0.5;
        if checked {
            let _ = write!(
                buf,
                "q 0.439 0.325 0.561 rg {x:.1} {y:.1} 8.5 8.5 re f 1 1 1 RG 1.2 w {:.1} {:.1} m {:.1} {:.1} l {:.1} {:.1} l S Q\n",
                x + 1.8,
                y + 4.2,
                x + 3.6,
                y + 2.2,
                x + 6.9,
                y + 6.5
            );
        } else {
            let _ = write!(
                buf,
                "q 0.439 0.325 0.561 RG 0.9 w {x:.1} {y:.1} 8.5 8.5 re S Q\n"
            );
        }
    }

    fn finish(mut self) -> Vec<u8> {
        let total = self.pages.len();
        if total > 1 {
            for (idx, page) in self.pages.iter_mut().enumerate() {
                let label = format!("Page {} of {}", idx + 1, total);
                let encoded = pdf_escape_bytes(&to_winansi_bytes(&label));
                let _ = write!(page, "BT /F1 9.0 Tf 0.45 0.42 0.50 rg 276.0 30.0 Td ");
                page.extend_from_slice(&encoded);
                page.extend_from_slice(b" Tj ET\n");
            }
        }

        // Objects:
        // 1: Catalog
        // 2: Pages
        // 3: Font F1 (Helvetica)
        // 4: Font F2 (Helvetica-Bold)
        // 5: Font F3 (Courier)
        // For each page i in 0..total:
        //   page_obj = 6 + 2*i
        //   content_obj = 6 + 2*i + 1
        let mut out = Vec::new();
        out.extend_from_slice(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n");
        let mut offsets = vec![0usize]; // object 0 (free)

        let write_obj = |out: &mut Vec<u8>, offsets: &mut Vec<usize>, id: usize, body: &[u8]| {
            offsets.push(out.len());
            let _ = write!(out, "{id} 0 obj\n");
            out.extend_from_slice(body);
            out.extend_from_slice(b"\nendobj\n");
        };

        write_obj(
            &mut out,
            &mut offsets,
            1,
            b"<< /Type /Catalog /Pages 2 0 R >>",
        );

        let kids: String = (0..total)
            .map(|i| format!("{} 0 R", 6 + i * 2))
            .collect::<Vec<_>>()
            .join(" ");
        write_obj(
            &mut out,
            &mut offsets,
            2,
            format!("<< /Type /Pages /Kids [{kids}] /Count {total} >>").as_bytes(),
        );
        write_obj(
            &mut out,
            &mut offsets,
            3,
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
        );
        write_obj(
            &mut out,
            &mut offsets,
            4,
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>",
        );
        write_obj(
            &mut out,
            &mut offsets,
            5,
            b"<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>",
        );

        for (i, content) in self.pages.into_iter().enumerate() {
            let page_id = 6 + i * 2;
            let content_id = page_id + 1;
            let page_dict = format!(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {:.0} {:.0}] /Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R >> >> /Contents {content_id} 0 R >>",
                Self::PAGE_W,
                Self::PAGE_H
            );
            write_obj(&mut out, &mut offsets, page_id, page_dict.as_bytes());
            let mut stream_obj = format!("<< /Length {} >>\nstream\n", content.len()).into_bytes();
            stream_obj.extend_from_slice(&content);
            stream_obj.extend_from_slice(b"endstream");
            write_obj(&mut out, &mut offsets, content_id, &stream_obj);
        }

        let xref_offset = out.len();
        let _ = writeln!(out, "xref");
        let _ = writeln!(out, "0 {}", offsets.len());
        out.extend_from_slice(b"0000000000 65535 f \n");
        for offset in offsets.iter().skip(1) {
            let _ = write!(out, "{offset:010} 00000 n \n");
        }
        let _ = write!(
            out,
            "trailer\n<< /Size {} /Root 1 0 R >>\nstartxref\n{xref_offset}\n%%EOF\n",
            offsets.len()
        );
        out
    }
}

pub fn render_pdf(note: &V) -> Vec<u8> {
    let mut pdf = PdfWriter::new();
    let title = note_title(note);
    let fg = (0.125, 0.110, 0.161);
    let sub = (0.384, 0.365, 0.420);

    if !title.is_empty() {
        pdf.write_wrapped("F2", 19.0, 24.0, PdfWriter::MARGIN_X, fg, &title);
        pdf.y -= 2.0;
        let rule_y = pdf.y;
        let _ = write!(
            pdf.stream(),
            "q 0.85 0.82 0.90 RG 0.8 w {:.1} {:.1} m {:.1} {:.1} l S Q\n",
            PdfWriter::MARGIN_X,
            rule_y,
            PdfWriter::PAGE_W - PdfWriter::MARGIN_X,
            rule_y
        );
        pdf.y -= 16.0;
    }

    let normalized = crate::markdown::body(note["body"].as_str().unwrap_or(""));
    let lines: Vec<&str> = normalized.split('\n').collect();
    let mut i = 0;
    while i < lines.len() {
        let raw = lines[i];
        if raw.trim_start().starts_with("```") {
            let mut code_lines = Vec::new();
            i += 1;
            while i < lines.len() && !lines[i].trim_start().starts_with("```") {
                code_lines.push(lines[i]);
                i += 1;
            }
            let leading = 13.5;
            for code in code_lines {
                let wrapped = wrap_text(code, 78);
                for segment in wrapped {
                    pdf.ensure(leading + 4.0);
                    let y = pdf.y;
                    let _ = write!(
                        pdf.stream(),
                        "q 0.957 0.945 0.973 rg {:.1} {:.1} {:.1} {:.1} re f Q\n",
                        PdfWriter::MARGIN_X,
                        y - 3.5,
                        PdfWriter::PAGE_W - 2.0 * PdfWriter::MARGIN_X,
                        leading
                    );
                    pdf.draw_text("F3", 9.5, PdfWriter::MARGIN_X + 8.0, y, fg, &segment);
                    pdf.y -= leading;
                }
            }
            pdf.y -= 6.0;
            i += 1;
            continue;
        }
        if let Some((indent, checked, text)) = parse_task(raw) {
            let pad = (indent.len() as f32 * 6.0).min(60.0);
            let box_x = PdfWriter::MARGIN_X + pad;
            let text_x = box_x + 15.0;
            let clean = strip_inline_markdown(text);
            let max_chars = ((PdfWriter::PAGE_W - PdfWriter::MARGIN_X - text_x) / (11.0 * 0.51))
                .floor() as usize;
            let wrapped = wrap_text(&clean, max_chars);
            for (idx, segment) in wrapped.into_iter().enumerate() {
                pdf.ensure(16.0);
                let y = pdf.y;
                if idx == 0 {
                    pdf.draw_checkbox(box_x, y, checked);
                }
                pdf.draw_text("F1", 11.0, text_x, y, fg, &segment);
                pdf.y -= 16.0;
            }
        } else if parse_photo(raw).is_some() {
            pdf.write_wrapped("F1", 10.5, 16.0, PdfWriter::MARGIN_X, sub, "[Image]");
        } else if let Some((level, heading)) = parse_heading(raw) {
            pdf.y -= 4.0;
            let (size, leading) = match level {
                1 => (16.0, 22.0),
                2 => (14.0, 20.0),
                _ => (12.0, 18.0),
            };
            pdf.write_wrapped(
                "F2",
                size,
                leading,
                PdfWriter::MARGIN_X,
                fg,
                &strip_inline_markdown(heading),
            );
            pdf.y -= 2.0;
        } else if raw.trim() == "---" {
            pdf.ensure(14.0);
            let y = pdf.y + 4.0;
            let _ = write!(
                pdf.stream(),
                "q 0.80 0.77 0.85 RG 0.8 w {:.1} {:.1} m {:.1} {:.1} l S Q\n",
                PdfWriter::MARGIN_X,
                y,
                PdfWriter::PAGE_W - PdfWriter::MARGIN_X,
                y
            );
            pdf.y -= 14.0;
        } else if let Some(quote) = raw.trim().strip_prefix('>') {
            let clean = strip_inline_markdown(quote.trim());
            let text_x = PdfWriter::MARGIN_X + 14.0;
            let max_chars = ((PdfWriter::PAGE_W - PdfWriter::MARGIN_X - text_x) / (11.0 * 0.51))
                .floor() as usize;
            for segment in wrap_text(&clean, max_chars) {
                pdf.ensure(16.0);
                let y = pdf.y;
                let _ = write!(
                    pdf.stream(),
                    "q 0.78 0.72 0.86 RG 2.2 w {:.1} {:.1} m {:.1} {:.1} l S Q\n",
                    PdfWriter::MARGIN_X + 4.0,
                    y - 3.0,
                    PdfWriter::MARGIN_X + 4.0,
                    y + 10.5
                );
                pdf.draw_text("F1", 11.0, text_x, y, sub, &segment);
                pdf.y -= 16.0;
            }
        } else if let Some(bullet_rest) = raw
            .trim_start()
            .strip_prefix("- ")
            .or_else(|| raw.trim_start().strip_prefix("* "))
            .or_else(|| raw.trim_start().strip_prefix("+ "))
        {
            let indent_len = raw.len() - raw.trim_start().len();
            let pad = (indent_len as f32 * 6.0).min(60.0);
            let clean = format!("\u{2022} {}", strip_inline_markdown(bullet_rest));
            pdf.write_wrapped("F1", 11.0, 16.0, PdfWriter::MARGIN_X + pad, fg, &clean);
        } else if raw.is_empty() {
            pdf.y -= 10.0;
        } else {
            pdf.write_wrapped(
                "F1",
                11.0,
                16.0,
                PdfWriter::MARGIN_X,
                fg,
                &strip_inline_markdown(raw),
            );
        }
        i += 1;
    }

    pdf.finish()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn renders_txt_html_and_pdf_cleanly() {
        let tmp = tempfile::tempdir().unwrap();
        let note = json!({
            "title": "Release Plan <v1.5>",
            "body": "## Goals\n- Ship **bold** and *italic* export\n- [x] Done task\n- [ ] Open task\n> Keep notes private\n```\nlet x = (1 + 2);\n```\nVisit [Lilac](https://example.com) and foo_bar_baz"
        });

        // Plain text
        let txt = String::from_utf8(render_note(tmp.path(), &note, Format::Text).unwrap()).unwrap();
        assert!(txt.starts_with("Release Plan <v1.5>\n\nGoals\n- Ship bold and italic export"));
        assert!(txt.contains("[x] Done task"));
        assert!(txt.contains("[ ] Open task"));
        assert!(txt.contains("Visit Lilac (https://example.com) and foo_bar_baz"));

        // HTML (escaped, XSS-safe)
        let html =
            String::from_utf8(render_note(tmp.path(), &note, Format::Html).unwrap()).unwrap();
        assert!(html.starts_with("<!doctype html>"));
        assert!(html.contains("&lt;v1.5&gt;"));
        assert!(html.contains("<strong>bold</strong>"));
        assert!(html.contains("<em>italic</em>"));
        assert!(html.contains("<input type=\"checkbox\" disabled checked>"));
        assert!(html.contains("<a href=\"https://example.com\">Lilac</a>"));
        assert!(html.contains("foo_bar_baz"));

        // PDF (valid header, xref, EOF, escaped parens)
        let pdf = render_note(tmp.path(), &note, Format::Pdf).unwrap();
        assert!(pdf.starts_with(b"%PDF-1.4\n"));
        let pdf_str = String::from_utf8_lossy(&pdf);
        assert!(pdf_str.contains("xref\n"));
        assert!(pdf_str.contains("%%EOF\n"));
        assert!(pdf_str.contains("let x = \\(1 + 2\\);"));
        assert!(pdf_str.contains("/BaseFont /Helvetica-Bold"));
    }

    #[test]
    fn pdf_paginates_long_notes_across_multiple_pages() {
        let tmp = tempfile::tempdir().unwrap();
        let body = (1..=80)
            .map(|i| format!("{i}. Line number {i} with enough detail to span multiple PDF pages cleanly."))
            .collect::<Vec<_>>()
            .join("\n");
        let note = json!({ "title": "Long Note", "body": body });
        let pdf = render_note(tmp.path(), &note, Format::Pdf).unwrap();
        let pdf_str = String::from_utf8_lossy(&pdf);
        assert!(pdf_str.contains("/Count 2") || pdf_str.contains("/Count 3"));
        assert!(pdf_str.contains("Page 1 of "));
        assert!(pdf_str.contains("%%EOF\n"));
    }
}
