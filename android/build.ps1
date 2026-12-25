<#
.SYNOPSIS
    Builds and signs the Notka Android APK, with optional auto-install and ADB setup.
.PARAMETER Install
    If set, installs the APK onto the connected phone and launches the app.
#>
param(
    [switch]$Install
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
if (-not $root) { $root = (Get-Location).Path }
$tools = "$root\tools"
$app = "$root\app\src\main"
$build = "$root\build"

# Signing secrets are supplied by the release environment, outside the repository.
foreach ($name in @('NOTKA_KEYSTORE_PATH', 'NOTKA_KEYSTORE_PASSWORD', 'NOTKA_KEY_PASSWORD')) {
    if (-not [Environment]::GetEnvironmentVariable($name)) {
        throw "Missing required signing environment variable: $name"
    }
}
$keystorePath = (Resolve-Path -LiteralPath $env:NOTKA_KEYSTORE_PATH).Path
$repositoryPath = [System.IO.Path]::GetFullPath("$root\..") + [System.IO.Path]::DirectorySeparatorChar
if ($keystorePath.StartsWith($repositoryPath, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw 'The signing keystore must be stored outside the repository.'
}
$keyAlias = $env:NOTKA_KEY_ALIAS
if (-not $keyAlias) { $keyAlias = 'notka' }

$lineagePath = $null
$legacyKeystorePath = $null
$legacyKeyAlias = $null
if ($env:NOTKA_SIGNING_LINEAGE_PATH) {
    foreach ($name in @('NOTKA_LEGACY_KEYSTORE_PATH', 'NOTKA_LEGACY_KEYSTORE_PASSWORD', 'NOTKA_LEGACY_KEY_PASSWORD')) {
        if (-not [Environment]::GetEnvironmentVariable($name)) {
            throw "Missing required v3 rotation environment variable: $name"
        }
    }
    $lineagePath = (Resolve-Path -LiteralPath $env:NOTKA_SIGNING_LINEAGE_PATH).Path
    $legacyKeystorePath = (Resolve-Path -LiteralPath $env:NOTKA_LEGACY_KEYSTORE_PATH).Path
    foreach ($externalPath in @($lineagePath, $legacyKeystorePath)) {
        if ($externalPath.StartsWith($repositoryPath, [System.StringComparison]::OrdinalIgnoreCase)) {
            throw 'Signing rotation material must be stored outside the repository.'
        }
    }
    $legacyKeyAlias = $env:NOTKA_LEGACY_KEY_ALIAS
    if (-not $legacyKeyAlias) { $legacyKeyAlias = 'notka' }
}

# 1. Detect Java
if ($env:JAVA_HOME -and (Test-Path -LiteralPath "$env:JAVA_HOME\bin\java.exe")) {
    $java = "$env:JAVA_HOME\bin\java.exe"
} elseif (Get-Command java -ErrorAction SilentlyContinue) {
    $java = "java"
} elseif (Test-Path "C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot\bin\java.exe") {
    $java = "C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot\bin\java.exe"
} elseif (Test-Path "C:\Users\hackov\AppData\Roaming\ModrinthApp\meta\java_versions\zulu21.52.203-ca-jre21.0.12.1-win_x64\bin\java.exe") {
    $java = "C:\Users\hackov\AppData\Roaming\ModrinthApp\meta\java_versions\zulu21.52.203-ca-jre21.0.12.1-win_x64\bin\java.exe"
} else {
    throw "Java (JDK/JRE 11+) not found in PATH or standard locations."
}

# 2. Detect Android SDK / android.jar
$androidJar = $null
$sdkCandidates = @(
    "$env:ANDROID_HOME",
    "$env:ANDROID_SDK_ROOT",
    "$env:LOCALAPPDATA\Android\Sdk"
)
foreach ($sdk in $sdkCandidates) {
    if ($sdk -and (Test-Path $sdk)) {
        $foundJar = Get-ChildItem -Path "$sdk\platforms" -Filter "android.jar" -Recurse -ErrorAction SilentlyContinue | Select-Object -Last 1
        if ($foundJar) {
            $androidJar = $foundJar.FullName
            break
        }
    }
}
if (-not $androidJar -or -not (Test-Path $androidJar)) {
    $androidJar = "$env:LOCALAPPDATA\Android\Sdk\platforms\android-34\android.jar"
}
if (-not (Test-Path $androidJar)) {
    throw "android.jar not found. Please set ANDROID_HOME or install Android SDK platform 34."
}

# 3. Detect ADB
$adb = "adb"
if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    $adbCandidate = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
    if (Test-Path $adbCandidate) { $adb = $adbCandidate }
}

$aapt2 = "$tools\aapt2.exe"
$ecj = "$tools\ecj.jar"
$r8 = "$tools\r8.jar"
$buildTools = Get-ChildItem -LiteralPath "$sdk\build-tools" -Directory |
    Where-Object { (Test-Path -LiteralPath "$($_.FullName)\lib\apksigner.jar") -and (Test-Path -LiteralPath "$($_.FullName)\zipalign.exe") } |
    Sort-Object Name -Descending | Select-Object -First 1
if (-not $buildTools) { throw 'Android SDK build-tools with apksigner and zipalign are required.' }
$signer = "$($buildTools.FullName)\lib\apksigner.jar"
$zipalign = "$($buildTools.FullName)\zipalign.exe"

Write-Host "=== Building Notka Android APK ===" -ForegroundColor Cyan
Write-Host "Java: $java"
Write-Host "Android SDK: $androidJar"

# Prepare clean build directory
if (Test-Path $build) {
    $resolvedBuild = (Resolve-Path -LiteralPath $build).Path
    if ($resolvedBuild -ne [System.IO.Path]::GetFullPath("$root\build")) {
        throw 'Unexpected build cleanup path.'
    }
    Remove-Item -Recurse -Force $build | Out-Null
}
New-Item -ItemType Directory -Path "$build\gen", "$build\bin", "$build\dex", "$build\dist" -Force | Out-Null

# Step 1: Compile resources with AAPT2
Write-Host "[1/6] Compiling resources with aapt2..." -ForegroundColor Yellow
& $aapt2 compile --dir "$app\res" -o "$build\compiled_res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed with code $LASTEXITCODE" }

# Step 2: Link APK and generate R.java
Write-Host "[2/6] Linking APK and generating R.java..." -ForegroundColor Yellow
& $aapt2 link -I $androidJar `
    --manifest "$app\AndroidManifest.xml" `
    -o "$build\unaligned.apk" `
    --java "$build\gen" `
    --auto-add-overlay `
    "$build\compiled_res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed with code $LASTEXITCODE" }

# Step 3: Compile Java sources with ECJ
Write-Host "[3/6] Compiling Java sources with ECJ..." -ForegroundColor Yellow
$javaSources = @()
$javaSources += (Get-ChildItem -Recurse -Path "$app\java" -Filter "*.java" | ForEach-Object { $_.FullName })
$javaSources += (Get-ChildItem -Recurse -Path "$build\gen" -Filter "*.java" | ForEach-Object { $_.FullName })

$ecjArgs = @(
    "-jar", $ecj,
    "-8",
    "-encoding", "UTF-8",
    "-nowarn",
    "-cp", $androidJar,
    "-d", "$build\bin"
) + $javaSources

& $java @ecjArgs
if ($LASTEXITCODE -ne 0) { throw "ECJ compilation failed with code $LASTEXITCODE" }

# Step 4: Convert classes to DEX with D8
Write-Host "[4/6] Converting classes to DEX with D8..." -ForegroundColor Yellow
$classFiles = Get-ChildItem -Recurse -Path "$build\bin" -Filter "*.class" | ForEach-Object { $_.FullName }
$d8Args = @(
    "-cp", $r8,
    "com.android.tools.r8.D8",
    "--release",
    "--lib", $androidJar,
    "--min-api", "24",
    "--output", "$build\dex"
) + $classFiles

& $java @d8Args
if ($LASTEXITCODE -ne 0) { throw "D8 conversion failed with code $LASTEXITCODE" }

# Step 5: Add classes.dex and assets into unaligned.apk
Write-Host "[5/6] Packaging classes.dex and assets into APK..." -ForegroundColor Yellow
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$build\unaligned.apk", [System.IO.Compression.ZipArchiveMode]::Update)

# classes.dex
$dexFile = "$build\dex\classes.dex"
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dexFile, "classes.dex") | Out-Null

# assets
if (Test-Path "$app\assets") {
    $assetsDir = (Resolve-Path "$app\assets").Path
    $assetFiles = Get-ChildItem -Recurse -File -Path $assetsDir
    foreach ($file in $assetFiles) {
        $rel = $file.FullName.Substring($assetsDir.Length + 1).Replace("\", "/")
        $entryName = "assets/" + $rel
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $file.FullName, $entryName) | Out-Null
    }
}

$zip.Dispose()

# Step 6: Align, sign and verify using the external release keystore.
Write-Host "[6/6] Signing APK..." -ForegroundColor Yellow
& $zipalign -f -p 4 "$build\unaligned.apk" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed with code $LASTEXITCODE" }

$outputApk = "$build\dist\notka.apk"
if ($lineagePath) {
    $signerArgs = @(
        "-jar", $signer, "sign",
        "--min-sdk-version", "24",
        "--rotation-min-sdk-version", "28",
        "--lineage", $lineagePath,
        "--ks", $legacyKeystorePath,
        "--ks-key-alias", $legacyKeyAlias,
        "--ks-pass", "env:NOTKA_LEGACY_KEYSTORE_PASSWORD",
        "--key-pass", "env:NOTKA_LEGACY_KEY_PASSWORD",
        "--next-signer",
        "--ks", $keystorePath,
        "--ks-key-alias", $keyAlias,
        "--ks-pass", "env:NOTKA_KEYSTORE_PASSWORD",
        "--key-pass", "env:NOTKA_KEY_PASSWORD",
        "--out", $outputApk,
        "$build\aligned.apk"
    )
} else {
    $signerArgs = @(
        "-jar", $signer, "sign",
        "--ks", $keystorePath,
        "--ks-key-alias", $keyAlias,
        "--ks-pass", "env:NOTKA_KEYSTORE_PASSWORD",
        "--key-pass", "env:NOTKA_KEY_PASSWORD",
        "--out", $outputApk,
        "$build\aligned.apk"
    )
}
& $java @signerArgs
if ($LASTEXITCODE -ne 0) { throw "APK signing failed with code $LASTEXITCODE" }
& $java -jar $signer verify $outputApk
if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed with code $LASTEXITCODE" }

$apkSizeMB = [math]::Round((Get-Item $outputApk).Length / 1MB, 2)
Write-Host "BUILD SUCCESSFUL! APK generated: $outputApk ($apkSizeMB MB)" -ForegroundColor Green

# Optional: Install to connected phone
if ($Install) {
    Write-Host "`n=== Deploying to connected Android device ===" -ForegroundColor Cyan
    
    $devices = & $adb devices
    Write-Host "Connected devices:`n$devices"
    
    Write-Host "Installing $outputApk..."
    & $adb install -r -d $outputApk
    if ($LASTEXITCODE -ne 0) { throw "adb install failed with code $LASTEXITCODE" }

    Write-Host "Launching Notka..."
    & $adb shell am start -n "space.notka.app/.MainActivity"
    Write-Host "Notka is now running on your phone!" -ForegroundColor Green
}
