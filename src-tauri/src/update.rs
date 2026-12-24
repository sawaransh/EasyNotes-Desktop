use anyhow::{anyhow, ensure, Result};
use ed25519_dalek::{pkcs8::DecodePublicKey, Signature, VerifyingKey};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::{
    fs,
    io::Read,
    path::Path,
    process::{Command, Stdio},
    time::Duration,
};
use tauri::Emitter;
const ASSET: &str = "LilacNotes-macOS-arm64.zip";
const VERSION: &str = env!("CARGO_PKG_VERSION");
fn version(s: &str) -> Result<[u32; 3]> {
    let parts = s
        .split('.')
        .map(|x| x.parse())
        .collect::<Result<Vec<u32>, _>>()?;
    parts.try_into().map_err(|_| anyhow!("Invalid version"))
}
fn verify(tag: &str, digest: &str, signature: &[u8]) -> Result<()> {
    let key = VerifyingKey::from_public_key_pem(include_str!("../../desktop/update.pub"))?;
    key.verify_strict(
        format!("{tag} {digest}").as_bytes(),
        &Signature::from_slice(signature)?,
    )?;
    Ok(())
}
fn stage(
    dir: &Path,
    url: &str,
    tag: &str,
    digest: &str,
    http: &reqwest::blocking::Client,
) -> Result<()> {
    let sig = http
        .get(format!("{url}.sig"))
        .send()?
        .error_for_status()?
        .bytes()?;
    verify(tag, digest, &sig)?;
    let mut bytes = Vec::new();
    http.get(url)
        .send()?
        .error_for_status()?
        .take(400 * 1024 * 1024)
        .read_to_end(&mut bytes)?;
    ensure!(
        format!("sha256:{}", hex::encode(Sha256::digest(&bytes))) == digest,
        "Digest mismatch"
    );
    let zip = dir.join("update.zip");
    fs::write(&zip, bytes)?;
    ensure!(
        Command::new("/usr/bin/ditto")
            .args(["-x", "-k"])
            .arg(&zip)
            .arg(dir)
            .status()?
            .success(),
        "Unpack failed"
    );
    let app = dir.join("Lilac Notes.app");
    ensure!(
        Command::new("/usr/bin/codesign")
            .args(["--verify", "--strict", "--deep"])
            .arg(&app)
            .status()?
            .success(),
        "Signature invalid"
    );
    for (field, expected) in [
        ("CFBundleIdentifier", "com.sawaransh.lilacnotes"),
        ("CFBundleShortVersionString", &tag[1..]),
    ] {
        let r = Command::new("/usr/bin/plutil")
            .args(["-extract", field, "raw"])
            .arg(app.join("Contents/Info.plist"))
            .output()?;
        ensure!(
            r.status.success() && std::str::from_utf8(&r.stdout)?.trim() == expected,
            "Wrong app"
        );
    }
    Ok(())
}
pub enum Check {
    Current,
    Later,
    Install(tempfile::TempDir),
}
pub fn check(app: &tauri::AppHandle, automatic: bool) -> Result<Check> {
    let http = reqwest::blocking::Client::builder()
        .https_only(true)
        .user_agent("LilacNotes-macOS")
        .timeout(Duration::from_secs(180))
        .build()?;
    let resp = http
        .get("https://api.github.com/repos/sawaransh/LilacNotes/releases/latest")
        .send()?;
    if matches!(resp.status().as_u16(), 403 | 429) {
        return Err(anyhow!(
            "GitHub API rate limit reached on this network. Try again shortly or download from GitHub."
        ));
    }
    let r: Value = resp.error_for_status()?.json()?;
    let tag = r["tag_name"].as_str().unwrap_or("");
    ensure!(
        r["draft"] == false && r["prerelease"] == false && tag.starts_with('v'),
        "Invalid release"
    );
    if version(&tag[1..])? <= version(VERSION)? {
        return Ok(Check::Current);
    }
    let url = format!("https://github.com/sawaransh/LilacNotes/releases/download/{tag}/{ASSET}");
    let digest = r["assets"]
        .as_array()
        .and_then(|assets| assets.iter().find(|a| a["browser_download_url"] == url))
        .and_then(|a| a["digest"].as_str())
        .ok_or_else(|| anyhow!("Missing asset"))?;
    if !automatic && !crate::ask(&format!("Lilac Notes {tag} is available."), "Download") {
        return Ok(Check::Later);
    }
    let bundle = bundle()?;
    let temp = tempfile::Builder::new()
        .prefix(".lilac-update-")
        .tempdir_in(bundle.parent().unwrap())?;
    app.emit("command", "downloading")?;
    stage(temp.path(), &url, tag, digest, &http)?;
    if crate::ask(
        "Update verified. Restart Lilac Notes to install?",
        "Install and restart",
    ) {
        Ok(Check::Install(temp))
    } else {
        Ok(Check::Later)
    }
}
fn bundle() -> Result<std::path::PathBuf> {
    let exe = std::env::current_exe()?;
    let dir = exe
        .ancestors()
        .nth(3)
        .ok_or_else(|| anyhow!("Missing app"))?;
    ensure!(dir.extension().is_some_and(|s| s == "app"), "Unpackaged");
    if dir.to_string_lossy().contains("/AppTranslocation/") {
        return Err(anyhow!(
            "Move Lilac Notes to your Applications folder before updating."
        ));
    }
    Ok(dir.to_owned())
}
pub fn install(temp: tempfile::TempDir) -> Result<()> {
    Command::new("/bin/bash")
        .args(["-c", include_str!("swap.sh"), "lilac"])
        .arg(std::process::id().to_string())
        .arg(bundle()?)
        .arg(temp.path())
        .current_dir("/")
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null())
        .spawn()?;
    let _ = temp.keep();
    Ok(())
}

#[test]
fn previous_signer_compatibility() {
    let zip = std::env::var("LILAC_ZIP");
    if let Ok(file) = zip {
        let bytes = fs::read(&file).unwrap();
        let sig = fs::read(format!("{file}.sig")).unwrap();
        let tag = format!("v{VERSION}");
        let digest = format!("sha256:{}", hex::encode(Sha256::digest(bytes)));
        verify(&tag, &digest, &sig).unwrap();
        assert!(verify("v0.0.0", &digest, &sig).is_err());
    }
    assert!(version("1.3.0").unwrap() > version("1.2.9").unwrap());
    assert!(version("1.3.0-beta").is_err())
}
