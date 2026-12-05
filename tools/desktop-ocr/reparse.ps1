param(
    [string]$Dir = '',
    [string]$Out = '',
    [switch]$UpdateJson
)

# 重解析：只跑解析（不重新 OCR），把 out/*.ocr.txt 或 corpus/*.txt 重新算一遍
#
#   .\reparse.ps1                 # 默认处理 tools\desktop-ocr\out
#   .\reparse.ps1 -Dir corpus     # 处理回归语料
#   .\reparse.ps1 -UpdateJson     # 顺便覆盖 out 里对应的 .json
#
# 改完 Parser/PdfBook 后先跑这个，几秒就能看到所有书的新结果。
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $Dir) { $Dir = Join-Path $here 'out' }
if (-not (Test-Path $Dir)) { throw "找不到目录：$Dir" }
$java = ''
foreach ($cand in @($env:JAVA_HOME, (Join-Path $here '..\..\..\.toolchain\jdk\jdk-17.0.21.1+2'))) {
    if ($cand -and (Test-Path (Join-Path $cand 'bin\java.exe'))) { $java = Join-Path $cand 'bin\java.exe'; break }
}
if (-not $java) {
    $cmd = Get-Command java -ErrorAction SilentlyContinue
    if ($cmd) { $java = $cmd.Source }
}
if (-not $java) { throw '找不到 java' }

$rows = @()
foreach ($f in (Get-ChildItem $Dir -Filter '*.ocr.txt' | Sort-Object Name)) {
    $name = $f.Name -replace '\.ocr\.txt$', ''
    $json = if ($UpdateJson) { Join-Path $Dir ($name + '.json') } else { Join-Path ([System.IO.Path]::GetTempPath()) ('re_' + [guid]::NewGuid() + '.json') }
    $log = & $java '-Dfile.encoding=UTF-8' -jar (Join-Path $here 'quizhub-booktool.jar') $f.FullName $json $name 2>&1
    $text = ($log -join "`n")
    $m = [regex]::Match($text, '分组:\s*(\d+)\s+题目:\s*(\d+)\s+有答案:\s*(\d+)\s+待修正:\s*(\d+)')
    $l = [regex]::Match($text, '答案表字母:\s*(\d+)')
    if (-not $m.Success) { Write-Host "跳过（解析失败）：$name" -ForegroundColor Yellow; continue }
    $rows += [pscustomobject]@{
        Book = $name
        Groups = [int]$m.Groups[1].Value
        Questions = [int]$m.Groups[2].Value
        Answers = [int]$m.Groups[3].Value
        Letters = if ($l.Success) { [int]$l.Groups[1].Value } else { 0 }
        Fix = [int]$m.Groups[4].Value
        Warn = if ($text -match '!!') { 'yes' } else { '' }
    }
    if (-not $UpdateJson) { Remove-Item $json -Force -ErrorAction SilentlyContinue }
}

$rows | Sort-Object -Property @{Expression = { if ($_.Questions -gt 0) { $_.Answers / $_.Questions } else { 0 } } } |
    Format-Table Book, Groups, Questions, Answers, Fix, Warn -AutoSize | Out-String -Width 260 | Write-Host
Write-Host ("共 {0} 本；答案覆盖率 {1:P1}" -f $rows.Count,
    (($rows | Measure-Object -Property Answers -Sum).Sum / [Math]::Max(1, ($rows | Measure-Object -Property Questions -Sum).Sum)))
