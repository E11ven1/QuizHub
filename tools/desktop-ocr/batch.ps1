param(
    [string[]]$Pdf = @(),
    [string]$Dir = '',
    [string]$Out = '',
    [int]$Scale = 2200,
    [int]$Passes = 1,
    [int]$Limit = 0,
    [switch]$SkipExisting
)

# 批量：一个文件夹 / 一组 PDF → 每本一个 JSON + 一份汇总 CSV
#
#   .\batch.ps1 -Dir "D:\wechat\...\2026-12"
#   .\batch.ps1 -Pdf "D:\a.pdf","D:\b.pdf" -Passes 2
#
# 产物：
#   out\<书名>.json        题库（App 可导入）
#   out\<书名>.ocr.txt     分页文本（排查/回归用）
#   out\summary.csv        题量/答案/耗时汇总
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $Out) { $Out = Join-Path $here 'out' }
New-Item -ItemType Directory -Force -Path $Out | Out-Null
$csv = Join-Path $Out 'summary.csv'
if (-not (Test-Path $csv)) {
    '"file","pages","groups","questions","answers","letters","fix","warn","seconds","status"' |
        Set-Content $csv -Encoding UTF8
}

$files = @()
if ($Dir) { $files += Get-ChildItem $Dir -Filter '*.pdf' | Sort-Object Name | ForEach-Object { $_.FullName } }
$files += $Pdf
$files = $files | Where-Object { $_ -and (Test-Path $_) } | Select-Object -Unique
if ($Limit -gt 0) { $files = $files | Select-Object -First $Limit }
if ($files.Count -eq 0) { throw '没有找到 PDF（用 -Dir 或 -Pdf 指定）' }

Write-Host "共 $($files.Count) 本，输出到 $Out"
$i = 0
foreach ($f in $files) {
    $i++
    $base = [System.IO.Path]::GetFileNameWithoutExtension($f)
    $json = Join-Path $Out ($base + '.json')
    if ($SkipExisting -and (Test-Path $json)) {
        Write-Host "[$i/$($files.Count)] 跳过（已存在）: $base"
        continue
    }
    Write-Host "[$i/$($files.Count)] $base"
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $log = $null
    $status = 'ok'
    try {
        $log = & (Join-Path $here 'ocr2json.ps1') -Pdf $f -Out $json -Title $base -Scale $Scale -Passes $Passes -KeepOcr 2>&1
    }
    catch {
        $status = 'failed'
        $log = @("$($_.Exception.Message)")
    }
    $sw.Stop()
    $text = ($log -join "`n")
    $m = [regex]::Match($text, '页数:\s*(\d+)\s+分组:\s*(\d+)\s+题目:\s*(\d+)\s+有答案:\s*(\d+)\s+待修正:\s*(\d+)')
    $l = [regex]::Match($text, '答案表字母:\s*(\d+)')
    $line = '{0},{1},{2},{3},{4},{5},{6},{7},{8},{9}' -f `
        ('"' + $base.Replace('"', '""') + '"'),
        $(if ($m.Success) { $m.Groups[1].Value } else { '' }),
        $(if ($m.Success) { $m.Groups[2].Value } else { '' }),
        $(if ($m.Success) { $m.Groups[3].Value } else { '' }),
        $(if ($m.Success) { $m.Groups[4].Value } else { '' }),
        $(if ($l.Success) { $l.Groups[1].Value } else { '' }),
        $(if ($m.Success) { $m.Groups[5].Value } else { '' }),
        $(if ($text -match '!!') { 'yes' } else { 'no' }),
        [int]$sw.Elapsed.TotalSeconds,
        $status
    Add-Content $csv $line -Encoding UTF8
    if ($status -ne 'ok') { Write-Host "  失败：$text" -ForegroundColor Red }
    else { Write-Host "  完成：$line" }
}

Write-Host "`n汇总：$csv"
Get-Content $csv -Encoding UTF8 | Select-Object -Last 12 | Write-Host
