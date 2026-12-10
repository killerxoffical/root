$ErrorActionPreference = "Stop"

# Fix JAVA_HOME dynamically from installed javac
$javacPath = (Get-Command javac).Source
$env:JAVA_HOME = Split-Path (Split-Path $javacPath -Parent) -Parent

$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$bt = "$sdk\build-tools\35.0.0"
$platform = "$sdk\platforms\android-34\android.jar"

$aapt2 = "$bt\aapt2.exe"
$d8 = "$bt\d8.bat"
$zipalign = "$bt\zipalign.exe"
$apksigner = "$bt\apksigner.bat"

$proj = "C:\Users\Rubel\Downloads\ROOT\android-otg-app"
$build = "$proj\build"
$outDir = "C:\Users\Rubel\Downloads\ROOT\downloads"
$keystore = "$proj\vsroot.keystore"

Remove-Item -Recurse -Force $build -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path "$build\res", "$build\gen", "$build\classes", "$build\dex", $outDir | Out-Null

Write-Host "[1/6] Compiling resources with aapt2..."
& $aapt2 compile --dir "$proj\res" -o "$build\res\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] Linking resources and manifest..."
& $aapt2 link -I $platform `
  --manifest "$proj\AndroidManifest.xml" `
  -o "$build\unsigned.apk" `
  "$build\res\res.zip" `
  --java "$build\gen" `
  --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources..."
$javaFiles = @(Get-ChildItem "$proj\src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName })
$genFiles = @(Get-ChildItem "$build\gen" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName })
& javac --release 11 -encoding UTF-8 `
  -classpath $platform `
  -d "$build\classes" `
  @($javaFiles + $genFiles)
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Dexing with d8..."
$classFiles = @(Get-ChildItem "$build\classes" -Recurse -Filter "*.class" | ForEach-Object { $_.FullName })
& cmd /c "`"$d8`" --min-api 24 --lib `"$platform`" --output `"$build\dex`" $($classFiles -join ' ')"
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex & zipaligning..."
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$build\unsigned.apk", [System.IO.Compression.ZipArchiveMode]::Update)
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$build\dex\classes.dex", "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
$zip.Dispose()

& $zipalign -f -p 4 "$build\unsigned.apk" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

if (-not (Test-Path $keystore)) {
  Write-Host "[5b] Generating signing keystore..."
  & keytool -genkeypair -noprompt -keystore $keystore -storepass "vsroot123" -keypass "vsroot123" `
    -alias "vsroot" -keyalg RSA -keysize 2048 -validity 10000 `
    -dname "CN=VS ROOT SPACE, O=VS ROOT SPACE, L=Dhaka, C=BD"
  if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

Write-Host "[6/6] Signing APK..."
$finalApk = "$outDir\VS_ROOT_OTG.apk"
& cmd /c "`"$apksigner`" sign --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --ks `"$keystore`" --ks-pass pass:vsroot123 --ks-key-alias vsroot --key-pass pass:vsroot123 --out `"$finalApk`" `"$build\aligned.apk`""
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

& cmd /c "`"$apksigner`" verify --verbose `"$finalApk`""
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

Get-Item $finalApk | Select-Object Name, Length
