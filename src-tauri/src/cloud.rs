use crate::db::*;
use aes_gcm::{aead::Aead, Aes256Gcm, KeyInit, Nonce};
use anyhow::{anyhow, ensure, Result};
use base64::{engine::general_purpose::STANDARD, Engine};
use rusqlite::Connection;
use serde_json::{json, Value as V};
use sha2::{Digest, Sha256};
use std::{collections::BTreeMap, io::Read, path::Path};
pub fn secret() -> String {
    hex::encode(rand::random::<[u8; 32]>())
}
fn string<'a>(v: &'a V, k: &str) -> Result<&'a str> {
    v[k].as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| anyhow!("Missing {k}"))
}
fn valid_key(s: &str) -> bool {
    s.len() == 64
        && s.bytes()
            .all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase())
}
fn validate(cfg: &V) -> Result<String> {
    let raw = string(cfg, "cloud")?;
    let url = reqwest::Url::parse(raw)?;
    ensure!(
        url.scheme() == "https"
            && url.path() == "/api"
            && url.as_str() == raw
            && url.query().is_none()
            && url.fragment().is_none()
            && url.username().is_empty()
            && url.password().is_none()
            && url.port() != Some(0),
        "Invalid relay"
    );
    for k in ["pin", "token", "key"] {
        ensure!(valid_key(string(cfg, k)?), "Invalid code")
    }
    Ok(raw
        .trim_start_matches("https://")
        .trim_end_matches("/api")
        .to_owned())
}
fn seal(cfg: &V, notes: &[V]) -> Result<String> {
    let data = serde_json::to_vec(&json!({"schema":1,"notes":notes}))?;
    ensure!(
        data.len() <= 12 * 1024 * 1024,
        "Library exceeds the 12 MiB cloud limit."
    );
    let nonce = rand::random::<[u8; 12]>();
    let cipher = Aes256Gcm::new_from_slice(&hex::decode(string(cfg, "key")?)?)?;
    let bytes = cipher
        .encrypt(Nonce::from_slice(&nonce), data.as_slice())
        .map_err(|_| anyhow!("Encryption failed"))?;
    Ok(STANDARD.encode([nonce.to_vec(), bytes].concat()))
}
fn decrypt(cfg: &V, response: &V) -> Result<Vec<V>> {
    let bytes = STANDARD.decode(string(response, "box")?)?;
    ensure!(bytes.len() >= 28, "Missing data");
    let cipher = Aes256Gcm::new_from_slice(&hex::decode(string(cfg, "key")?)?)?;
    let plain = cipher
        .decrypt(Nonce::from_slice(&bytes[..12]), &bytes[12..])
        .map_err(|_| anyhow!("Cannot authenticate library"))?;
    let mut snapshot: V = serde_json::from_slice(&plain)?;
    ensure!(snapshot["schema"] == 1, "Unsupported format");
    let notes: Vec<V> = serde_json::from_value(snapshot["notes"].take())?;
    for note in &notes {
        ensure!(
            valid(string(note, "id")?)
                && note["rev"]
                    .as_u64()
                    .is_some_and(|v| v > 0 && v < 9007199254740991)
                && note["deleted"].is_boolean(),
            "Invalid data"
        )
    }
    Ok(notes)
}
fn request(cfg: &V, mut data: V) -> Result<V> {
    validate(cfg)?;
    data["token"] = cfg["token"].clone();
    let http = reqwest::blocking::Client::builder()
        .redirect(reqwest::redirect::Policy::none())
        .timeout(std::time::Duration::from_secs(18))
        .build()?;
    let r = http.post(string(cfg, "cloud")?).json(&data).send()?;
    if r.status() == 409 {
        return Ok(V::Null);
    }
    ensure!(r.status() == 200, "Relay returned {}", r.status());
    Ok(serde_json::from_reader(r.take(18 * 1024 * 1024))?)
}
fn record(db: &Connection, base: &V, reply: &V) -> Result<()> {
    set(db, "cloudBase", &base.to_string())?;
    set(db, "cloudVersion", string(reply, "version")?)?;
    set(db, "cloudLast", &now().to_string())
}
pub fn create(root: &Path, args: &V) -> Result<()> {
    let mut db = open(root)?;
    let owner = string(args, "owner")?;
    ensure!(
        valid_key(owner) && get(&db, "cloud")?.is_empty(),
        "Invalid setup"
    );
    let pin = crate::wifi::existing_pin(&db)?.unwrap_or_else(secret);
    let cfg = json!({"pin":pin,"key":secret(),"token":secret(),"cloud":args["server"]});
    let notes = all(&db)?;
    let mut base = json!({});
    for n in &notes {
        base[string(n, "id")?] = json!({"local":n["rev"],"remote":n["rev"]})
    }
    let response = request(
        &cfg,
        json!({"action":"create","owner":owner,"box":seal(&cfg,&notes.iter().map(wire).collect::<Vec<_>>())?}),
    )?;
    let tx = db.transaction()?;
    record(&tx, &base, &response)?;
    set(&tx, "cloud", &cfg.to_string())?;
    set(&tx, "cloudOwner", "yes")?;
    set(&tx, "selfHostOwner", owner)?;
    tx.commit()?;
    Ok(())
}
pub fn join(root: &Path, raw: &str) -> Result<bool> {
    let db = open(root)?;
    ensure!(get(&db, "cloud")?.is_empty(), "Already connected");
    let cfg: V = serde_json::from_str(raw)?;
    let server = validate(&cfg)?;
    if !crate::ask(&format!("Merge notes with {server}? Only pair with your own devices. Anyone with this code can read and change your notes."),"Pair and sync"){return Ok(false)}
    decrypt(&cfg, &request(&cfg, json!({"action":"read"}))?)?;
    set(
        &db,
        "cloud",
        &json!({"cloud":cfg["cloud"],"token":cfg["token"],"pin":cfg["pin"],"key":cfg["key"]})
            .to_string(),
    )?;
    Ok(true)
}
pub fn disconnect(root: &Path) -> Result<()> {
    let mut db = open(root)?;
    if get(&db, "cloudOwner")? == "yes" {
        let cfg: V = serde_json::from_str(&get(&db, "cloud")?)?;
        let mut owner = get(&db, "selfHostOwner")?;
        if owner.is_empty() {
            let dir = std::path::PathBuf::from(std::env::var("HOME")?)
                .join("Projects/LilacNotes/.private");
            ensure!(
                std::fs::read_to_string(dir.join("endpoint"))?.trim() == string(&cfg, "cloud")?,
                "Wrong server"
            );
            owner = std::fs::read_to_string(dir.join("owner"))?.trim().into()
        }
        ensure!(
            request(&cfg, json!({"action":"revoke","owner":owner}))?["ok"] == true,
            "Revoke failed"
        );
    }
    let tx = db.transaction()?;
    for k in [
        "cloud",
        "cloudOwner",
        "selfHostOwner",
        "cloudBase",
        "cloudVersion",
        "cloudLast",
    ] {
        set(&tx, k, "")?
    }
    tx.commit()?;
    Ok(())
}
fn merge(remote: Vec<V>, local: &[V], base: &V) -> Result<(Vec<V>, bool)> {
    let mut map: BTreeMap<String, V> = remote
        .into_iter()
        .map(|n| (n["id"].as_str().unwrap().to_owned(), n))
        .collect();
    let mut changed = false;
    for n in local {
        let id = string(n, "id")?;
        if base[id]["local"] == n["rev"] {
            continue;
        }
        let old = map.get(id);
        if old.is_some_and(|o| same(o, n)) {
            continue;
        }
        let rev = old.and_then(|v| v["rev"].as_u64()).unwrap_or_default();
        let mut row = wire(n);
        if old.is_some() && rev != base[id]["remote"].as_u64().unwrap_or_default() {
            let op = hex::encode(Sha256::digest(
                json!([
                    id,
                    n["rev"],
                    n["modified"],
                    n["rank"],
                    n["title"],
                    n["body"],
                    n["pinned"],
                    n["deleted"]
                ])
                .to_string(),
            ));
            let copy = &op[..36];
            if n["deleted"] == true || map.contains_key(copy) {
                continue;
            }
            row["id"] = json!(copy);
            row["rev"] = json!(1);
            row["title"] = json!(format!(
                "{} (conflict copy)",
                string(n, "title").unwrap_or("Untitled")
            ));
            map.insert(copy.into(), row);
        } else {
            row["rev"] = json!(rev + 1);
            map.insert(id.into(), row);
        }
        changed = true;
    }
    Ok((map.into_values().collect(), changed))
}
pub fn sync(root: &Path) -> Result<bool> {
    let mut db = open(root)?;
    let raw = get(&db, "cloud")?;
    if raw.is_empty() {
        return Ok(false);
    }
    let cfg: V = serde_json::from_str(&raw)?;
    for _ in 0..5 {
        let mut base: V = serde_json::from_str(&get(&db, "cloudBase")?).unwrap_or(json!({}));
        let local = all(&db)?;
        let mut payload = json!({"action":"read"});
        if local
            .iter()
            .all(|n| base[n["id"].as_str().unwrap()]["local"] == n["rev"])
        {
            payload["version"] = json!(get(&db, "cloudVersion")?)
        }
        let reply = request(&cfg, payload)?;
        let version = string(&reply, "version")?;
        if reply["box"].is_null() {
            ensure!(version == get(&db, "cloudVersion")?, "No snapshot");
            set(&db, "cloudLast", &now().to_string())?;
            return Ok(false);
        }
        let (notes, changed) = merge(decrypt(&cfg, &reply)?, &local, &base)?;
        let result = if changed {
            request(
                &cfg,
                json!({"action":"write","version":version,"box":seal(&cfg,&notes)?}),
            )?
        } else {
            reply
        };
        if result.is_null() {
            continue;
        }
        let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        if all(&tx)? != local {
            continue;
        }
        let mut refreshed = false;
        for mut n in notes {
            let id = string(&n, "id")?.to_owned();
            let old = lookup(&tx, &id)?.unwrap_or(V::Null);
            if n["deleted"] == true && old.is_null() {
                continue;
            }
            let remote = n["rev"].clone();
            let row = if same(&old, &n) {
                old
            } else {
                n["rev"] = json!(old["rev"].as_u64().unwrap_or_default());
                refreshed = true;
                save(&tx, n, true)?
            };
            base[&id] = json!({"local":row["rev"],"remote":remote});
        }
        record(&tx, &base, &result)?;
        tx.commit()?;
        return Ok(refreshed);
    }
    Err(anyhow!("Library busy"))
}

#[test]
fn authenticated_round_trip_and_race() {
    let cfg = json!({"key":secret()});
    let row = json!({"id":uuid::Uuid::new_v4().to_string(),"rev":4,"deleted":false,"title":"A","body":"text","created":1,"pinned":true});
    let payload = seal(&cfg, &[row.clone()]).unwrap();
    let reply = json!({"box":payload});
    assert_eq!(decrypt(&cfg, &reply).unwrap()[0], row);
    assert!(decrypt(&json!({"key":secret()}), &reply).is_err());
    let mut stale = row.clone();
    stale["title"] = json!("B");
    let (updated, changed) = merge(vec![row.clone()], &[stale.clone()], &json!({})).unwrap();
    assert!(changed);
    assert_eq!(updated.len(), 2);
    let (retry, _) = merge(updated, &[stale], &json!({})).unwrap();
    assert_eq!(retry.len(), 2)
}
