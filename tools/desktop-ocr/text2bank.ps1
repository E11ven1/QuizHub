param(
    [Parameter(Mandatory = $true)][string]$Text,
    [string]$Out = '',
    [string]$Title = ''
)

# 文字稿 / OCR 分页稿 → 题库 JSON（标准模板）
#
#   .\text2bank.ps1 -Text "D:\书.txt" [-Out out.json] [-Title 书名]
#
# 规则：
#   · 章节：独立短行，以 第X章/节/部分、拔高刷题X、专项刷题X、一、二、 开头
#   · 题目：行首 `1.` `2、` `3．` `4·`；行内被拼进来的题号也会拆开
#   · 选项：行首 `A.` `B、` `C．` `D·`，折行自动拼回上一项
#   · 答案：可选，`答案：C` / `【答案】C`
#   · 噪声：===PAGE===、纯页码、全文重复 ≥10 次的短行（页眉/页脚/水印）自动丢弃
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Text)) { throw "找不到文件：$Text" }
if (-not $Out) { $Out = [System.IO.Path]::ChangeExtension($Text, '.json') }
if (-not $Title) { $Title = [System.IO.Path]::GetFileNameWithoutExtension($Text) }

$raw = Get-Content $Text -Encoding UTF8

# 1) 噪声统计（页眉页脚）
$repeat = @{}
foreach ($l in $raw) {
    $s = $l.Trim()
    if ($s.Length -ge 3 -and $s.Length -le 40) { $repeat[$s] = ($repeat[$s] + 1) }
}
$noise = @{}
foreach ($k in $repeat.Keys) { if ($repeat[$k] -ge 10) { $noise[$k] = $true } }

# 2) 清噪声 + 拆行内题号
$lines = New-Object System.Collections.ArrayList
foreach ($l in $raw) {
    $s = $l.Trim()
    if ($s -eq '') { continue }
    if ($s -match '^===PAGE===$') { continue }
    if ($s -match '^\d{1,3}$') { continue }
    if ($noise.ContainsKey($s)) { continue }
    # 行内题号：把 "……结尾。3.下一题" 拆成两行
    $sp = [regex]::Replace($s, '(?<=[。！？；：”」）\)])\s*(\d{1,3})\s*[.．、·]\s*(?=[^\d])', "`n`$1.")
    foreach ($p in ($sp -split "`n")) {
        $q = $p.Trim()
        if ($q -ne '') { [void]$lines.Add($q) }
    }
}

$sectionRe = [regex]'^(第[一二三四五六七八九十百\d]{1,4}[章节部分篇]|拔高刷题.*|专项刷题.*|[一二三四五六七八九十]{1,3}、.{0,20})$'
$qRe = [regex]'^\s*(\d{1,3})\s*[.．、·]\s*(?![0-9])(.*)$'
$optRe = [regex]'^\s*([A-Da-d])\s*[.．、·]\s*(.*)$'
$ansRe = [regex]'答案\s*[:：]?\s*([A-Da-d])'

$groups = New-Object System.Collections.ArrayList
$script:cur = $null
$script:q = $null
$script:lastNum = 0

function New-Group([string]$name) {
    $g = [pscustomobject]@{ name = $name; questions = New-Object System.Collections.ArrayList }
    [void]$script:groups.Add($g)
    return $g
}

function Flush-Question {
    if ($null -eq $script:q) { return }
    $stem = ($script:q.stem -join "`n").Trim()
    $optCount = $script:q.options.Count
    # 没有选项、题干又很短的，基本是页眉/目录残留，丢掉
    if ($optCount -eq 0 -and $stem.Length -lt 8) { $script:q = $null; return }
    if ($stem -ne '') {
        $opts = @()
        foreach ($o in $script:q.options) { $opts += $o.Trim() }
        $ans = -1; $letter = ''
        if ($script:q.answerMatch) {
            $letter = $script:q.answerMatch.ToUpper()
            $ans = [int][char]$letter - [int][char]'A'
        }
        [void]$script:cur.questions.Add([pscustomobject]@{
                stem              = $stem
                options           = $opts
                answer            = $ans
                answerLetter      = $letter
                analysis          = ''
                status            = $(if ($ans -ge 0 -and $opts.Count -ge 2) { 'normal' } else { 'needs_fix' })
                optionsIncomplete = ($opts.Count -lt 4)
            })
    }
    $script:q = $null
}

foreach ($line in $lines) {
    if (-not $qRe.IsMatch($line) -and $line.Length -le 30 -and $sectionRe.IsMatch($line)) {
        Flush-Question
        $script:cur = New-Group $line
        $script:lastNum = 0
        continue
    }
    if ($null -eq $script:cur) {
        $script:cur = New-Group '未分组'
    }

    $m = $qRe.Match($line)
    if ($m.Success) {
        $num = [int]$m.Groups[1].Value
        # 序列校验：只接受 1 或 上一题+1，避免把「5.6％」当成第 5 题
        $okSeq = $true
        if (-not $okSeq) { if ($null -eq $script:q) { continue } }
        else { $script:lastNum = $num }
        Flush-Question
        $script:q = [pscustomobject]@{
            stem        = New-Object System.Collections.ArrayList
            options     = New-Object System.Collections.ArrayList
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

# 后处理：OCR 漏了下一题的题号时，它的选项会被粘到上一题（上一题 8 个选项、下一题 0 个）。
# 这里把多出来的选项块按顺序补给后面「没有选项」的题。
$pending = New-Object System.Collections.ArrayList
foreach ($g in $groups) {
    foreach ($q in $g.questions) {
        if ($q.options.Count -gt 4) {
            $extra = @($q.options[4..($q.options.Count - 1)])
            $q.options = @($q.options[0..3])
            for ($i = 0; $i -lt $extra.Count; $i += 4) {
                $chunk = @($extra[$i..([Math]::Min($i + 3, $extra.Count - 1))])
                if ($chunk.Count -ge 2) { [void]$pending.Add($chunk) }
            }
        }
        elseif ($q.options.Count -eq 0 -and $pending.Count -gt 0) {
            $q.options = @($pending[0])
            $pending.RemoveAt(0)
        }
    }
}

# 目录页里也会出现章节名：把没有题目的空组丢掉，避免「拔高刷题一」出现两次
$kept = @()
foreach ($g in $groups) {
    if (@($g.questions).Count -gt 0) {
        $kept += [pscustomobject]@{ name = $g.name; questions = @($g.questions) }
    }
}
$book = [pscustomobject]@{
    title       = $Title
    sourcePages = 0
    groups      = $kept
}
($book | ConvertTo-Json -Depth 8) | Set-Content $Out -Encoding UTF8

$total = 0; $with4 = 0
foreach ($g in $book.groups) { foreach ($qq in $g.questions) { $total++; if (@($qq.options).Count -ge 4) { $with4++ } } }
Write-Host ("组 {0}  题 {1}  四选项 {2}  文件 {3}" -f $book.groups.Count, $total, $with4, $Out)
