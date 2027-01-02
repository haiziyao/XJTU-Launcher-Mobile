$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$androidHome = if ($env:ANDROID_HOME) { $env:ANDROID_HOME }
    elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
    else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$env:ANDROID_HOME = $androidHome

$ndk = if ($env:ANDROID_NDK_HOME -and (Test-Path $env:ANDROID_NDK_HOME)) {
    $env:ANDROID_NDK_HOME
} elseif (Test-Path (Join-Path $androidHome "ndk\27.3.13750724")) {
    Join-Path $androidHome "ndk\27.3.13750724"
} elseif (Test-Path (Join-Path $androidHome "ndk\27.2.12479018")) {
    Join-Path $androidHome "ndk\27.2.12479018"
} elseif (Test-Path (Join-Path $androidHome "ndk")) {
    Get-ChildItem (Join-Path $androidHome "ndk") -Directory | Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
} else {
    Join-Path $androidHome "ndk-bundle"
}

if (-not $ndk -or -not (Test-Path $ndk)) {
    Write-Error "Set ANDROID_NDK_HOME to your Android NDK"
    exit 1
}

$bin = Join-Path $ndk "toolchains\llvm\prebuilt\windows-x86_64\bin"
$clang = Join-Path $bin "aarch64-linux-android26-clang.cmd"
$ar = Join-Path $bin "llvm-ar.exe"
$strip = Join-Path $bin "llvm-strip.exe"

if (-not (Test-Path $clang)) {
    Write-Error "Android NDK clang wrapper not found at: $clang"
    exit 1
}

$env:CC_aarch64_linux_android = $clang
$env:AR_aarch64_linux_android = $ar
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = $clang

Push-Location (Join-Path $PSScriptRoot "..\rust")
try {
    cargo rustc --locked --release --target aarch64-linux-android --lib -- -C link-arg=-Wl,-z,max-page-size=16384
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    $outDir = Join-Path $PSScriptRoot "app\build\native\arm64-v8a"
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null

    $targetBase = if ($env:CARGO_TARGET_DIR) { $env:CARGO_TARGET_DIR } else { "target" }
    $builtSo = Join-Path $targetBase "aarch64-linux-android\release\libxjtu_launcher_mobile.so"
    $destSo = Join-Path $outDir "libxjtu_launcher_mobile.so"

    & $strip --strip-unneeded $builtSo -o $destSo
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}
