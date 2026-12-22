use anyhow::{ensure, Result};
use rusqlite::{params, Connection, OptionalExtension};
use serde_json::{json, Value as V};
use std::{
    path::Path,
    time::{SystemTime, UNIX_EPOCH},
};
pub fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}
pub fn open(root: &Path) -> Result<Connection> {
    let db = Connection::open(root.join("library.db"))?;
    db.busy_timeout(std::time::Duration::from_secs(5))?;
    db.execute_batch(
        "PRAGMA journal_mode=WAL;
 CREATE TABLE IF NOT EXISTS notes(id TEXT PRIMARY KEY,revision INTEGER,data TEXT);
 CREATE TABLE IF NOT EXISTS applied(op TEXT PRIMARY KEY);
 CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY,value TEXT);",
    )?;
    Ok(db)
}
pub fn get(db: &Connection, k: &str) -> Result<String> {
    Ok(db
        .query_row("SELECT value FROM settings WHERE key=?", [k], |r| r.get(0))
        .optional()?
        .unwrap_or_default())
}
pub fn set(db: &Connection, k: &str, v: &str) -> Result<()> {
    db.execute("INSERT OR REPLACE INTO settings VALUES(?,?)", params![k, v])?;
    Ok(())
}
pub fn all(db: &Connection) -> Result<Vec<V>> {
    let mut q = db.prepare("SELECT data FROM notes")?;
    let mut rows = q.query([])?;
    let mut out = vec![];
    while let Some(r) = rows.next()? {
        out.push(serde_json::from_str(&r.get::<_, String>(0)?)?)
    }
    Ok(out)
}
pub fn valid(s: &str) -> bool {
    s.len() == 36 && s.bytes().all(|b| b.is_ascii_hexdigit() || b == b'-')
}
pub fn same(a: &V, b: &V) -> bool {
    a["deleted"] == b["deleted"]
        && (a["deleted"] == true
            || (["title", "body", "pinned", "created"]
                .iter()
                .all(|k| a[*k] == b[*k])
                && a["reviews"]
                    .as_array()
                    .map(Vec::as_slice)
                    .unwrap_or_default()
                    == b["reviews"]
                        .as_array()
                        .map(Vec::as_slice)
                        .unwrap_or_default()
                && a["rank"].as_i64().unwrap_or(0) == b["rank"].as_i64().unwrap_or(0)))
}
pub fn wire(n: &V) -> V {
    if n["deleted"] == true {
        json!({"deleted":true,"id":n["id"],"rev":n["rev"]})
    } else {
        n.clone()
    }
}
pub fn lookup(db: &Connection, id: &str) -> Result<Option<V>> {
    let row: Option<String> = db
        .query_row("SELECT data FROM notes WHERE id=?", [id], |r| r.get(0))
        .optional()?;
    Ok(row.map(|s| serde_json::from_str(&s)).transpose()?)
}
pub fn save(db: &Connection, mut n: V, remote: bool) -> Result<V> {
    let id = n["id"].as_str().unwrap_or_default();
    ensure!(valid(id) && n["deleted"].is_boolean(), "Invalid note");
    let old = lookup(db, id)?.unwrap_or(V::Null);
    let mut rev = n["rev"]
        .as_u64()
        .filter(|v| *v < 9007199254740991)
        .ok_or_else(|| anyhow::anyhow!("Invalid revision"))?;
    let current = old["rev"].as_u64().unwrap_or_default();
    let stale = current != rev;
    ensure!(remote || old["purged"] != true, "The note has expired");
    if n["deleted"] == true && !stale && old["reviews"].as_array().is_some_and(|r| !r.is_empty()) {
        anyhow::bail!("Review pending edits before deleting")
    }
    if !old.is_null() {
        let ancestor = n["base"].clone();
        n = crate::merge::reconcile(&old, &n, &ancestor, stale);
        if same(&old, &n) {
            return Ok(old);
        }
        rev = current;
    }
    if n["deleted"] == true && !old.is_null() {
        n = old.clone();
        n["deleted"] = json!(true);
    }
    ensure!(
        n["title"].is_string()
            && n["body"].is_string()
            && n["pinned"].is_boolean()
            && n["created"].as_u64().is_some_and(|i| i <= 8640000000000000),
        "Malformed note"
    );
    let modified = if remote && n["deleted"] != true {
        n["modified"]
            .as_u64()
            .filter(|v| *v > 0)
            .unwrap_or_else(now)
    } else {
        now()
    };
    let result = json!({"id":n["id"],"rev":rev+1,"title":n["title"],"body":n["body"],"pinned":n["pinned"],"created":n["created"],"deleted":n["deleted"],"rank":n["rank"].as_i64().or(old["rank"].as_i64()).unwrap_or(0),"modified":modified});
    let mut result = result;
    result["reviews"] = n["reviews"].as_array().cloned().unwrap_or_default().into();
    db.execute(
        "INSERT OR REPLACE INTO notes VALUES(?,?,?)",
        params![result["id"].as_str().unwrap(), rev + 1, result.to_string()],
    )?;
    Ok(result)
}
pub fn reorder(db: &Connection, rows: &V) -> Result<()> {
    for row in rows
        .as_array()
        .ok_or_else(|| anyhow::anyhow!("Invalid order"))?
    {
        let mut n = lookup(db, row["id"].as_str().unwrap_or(""))?
            .ok_or_else(|| anyhow::anyhow!("Missing note"))?;
        ensure!(
            row["rev"] == n["rev"] && n["deleted"] == false && row["rank"].is_i64(),
            "Stale order"
        );
        n["rank"] = row["rank"].clone();
        save(db, n, true)?;
    }
    Ok(())
}
pub fn exchange(db: &Connection, changes: &[V]) -> Result<V> {
    for n in changes {
        let op = n["op"].as_str().unwrap_or("");
        ensure!(
            (36..=64).contains(&op.len()) && op.bytes().all(|c| c.is_ascii_hexdigit() || c == b'-'),
            "Invalid operation"
        );
        if db.execute("INSERT OR IGNORE INTO applied VALUES(?)", [op])? > 0 {
            save(db, n.clone(), true)?;
        }
    }
    set(db, "last", &now().to_string())?;
    Ok(json!({"notes":all(db)?.iter().map(wire).collect::<Vec<_>>()}))
}

// Read only a temporary copy of Chromium's preferences. Never open its live LevelDB.
pub fn migrate(db: &Connection, root: &Path) -> Result<()> {
    if !get(db, "appearance")?.is_empty() {
        return Ok(());
    }
    let dir = root.join("Local Storage/leveldb");
    if !dir.exists() {
        return Ok(());
    }
    let copy = tempfile::tempdir()?;
    for entry in std::fs::read_dir(dir)? {
        let entry = entry?;
        if entry.file_type()?.is_file() && entry.file_name() != "LOCK" {
            std::fs::copy(entry.path(), copy.path().join(entry.file_name()))?;
        }
    }
    use rusty_leveldb::{LdbIterator, DB};
    let mut src = DB::open(copy.path(), Default::default())?;
    let mut it = src.new_iter()?;
    while let Some((key, value)) = it.next() {
        for k in ["appearance", "lastUpdateCheck"] {
            if key.ends_with(format!("\0\x01{k}").as_bytes()) && value.first() == Some(&1) {
                let value = std::str::from_utf8(&value[1..])?;
                if serde_json::from_str::<V>(value).is_ok() {
                    set(db, k, value)?
                }
            }
        }
    }
    Ok(())
}

// Keep the sync identity so an offline peer cannot accidentally recreate the note.
const RETENTION: u64 = 30 * 86_400_000;
pub fn visible(root: &Path, at: u64) -> Result<Vec<V>> {
    let mut db = open(root)?;
    let mut rows = all(&db)?;
    let expired = |n: &V| {
        n["deleted"] == true
            && n["purged"] != true
            && n["modified"]
                .as_u64()
                .is_some_and(|t| at.saturating_sub(t) >= RETENTION)
    };
    if rows.iter().any(expired) {
        let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        rows = all(&tx)?;
        for n in rows.iter().filter(|n| expired(n)) {
            let id = n["id"].as_str().unwrap();
            let mut marker = wire(n);
            marker["purged"] = json!(true);
            tx.execute(
                "UPDATE notes SET data=? WHERE id=?",
                params![marker.to_string(), id],
            )?;
            set(&tx, &format!("markdown.{id}"), "")?;
        }
        tx.commit()?;
    }
    rows.retain(|n| n["purged"] != true && !expired(n));
    Ok(rows)
}
#[test]
fn expire_only_after_thirty_days() {
    let dir = tempfile::tempdir().unwrap();
    let db = open(dir.path()).unwrap();
    let id = uuid::Uuid::new_v4().to_string();
    let mut n=save(&db,json!({"id":id,"deleted":false,"title":"old","body":"text","rev":0,"created":123,"pinned":false}),false).unwrap();
    n["deleted"] = json!(true);
    let deleted = save(&db, n, false).unwrap();
    let deadline = deleted["modified"].as_u64().unwrap() + RETENTION;
    assert_eq!(visible(dir.path(), deadline - 1).unwrap().len(), 1);
    assert!(visible(dir.path(), deadline).unwrap().is_empty());
    let marker = lookup(&db, &id).unwrap().unwrap();
    assert!(marker["body"].is_null());
    assert_eq!(wire(&marker), wire(&deleted));
}
