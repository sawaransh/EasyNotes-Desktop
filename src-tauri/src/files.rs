use crate::db::*;
use anyhow::{ensure, Result};
use base64::{engine::general_purpose::STANDARD, Engine};
use rfd::FileDialog;
use serde_json::{json, Value as V};
use std::{
    collections::HashSet,
    fs,
    io::{Cursor, Read, Write},
    path::Path,
};

pub fn png(image: image::DynamicImage) -> Result<Vec<u8>> {
    let mut out = Cursor::new(Vec::new());
    image.write_to(&mut out, image::ImageFormat::Png)?;
    Ok(out.into_inner())
}
pub fn qr(code: &str) -> Result<String> {
    let data = qrcode::QrCode::new(code)?
        .render::<image::Luma<u8>>()
        .min_dimensions(400, 400)
        .build();
    Ok(format!(
        "data:image/png;base64,{}",
        STANDARD.encode(png(data.into())?)
    ))
}
pub fn photo(root: &Path, op: &str, arg: &V) -> Result<V> {
    let dir = root.join("attachments");
    if op == "photo" {
        let id = arg.as_str().unwrap_or("");
        ensure!(valid(id), "Invalid attachment");
        let file = dir.join(format!("{id}.png"));
        return if file.exists() {
            Ok(json!(format!(
                "data:image/png;base64,{}",
                STANDARD.encode(fs::read(file)?)
            )))
        } else {
            Ok(V::Null)
        };
    }
    let bytes = if op == "pickPhoto" {
        let Some(path) = FileDialog::new()
            .add_filter("Images", &["png", "jpg", "jpeg", "webp"])
            .pick_file()
        else {
            return Ok(V::Null);
        };
        ensure!(
            path.metadata()?.len() <= 64 * 1024 * 1024,
            "Image too large"
        );
        fs::read(path)?
    } else {
        let raw = arg.as_str().unwrap_or("");
        ensure!(raw.len() <= 20 * 1024 * 1024, "Image too large");
        STANDARD.decode(raw)?
    };
    let img = image::load_from_memory(&bytes)?;
    let id = uuid::Uuid::new_v4().to_string();
    fs::create_dir_all(&dir)?;
    fs::write(dir.join(format!("{id}.png")), png(img)?)?;
    Ok(json!(id))
}
pub fn name(n: &V) -> String {
    let raw = n["title"]
        .as_str()
        .filter(|s| !s.is_empty())
        .unwrap_or("Untitled");
    raw.chars()
        .take(80)
        .map(|c| {
            if c.is_alphanumeric() || " _-".contains(c) {
                c
            } else {
                '_'
            }
        })
        .collect()
}
pub fn export_one(root: &Path, id: &str, format: &str) -> Result<V> {
    let fmt = crate::export::Format::parse(format)?;
    let db = open(root)?;
    let n = lookup(&db, id)?.ok_or_else(|| anyhow::anyhow!("Unknown note"))?;
    let Some(path) = FileDialog::new()
        .add_filter(fmt.filter_name(), &[fmt.ext()])
        .set_file_name(format!("{}.{}", name(&n), fmt.ext()))
        .save_file()
    else {
        return Ok(json!(false));
    };
    fs::write(path, crate::export::render_note(root, &n, fmt)?)?;
    Ok(json!(true))
}
pub fn export_many(root: &Path, ids: &[String], format: &str) -> Result<V> {
    if ids.len() == 1 {
        return export_one(root, &ids[0], format);
    }
    let fmt = crate::export::Format::parse(format)?;
    let db = open(root)?;
    let wanted: HashSet<&str> = ids.iter().map(String::as_str).collect();
    let targets: Vec<V> = all(&db)?
        .into_iter()
        .filter(|n| n["deleted"] == false && n["id"].as_str().is_some_and(|id| wanted.contains(id)))
        .collect();
    ensure!(!targets.is_empty(), "No notes selected");
    let Some(path) = FileDialog::new()
        .add_filter("ZIP Archive", &["zip"])
        .set_file_name(format!("Lilac Notes ({}).zip", fmt.ext()))
        .save_file()
    else {
        return Ok(json!(false));
    };
    let mut used = HashSet::new();
    let mut archive = zip::ZipWriter::new(Cursor::new(Vec::new()));
    let ext = fmt.ext();
    for n in &targets {
        let title = name(n);
        let mut file = format!("{title}.{ext}");
        let mut index = 1;
        while !used.insert(file.to_lowercase()) {
            index += 1;
            file = format!("{title} ({index}).{ext}")
        }
        archive.start_file(file, zip::write::SimpleFileOptions::default())?;
        let bytes = crate::export::render_note(root, n, fmt)?;
        archive.write_all(&bytes)?;
        if fmt == crate::export::Format::Markdown {
            let content = String::from_utf8_lossy(&bytes);
            for id in crate::markdown::attachments(&content) {
                let file = format!("attachments/{id}.png");
                let path = root.join(&file);
                if path.is_file() && !path.is_symlink() && used.insert(file.clone()) {
                    archive.start_file(file, zip::write::SimpleFileOptions::default())?;
                    archive.write_all(&fs::read(path)?)?;
                }
            }
        }
    }
    fs::write(path, archive.finish()?.into_inner())?;
    Ok(json!(true))
}
pub fn export_notes(root: &Path, format: &str, ids: Option<&[String]>) -> Result<V> {
    let db = open(root)?;
    let selected: Option<HashSet<&str>> = ids.map(|list| list.iter().map(String::as_str).collect());
    let mut rows: Vec<V> = all(&db)?
        .into_iter()
        .filter(|n| {
            n["deleted"] == false
                && selected
                    .as_ref()
                    .is_none_or(|set| n["id"].as_str().is_some_and(|id| set.contains(id)))
        })
        .collect();
    rows.sort_by_key(|n| {
        (
            std::cmp::Reverse(n["pinned"].as_bool().unwrap_or(false)),
            std::cmp::Reverse(n["modified"].as_u64().or_else(|| n["created"].as_u64()).unwrap_or(0)),
        )
    });
    ensure!(!rows.is_empty(), "No notes to export");
    let suffix = if selected.is_some() {
        format!("-{}-selected", rows.len())
    } else {
        String::new()
    };
    match format {
        "zip" => {
            let Some(path) = FileDialog::new()
                .set_file_name(format!("Lilac Notes{suffix}.zip"))
                .add_filter("ZIP archive", &["zip"])
                .save_file()
            else {
                return Ok(json!(false));
            };
            let mut used = HashSet::new();
            let mut archive = zip::ZipWriter::new(Cursor::new(Vec::new()));
            for n in &rows {
                let title = name(n);
                let mut file = format!("{title}.md");
                let mut index = 1;
                while !used.insert(file.to_lowercase()) {
                    index += 1;
                    file = format!("{title} ({index}).md")
                }
                archive.start_file(file, zip::write::SimpleFileOptions::default())?;
                let content = crate::markdown::render(n);
                archive.write_all(content.as_bytes())?;
                for id in crate::markdown::attachments(&content) {
                    let file = format!("attachments/{id}.png");
                    let path = root.join(&file);
                    if path.is_file() && !path.is_symlink() && used.insert(file.clone()) {
                        archive.start_file(file, zip::write::SimpleFileOptions::default())?;
                        archive.write_all(&fs::read(path)?)?;
                    }
                }
            }
            fs::write(path, archive.finish()?.into_inner())?;
        }
        "markdown" => {
            let default = if rows.len() == 1 {
                format!("{}.md", name(&rows[0]))
            } else {
                format!("Lilac Notes{suffix}.md")
            };
            let Some(path) = FileDialog::new()
                .set_file_name(default)
                .add_filter("Markdown", &["md", "markdown"])
                .save_file()
            else {
                return Ok(json!(false));
            };
            let combined = rows
                .iter()
                .map(crate::markdown::render)
                .collect::<Vec<_>>()
                .join("\n\n---\n\n");
            fs::write(path, combined)?;
        }
        "json" => {
            let Some(path) = FileDialog::new()
                .set_file_name(format!("Lilac Notes{suffix}.json"))
                .add_filter("JSON", &["json"])
                .save_file()
            else {
                return Ok(json!(false));
            };
            let clean: Vec<V> = rows
                .iter()
                .map(|n| {
                    json!({
                        "title": n["title"],
                        "body": n["body"],
                        "pinned": n["pinned"],
                        "created": n["created"],
                        "modified": n["modified"],
                        "rank": n["rank"].as_i64().unwrap_or(0)
                    })
                })
                .collect();
            let payload = json!({
                "app": "Lilac Notes",
                "format": 1,
                "exportedAt": now(),
                "count": clean.len(),
                "notes": clean
            });
            fs::write(path, serde_json::to_vec_pretty(&payload)?)?;
        }
        _ => anyhow::bail!("Unsupported export format"),
    }
    Ok(json!(rows.len()))
}
pub fn export(root: &Path, id: Option<&str>) -> Result<V> {
    if let Some(id) = id {
        return export_one(root, id, "md");
    }
    Ok(json!(export_notes(root, "zip", None)?.as_u64().is_some()))
}
fn read(path: &Path) -> Result<Vec<V>> {
    const LIMIT: u64 = 32 * 1024 * 1024;
    ensure!(path.metadata()?.len() <= LIMIT, "File too large");
    if !path
        .extension()
        .is_some_and(|s| s.eq_ignore_ascii_case("zip"))
    {
        let (title, body) = crate::markdown::parse(
            &fs::read_to_string(path)?,
            &path.file_stem().unwrap_or_default().to_string_lossy(),
        );
        return Ok(vec![
            json!({"title":title,"body":body,"pinned":false,"created":now()}),
        ]);
    }
    let mut zip = zip::ZipArchive::new(fs::File::open(path)?)?;
    let mut tmp = tempfile::NamedTempFile::new()?;
    ensure!(
        std::io::copy(&mut zip.by_name("note-list.db")?.take(LIMIT + 1), &mut tmp)? <= LIMIT,
        "Database too large"
    );
    let db = rusqlite::Connection::open_with_flags(
        tmp.path(),
        rusqlite::OpenFlags::SQLITE_OPEN_READ_ONLY,
    )?;
    db.execute_batch("PRAGMA trusted_schema=OFF")?;
    let mut query=db.prepare("SELECT [note-name],[note-description],pinned,created_at FROM [notes-table] WHERE encrypted=0")?;
    let mut rows = query.query([])?;
    let mut output = vec![];
    while let Some(r) = rows.next()? {
        output.push(json!({"title":r.get::<_,String>(0)?,"body":r.get::<_,String>(1)?,"pinned":r.get::<_,bool>(2)?,"created":r.get::<_,i64>(3)?}))
    }
    Ok(output)
}
pub fn import(root: &Path) -> Result<V> {
    let Some(paths) = FileDialog::new()
        .add_filter("Notes", &["txt", "md", "markdown", "zip"])
        .pick_files()
    else {
        return Ok(V::Null);
    };
    let mut incoming = vec![];
    for p in paths {
        incoming.extend(read(&p)?)
    }
    let mut db = open(root)?;
    let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
    let key = |v: &V| json!([v["created"], v["title"], v["body"]]).to_string();
    let mut seen: HashSet<_> = all(&tx)?
        .iter()
        .filter(|v| v["deleted"] == false)
        .map(key)
        .collect();
    let mut count = 0;
    for mut n in incoming {
        if !seen.insert(key(&n)) {
            continue;
        }
        n["deleted"] = json!(false);
        n["rev"] = json!(0);
        n["id"] = json!(uuid::Uuid::new_v4().to_string());
        save(&tx, n, false)?;
        count += 1;
    }
    tx.commit()?;
    Ok(json!(count))
}
#[test]
fn read_android_backup() {
    let dir = tempfile::tempdir().unwrap();
    let sql = dir.path().join("test.db");
    let db = rusqlite::Connection::open(&sql).unwrap();
    db.execute_batch("CREATE TABLE [notes-table] ([note-name], [note-description], pinned, created_at, encrypted); INSERT INTO [notes-table] VALUES('Title','Body',1,99,0),('Secret','Vault',0,99,1);").unwrap();
    drop(db);
    let zip = dir.path().join("test.zip");
    let mut writer = zip::ZipWriter::new(fs::File::create(&zip).unwrap());
    writer
        .start_file("note-list.db", zip::write::SimpleFileOptions::default())
        .unwrap();
    writer.write_all(&fs::read(&sql).unwrap()).unwrap();
    writer.finish().unwrap();
    let rows = read(&zip).unwrap();
    assert_eq!(rows.len(), 1);
    assert_eq!(rows[0]["title"], "Title")
}
