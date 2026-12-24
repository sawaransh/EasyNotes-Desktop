use super::*;
use serde_json::json;
use tempfile::tempdir;
fn sample() -> V {
    json!({"id":uuid::Uuid::new_v4().to_string(),"title":"Private test","body":"[ ] Call\n[X] Read","created":1234,"deleted":false,"pinned":false,"rank":7,"rev":0})
}
#[test]
fn revisions_and_reorder() {
    let dir = tempdir().unwrap();
    let db = open(dir.path()).unwrap();
    let n = db::save(&db, sample(), false).unwrap();
    let mut changed = n.clone();
    changed["title"] = json!("New title");
    db::save(&db, changed, false).unwrap();
    assert!(db::reorder(&db, &json!([n])).is_err());
    let mut delete = n.clone();
    delete["deleted"] = json!(true);
    assert_eq!(db::save(&db, delete, true).unwrap()["deleted"], false);
    let mut conflict_in = n.clone();
    conflict_in["modified"] = json!(9_999_999_999_999u64);
    let conflict = db::save(&db, conflict_in, false).unwrap();
    assert_eq!(conflict["title"], "Private test");
    assert_eq!(conflict["reviews"], json!([]));
    assert_eq!(db::all(&db).unwrap().len(), 1);
}
#[test]
fn preferences_from_copy() {
    use rusty_leveldb::DB;
    let dir = tempdir().unwrap();
    let root = dir.path();
    fs::create_dir_all(root.join("Local Storage")).unwrap();
    let mut legacy = DB::open(root.join("Local Storage/leveldb"), Default::default()).unwrap();
    legacy
        .put(b"_file://\0\x01appearance", b"\x01{\"grid\":false}")
        .unwrap();
    legacy.flush().unwrap();
    let db = open(root).unwrap();
    db::migrate(&db, root).unwrap();
    assert_eq!(get(&db, "appearance").unwrap(), "{\"grid\":false}");
}
#[test]
fn local_wifi_android_protocol() {
    let dir = tempdir().unwrap();
    let root = dir.path();
    let host =
        tauri::async_runtime::block_on(wifi::start(root.to_owned(), "127.0.0.1", None)).unwrap();
    let db = open(root).unwrap();
    let identity: V = serde_json::from_str(&get(&db, "identity").unwrap()).unwrap();
    let cert =
        reqwest::Certificate::from_pem(identity["cert"].as_str().unwrap().as_bytes()).unwrap();
    let http = reqwest::blocking::Client::builder()
        .add_root_certificate(cert)
        .build()
        .unwrap();
    let url = format!("https://127.0.0.1:{}/v1/sync", host.code["port"]);
    assert_eq!(http.post(&url).send().unwrap().status(), 403);
    let mut row = sample();
    row["op"] = json!(cloud::secret());
    for _ in 0..2 {
        let response = http
            .post(&url)
            .bearer_auth(host.code["token"].as_str().unwrap())
            .json(&json!({"changes":[row]}))
            .send()
            .unwrap();
        assert_eq!(response.status(), 200);
        let data: V = response.json().unwrap();
        assert_eq!(data["notes"][0]["rev"], 1);
        assert_eq!(data["notes"].as_array().unwrap().len(), 1);
    }
}
#[test]
#[ignore = "Run with tests/compat.cjs against a disposable library"]
fn relay_compatibility() {
    let root = PathBuf::from(std::env::var("QA_PROFILE").unwrap());
    assert!(
        root.starts_with("/private/tmp")
            && root
                .file_name()
                .unwrap()
                .to_string_lossy()
                .starts_with("lilac-run.")
    );
    let db = open(&root).unwrap();
    db::migrate(&db, &root).unwrap();

    let start = std::time::Instant::now();
    assert!(cloud::sync(&root).unwrap());
    println!("Pull {:?} ", start.elapsed());
    let mut row = db::all(&db).unwrap().pop().unwrap();
    assert_eq!(row["title"], "Electron");
    row["title"] = json!("Tauri");
    row["rank"] = json!(88);
    db::save(&db, row, false).unwrap();
    let start = std::time::Instant::now();
    cloud::sync(&root).unwrap();
    println!("Push {:?}", start.elapsed());
    assert!(!cloud::sync(&root).unwrap());
}

#[test]
#[ignore = "Requires a disposable emulator with the debug and test APKs installed"]
fn android_round_trip() {
    use base64::{engine::general_purpose::STANDARD, Engine};
    let serial = std::env::var("QA_EMULATOR").unwrap();
    assert!(serial.starts_with("emulator-"));
    let dir = tempdir().unwrap();
    let db = open(dir.path()).unwrap();
    let mut n = sample();
    n["title"] = json!("Desktop");
    db::save(&db, n, false).unwrap();
    let live = std::env::var("LILAC_LIVE").as_deref() == Ok("1");
    let _host;
    let pairing: V = if live {
        let dir_private = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../.private");
        let owner = fs::read_to_string(dir_private.join("owner")).unwrap();
        let endpoint = fs::read_to_string(dir_private.join("endpoint")).unwrap();
        cloud::create(
            dir.path(),
            &json!({"owner":owner.trim(),"server":endpoint.trim()}),
        )
        .unwrap();
        serde_json::from_str(&get(&db, "cloud").unwrap()).unwrap()
    } else {
        _host =
            tauri::async_runtime::block_on(wifi::start(dir.path().to_owned(), "127.0.0.1", None))
                .unwrap();
        let mut code = _host.code.clone();
        code["address"] = json!("10.0.2.2");
        code
    };
    let out = std::process::Command::new("adb")
        .args([
            "-s",
            &serial,
            "shell",
            "am",
            "instrument",
            "-w",
            "-e",
            "class",
            "com.sawaransh.lilacnotes.sync.SyncTest",
            "-e",
            "merge",
            "yes",
            "-e",
            "digits",
            &cloud::comparison(&pairing).replace(" ", ""),
            "-e",
            "pairing",
            &STANDARD.encode(pairing.to_string()),
            "com.sawaransh.lilacnotes.debug.test/androidx.test.runner.AndroidJUnitRunner",
        ])
        .output();
    if live {
        let synced = cloud::sync(dir.path());
        cloud::disconnect(dir.path()).unwrap();
        assert!(synced.unwrap());
    }
    let out = out.unwrap();
    let result = String::from_utf8_lossy(&out.stdout);
    assert!(result.contains("OK (1 test)"), "{result}");
    let rows = db::all(&db).unwrap();
    assert!(rows.iter().any(|n| n["title"] == "Android"
        && n["pinned"] == true
        && n["rank"] == 2
        && n["body"] == "6:30 PM"
        && n["reviews"] == json!([])));
    assert!(rows
        .iter()
        .any(|n| n["title"] == "Desktop" && n["deleted"] == true));
}
