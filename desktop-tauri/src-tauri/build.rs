fn main() {
    // Re-embed the static frontend whenever any of its files change.
    println!("cargo:rerun-if-changed=../src");

    let target_os = std::env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();

    if target_os == "linux" {
        let manifest = std::env::var("CARGO_MANIFEST_DIR").expect("CARGO_MANIFEST_DIR");
        let lib_dir = std::path::Path::new(&manifest).join("third_party/opus/linux");
        println!(
            "cargo:rerun-if-changed={}",
            lib_dir.join("libopus.a").display()
        );
        println!("cargo:rustc-link-search=native={}", lib_dir.display());
        println!("cargo:rustc-link-lib=static=opus");
        println!("cargo:rustc-link-lib=m");
    }

    tauri_build::build();
}
