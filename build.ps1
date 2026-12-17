$ErrorActionPreference = "Stop"

$kit = Split-Path -Parent $MyInvocation.MyCommand.Path
$sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
$bt = Join-Path $sdk "build-tools\35.0.1"
$androidJar = Join-Path $sdk "platforms\android-35\android.jar"
$apiJar = Join-Path $kit "libs\xposed-api-82.jar"
$build = Join-Path $kit "build"
$outApk = Join-Path $kit "TapShareOS2-2.16.apk"

if (-not (Test-Path -LiteralPath $androidJar)) { throw "android.jar not found: $androidJar" }
if (-not (Test-Path -LiteralPath $apiJar)) { throw "xposed api jar not found: $apiJar" }

if (Test-Path -LiteralPath $build) { Remove-Item -LiteralPath $build -Recurse -Force }
New-Item -ItemType Directory -Path $build | Out-Null
New-Item -ItemType Directory -Path (Join-Path $build "classes") | Out-Null
New-Item -ItemType Directory -Path (Join-Path $build "dex") | Out-Null

$resZip = Join-Path $build "resources.zip"
$baseApk = Join-Path $build "base.apk"
$manifest = Join-Path $kit "src\main\AndroidManifest.xml"
$rDir = Join-Path $build "generated"
New-Item -ItemType Directory -Path $rDir | Out-Null

"== aapt2 compile =="
& (Join-Path $bt "aapt2.exe") compile --dir (Join-Path $kit "src\main\res") -o $resZip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

"== aapt2 link =="
& (Join-Path $bt "aapt2.exe") link -o $baseApk --manifest $manifest -I $androidJar $resZip --auto-add-overlay --java $rDir
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

"== javac =="
$sources = @(Get-ChildItem -LiteralPath (Join-Path $kit "src\main\java") -Recurse -File -Filter *.java | ForEach-Object { $_.FullName })
$sources += Get-ChildItem -LiteralPath $rDir -Recurse -File -Filter *.java | ForEach-Object { $_.FullName }
$classpath = "$androidJar;$apiJar"
& javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp $classpath -d (Join-Path $build "classes") $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

"== jar + d8 =="
$classesJar = Join-Path $build "classes.jar"
& jar cf $classesJar -C (Join-Path $build "classes") .
if ($LASTEXITCODE -ne 0) { throw "jar failed" }
& (Join-Path $bt "d8.bat") --min-api 28 --lib $androidJar --output (Join-Path $build "dex") $classesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }
if (-not (Test-Path -LiteralPath (Join-Path $build "dex\classes.dex"))) { throw "d8 produced no classes.dex" }

"== assemble apk =="
$unsigned = Join-Path $build "unsigned.apk"
Copy-Item -LiteralPath $baseApk -Destination $unsigned -Force
$py = $env:PYTHON
if ([string]::IsNullOrWhiteSpace($py) -or -not (Test-Path -LiteralPath $py)) {
    $pyCommand = Get-Command python -ErrorAction SilentlyContinue
    if ($pyCommand) { $py = $pyCommand.Source }
}
if ([string]::IsNullOrWhiteSpace($py) -or -not (Test-Path -LiteralPath $py)) {
    throw 'Python not found. Install Python 3 or set $env:PYTHON to python.exe'
}
$addScript = Join-Path $kit "add_entries.py"
& $py $addScript $unsigned (Join-Path $build "dex\classes.dex") (Join-Path $kit "src\main\assets\xposed_init")
if ($LASTEXITCODE -ne 0) { throw "add_entries failed" }

"== zipalign / sign =="
$aligned = Join-Path $build "aligned.apk"
& (Join-Path $bt "zipalign.exe") -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

$ks = Join-Path $kit "debug.keystore"
if (-not (Test-Path -LiteralPath $ks)) {
    & keytool -genkeypair -keystore $ks -storepass android -alias tapshare -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TapShareOS2,O=Local,C=CN"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}
& (Join-Path $bt "apksigner.bat") sign --ks $ks --ks-key-alias tapshare --ks-pass pass:android --key-pass pass:android --out $outApk $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }
& (Join-Path $bt "apksigner.bat") verify --print-certs $outApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

"OUT=$outApk"
Get-Item -LiteralPath $outApk | Select-Object FullName,Length
