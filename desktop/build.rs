fn main() {
    slint_build::compile("src/ui.slint").expect("failed to compile Slint UI");

    let target_os = std::env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();

    // Linux links Opus statically from the vendored Xiph build. This keeps
    // Linux builds independent of PulseAudio/libopus development packages and
    // gives the AppImage a single self-contained encoder.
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

    // Cargo compiles build scripts for the *host*. Check the target OS rather
    // than cfg!(windows), otherwise a Linux cross-build from Windows would
    // try to invoke the Windows resource compiler. The cfg gate also keeps
    // `winres` out of Linux-host builds, where that dependency is absent.
    #[cfg(windows)]
    if target_os == "windows" {
        let mut res = winres::WindowsResource::new();
        res.set_icon("icon.ico");
        res.set("ProductName", "AudioH");
        res.set("FileDescription", "AudioH — PC audio to phone");
        res.set("CompanyName", "AudioH");
        res.compile().expect("failed to compile Windows resources");
    }
}
