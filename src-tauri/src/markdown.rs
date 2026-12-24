// Only track files we created. An external edit waits for explicit import.
// Serialize mirror work independently of the database and network transactions.
use crate::db::*;
use anyhow::{ensure, Result};
use serde_json::{json, Value as V};
use sha2::{Digest, Sha256};
use std::{fs, io::Write, path::Path, sync::Mutex};
static FILES: Mutex<()> = Mutex::new(());

pub fn body(raw: &str) -> String {
    let mut fence: Option<&str> = None;
    raw.split('\n')
        .map(|line| {
            let trimmed = line.trim_start();
            if let Some(mark) = fence {
                if trimmed.starts_with(mark) && trimmed[mark.len()..].trim().is_empty() {
                    fence = None
                }
                return line.to_owned();
            }
            if trimmed.starts_with("```") || trimmed.starts_with("~~~") {
                fence = Some(&trimmed[..3]);
                return line.to_owned();
            }
            if let Some(rest) = trimmed.get(3..) {
                if matches!(trimmed.get(..3), Some("[ ]" | "[x]" | "[X]"))
                    && (rest.is_empty() || rest.starts_with(char::is_whitespace))
                {
                    return format!(
                        "{}- [{}]{}",
                        &line[..line.len() - trimmed.len()],
                        if trimmed.starts_with("[ ]") { " " } else { "x" },
                        rest
                    );
                }
            }
            if let Some(id) = trimmed
                .trim_end()
                .strip_prefix("!(desktop:")
                .and_then(|s| s.strip_suffix(')'))
                .filter(|id| valid(id))
            {
                return format!("![Image](attachments/{id}.png)");
            }
            if trimmed.starts_with("!(/") && trimmed.ends_with(')') {
                return format!("![Image]{}", &trimmed[1..]);
            }
            if (trimmed.starts_with("!(content:") || trimmed.starts_with("!(file:"))
                && trimmed.ends_with(')')
            {
                return "Image stored on Android".into();
            }
            line.to_owned()
        })
        .collect::<Vec<_>>()
        .join("\n")
}
pub fn render(n: &V) -> String {
    let title = n["title"].as_str().unwrap_or("").replace(['\r', '\n'], " ");
    let content = body(n["body"].as_str().unwrap_or(""));
    if title.is_empty() {
        content
    } else {
        format!("# {title}\n\n{content}")
    }
}
pub fn parse(raw: &str, fallback: &str) -> (String, String) {
    let s = raw.replace("\r\n", "\n");
    if let Some(heading) = s.strip_prefix("# ") {
        let (t, b) = heading.split_once('\n').unwrap_or((heading, ""));
        return (t.to_owned(), b.strip_prefix('\n').unwrap_or(b).to_owned());
    }
    (fallback.to_owned(), s)
}
pub fn attachments(s: &str) -> impl Iterator<Item = &str> {
    s.lines().filter_map(|line| {
        line.trim()
            .strip_prefix("![Image](attachments/")?
            .strip_suffix(".png)")
            .filter(|id| valid(id))
    })
}
fn hash(s: &str) -> String {
    hex::encode(Sha256::digest(s.as_bytes()))
}
pub fn refresh(root: &Path, only: Option<&str>, import: bool) -> Result<usize> {
    let _lock = FILES.lock().unwrap();
    let mut db = open(root)?;
    let folder = root.join("Markdown");
    fs::create_dir_all(&folder)?;
    ensure!(!folder.is_symlink(), "Invalid Markdown directory");
    let notes = if let Some(id) = only {
        lookup(&db, id)?.into_iter().collect()
    } else {
        all(&db)?
    };
    let mut count = 0;
    for mut n in notes {
        let id = n["id"].as_str().unwrap().to_owned();
        ensure!(valid(&id), "Invalid ID");
        let key = format!("markdown.{id}");
        let previous: V = serde_json::from_str(&get(&db, &key)?).unwrap_or(V::Null);
        let filename = previous["file"]
            .as_str()
            .map(String::from)
            .unwrap_or_else(|| {
                format!(
                    "{}--{id}.md",
                    crate::files::name(&n).chars().take(42).collect::<String>()
                )
            });
        ensure!(
            Path::new(&filename).file_name().and_then(|s| s.to_str()) == Some(&filename.as_str()),
            "Invalid filename"
        );
        let file = folder.join(&filename);
        ensure!(!file.is_symlink(), "Invalid Markdown file");
        if !import && previous["rev"] == n["rev"] && file.is_file() {
            continue;
        }
        let exists = file.try_exists()?;
        if exists {
            ensure!(file.metadata()?.len() <= 32 * 1024 * 1024, "File too large");
            let raw = fs::read_to_string(&file)?;
            if previous["hash"] != hash(&raw) && raw != render(&n) {
                if !import || previous.is_null() {
                    continue;
                }
                let (mut title, mut content) = parse(&raw, "");
                // Heading edits must not turn normalized legacy checklist syntax into a body edit.
                let base = &previous["base"];
                if title
                    == base["title"]
                        .as_str()
                        .unwrap_or("")
                        .replace(['\r', '\n'], " ")
                {
                    title = base["title"].as_str().unwrap_or("").to_owned();
                }
                let old_text = base["body"].as_str().unwrap_or("");
                if content == body(old_text) {
                    content = old_text.to_owned()
                }
                let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
                let mut changed = lookup(&tx, &id)?.unwrap();
                changed["rev"] = previous["rev"].clone();
                changed["base"] = previous["base"].clone();
                changed["deleted"] = json!(false);
                changed["title"] = json!(title);
                changed["body"] = json!(content);
                n = save(&tx, changed, false)?;
                tx.commit()?;
                count += 1;
            }
        }
        if n["deleted"] == true {
            if exists && !previous.is_null() {
                fs::remove_file(file)?;
            }
            if !previous.is_null() {
                set(&db, &key, "")?
            }
            continue;
        }
        let content = render(&n);
        for id in attachments(&content) {
            let source = root.join("attachments").join(format!("{id}.png"));
            let target = folder.join("attachments");
            if source.is_file() && !source.is_symlink() && !target.is_symlink() {
                fs::create_dir_all(&target)?;
                let image = target.join(format!("{id}.png"));
                if !image.exists() && !image.is_symlink() {
                    fs::copy(source, image)?;
                }
            }
        }
        let digest = hash(&content);
        if !exists || previous["hash"] != digest || import && fs::read_to_string(&file)? != content
        {
            let mut temp = tempfile::NamedTempFile::new_in(&folder)?;
            temp.write_all(content.as_bytes())?;
            temp.persist(file)?;
        }
        let state = json!({"file":filename,"rev":n["rev"],"hash":digest,"base":{"title":n["title"],"body":n["body"]}});
        if state != previous {
            set(&db, &key, &state.to_string())?
        }
    }
    Ok(count)
}
#[test]
fn portable_files() {
    let tmp = tempfile::tempdir().unwrap();
    let root = tmp.path();
    let db = open(root).unwrap();
    let id = uuid::Uuid::new_v4().to_string();
    let mut n=save(&db,json!({"id":id,"rev":0,"title":"Plan","body":"[X] Done\n[ ] Task","created":5,"pinned":false,"deleted":false}),false).unwrap();
    refresh(root, None, false).unwrap();
    let f = root.join(format!("Markdown/Plan--{id}.md"));
    assert_eq!(
        fs::read_to_string(&f).unwrap(),
        "# Plan\n\n- [x] Done\n- [ ] Task"
    );
    fs::write(&f, "# Plan\n\nOutside").unwrap();
    n["body"] = json!("Inside");
    save(&db, n, false).unwrap();
    refresh(root, Some(&id), false).unwrap();
    assert!(fs::read_to_string(&f).unwrap().ends_with("Outside"));
    assert_eq!(refresh(root, None, true).unwrap(), 1);
    let saved = lookup(&db, &id).unwrap().unwrap();
    assert_eq!(saved["body"], "Outside");
    assert_eq!(saved["reviews"], json!([]));
    assert_eq!(refresh(root, None, true).unwrap(), 0);
    assert_eq!(all(&db).unwrap().len(), 1);
    assert_eq!(body("```\n[ ] sample\n```"), "```\n[ ] sample\n```")
}
