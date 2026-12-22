use crate::{cloud::secret, db::*};
use anyhow::{ensure, Result};
use http_body_util::{BodyExt, Full, Limited};
use hyper::{
    body::{Bytes, Incoming},
    Request, Response,
};
use serde_json::{json, Value as V};
use sha2::{Digest, Sha256};
use std::{path::PathBuf, sync::Arc, time::Duration};
use subtle::ConstantTimeEq;
use tauri::Emitter;

pub fn addresses() -> Vec<String> {
    if_addrs::get_if_addrs()
        .unwrap_or_default()
        .into_iter()
        .filter_map(|i| match i.ip() {
            std::net::IpAddr::V4(a) if a.is_private() => Some(a.to_string()),
            _ => None,
        })
        .collect()
}
pub fn existing_pin(db: &rusqlite::Connection) -> Result<Option<String>> {
    let saved = get(db, "identity")?;
    if saved.is_empty() {
        return Ok(None);
    }
    let v: V = serde_json::from_str(&saved)?;
    let cert = rustls_pemfile::certs(&mut v["cert"].as_str().unwrap_or("").as_bytes())
        .next()
        .ok_or_else(|| anyhow::anyhow!("Missing certificate"))??;
    Ok(Some(hex::encode(Sha256::digest(cert.as_ref()))))
}
pub struct Host {
    pub code: V,
    bonjour: Option<std::process::Child>,
    task: tokio::task::JoinHandle<()>,
}
impl Drop for Host {
    fn drop(&mut self) {
        if let Some(mut child) = self.bonjour.take() {
            let _ = child.kill();
            let _ = child.wait();
        }
        self.task.abort()
    }
}
async fn serve(
    req: Request<Incoming>,
    root: Arc<PathBuf>,
    token: Arc<String>,
    app: Option<tauri::AppHandle>,
) -> Result<String> {
    let auth = req
        .headers()
        .get("authorization")
        .map(|v| v.as_bytes())
        .unwrap_or_default();
    ensure!(
        req.method() == "POST"
            && req.uri().path() == "/v1/sync"
            && bool::from(auth.ct_eq(format!("Bearer {token}").as_bytes())),
        "Forbidden"
    );
    let bytes = Limited::new(req.into_body(), 16 * 1024 * 1024)
        .collect()
        .await
        .map_err(|_| anyhow::anyhow!("Request failed"))?
        .to_bytes();
    tokio::task::spawn_blocking(move || {
        let mut db = open(&root)?;
        let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
        ensure!(
            get(&tx, "token")? == *token && get(&tx, "cloud")?.is_empty(),
            "Revoked"
        );
        let data: V = serde_json::from_slice(&bytes)?;
        let rows = data["changes"]
            .as_array()
            .ok_or_else(|| anyhow::anyhow!("Missing changes"))?;
        let out = exchange(&tx, rows)?;
        tx.commit()?;
        if !rows.is_empty() {
            let _ = crate::markdown::refresh(&root, None, false);
        }
        if let Some(a) = app {
            let _ = a.emit(
                "command",
                if rows.is_empty() {
                    "synced"
                } else {
                    "received"
                },
            );
        }
        Ok(out.to_string())
    })
    .await?
}
pub async fn start(root: PathBuf, address: &str, app: Option<tauri::AppHandle>) -> Result<Host> {
    ensure!(
        addresses().contains(&address.to_owned()) || (cfg!(test) && address == "127.0.0.1"),
        "Choose a private address"
    );
    let listener =
        tokio::net::TcpListener::bind((address, if cfg!(test) { 0 } else { 47321 })).await?;
    let db = open(&root)?;
    if get(&db, "identity")?.is_empty() {
        let cert = rcgen::generate_simple_self_signed(vec![address.into()])?;
        set(
            &db,
            "identity",
            &json!({"cert":cert.cert.pem(),"key":cert.key_pair.serialize_pem()}).to_string(),
        )?;
    }
    let id: V = serde_json::from_str(&get(&db, "identity")?)?;
    let certs = rustls_pemfile::certs(&mut id["cert"].as_str().unwrap_or("").as_bytes())
        .collect::<std::io::Result<Vec<_>>>()?;
    let key = rustls_pemfile::private_key(&mut id["key"].as_str().unwrap_or("").as_bytes())?
        .ok_or_else(|| anyhow::anyhow!("Missing key"))?;
    #[allow(deprecated)]
    let tls = rustls::ServerConfig::builder_with_provider(Arc::new(
        rustls::crypto::ring::default_provider(),
    ))
    .with_safe_default_protocol_versions()?
    .with_no_client_auth()
    .with_single_cert(certs, key)?;
    let acceptor = tokio_rustls::TlsAcceptor::from(Arc::new(tls));
    let mut token = get(&db, "token")?;
    if token.is_empty() {
        token = secret();
        set(&db, "token", &token)?
    }
    set(&db, "address", address)?;
    let code = json!({"address":address,"port":listener.local_addr()?.port(),"pin":existing_pin(&db)?,"token":token});
    let root = Arc::new(root);
    let token = Arc::new(token);
    let app_for_discovery = app.is_some();
    let task = tokio::spawn(async move {
        let slots = Arc::new(tokio::sync::Semaphore::new(12));
        while let Ok((stream, _)) = listener.accept().await {
            let Ok(permit) = slots.clone().try_acquire_owned() else {
                continue;
            };
            let (acceptor, root, token, app) =
                (acceptor.clone(), root.clone(), token.clone(), app.clone());
            tokio::spawn(async move {
                let _permit = permit;
                let _ = tokio::time::timeout(Duration::from_secs(20), async move {
                    if let Ok(stream) = acceptor.accept(stream).await {
                        let service = hyper::service::service_fn(move |req| {
                            let job = serve(req, root.clone(), token.clone(), app.clone());
                            async move {
                                let (status, text) = match job.await {
                                    Ok(s) => (200, s),
                                    Err(_) => (403, String::new()),
                                };
                                Response::builder()
                                    .status(status)
                                    .header("Cache-Control", "no-store")
                                    .header("Content-Type", "application/json")
                                    .body(Full::new(Bytes::from(text)))
                            }
                        });
                        let _ = hyper::server::conn::http1::Builder::new()
                            .keep_alive(false)
                            .serve_connection(hyper_util::rt::TokioIo::new(stream), service)
                            .await;
                    }
                })
                .await;
            });
        }
    });
    // Ask macOS Bonjour to announce only the service and a public certificate hint.
    // The bearer token and QR data never go into DNS.
    let bonjour = if app_for_discovery {
        use std::process::{Command, Stdio};
        let name = format!("Lilac Notes {}", &code["pin"].as_str().unwrap()[..12]);
        Command::new("/usr/bin/dns-sd")
            .args(["-R", &name, "_lilacnotes._tcp", "local.", "47321"])
            .stdin(Stdio::null())
            .stdout(Stdio::null())
            .stderr(Stdio::null())
            .spawn()
            .ok()
    } else {
        None
    };
    Ok(Host {
        code,
        task,
        bonjour,
    })
}
