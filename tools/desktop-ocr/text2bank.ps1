param(
    [Parameter(Mandatory = $true)][string]$Text,
    [string]$Out = '',
    [string]$Title = ''
)

# 文字稿 → 题库 JSON（标准模板）
#
#   .\text2bank.ps1 -Text "D:\书-文字整理稿.txt" [-Out out.json] [-Title 书名]
#
# 适用于「已经是纯文字」的稿子（OCR 后的文本、人工整理的文字稿都行）。
# 规则：
#   · 章节：第X章/第X节/第X部分/拔高刷题X/专项刷题X/一、二、 开头的独立短行
#   · 题目：行首 `1.` `2、` `3．`
#   · 选项：行首 `A.` `B、` `C．` `D.`，折行会拼回上一项
#   · 答案：可选，`答案：C` 或题干末尾 `【答案】C`
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Text)) { throw "找不到文件：$Text" }
if (-not $Out) { $Out = [System.IO.Path]::ChangeExtension($Text, '.json') }
if (-not $Title) { $Title = [System.IO.Path]::GetFileNameWithoutExtension($Text) }

$lines = Get-Content $Text -Encoding UTF8
$sectionRe = [regex]("^(第[一二三四五六七八九十百\d]{1,4}[章节部分篇]|拔高刷题.*|专项刷题.*|[一二三四五六七八九十]{1,3}、.{0,20})$")
$qRe = [regex]("^\s*(\d{1,3})\s*[.．、]\s*(.*)$")
$optRe = [regex]("^\s*([A-Da-d])\s*[.．、]\s*(.*)$")
$ansRe = [regex]("答案\s*[:：]?\s*([A-Da-d])")

$groups = New-Object System.Collections.ArrayList
$cur = $null
$q = $null

function New-Group([string]$name) {
    $g = [pscustomobject]@{ name = $name; questions = New-Object System.Collections.ArrayList }
    [void]$script:groups.Add($g)
    return $g
}

function Flush-Question {
    if ($null -eq $script:q) { return }
    $stem = ($script:q.stem -join "`n").Trim()
    if ($stem -ne '') {
        $opts = @()
        foreach ($o in $script:q.options) { $opts += $o.Trim() }
        $ans = -1; $letter = ''
        if ($script:q.answerMatch) {
            $letter = $script:q.answerMatch.ToUpper()
            $ans = [int][char]$letter - [int][char]'A'
        }
        [void]$script:cur.questions.Add([pscustomobject]@{
            stem = $stem
            options = $opts
            answer = $ans
            answerLetter = $letter
            analysis = ''
            status = if ($ans -ge 0 -and $opts.Count -ge 2) { 'normal' } else { 'needs_fix' }
            optionsIncomplete = ($opts.Count -lt 4)
        })
    }
    $script:q = $null
}

$sectionName = ''
foreach ($raw in $lines) {
    $line = $raw.Trim()
    if ($line -eq '') { continue }

    if ($line.Length -le 30 -and $sectionRe.IsMatch($line) -and -not $qRe.IsMatch($line)) {
        Flush-Question
        $sectionName = $line
        $script:cur = New-Group $sectionName
        continue
    }
    if ($null -eq $script:cur) {
        $sectionName = '未分组'
        $script:cur = New-Group $sectionName
    }

    $m = $qRe.Match($line)
    if ($m.Success) {
        Flush-Question
        $script:q = [pscustomobject]@{
            stem = New-Object System.Collections.ArrayList
            options = New-Object System.Collections.ArrayList
            answerMatch = ''
        }
        if ($m.Groups[2].Value) { [void]$script:q.stem.Add($m.Groups[2].Value) }
        continue
    }
    if ($null -eq $script:q) { continue }

    $am = $ansRe.Match($line)
    if ($am.Success -and $script:q.options.Count -ge 2) {
        $script:q.answerMatch = $am.Groups[1].Value
        $line = $ansRe.Replace($line, '').Trim()
        if ($line -eq '') { continue }
    }

    $om = $optRe.Match($line)
    if ($om.Success) {
        [void]$script:q.options.Add($om.Groups[2].Value.Trim())
        continue
    }
    if ($script:q.options.Count -gt 0) {
        $i = $script:q.options.Count - 1
        $script:q.options[$i] = $script:q.options[$i] + $line
    }
    else {
        [void]$script:q.stem.Add($line)
    }
}
Flush-Question

$book = [pscustomobject]@{
    title = $Title
    sourcePages = 0
    groups = @($groups | ForEach-Object {
            [pscustomobject]@{ name = $_.name; questions = @($_.questions) }
        })
}
($book | ConvertTo-Json -Depth 8) | Set-Content $Out -Encoding UTF8

$total = ($book.groups | ForEach-Object { @($_.questions).Count } | Measure-Object -Sum).Sum
$with4 = 0
foreach ($g in $book.groups) { foreach ($q2 in $g.questions) { if (@($q2.options).Count -ge 4) { $with4++ } } }
Write-Host ("组 {0}  题 {1}  四选项 {2}  文件 {3}" -f $book.groups.Count, $total, $with4, $Out)
