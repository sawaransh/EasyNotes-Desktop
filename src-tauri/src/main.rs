mod cloud;
mod db;
mod export;
mod files;
mod gdrive;
mod markdown;
mod merge;
mod update;
mod wifi;
use anyhow::{bail, ensure, Result};
use db::{get, open, set};
use serde_json::{json, Value as V};
use std::{
    fs,
    path::PathBuf,
    sync::{
        atomic::{AtomicBool, Ordering},
        Mutex,
    },
};
use tauri::{AppHandle, Emitter, Manager, WebviewWindow};
struct State {
    root: PathBuf,
    db: Mutex<rusqlite::Connection>,
    host: Mutex<Option<wifi::Host>>,
    sync: Mutex<()>,
    error: Mutex<String>,
    update: Mutex<Option<tempfile::TempDir>>,
    exiting: AtomicBool,
    protected: AtomicBool,
}
fn refresh_markdown_bg(root: PathBuf, only: Option<String>) {
    std::thread::spawn(move || {
        let _ = markdown::refresh(&root, only.as_deref(), false);
    });
}
fn ask(message: &str, label: &str) -> bool {
    use rfd::*;
    matches!(MessageDialog::new().set_title("Lilac Notes").set_description(message).set_buttons(MessageButtons::OkCancelCustom(label.into(),"Cancel".into())).show(),MessageDialogResult::Custom(value) if value==label)
}
fn sync_status(app: &AppHandle, action: &str, arg: &V) -> Result<V> {
    let s = app.state::<State>();
    let root = &s.root;
    let db = open(root)?;
    let mut canceled = false;
    if !matches!(action, "show" | "status" | "reveal") {
        let _guard = s.sync.lock().unwrap();
        match action {
            "enable" => {
                ensure!(get(&db, "cloud")?.is_empty(), "Already connected");
                let addr = arg.as_str().unwrap_or("");
                let mut host = s.host.lock().unwrap();
                if host.as_ref().is_none_or(|h| h.code["address"] != addr) {
                    *host = None;
                    *host = Some(tauri::async_runtime::block_on(wifi::start(
                        root.clone(),
                        addr,
                        Some(app.clone()),
                    ))?);
                }
            }
            "cloud-stop" => cloud::disconnect(root)?,
            "self-create" => cloud::create(root, arg)?,
            "cloud-join" => canceled = !cloud::join(root, arg.as_str().unwrap_or(""))?,
            "gdrive-connect" => gdrive::connect(root, arg)?,
            "gdrive-stop" => gdrive::disconnect(root)?,
            "gdrive-now" | "cloud-now" | "disable" => {}
            _ => bail!("Unsupported sync action"),
        }
        let has_gdrive = !get(&db, "gdrive")?.is_empty();
        if action == "disable"
            || (!get(&db, "cloud")?.is_empty() || has_gdrive) && !get(&db, "address")?.is_empty()
        {
            *s.host.lock().unwrap() = None;
            for key in ["token", "address", "last"] {
                set(&db, key, "")?
            }
        }
        if !canceled && has_gdrive {
            let outcome = gdrive::sync(root);
            if matches!(outcome, Ok(true)) {
                refresh_markdown_bg(root.clone(), None);
            }
            *s.error.lock().unwrap() = match &outcome {
                Ok(_) => String::new(),
                Err(_) => {
                    "Could not sync with Google Drive. Changes are saved locally. Retrying automatically.".into()
                }
            };
            let _ = app.emit(
                "command",
                if outcome.unwrap_or(false) {
                    "received"
                } else {
                    "synced"
                },
            );
        } else if !canceled && !get(&db, "cloud")?.is_empty() {
            let outcome = cloud::sync(root);
            if matches!(outcome, Ok(true)) {
                refresh_markdown_bg(root.clone(), None);
            }
            *s.error.lock().unwrap() = match &outcome {
                Ok(_) => String::new(),
                Err(e) if e.to_string().contains("12 MiB") => e.to_string(),
                Err(_) => {
                    "Could not sync. Changes are saved locally. Retrying automatically.".into()
                }
            };
            let _ = app.emit(
                "command",
                if outcome.unwrap_or(false) {
                    "received"
                } else {
                    "synced"
                },
            );
        }
    }
    let raw = get(&db, "cloud")?;
    let cloud = !raw.is_empty();
    let gdrive_raw = get(&db, "gdrive")?;
    let gdrive_on = !gdrive_raw.is_empty();
    let gdrive_email = if gdrive_on {
        serde_json::from_str::<V>(&gdrive_raw)
            .ok()
            .and_then(|v| v["email"].as_str().map(String::from))
            .unwrap_or_default()
    } else {
        String::new()
    };
    let pairing = if cloud {
        serde_json::from_str::<V>(&raw)?
    } else {
        s.host
            .lock()
            .unwrap()
            .as_ref()
            .map(|h| h.code.clone())
            .unwrap_or(V::Null)
    };
    let code = if matches!(action, "reveal" | "enable" | "self-create") && !pairing.is_null() {
        pairing.to_string()
    } else {
        String::new()
    };
    let server = pairing["cloud"]
        .as_str()
        .unwrap_or("")
        .trim_start_matches("https://")
        .trim_end_matches("/api");
    let qr = if code.is_empty() {
        None
    } else {
        Some(files::qr(&code)?)
    };
    Ok(
        json!({"verification":cloud::comparison(&pairing),"cloud":cloud,"gdrive":gdrive_on,"gdriveEmail":gdrive_email,"gdriveHasDefault":gdrive::has_default_client(),"server":server,"owner":get(&db,"cloudOwner")?=="yes","error":if cloud || gdrive_on {s.error.lock().unwrap().clone()}else{String::new()},"addresses":wifi::addresses(),"address":pairing["address"],"configured":!get(&db,"address")?.is_empty(),"last":get(&db,if gdrive_on {"gdriveLast"} else if cloud {"cloudLast"} else {"last"})?.parse::<u64>().ok(),"code":code,"qr":qr,"canceled":canceled}),
    )
}
fn main_window(app: &AppHandle) -> WebviewWindow {
    app.get_webview_window("main").unwrap()
}
fn reveal(app: &AppHandle) {
    let w = main_window(app);
    let _ = w.unminimize();
    let _ = w.show();
    let _ = w.set_focus();
}
fn dispatch(w: WebviewWindow, op: &str, arg: V) -> Result<V> {
    let app = w.app_handle();
    let s = app.state::<State>();
    let root = &s.root;
    if w.label() == "widget" {
        match op {
            "summary" => {
                let db = open(root)?;
                use rusqlite::OptionalExtension;
                let note: Option<String> = db.query_row(
                    "SELECT data FROM notes WHERE json_extract(data, '$.deleted') = 0
                     ORDER BY json_extract(data, '$.pinned') DESC,
                       coalesce(json_extract(data, '$.modified'), json_extract(data, '$.created')) DESC
                     LIMIT 1", [], |row| row.get(0)
                ).optional()?;
                return Ok(serde_json::from_str(note.as_deref().unwrap_or("null"))?);
            }
            "jump" => {
                reveal(app);
                app.emit_to(
                    "main",
                    "command",
                    format!("jump:{}", arg.as_str().unwrap_or("")),
                )?;
                return Ok(V::Null);
            }
            _ => bail!("Unknown action"),
        }
    }
    ensure!(w.label() == "main", "Invalid window");
    match op {
        #[cfg(feature = "qa")]
        "testWidget" => {
            let widget = app
                .get_webview_window("widget")
                .ok_or_else(|| anyhow::anyhow!("Widget missing"))?;
            widget.eval(match arg.as_str() {
                Some("checklist") => "document.getElementById('quickList').click()",
                _ => "if(document.getElementById('quickName').textContent==='Pinned widget test' && document.getElementById('quickLabel').textContent==='Pinned') document.getElementById('quickOpen').click()"
            })?;
        }
        "ready" => {
            w.show()?;
            w.set_focus()?;
        }
        "boot" => {
            let db = s.db.lock().unwrap();
            let _ = db::migrate(&db, root);
            refresh_markdown_bg(root.clone(), None);
            return Ok(
                json!({"notes":db::visible(root,db::now())?,"appearance":get(&db,"appearance")?,"lastUpdateCheck":get(&db,"lastUpdateCheck")?,"version":env!("CARGO_PKG_VERSION")}),
            );
        }
        "preference" => {
            let k = arg[0].as_str().unwrap_or("");
            ensure!(matches!(k, "appearance" | "lastUpdateCheck"), "Invalid key");
            let db = s.db.lock().unwrap();
            set(&db, k, arg[1].as_str().unwrap_or(""))?
        }
        "list" => return Ok(json!(db::visible(root, db::now())?)),
        "save" | "reorder" => {
            let mut db = s.db.lock().unwrap();
            let tx = db.transaction_with_behavior(rusqlite::TransactionBehavior::Immediate)?;
            let out = if op == "save" {
                db::save(&tx, arg, false)?
            } else {
                db::reorder(&tx, &arg)?;
                json!(true)
            };
            tx.commit()?;
            if op == "save" {
                refresh_markdown_bg(root.clone(), out["id"].as_str().map(String::from));
            }
            let _ = app.emit_to("widget", "refresh", ());
            return Ok(out);
        }
        "sync" => return sync_status(app, arg[0].as_str().unwrap_or(""), &arg[1]),
        "import" => {
            let result = files::import(root)?;
            let _ = markdown::refresh(root, None, false);
            let _ = app.emit_to("widget", "refresh", ());
            return Ok(result);
        }
        "markdownFolder" => {
            markdown::refresh(root, None, false)?;
            std::process::Command::new("/usr/bin/open")
                .arg(root.join("Markdown"))
                .spawn()?;
        }
        "readMarkdown" => {
            let changed = markdown::refresh(root, None, true)?;
            let _ = app.emit_to("widget", "refresh", ());
            return Ok(json!(changed));
        }
        "exportAll" => return files::export(root, None),
        "exportFile" => {
            if let Some(id) = arg.as_str() {
                return files::export_one(root, id, "md");
            }
            return files::export_one(
                root,
                arg["id"].as_str().unwrap_or(""),
                arg["format"].as_str().unwrap_or("md"),
            );
        }
        "exportSelected" => {
            let ids: Vec<String> = arg["ids"]
                .as_array()
                .map(|list| {
                    list.iter()
                        .filter_map(|v| v.as_str().map(String::from))
                        .collect()
                })
                .unwrap_or_default();
            return files::export_many(root, &ids, arg["format"].as_str().unwrap_or("md"));
        }
        "exportNotes" => {
            let format = arg["format"].as_str().unwrap_or("zip");
            let ids: Option<Vec<String>> = arg["ids"].as_array().map(|a| {
                a.iter()
                    .filter_map(|v| v.as_str().map(String::from))
                    .collect()
            });
            return files::export_notes(root, format, ids.as_deref());
        }
        "photo" | "pickPhoto" | "pastePhoto" => return files::photo(root, op, &arg),
        "copy" => {
            use std::{
                io::Write,
                process::{Command, Stdio},
            };
            let mut child = Command::new("/usr/bin/pbcopy")
                .stdin(Stdio::piped())
                .spawn()?;
            child
                .stdin
                .take()
                .unwrap()
                .write_all(arg.as_str().unwrap_or_default().as_bytes())?;
            ensure!(child.wait()?.success(), "Clipboard failed");
        }
        "link" => {
            let url = reqwest::Url::parse(arg.as_str().unwrap_or(""))?;
            ensure!(matches!(url.scheme(), "http" | "https"), "Invalid URL");
            std::process::Command::new("/usr/bin/open")
                .arg(url.as_str())
                .spawn()?;
        }
        "protect" => {
            let enabled = arg == true;
            s.protected.store(enabled, Ordering::Relaxed);
            for win in app.webview_windows().values() {
                win.set_content_protected(enabled)?
            }
        }
        "widget" => {
            if let Some(win) = app.get_webview_window("widget") {
                win.show()?;
                win.set_focus()?;
            } else {
                tauri::WebviewWindowBuilder::new(
                    app,
                    "widget",
                    tauri::WebviewUrl::App("widget.html".into()),
                )
                .title("Lilac Notes • Quick note")
                .inner_size(315., 225.)
                .min_inner_size(245., 160.)
                .always_on_top(true)
                .content_protected(s.protected.load(Ordering::Relaxed))
                .build()?;
            }
        }
        "updates" => {
            let Ok(mut guard) = s.update.try_lock() else {
                return Ok(json!("An update check is already running."));
            };
            match update::check(app, arg == true) {
                Ok(update::Check::Install(tmp)) => {
                    *guard = Some(tmp);
                    app.emit_to("main", "command", "install")?;
                }
                Ok(update::Check::Later) => return Ok(V::Null),
                Ok(update::Check::Current) => {
                    return Ok(json!(format!(
                        "Lilac Notes {} is up to date.",
                        env!("CARGO_PKG_VERSION")
                    )))
                }
                Err(e) => {
                    let msg = e.to_string();
                    if msg.contains("rate limit") || msg.contains("Move Lilac Notes") {
                        return Ok(json!(msg));
                    }
                    return Ok(json!(
                        "Could not verify updates. Check your network and Applications folder."
                    ));
                }
            }
        }
        "quit" | "install" => {
            if op == "install" {
                if let Some(dir) = s.update.lock().unwrap().take() {
                    update::install(dir)?
                } else {
                    bail!("Missing update")
                }
            }
            s.exiting.store(true, Ordering::SeqCst);
            s.host.lock().unwrap().take();
            app.exit(0);
        }
        #[cfg(feature = "qa")]
        "report" => {
            println!("QA {}", arg);
        }
        _ => bail!("Unknown command"),
    }
    Ok(V::Null)
}
#[tauri::command]
async fn run(window: WebviewWindow, op: String, arg: V) -> Result<V, String> {
    tauri::async_runtime::spawn_blocking(move || dispatch(window, &op, arg))
        .await
        .map_err(|e| e.to_string())?
        .map_err(|e| e.to_string())
}
fn menu(app: &AppHandle) -> tauri::Result<tauri::menu::Menu<tauri::Wry>> {
    use tauri::menu::{MenuBuilder, MenuItem, SubmenuBuilder};
    let item =
        |id: &str, label: &str, key: &str| MenuItem::with_id(app, id, label, true, Some(key));
    let app_menu = SubmenuBuilder::new(app, "Lilac Notes")
        .about(None)
        .separator()
        .item(&item("settings", "Settings…", "Cmd+,")?)
        .separator()
        .hide()
        .hide_others()
        .show_all()
        .separator()
        .quit()
        .build()?;
    let file = SubmenuBuilder::new(app, "File")
        .item(&item("newNote", "New Note", "Cmd+N")?)
        .item(&item("widget", "Quick Note Widget", "Cmd+Shift+K")?)
        .item(&item("importNotes", "Import…", "Cmd+O")?)
        .item(&item("exportAll", "Export Notes…", "Cmd+Shift+E")?)
        .item(&item("exportNote", "Export Note…", "Cmd+Shift+S")?)
        .separator()
        .close_window()
        .build()?;
    let edit = SubmenuBuilder::new(app, "Edit")
        .undo()
        .redo()
        .separator()
        .cut()
        .copy()
        .paste()
        .select_all()
        .build()?;
    let view = SubmenuBuilder::new(app, "View")
        .item(&item("refresh", "Refresh Notes", "Cmd+R")?)
        .item(&item("search", "Search", "Cmd+F")?)
        .item(&item("preview", "Toggle Preview", "Cmd+Shift+P")?)
        .item(&item("sync", "Device Sync", "Cmd+Shift+,")?)
        .separator()
        .item(&item("zoomIn", "Zoom In", "Cmd+=")?)
        .item(&item("zoomOut", "Zoom Out", "Cmd+-")?)
        .item(&item("resetZoom", "Actual Size", "Cmd+0")?)
        .fullscreen()
        .build()?;
    let window = SubmenuBuilder::new(app, "Window")
        .minimize()
        .maximize()
        .build()?;
    MenuBuilder::new(app)
        .items(&[&app_menu, &file, &edit, &view, &window])
        .build()
}
fn main() {
    unsafe {
        libc::umask(0o077);
    }

    #[cfg(not(feature = "qa"))]
    let root = PathBuf::from(std::env::var_os("HOME").unwrap())
        .join("Library/Application Support/Lilac Notes");
    #[cfg(feature = "qa")]
    let root =
        PathBuf::from(std::env::var_os("QA_PROFILE").expect("Isolated test profile required"));
    fs::create_dir_all(&root).unwrap();
    let db = open(&root).expect("Database failed");
    let state = State {
        root: root.clone(),
        db: Mutex::new(db),
        host: Mutex::new(None),
        sync: Mutex::new(()),
        error: Mutex::new(String::new()),
        update: Mutex::new(None),
        exiting: AtomicBool::new(false),
        protected: AtomicBool::new(false),
    };
    let builder = tauri::Builder::default();
    #[cfg(not(feature = "qa"))]
    let builder = builder.plugin(tauri_plugin_single_instance::init(|app, _, _| reveal(app)));
    builder
        .plugin(
            tauri::plugin::Builder::<tauri::Wry, ()>::new("navigation")
                .on_navigation(|_, url| {
                    url.scheme() == "tauri" && url.host_str() == Some("localhost")
                })
                .build(),
        )
        .manage(state)
        .menu(menu)
        .on_menu_event(|app, e| {
            let id = e.id().as_ref();
            if matches!(
                id,
                "settings"
                    | "widget"
                    | "search"
                    | "newNote"
                    | "importNotes"
                    | "exportAll"
                    | "exportNote"
                    | "sync"
                    | "refresh"
                    | "preview"
                    | "zoomIn"
                    | "zoomOut"
                    | "resetZoom"
            ) {
                reveal(app);
                let _ = app.emit_to("main", "command", id);
            }
        })
        .on_window_event(|win, event| {
            if win.label() == "main" {
                if let tauri::WindowEvent::CloseRequested { api, .. } = event {
                    api.prevent_close();
                    let _ = win.emit_to("main", "command", "quit");
                }
            }
        })
        .setup(move |app| {
            let db = open(&root)?;
            let addr = get(&db, "address")?;
            if get(&db, "cloud")?.is_empty() && !addr.is_empty() {
                let host = tauri::async_runtime::block_on(wifi::start(
                    root,
                    &addr,
                    Some(app.handle().clone()),
                ))
                .ok();
                *app.state::<State>().host.lock().unwrap() = host;
            }
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![run])
        .build(tauri::generate_context!())
        .expect("Launch failed")
        .run(|app, event| {
            if let tauri::RunEvent::ExitRequested { api, .. } = event {
                if !app.state::<State>().exiting.load(Ordering::SeqCst) {
                    api.prevent_exit();
                    let _ = app.emit_to("main", "command", "quit");
                }
            }
        });
}
#[cfg(test)]
mod tests;
