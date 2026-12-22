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
pub fn export(root: &Path, id: Option<&str>) -> Result<V> {
    let db = open(root)?;
    if let Some(id) = id {
        let n = lookup(&db, id)?.ok_or_else(|| anyhow::anyhow!("Unknown note"))?;
        let Some(path) = FileDialog::new()
            .set_file_name(format!("{}.md", name(&n)))
            .save_file()
        else {
            return Ok(json!(false));
        };
        fs::write(path, crate::markdown::render(&n))?;
    } else {
        let Some(path) = FileDialog::new()
            .set_file_name("Lilac Notes.zip")
            .save_file()
        else {
            return Ok(json!(false));
        };
        let mut used = HashSet::new();
        let mut archive = zip::ZipWriter::new(Cursor::new(Vec::new()));
        for n in all(&db)?.iter().filter(|n| n["deleted"] == false) {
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
    Ok(json!(true))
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
