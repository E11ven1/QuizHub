param(
    [Parameter(Mandatory = $true)][string]$Md,
    [string]$Out = '',
    [string]$Title = ''
)

# 「题答合一」Markdown → 题库 JSON
#
#   .\md2bank-qanda.ps1 -Md "D:\书.md" [-Out out.json] [-Title 书名]
#
# 适用结构：
#   # 第一部分　题目
#   ## 第一章　和差倍比          ← 章
#   ### 【例题】 / ### （一）小试牛刀（5题）   ← 节（一个节 = 一个分组）
#   **【例1】**题干 / **1.** 题干
#   　A. 选项
#   # 第二部分　参考答案
#   ## 第一章　和差倍比
#   **【例题】（例1—例8）**      ← 答案块，与题目小节按顺序对应
#   1—5　DACAB
#   6　B
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Md)) { throw "找不到文件：$Md" }
if (-not $Out) { $Out = [System.IO.Path]::ChangeExtension($Md, '.json') }
if (-not $Title) { $Title = [System.IO.Path]::GetFileNameWithoutExtension($Md) }

$lines = Get-Content $Md -Encoding UTF8

$optRe = [regex]'^\s*([A-Da-d])\s*[.．、]\s*(.*)$'
$qExRe = [regex]'^\*\*\s*【例\s*(\d{1,3})】\s*\*\*\s*(.*)$'
$qNumRe = [regex]'^\*\*\s*(\d{1,3})\s*[.．、]?\s*\*\*\s*(.*)$'
$imgRe = [regex]'!\[[^\]]*\]\(([^)\s]+)\)'
$ansBlockRe = [regex]'^\*\*(.+?)\*\*\s*$'
$rangeRe = [regex]'^\s*(\d{1,3})\s*[—\-~至一]\s*(\d{1,3})\s*[:：]?\s*([A-Ha-h]{1,20})\s*$'
$singleRe = [regex]'^\s*(\d{1,3})\s*[:：]?\s+([A-Ha-h])\s*$'

function New-Question {
    return [pscustomobject]@{
        stem = New-Object System.Collections.ArrayList
        options = New-Object System.Collections.ArrayList
        answer = -1
        image = ''
        optionImages = @{}
    }
}

$chapters = New-Object System.Collections.ArrayList   # { name, subs: [{name, questions}] }
$part = 'question'
$curChapter = $null
$curSub = $null
$curQ = $null

$answerChapters = New-Object System.Collections.ArrayList # { name, blocks: [{label, map}] }
$curAnsChapter = $null
$curAnsBlock = $null

foreach ($raw in $lines) {
    $l = ($raw -replace '^\uFEFF', '').Trim()
    if ($l -eq '') { continue }

    if ($l -match '^#\s' -and $l -notmatch '^##\s') {
        if ($l -match '参考答案') { $part = 'answer'; continue }
        if ($l -match '题\s*目') { $part = 'question'; continue }
        continue
    }

    if ($part -eq 'question') {
        if ($l -match '^##\s+(.+)$') {
            $curChapter = [pscustomobject]@{ name = $Matches[1].Trim(); subs = New-Object System.Collections.ArrayList }
            [void]$chapters.Add($curChapter)
            $curSub = $null; $curQ = $null
            continue
        }
        if ($l -match '^###\s+(.+)$') {
            $curSub = [pscustomobject]@{ name = $Matches[1].Trim(); questions = New-Object System.Collections.ArrayList }
            if ($curChapter) { [void]$curChapter.subs.Add($curSub) }
            $curQ = $null
            continue
        }
        if ($null -eq $curSub) { continue }

        $m = $qExRe.Match($l)
        if (-not $m.Success) { $m = $qNumRe.Match($l) }
        if ($m.Success) {
            $curQ = New-Question
            $rest = $m.Groups[2].Value.Trim()
            if ($rest) { [void]$curQ.stem.Add(($rest -replace $imgRe, '').Trim()) }
            [void]$curSub.questions.Add($curQ)
            continue
        }
        if ($null -eq $curQ) { continue }

        $om = $optRe.Match($l)
        if ($om.Success) {
            [void]$curQ.options.Add($om.Groups[2].Value.Trim())
            continue
        }
        $im = $imgRe.Match($l)
        if ($im.Success) {
            if ($curQ.options.Count -gt 0) { $curQ.optionImages[$curQ.options.Count - 1] = $im.Groups[1].Value }
            elseif (-not $curQ.image) { $curQ.image = $im.Groups[1].Value }
            continue
        }
        if ($curQ.options.Count -gt 0) {
            $i = $curQ.options.Count - 1
            $curQ.options[$i] = $curQ.options[$i] + ($l -replace $imgRe, '').Trim()
        }
        else {
            [void]$curQ.stem.Add(($l -replace $imgRe, '').Trim())
        }
        continue
    }

    # ---- 答案部分 ----
    if ($l -match '^##\s+(.+)$') {
        $curAnsChapter = [pscustomobject]@{ name = $Matches[1].Trim(); blocks = New-Object System.Collections.ArrayList }
        [void]$answerChapters.Add($curAnsChapter)
        $curAnsBlock = $null
        continue
    }
    if ($l -match '^###\s+(.+)$') {
        # 答案里的小节标题 = 新的答案块边界（第十章这类按节给答案）
        $curAnsBlock = [pscustomobject]@{ label = $Matches[1].Trim(); map = @{} }
        if ($curAnsChapter) { [void]$curAnsChapter.blocks.Add($curAnsBlock) }
        continue
    }
    $bm = $ansBlockRe.Match($l)
    if ($bm.Success) {
        $curAnsBlock = [pscustomobject]@{
            label = $bm.Groups[1].Value.Trim()
            map   = @{}
        }
        if ($curAnsChapter) { [void]$curAnsChapter.blocks.Add($curAnsBlock) }
        continue
    }
    if ($null -eq $curAnsBlock) {
        # 有些章节没有 **…** 块标签，直接给区间答案：造一个默认块
        if ($curAnsChapter -and ($rangeRe.IsMatch($l) -or $singleRe.IsMatch($l))) {
            $curAnsBlock = [pscustomobject]@{ label = '（默认）'; map = @{} }
            [void]$curAnsChapter.blocks.Add($curAnsBlock)
        }
        else { continue }
    }
    $rm = $rangeRe.Match($l)
    if ($rm.Success) {
        $from = [int]$rm.Groups[1].Value
        $letters = $rm.Groups[3].Value.ToUpper()
        for ($k = 0; $k -lt $letters.Length; $k++) { $curAnsBlock.map[$from + $k] = $letters[$k] }
        continue
    }
    $sm = $singleRe.Match($l)
    if ($sm.Success) {
        $curAnsBlock.map[[int]$sm.Groups[1].Value] = $sm.Groups[2].Value.ToUpper()
        continue
    }
}

# ---- 合并：按「章」整体顺序对应答案（答案在一章内按题目顺序连续排列）----
$total = 0; $answered = 0; $groups = New-Object System.Collections.ArrayList
for ($ci = 0; $ci -lt $chapters.Count; $ci++) {
    $ch = $chapters[$ci]

    # 该章所有答案字母，按印刷顺序拉平
    $letters = New-Object System.Collections.ArrayList
    if ($ci -lt $answerChapters.Count) {
        foreach ($blk in $answerChapters[$ci].blocks) {
            if ($blk.map.Count -eq 0) { continue }
            $max = ($blk.map.Keys | Measure-Object -Maximum).Maximum
            for ($k = 1; $k -le $max; $k++) {
                if ($blk.map.ContainsKey($k)) { [void]$letters.Add([string]$blk.map[$k]) }
            }
        }
    }

    $cursor = 0
    for ($si = 0; $si -lt $ch.subs.Count; $si++) {
        $sub = $ch.subs[$si]
        $qs = New-Object System.Collections.ArrayList
        for ($qi = 0; $qi -lt $sub.questions.Count; $qi++) {
            $q = $sub.questions[$qi]
            $letter = ''
            if ($cursor -lt $letters.Count) { $letter = $letters[$cursor] }
            $cursor++
            $ans = -1
            if ($letter) { $ans = [int][char]$letter - [int][char]'A' }
            $opts = @($q.options | ForEach-Object { $_.Trim() })
            if ($opts.Count -eq 0) { $opts = @('（选项缺失）') }
            $imgs = @()
            for ($i = 0; $i -lt $opts.Count; $i++) {
                $v = ''
                if ($q.optionImages.ContainsKey($i)) { $v = [string]$q.optionImages[$i] }
                $imgs += $v
            }
            [void]$qs.Add([pscustomobject]@{
                    stem              = (($q.stem -join "`n").Trim())
                    options           = $opts
                    answer            = $ans
                    answerLetter      = $letter
                    analysis          = ''
                    status            = $(if ($ans -ge 0) { 'normal' } else { 'needs_fix' })
                    optionsIncomplete = ($opts.Count -lt 4)
                    imagePath         = $q.image
                    optionImages      = $imgs
                })
            $total++
            if ($ans -ge 0) { $answered++ }
        }
        if ($qs.Count -gt 0) {
            $name = $ch.name
            if ($sub.name -and $sub.name -ne '【例题】') { $name = "$($ch.name) · $($sub.name)" }
            elseif ($sub.name -eq '【例题】') { $name = "$($ch.name) · 例题" }
            [void]$groups.Add([pscustomobject]@{ name = $name; questions = @($qs) })
        }
    }
}

$book = [pscustomobject]@{ title = $Title; sourcePages = 0; groups = @($groups) }
($book | ConvertTo-Json -Depth 8) | Set-Content $Out -Encoding UTF8
Write-Host ("组 {0}  题 {1}  有答案 {2}  文件 {3}" -f $groups.Count, $total, $answered, $Out)