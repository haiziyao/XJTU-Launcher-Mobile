#!/bin/bash
set -eu
cd "$(dirname "$0")"
: "${ANDROID_HOME:=$HOME/Library/Android/sdk}"
export ANDROID_HOME
ndk="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk-bundle}"
case "$(uname)" in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) echo "Set up a macOS or Linux Android build host"; exit 1 ;;
esac
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"
export CC_aarch64_linux_android="$bin/aarch64-linux-android26-clang"
export AR_aarch64_linux_android="$bin/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"
test -x "$CC_aarch64_linux_android" || { echo "Set ANDROID_NDK_HOME to your Android NDK"; exit 1; }
cd ../rust
cargo rustc --locked --release --target aarch64-linux-android --lib -- -C link-arg=-Wl,-z,max-page-size=16384
out=../android/app/build/native/arm64-v8a
mkdir -p "$out"
"$bin/llvm-strip" --strip-unneeded "${CARGO_TARGET_DIR:-target}/aarch64-linux-android/release/libxjtu_launcher_mobile.so" -o "$out/libxjtu_launcher_mobile.so"
