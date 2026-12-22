fn main() {
    println!("cargo:rerun-if-changed=../dist/web");
    let app =
        std::fs::read_to_string("../dist/web/app.js").expect("Run node scripts/web.cjs first");
    assert_eq!(
        app.contains("verify(notes.length===1000"),
        cfg!(feature = "qa"),
        "Rebuild the correct frontend before packaging"
    );
    tauri_build::build()
}
