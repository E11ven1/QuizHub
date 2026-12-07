param(
    [Parameter(Mandatory = $true)][string]$Md,
    [string]$Out = '',
    [string]$Title = ''
)

# Markdown 文字稿 → 题库 JSON
#
#   .\md2bank.ps1 -Md "D:\书.md" [-Out out.json] [-Title 书名]
#
# 支持的结构：
#   # 书名                     → 忽略（用 -Title 或文件名）
#   ## 目录 / - 条目 …          → 忽略
#   ## **拔高刷题一**           → 新分类
#   **1.** 题干……               → 新题目（也兼容行首 `1.`）
#   　A.选项 / B. / C. / D.     → 选项（自动去掉全角缩进）
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Md)) { throw "找不到文件：$Md" }
if (-not $Out) { $Out = [System.IO.Path]::ChangeExtension($Md, '.json') }
if (-not $Title) { $Title = [System.IO.Path]::GetFileNameWithoutExtension($Md) }

$lines = Get-Content $Md -Encoding UTF8
$groups = New-Object System.Collections.ArrayList
$script:cur = $null
$script:q = $null

$optRe = [regex]'^\s*([A-Da-d])\s*[.．、]\s*(.*)$'
$qMdRe = [regex]'^\*\*\s*(\d{1,3})\s*[.．、]?\s*\*\*\s*(.*)$'
$qPlainRe = [regex]'^(\d{1,3})\s*[.．、]\s*(?![0-9])(.*)$'
$secRe = [regex]'^##\s+\*{0,2}(.+?)\*{0,2}\s*$'

function Flush-Question {
    if ($null -eq $script:q) { return }
    $stem = ($script:q.stem -join "`n").Trim()
    $opts = @($script:q.options)
    if ($stem -ne '') {
        [void]$script:cur.questions.Add([pscustomobject]@{
                stem              = $stem
                options           = $opts
                answer            = -1
                answerLetter      = ''
                analysis          = ''
                status            = 'needs_fix'
                optionsIncomplete = ($opts.Count -lt 4)
            })
    }
    $script:q = $null
}

$inToc = $false
foreach ($raw in $lines) {
    $l = ($raw -replace '^\uFEFF', '').Trim()
    if ($l -eq '') { continue }
    if ($l -match '^#\s') { continue }              # 书名
    if ($l -match '^##\s+目录') { $inToc = $true; continue }
    if ($inToc) {
        if ($l -match '^[-*]\s') { continue }
        $inToc = $false
    }
    if ($secRe.IsMatch($l)) {
        $name = $secRe.Match($l).Groups[1].Value.Trim()
        Flush-Question
        $script:cur = [pscustomobject]@{
            name      = $name
            questions = New-Object System.Collections.ArrayList
        }
        [void]$groups.Add($script:cur)
        continue
    }
    if ($null -eq $script:cur) { continue }

    $m = $qMdRe.Match($l)
    if (-not $m.Success) { $m = $qPlainRe.Match($l) }
    if ($m.Success) {
        Flush-Question
        $script:q = [pscustomobject]@{
            stem    = New-Object System.Collections.ArrayList
            options = New-Object System.Collections.ArrayList
        }
        if ($m.Groups[2].Value.Trim()) { [void]$script:q.stem.Add($m.Groups[2].Value.Trim()) }
        continue
    }
    if ($null -eq $script:q) { continue }

    $om = $optRe.Match($l)
    if ($om.Success) {
        [void]$script:q.options.Add($om.Groups[2].Value.Trim())
        continue
    }
    if ($script:q.options.Count -gt 0) {
        $i = $script:q.options.Count - 1
        $script:q.options[$i] = $script:q.options[$i] + $l
    }
    else {
        [void]$script:q.stem.Add($l)
    }
}
Flush-Question

$kept = @()
foreach ($g in $groups) {
    if (@($g.questions).Count -gt 0) {
        $kept += [pscustomobject]@{ name = $g.name; questions = @($g.questions) }
    }
}
$book = [pscustomobject]@{ title = $Title; sourcePages = 0; groups = $kept }
($book | ConvertTo-Json -Depth 8) | Set-Content $Out -Encoding UTF8

$total = 0; $with4 = 0
foreach ($g in $book.groups) { foreach ($q in $g.questions) { $total++; if (@($q.options).Count -ge 4) { $with4++ } } }
Write-Host ("组 {0}  题 {1}  四选项 {2}  文件 {3}" -f $book.groups.Count, $total, $with4, $Out)
