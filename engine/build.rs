//! Compiles libopus from the source tree that `tools/setup` unpacks into `engine/vendor/opus`.

fn main() {
    println!("cargo:rerun-if-changed=build.rs");
    println!("cargo:rerun-if-env-changed=SADAA_OPUS_SOURCE");
    #[cfg(feature = "codec")]
    build_opus();
}

#[cfg(feature = "codec")]
fn build_opus() {
    use std::{env, path::PathBuf};

    let source = env::var_os("SADAA_OPUS_SOURCE")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from(env::var_os("CARGO_MANIFEST_DIR").unwrap()).join("vendor/opus"));
    assert!(
        source.join("CMakeLists.txt").exists(),
        "The Opus source is missing in {}. Run tools/setup.ps1 (Windows) or tools/setup.sh first.",
        source.display()
    );
    println!("cargo:rerun-if-changed={}", source.join("CMakeLists.txt").display());

    let target_os = env::var("CARGO_CFG_TARGET_OS").unwrap();
    let mut config = cmake::Config::new(&source);
    config
        .profile("Release")
        .define("OPUS_BUILD_SHARED_LIBRARY", "OFF")
        .define("OPUS_BUILD_TESTING", "OFF")
        .define("OPUS_BUILD_PROGRAMS", "OFF")
        .define("OPUS_INSTALL_PKG_CONFIG_MODULE", "OFF")
        .define("OPUS_INSTALL_CMAKE_CONFIG_MODULE", "OFF")
        .define("CMAKE_INSTALL_LIBDIR", "lib")
        .define("CMAKE_POLICY_VERSION_MINIMUM", "3.16");

    if target_os == "android" {
        let ndk = env::var("ANDROID_NDK_HOME").expect("ANDROID_NDK_HOME must point to the Android NDK");
        let abi = match env::var("CARGO_CFG_TARGET_ARCH").unwrap().as_str() {
            "aarch64" => "arm64-v8a",
            "arm" => "armeabi-v7a",
            "x86_64" => "x86_64",
            other => panic!("Unsupported Android architecture: {other}"),
        };
        config
            .generator("Ninja")
            // The toolchain file of the NDK knows the right flags; those of the crate would override them.
            .define("CMAKE_C_FLAGS", "")
            .define("CMAKE_CXX_FLAGS", "")
            .define("CMAKE_ASM_FLAGS", "")
            .define("CMAKE_TOOLCHAIN_FILE", PathBuf::from(ndk).join("build/cmake/android.toolchain.cmake"))
            .define("ANDROID_ABI", abi)
            .define("ANDROID_PLATFORM", "android-26");
    }

    let out = config.build();
    println!("cargo:rustc-link-search=native={}", out.join("lib").display());
    println!("cargo:rustc-link-lib=static=opus");
    if matches!(target_os.as_str(), "android" | "linux") {
        println!("cargo:rustc-link-lib=m");
    }
}
