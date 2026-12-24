use crate::db::*;
use aes_gcm::{aead::Aead, Aes256Gcm, KeyInit, Nonce};
use anyhow::{anyhow, ensure, Result};
use base64::{engine::general_purpose::STANDARD, Engine};
use rusqlite::Connection;
use serde_json::{json, Value as V};

use std::{collections::BTreeMap, io::Read, path::Path};
pub fn comparison(cfg: &V) -> String {
    use sha2::{Digest, Sha256};
    let fields = ["cloud", "address", "port", "pin", "token", "key"].map(|k| match &cfg[k] {
        V::String(s) => s.to_owned(),
        V::Number(n) => n.to_string(),
        _ => String::new(),
    });
    let digest = Sha256::digest(fields.join("\n"));
    let code = u32::from_be_bytes(digest[..4].try_into().unwrap()) % 1_000_000;
    format!("{:03} {:03}", code / 1000, code % 1000)
}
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
    ensure!(
        (28..=12 * 1024 * 1024 + 28).contains(&bytes.len()),
        "Missing data"
    );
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
    let url = string(cfg, "cloud")?;
    for attempt in 0..3 {
        let resp = http.post(url).json(&data).send();
        match resp {
            Ok(r) => {
                let code = r.status();
                if code == 409 {
                    return Ok(V::Null);
                }
                if matches!(code.as_u16(), 429 | 502 | 503 | 504) && attempt < 2 {
                    std::thread::sleep(std::time::Duration::from_millis(160 * (attempt + 1)));
                    continue;
                }
                ensure!(code == 200, "Relay returned {}", code);
                return Ok(serde_json::from_reader(r.take(18 * 1024 * 1024))?);
            }
            Err(e) if attempt < 2 && (e.is_timeout() || e.is_connect()) => {
                std::thread::sleep(std::time::Duration::from_millis(160 * (attempt + 1)));
            }
            Err(e) => return Err(e.into()),
        }
    }
    Err(anyhow!("Relay request failed"))
}
fn record(db: &Connection, base: &V, reply: &V) -> Result<()> {
    let version = string(reply, "version")?;
    ensure!(
        version.len() == 32 && version.bytes().all(|c| c.is_ascii_hexdigit()),
        "Invalid relay version"
    );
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
        base[string(n, "id")?] =
            json!({"local":n["rev"],"remote":n["rev"],"note":crate::merge::base(n)})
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
    if !crate::ask(&format!("{}\n\nCompare these digits with your other Mac and verify {server}. Only continue if both match. This will merge your regular notes.",comparison(&cfg)),"Codes match"){return Ok(false)}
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
        let owner = get(&db, "selfHostOwner")?;
        if !owner.is_empty() {
            ensure!(
                request(&cfg, json!({"action":"revoke","owner":owner}))?["ok"] == true,
                "Revoke failed"
            );
        }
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
pub fn merge_snapshots(remote: Vec<V>, local: &[V], base: &V) -> Result<(Vec<V>, bool)> {
    let count = remote.len();
    let mut map: BTreeMap<String, V> = remote
        .into_iter()
        .map(|n| (n["id"].as_str().unwrap().to_owned(), n))
        .collect();
    ensure!(map.len() == count, "Duplicate remote IDs");
    // Build content fingerprint index of remote active notes to prevent duplicates when re-pairing or switching providers.
    let mut remote_by_fp: std::collections::HashMap<(String, String, u64), String> =
        std::collections::HashMap::new();
    for (rid, r) in &map {
        if let Some(fp) = crate::merge::fingerprint(r) {
            remote_by_fp.entry(fp).or_insert_with(|| rid.clone());
        }
    }
    for (id, last) in base.as_object().ok_or_else(|| anyhow!("Missing base"))? {
        let Some(r) = map.get(id) else {
            continue;
        };
        let known = last["remote"].as_u64().unwrap_or_default();
        ensure!(
            r["rev"].as_u64().unwrap_or(0) >= known,
            "Older snapshot rejected"
        );
    }
    let mut changed = false;
    for n in local {
        let id = string(n, "id")?;
        if base[id]["local"] == n["rev"] {
            continue;
        }
        // If this local note isn't in remote by ID, check if an identical note already exists remotely to avoid duplicates.
        if !map.contains_key(id) {
            if let Some(fp) = crate::merge::fingerprint(n) {
                if remote_by_fp.contains_key(&fp) {
                    continue;
                }
            }
        }
        let old = map.get(id).unwrap_or(&V::Null);
        let rev = old["rev"].as_u64().unwrap_or_default();
        let mut row = crate::merge::reconcile(
            old,
            n,
            &base[id]["note"],
            rev != base[id]["remote"].as_u64().unwrap_or_default(),
        );
        if same(old, &row) {
            continue;
        }
        row["rev"] = json!(rev + 1);
        map.insert(id.into(), wire(&row));
        changed = true;
    }
    Ok((map.into_values().collect(), changed))
}
fn merge(remote: Vec<V>, local: &[V], base: &V) -> Result<(Vec<V>, bool)> {
    merge_snapshots(remote, local, base)
}
pub fn sync(root: &Path) -> Result<bool> {
    let mut db = open(root)?;
    let raw = get(&db, "cloud")?;
    if raw.is_empty() {
        return Ok(false);
    }
    let cfg: V = serde_json::from_str(&raw)?;
    for attempt in 0..8 {
        let mut base: V = serde_json::from_str(&get(&db, "cloudBase")?).unwrap_or(json!({}));
        let local = all(&db)?;
        let mut payload = json!({"action":"read"});
        if base
            .as_object()
            .is_some_and(|m| m.values().all(|v| v["note"].is_object()))
            && local
                .iter()
                .all(|n| base[n["id"].as_str().unwrap()]["local"] == n["rev"])
        {
            payload["version"] = json!(get(&db, "cloudVersion")?)
        }
        let conditional = payload["version"].is_string();
        let reply = request(&cfg, payload)?;
        if reply.is_null() {
            std::thread::sleep(std::time::Duration::from_millis(80 * (attempt + 1)));
            continue;
        }
        let version = string(&reply, "version")?;
        ensure!(
            version.len() == 32 && version.bytes().all(|c| c.is_ascii_hexdigit()),
            "Invalid relay version"
        );
        if reply["box"].is_null() {
            ensure!(
                conditional && version == get(&db, "cloudVersion")?,
                "No snapshot"
            );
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
            let jitter = (rand::random::<u64>() % 90) + 60 * (attempt + 1);
            std::thread::sleep(std::time::Duration::from_millis(jitter));
            continue;
        }
        let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        if all(&tx)? != local {
            std::thread::sleep(std::time::Duration::from_millis(60 * (attempt + 1)));
            continue;
        }
        let mut refreshed = false;
        for mut n in notes {
            let id = string(&n, "id")?.to_owned();
            let old = lookup(&tx, &id)?.unwrap_or(V::Null);
            if n["deleted"] == true && old.is_null() {
                base[&id] = json!({"remote":n["rev"],"note":crate::merge::base(&n)});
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
            base[&id] = json!({"local":row["rev"],"remote":remote,"note":crate::merge::base(&row)});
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
    stale["modified"] = json!(999);
    let (updated, changed) = merge(vec![row.clone()], &[stale.clone()], &json!({})).unwrap();
    assert!(changed);
    assert_eq!(updated.len(), 1);
    assert_eq!(updated[0]["title"], "B");
    assert_eq!(updated[0]["reviews"], json!([]));
    let base =
        json!({row["id"].as_str().unwrap():{"remote":4,"local":1,"note":crate::merge::base(&row)}});
    let mut tampered = row.clone();
    tampered["rev"] = json!(3);
    assert!(merge(vec![tampered], &[], &base).is_err());
    assert!(merge(vec![row.clone(), row], &[], &base).is_err());
}
