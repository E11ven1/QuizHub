param(
    [string]$Jdk = '',
    [string]$KotlincJar = '',
    [string]$Out = ''
)

# 开发者用：把 App 的解析器（Parser/PdfBook/...）+ BookMain 打成一个可独立运行的 jar。
# 最终用户不需要跑这个脚本，直接用仓库里的 quizhub-booktool.jar。
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$repo = Resolve-Path (Join-Path $here '..\..')
$src = Join-Path $repo 'app\src\main\java\com\quizhub\app\data'

if (-not $Jdk) {
    $Jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { Join-Path $repo '..\.toolchain\jdk\jdk-17.0.21.1+2' }
}
$java = Join-Path $Jdk 'bin\java.exe'
$jarTool = Join-Path $Jdk 'bin\jar.exe'
if (-not (Test-Path $java)) { throw "找不到 java：$java（用 -Jdk 指定 JDK 目录）" }

if (-not $KotlincJar) {
    $cached = Get-ChildItem "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1\org.jetbrains.kotlin\kotlin-compiler-embeddable" -Recurse -Filter 'kotlin-compiler-embeddable-*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1
    if (-not $cached) { throw '找不到 kotlin-compiler-embeddable.jar，用 -KotlincJar 指定' }
    $KotlincJar = $cached.FullName
}
$cacheRoot = "$env:USERPROFILE\.gradle\caches\modules-2\files-2.1"
$stdlib = (Get-ChildItem "$cacheRoot\org.jetbrains.kotlin\kotlin-stdlib" -Recurse -Filter 'kotlin-stdlib-*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1).FullName
$script = (Get-ChildItem "$cacheRoot\org.jetbrains.kotlin\kotlin-script-runtime" -Recurse -Filter 'kotlin-script-runtime-*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1).FullName
$daemon = (Get-ChildItem "$cacheRoot\org.jetbrains.kotlin\kotlin-daemon-embeddable" -Recurse -Filter 'kotlin-daemon-embeddable-*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1).FullName
$coroutines = (Get-ChildItem "$cacheRoot\org.jetbrains.kotlinx\kotlinx-coroutines-core-jvm" -Recurse -Filter '*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1).FullName
$trove = (Get-ChildItem "$cacheRoot\org.jetbrains.intellij.deps\trove4j" -Recurse -Filter '*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1).FullName
$annotations = (Get-ChildItem "$cacheRoot\org.jetbrains\annotations" -Recurse -Filter '*.jar' |
    Where-Object { $_.Name -notmatch 'sources|javadoc' } | Select-Object -First 1).FullName

if (-not $Out) { $Out = Join-Path $here 'quizhub-booktool.jar' }
$classes = Join-Path $here '.classes'
Remove-Item $classes -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $classes | Out-Null

# PdfBook 里还有 parse(file) 用 pdfbox，编译期必须能找到这些类；BookMain 不会调用它
$libDir = Join-Path $here '.lib'
New-Item -ItemType Directory -Force -Path $libDir | Out-Null
$pdfboxJar = Join-Path $libDir 'pdfbox-classes.jar'
if (-not (Test-Path $pdfboxJar)) {
    $aar = Get-ChildItem "$cacheRoot\com.tom-roush\pdfbox-android" -Recurse -Filter '*.aar' -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $aar) { throw '找不到 pdfbox-android 的 aar，无法编译 PdfBook' }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($aar.FullName)
    $entry = $zip.Entries | Where-Object { $_.Name -eq 'classes.jar' } | Select-Object -First 1
    [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $pdfboxJar, $true)
    $zip.Dispose()
}

# PdfBook 里还留着 parse(file)（走 PdfText + pdfbox），编译期需要这两个依赖；BookMain 不会调用它们
$androidJar = ''
$lp = Join-Path $repo 'local.properties'
if (Test-Path $lp) {
    $line = Get-Content $lp | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
    if ($line) {
        $sdk = $line.Substring(8).Replace('\\', '\').Replace('\:', ':')
        $cand = Get-ChildItem (Join-Path $sdk 'platforms') -Directory -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -match '^android-\d+$' } |
            Sort-Object { [int]($_.Name -replace 'android-', '') } -Descending |
            Select-Object -First 1
        if ($cand) { $androidJar = Join-Path $cand.FullName 'android.jar' }
    }
}
if (-not $androidJar -or -not (Test-Path $androidJar)) { throw '找不到 android.jar（local.properties 里的 sdk.dir）' }

$compilerCp = "$KotlincJar;$stdlib;$script;$daemon;$coroutines;$trove;$annotations"
$files = @(
    (Join-Path $src 'Parser.kt'),
    (Join-Path $src 'Models.kt'),
    (Join-Path $src 'TextCleaner.kt'),
    (Join-Path $src 'PdfBook.kt'),
    (Join-Path $src 'PdfText.kt'),
    (Join-Path $here 'BookMain.kt')
)
& $java -Xmx1g -cp $compilerCp org.jetbrains.kotlin.cli.jvm.K2JVMCompiler `
    -no-stdlib -no-reflect -jvm-target 17 -nowarn `
    -cp "$stdlib;$androidJar;$pdfboxJar" -d $classes $files 2>&1 | Select-Object -Last 15
if ($LASTEXITCODE -ne 0) { throw "Kotlin 编译失败" }

# 把 kotlin-stdlib 解进 classes，做成一个不依赖外部库的 fat jar
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($stdlib)
foreach ($e in $zip.Entries) {
    if ($e.FullName.EndsWith('/')) { continue }
    $dest = Join-Path $classes $e.FullName
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dest) | Out-Null
    try { [System.IO.Compression.ZipFileExtensions]::ExtractToFile($e, $dest, $true) } catch { }
}
$zip.Dispose()

if (Test-Path $Out) { Remove-Item $Out -Force }
& $jarTool --create --file $Out --main-class com.quizhub.app.data.BookMainKt -C $classes .
Write-Host "built: $Out  ($([math]::Round((Get-Item $Out).Length / 1MB, 1)) MB)"
