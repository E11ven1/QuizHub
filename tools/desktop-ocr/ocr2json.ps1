param(
    [Parameter(Mandatory = $true)][string]$Pdf,
    [string]$Out = '',
    [string]$Title = '',
    [int]$Scale = 2200,
    [int]$Passes = 1,
    [string]$Rect = '',
    [int]$SkipHeader = 0,
    [int]$SkipFooter = 0,
    [switch]$KeepOcr
)

# 一键：PDF -> 分页 OCR 文本 -> 题库 JSON（与 App 内置 seed_bank.json 同格式）
# 用法：.\ocr2json.ps1 -Pdf "D:\书.pdf" [-Out "D:\书.json"] [-Title "书名"] [-Scale 2200] [-KeepOcr]
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

if (-not (Test-Path $Pdf)) { throw "找不到 PDF：$Pdf" }
$pdfName = [System.IO.Path]::GetFileNameWithoutExtension($Pdf)
if (-not $Out) { $Out = Join-Path (Split-Path -Parent $Pdf) ($pdfName + '.json') }
if (-not $Title) { $Title = $pdfName }
$ocr = [System.IO.Path]::ChangeExtension($Out, '.ocr.txt')

Write-Host "== 1/2 OCR：$Pdf"
& (Join-Path $here 'ocr-pages.ps1') -Pdf $Pdf -Out $ocr -Scale $Scale -Passes $Passes -Rect $Rect -SkipHeader $SkipHeader -SkipFooter $SkipFooter

Write-Host "== 2/2 解析成题库 JSON"
$java = ''
foreach ($cand in @($env:JAVA_HOME, (Join-Path $here '..\..\..\.toolchain\jdk\jdk-17.0.21.1+2'), 'C:\Program Files\Java\jdk-17')) {
    if ($cand -and (Test-Path (Join-Path $cand 'bin\java.exe'))) { $java = Join-Path $cand 'bin\java.exe'; break }
}
if (-not $java) {
    $cmd = Get-Command java -ErrorAction SilentlyContinue
    if ($cmd) { $java = $cmd.Source }
}
if (-not $java) { throw '找不到 java（装 JDK 17+ 或设置 JAVA_HOME）' }

& $java '-Dfile.encoding=UTF-8' -jar (Join-Path $here 'quizhub-booktool.jar') $ocr $Out $Title
if ($LASTEXITCODE -ne 0) { throw '题库 JSON 生成失败' }

if (-not $KeepOcr) { Remove-Item $ocr -Force -ErrorAction SilentlyContinue }
Write-Host "== 完成：$Out"
Write-Host '   把 JSON 传到手机，App 里「题库 → ＋ → 题库文件」即可导入。'
