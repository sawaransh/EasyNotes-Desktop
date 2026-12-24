// Google Drive appDataFolder sync for macOS using OAuth 2.0 PKCE + local loopback.
// Notes are stored inside the user's hidden Drive appDataFolder (invisible in regular Drive).
use crate::db::*;
use anyhow::{anyhow, ensure, Result};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use serde_json::{json, Value as V};
use sha2::{Digest, Sha256};
use std::{
    io::{Read, Write},
    net::TcpListener,
    path::Path,
    time::Duration,
};

// Built-in Google Cloud Desktop OAuth credentials injected at release build time
// from .private/gdrive.json (never committed to git). Users may also enter their own.
pub const DEFAULT_CLIENT_ID: &str = match option_env!("LILAC_GDRIVE_CLIENT_ID") {
    Some(v) => v,
    None => "",
};
pub const DEFAULT_CLIENT_SECRET: &str = match option_env!("LILAC_GDRIVE_CLIENT_SECRET") {
    Some(v) => v,
    None => "",
};

const DRIVE_FILE_NAME: &str = "lilac-notes-library.json";
const SCOPE: &str = "https://www.googleapis.com/auth/drive.appdata https://www.googleapis.com/auth/userinfo.email";

fn urlencode(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{:02X}", b));
        }
    }
    out
}

fn urldecode(s: &str) -> String {
    let bytes = s.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(v) = u8::from_str_radix(&s[i + 1..i + 3], 16) {
                out.push(v);
                i += 3;
                continue;
            }
        } else if bytes[i] == b'+' {
            out.push(b' ');
            i += 1;
            continue;
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

fn http_client() -> Result<reqwest::blocking::Client> {
    Ok(reqwest::blocking::Client::builder()
        .https_only(true)
        .timeout(Duration::from_secs(20))
        .build()?)
}

pub fn has_default_client() -> bool {
    !DEFAULT_CLIENT_ID.is_empty()
}

pub fn connect(root: &Path, args: &V) -> Result<()> {
    let client_id = args["clientId"]
        .as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(DEFAULT_CLIENT_ID);
    let client_secret = args["clientSecret"]
        .as_str()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(DEFAULT_CLIENT_SECRET);
    ensure!(
        !client_id.is_empty(),
        "Enter your Google OAuth Desktop Client ID to sign in."
    );

    let listener = TcpListener::bind("127.0.0.1:0")?;
    let port = listener.local_addr()?.port();
    listener.set_nonblocking(false)?;
    let redirect_uri = format!("http://127.0.0.1:{port}/callback");

    let verifier = URL_SAFE_NO_PAD.encode(rand::random::<[u8; 32]>());
    let challenge = URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    let state = hex::encode(rand::random::<[u8; 16]>());

    let auth_url = format!(
        "https://accounts.google.com/o/oauth2/v2/auth?client_id={}&redirect_uri={}&response_type=code&scope={}&code_challenge={}&code_challenge_method=S256&state={}&access_type=offline&prompt=consent",
        urlencode(client_id),
        urlencode(&redirect_uri),
        urlencode(SCOPE),
        urlencode(&challenge),
        urlencode(&state),
    );
    std::process::Command::new("/usr/bin/open")
        .arg(&auth_url)
        .spawn()?;

    let code = wait_for_callback(listener, &state)?;
    let http = http_client()?;
    let mut form = vec![
        ("code", code.as_str()),
        ("client_id", client_id),
        ("redirect_uri", redirect_uri.as_str()),
        ("grant_type", "authorization_code"),
        ("code_verifier", verifier.as_str()),
    ];
    if !client_secret.is_empty() {
        form.push(("client_secret", client_secret));
    }
    let tok: V = http
        .post("https://oauth2.googleapis.com/token")
        .form(&form)
        .send()?
        .error_for_status()?
        .json()?;
    let access = tok["access_token"]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| anyhow!("Google sign-in did not return an access token"))?;
    let refresh = tok["refresh_token"]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| anyhow!("Google sign-in did not return a refresh token. Try again."))?;
    let expires_in = tok["expires_in"].as_u64().unwrap_or(3600);
    let expires_at = now() + expires_in.saturating_sub(60) * 1000;

    let email = http
        .get("https://www.googleapis.com/oauth2/v2/userinfo")
        .bearer_auth(access)
        .send()
        .ok()
        .and_then(|r| r.json::<V>().ok())
        .and_then(|v| v["email"].as_str().map(String::from))
        .unwrap_or_default();

    let cfg = json!({
        "clientId": client_id,
        "clientSecret": client_secret,
        "accessToken": access,
        "refreshToken": refresh,
        "expiresAt": expires_at,
        "email": email,
        "fileId": ""
    });

    let mut db = open(root)?;
    let tx = db.transaction()?;
    set(&tx, "gdrive", &cfg.to_string())?;
    set(&tx, "gdriveBase", "{}")?;
    set(&tx, "gdriveVersion", "")?;
    set(&tx, "gdriveLast", "")?;
    // Disconnect any previous relay/wifi sync cleanly without touching notes.
    for k in [
        "cloud",
        "cloudOwner",
        "selfHostOwner",
        "cloudBase",
        "cloudVersion",
        "cloudLast",
        "token",
        "address",
        "last",
    ] {
        set(&tx, k, "")?;
    }
    tx.commit()?;
    Ok(())
}

fn wait_for_callback(listener: TcpListener, expected_state: &str) -> Result<String> {
    let deadline = std::time::Instant::now() + Duration::from_secs(120);
    listener.set_nonblocking(true)?;
    loop {
        match listener.accept() {
            Ok((mut stream, _)) => {
                let _ = stream.set_read_timeout(Some(Duration::from_secs(5)));
                let mut buf = [0u8; 4096];
                let n = stream.read(&mut buf).unwrap_or(0);
                let req = String::from_utf8_lossy(&buf[..n]);
                let path = req
                    .lines()
                    .next()
                    .and_then(|l| l.split_whitespace().nth(1))
                    .unwrap_or("");
                if !path.starts_with("/callback") {
                    let _ = stream.write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n");
                    continue;
                }
                let query = path.split_once('?').map(|(_, q)| q).unwrap_or("");
                let mut code = String::new();
                let mut state = String::new();
                let mut err = String::new();
                for pair in query.split('&') {
                    if let Some((k, v)) = pair.split_once('=') {
                        match k {
                            "code" => code = urldecode(v),
                            "state" => state = urldecode(v),
                            "error" => err = urldecode(v),
                            _ => {}
                        }
                    }
                }
                let ok = err.is_empty() && !code.is_empty() && state == expected_state;
                let html = if ok {
                    "<!doctype html><meta charset=utf-8><title>Lilac Notes</title><body style='font:16px/1.5 -apple-system,sans-serif;background:#faf8fc;color:#201c29;display:grid;place-items:center;min-height:100vh;margin:0'><div style='text-align:center;max-width:360px;padding:28px;background:#fff;border-radius:24px;box-shadow:0 8px 28px #0001'><h2 style='margin:0 0 8px;color:#70538f'>Connected to Google Drive</h2><p style='margin:0;color:#625d6b'>You can close this tab and return to Lilac Notes.</p></div></body>"
                } else {
                    "<!doctype html><meta charset=utf-8><title>Lilac Notes</title><body style='font:16px/1.5 -apple-system,sans-serif;background:#faf8fc;color:#201c29;display:grid;place-items:center;min-height:100vh;margin:0'><div style='text-align:center;max-width:360px;padding:28px;background:#fff;border-radius:24px'><h2 style='margin:0 0 8px;color:#b3261e'>Sign-in canceled</h2><p style='margin:0;color:#625d6b'>Return to Lilac Notes to try again.</p></div></body>"
                };
                let resp = format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    html.len(),
                    html
                );
                let _ = stream.write_all(resp.as_bytes());
                ensure!(ok, "Google sign-in was canceled or failed");
                return Ok(code);
            }
            Err(e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                if std::time::Instant::now() >= deadline {
                    return Err(anyhow!("Google sign-in timed out"));
                }
                std::thread::sleep(Duration::from_millis(80));
            }
            Err(e) => return Err(e.into()),
        }
    }
}

pub fn disconnect(root: &Path) -> Result<()> {
    let mut db = open(root)?;
    let tx = db.transaction()?;
    for k in ["gdrive", "gdriveBase", "gdriveVersion", "gdriveLast"] {
        set(&tx, k, "")?;
    }
    tx.commit()?;
    Ok(())
}

fn ensure_token(http: &reqwest::blocking::Client, db: &rusqlite::Connection, cfg: &mut V) -> Result<String> {
    let expires_at = cfg["expiresAt"].as_u64().unwrap_or(0);
    if now() < expires_at {
        if let Some(tok) = cfg["accessToken"].as_str().filter(|s| !s.is_empty()) {
            return Ok(tok.to_owned());
        }
    }
    let client_id = cfg["clientId"].as_str().unwrap_or(DEFAULT_CLIENT_ID);
    let client_secret = cfg["clientSecret"].as_str().unwrap_or(DEFAULT_CLIENT_SECRET);
    let refresh = cfg["refreshToken"]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| anyhow!("Missing refresh token"))?;
    let mut form = vec![
        ("client_id", client_id),
        ("refresh_token", refresh),
        ("grant_type", "refresh_token"),
    ];
    if !client_secret.is_empty() {
        form.push(("client_secret", client_secret));
    }
    let tok: V = http
        .post("https://oauth2.googleapis.com/token")
        .form(&form)
        .send()?
        .error_for_status()?
        .json()?;
    let access = tok["access_token"]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| anyhow!("Failed to refresh Google token"))?
        .to_owned();
    let expires_in = tok["expires_in"].as_u64().unwrap_or(3600);
    cfg["accessToken"] = json!(access);
    cfg["expiresAt"] = json!(now() + expires_in.saturating_sub(60) * 1000);
    set(db, "gdrive", &cfg.to_string())?;
    Ok(access)
}

fn find_drive_file(http: &reqwest::blocking::Client, token: &str) -> Result<Option<(String, String)>> {
    let q = urlencode(&format!("name='{DRIVE_FILE_NAME}' and trashed=false"));
    let url = format!(
        "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q={q}&fields=files(id,headRevisionId,modifiedTime)&pageSize=1"
    );
    let r: V = http
        .get(url)
        .bearer_auth(token)
        .send()?
        .error_for_status()?
        .json()?;
    let Some(file) = r["files"].as_array().and_then(|a| a.first()) else {
        return Ok(None);
    };
    let id = file["id"].as_str().unwrap_or("").to_owned();
    let ver = file["headRevisionId"]
        .as_str()
        .or_else(|| file["modifiedTime"].as_str())
        .unwrap_or("")
        .to_owned();
    if id.is_empty() {
        Ok(None)
    } else {
        Ok(Some((id, ver)))
    }
}

fn create_drive_file(http: &reqwest::blocking::Client, token: &str, body: &[u8]) -> Result<(String, String)> {
    let boundary = format!("lilac_{}", hex::encode(rand::random::<[u8; 8]>()));
    let meta = json!({
        "name": DRIVE_FILE_NAME,
        "parents": ["appDataFolder"],
        "mimeType": "application/json"
    })
    .to_string();
    let mut payload = Vec::new();
    write!(
        payload,
        "--{boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n{meta}\r\n--{boundary}\r\nContent-Type: application/json\r\n\r\n"
    )?;
    payload.extend_from_slice(body);
    write!(payload, "\r\n--{boundary}--\r\n")?;

    let r: V = http
        .post("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,headRevisionId,modifiedTime")
        .bearer_auth(token)
        .header("Content-Type", format!("multipart/related; boundary={boundary}"))
        .body(payload)
        .send()?
        .error_for_status()?
        .json()?;
    let id = r["id"].as_str().unwrap_or("").to_owned();
    let ver = r["headRevisionId"]
        .as_str()
        .or_else(|| r["modifiedTime"].as_str())
        .unwrap_or("")
        .to_owned();
    ensure!(!id.is_empty(), "Failed to create Google Drive sync file");
    Ok((id, ver))
}

fn update_drive_file(http: &reqwest::blocking::Client, token: &str, file_id: &str, body: &[u8]) -> Result<String> {
    let url = format!(
        "https://www.googleapis.com/upload/drive/v3/files/{file_id}?uploadType=media&fields=id,headRevisionId,modifiedTime"
    );
    let r: V = http
        .patch(url)
        .bearer_auth(token)
        .header("Content-Type", "application/json")
        .body(body.to_vec())
        .send()?
        .error_for_status()?
        .json()?;
    Ok(r["headRevisionId"]
        .as_str()
        .or_else(|| r["modifiedTime"].as_str())
        .unwrap_or("")
        .to_owned())
}

pub fn sync(root: &Path) -> Result<bool> {
    let mut db = open(root)?;
    let raw = get(&db, "gdrive")?;
    if raw.is_empty() {
        return Ok(false);
    }
    let mut cfg: V = serde_json::from_str(&raw)?;
    let http = http_client()?;
    let token = ensure_token(&http, &db, &mut cfg)?;

    for attempt in 0..5 {
        let mut base: V = serde_json::from_str(&get(&db, "gdriveBase")?).unwrap_or(json!({}));
        let local = all(&db)?;
        let last_ver = get(&db, "gdriveVersion")?;
        let has_local_changes = !local.iter().all(|n| {
            n["id"]
                .as_str()
                .is_some_and(|id| base[id]["local"] == n["rev"])
        });

        let found = find_drive_file(&http, &token)?;
        // Fast path: nothing changed locally or remotely.
        if let Some((ref fid, ref ver)) = found {
            if !has_local_changes && !last_ver.is_empty() && ver == &last_ver {
                set(&db, "gdriveLast", &now().to_string())?;
                return Ok(false);
            }
            if cfg["fileId"].as_str() != Some(fid.as_str()) {
                cfg["fileId"] = json!(fid);
                set(&db, "gdrive", &cfg.to_string())?;
            }
        }

        let (remote_notes, existing_id) = if let Some((fid, _)) = found {
            let resp = http
                .get(format!("https://www.googleapis.com/drive/v3/files/{fid}?alt=media"))
                .bearer_auth(&token)
                .send()?
                .error_for_status()?;
            let mut text = String::new();
            resp.take(18 * 1024 * 1024).read_to_string(&mut text)?;
            let parsed: V = serde_json::from_str(&text).unwrap_or(json!({"schema":1,"notes":[]}));
            let notes: Vec<V> = parsed["notes"]
                .as_array()
                .cloned()
                .unwrap_or_default();
            (notes, Some(fid))
        } else {
            (Vec::new(), None)
        };

        let (merged, changed) = crate::cloud::merge_snapshots(remote_notes, &local, &base)?;
        let new_ver = if existing_id.is_none() || changed {
            let payload = serde_json::to_vec(&json!({"schema":1,"notes":merged.iter().map(wire).collect::<Vec<_>>()}))?;
            if let Some(fid) = existing_id {
                update_drive_file(&http, &token, &fid, &payload)?
            } else {
                let (fid, ver) = create_drive_file(&http, &token, &payload)?;
                cfg["fileId"] = json!(fid);
                set(&db, "gdrive", &cfg.to_string())?;
                ver
            }
        } else {
            find_drive_file(&http, &token)?
                .map(|(_, v)| v)
                .unwrap_or(last_ver)
        };

        let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        if all(&tx)? != local {
            std::thread::sleep(Duration::from_millis(60 * (attempt + 1)));
            continue;
        }
        let mut refreshed = false;
        for mut n in merged {
            let Some(id) = n["id"].as_str().map(String::from) else {
                continue;
            };
            let old = lookup(&tx, &id)?.unwrap_or(V::Null);
            if n["deleted"] == true && old.is_null() {
                base[&id] = json!({"remote":n["rev"],"note":crate::merge::base(&n)});
                continue;
            }
            let remote_rev = n["rev"].clone();
            let row = if same(&old, &n) {
                old
            } else {
                n["rev"] = json!(old["rev"].as_u64().unwrap_or_default());
                refreshed = true;
                save(&tx, n, true)?
            };
            base[&id] = json!({"local":row["rev"],"remote":remote_rev,"note":crate::merge::base(&row)});
        }
        set(&tx, "gdriveBase", &base.to_string())?;
        set(&tx, "gdriveVersion", &new_ver)?;
        set(&tx, "gdriveLast", &now().to_string())?;
        tx.commit()?;
        return Ok(refreshed);
    }
    Err(anyhow!("Google Drive sync busy"))
}
