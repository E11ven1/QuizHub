param(
    [string]$Java = '',
    [switch]$Update
)

# 识别回归：把 corpus/ 里每本书的 OCR 文本跑一遍解析，和 expectations.json 对比。
# 改规则后先跑这个，任何一本题量/答案数变了都会标出来，避免"修好一本、改坏一本"。
#
#   .\regress.ps1            # 检查
#   .\regress.ps1 -Update    # 把当前结果写成新的期望值（确认改动符合预期后）
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$corpus = Join-Path $here 'corpus'
$expectFile = Join-Path $corpus 'expectations.json'
$jar = Join-Path $here 'quizhub-booktool.jar'

if (-not (Test-Path $jar)) { throw "找不到 $jar" }
if (-not (Test-Path $corpus)) { throw "找不到 $corpus" }

if (-not $Java) {
    foreach ($cand in @($env:JAVA_HOME, (Join-Path $here '..\..\..\.toolchain\jdk\jdk-17.0.21.1+2'))) {
        if ($cand -and (Test-Path (Join-Path $cand 'bin\java.exe'))) { $Java = Join-Path $cand 'bin\java.exe'; break }
    }
}
if (-not $Java) {
    $cmd = Get-Command java -ErrorAction SilentlyContinue
    if ($cmd) { $Java = $cmd.Source }
}
if (-not $Java) { throw '找不到 java（装 JDK 17+ 或设置 JAVA_HOME）' }

$expect = @{}
if (Test-Path $expectFile) {
    (Get-Content $expectFile -Raw -Encoding UTF8 | ConvertFrom-Json).PSObject.Properties |
        ForEach-Object { $expect[$_.Name] = $_.Value }
}

$rows = @()
foreach ($f in (Get-ChildItem $corpus -Filter '*.txt' | Sort-Object Name)) {
    $tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("regress_" + $f.BaseName + ".json")
    $out = & $Java '-Dfile.encoding=UTF-8' -jar $jar $f.FullName $tmp 'regress' 2>&1
    $text = ($out -join "`n")
    $m = [regex]::Match($text, '分组:\s*(\d+)\s+题目:\s*(\d+)\s+有答案:\s*(\d+)\s+待修正:\s*(\d+)')
    $l = [regex]::Match($text, '答案表字母:\s*(\d+)')
    if (-not $m.Success) { throw "解析失败：$($f.Name)`n$text" }
    $row = [pscustomobject]@{
        Book     = $f.BaseName
        Groups   = [int]$m.Groups[1].Value
        Questions = [int]$m.Groups[2].Value
        Answers  = [int]$m.Groups[3].Value
        Fix      = [int]$m.Groups[4].Value
        Letters  = if ($l.Success) { [int]$l.Groups[1].Value } else { 0 }
        Warn     = if ($text -match '!!') { 'yes' } else { '' }
    }
    $rows += $row
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue
}

$changed = 0
foreach ($r in $rows) {
    $e = $expect[$r.Book]
    if ($e) {
        $same = ($e.groups -eq $r.Groups -and $e.questions -eq $r.Questions -and $e.answers -eq $r.Answers -and $e.letters -eq $r.Letters)
        $r | Add-Member -NotePropertyName Status -NotePropertyValue $(if ($same) { 'PASS' } else { 'CHANGED' }) -Force
        if (-not $same) {
            $changed++
            Write-Host ("CHANGED {0}: 组 {1}->{2} 题 {3}->{4} 答案 {5}->{6} 字母 {7}->{8}" -f `
                    $r.Book, $e.groups, $r.Groups, $e.questions, $r.Questions, $e.answers, $r.Answers, $e.letters, $r.Letters) -ForegroundColor Yellow
        }
    }
    else {
        $r | Add-Member -NotePropertyName Status -NotePropertyValue 'NEW' -Force
        Write-Host ("NEW {0}: 组 {1} 题 {2} 答案 {3} 字母 {4}" -f $r.Book, $r.Groups, $r.Questions, $r.Answers, $r.Letters)
    }
}

$rows | Format-Table Book, Groups, Questions, Answers, Letters, Fix, Warn, Status -AutoSize | Out-String -Width 200 | Write-Host

if ($Update) {
    $json = [ordered]@{}
    foreach ($r in $rows) {
        $json[$r.Book] = [ordered]@{ groups = $r.Groups; questions = $r.Questions; answers = $r.Answers; letters = $r.Letters }
    }
    ($json | ConvertTo-Json -Depth 4) | Set-Content $expectFile -Encoding UTF8
    Write-Host "已更新期望值：$expectFile"
    exit 0
}

if ($changed -gt 0) {
    Write-Host "有 $changed 本书的结果和期望不一致（确认是有意改动后跑 -Update）" -ForegroundColor Yellow
    exit 1
}
Write-Host '全部与期望一致。' -ForegroundColor Green
