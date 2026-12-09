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
    if ($stem -ne '' -or $script:q.image -ne '') {
        $imgs = @()
        for ($i = 0; $i -lt $opts.Count; $i++) {
            $v = ''; if ($script:q.optionImages.ContainsKey($i)) { $v = [string]$script:q.optionImages[$i] }
            $imgs += $v
        }
        # 图形推理这类「选项在图里」的题：补 A~D 占位，保证 App 里能作答
        if ($opts.Count -eq 0 -and $script:q.image -ne '') {
            $opts = @('（见图 A）', '（见图 B）', '（见图 C）', '（见图 D）')
            $imgs = @('', '', '', '')
        }
        [void]$script:cur.questions.Add([pscustomobject]@{
                stem              = $stem
                options           = $opts
                material          = $script:q.material
                sharedImages      = @($script:q.sharedImages)
                answer            = -1
                answerLetter      = ''
                analysis          = ''
                status            = 'needs_fix'
                optionsIncomplete = ($opts.Count -lt 4)
                imagePath         = $script:q.image
                optionImages      = $imgs
            })
    }
    $script:q = $null
}

$inToc = $false
$matRe = [regex]'^\s*【?材料[一二三四五六七八九十\d]{0,3}】?\s*[:：]?\s*$'
$materialText = ''
$materialImages = @()
$inMaterial = $false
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

    if (-not $inMaterial -and $matRe.IsMatch($l)) {
        $inMaterial = $true; $materialText = ''; $materialImages = @()
        continue
    }
    if ($inMaterial) {
        if ($qMdRe.IsMatch($l) -or $qPlainRe.IsMatch($l)) { $inMaterial = $false }
        else {
            $im = [regex]::Match($l, '!\[[^\]]*\]\(([^)\s]+)\)')
            if ($im.Success) { $materialImages += $im.Groups[1].Value }
            $plain = ($l -replace '!\[[^\]]*\]\([^)\s]+\)', '').Trim()
            if ($plain) { $materialText = if ($materialText) { $materialText + "`n" + $plain } else { $plain } }
            continue
        }
    }

    $m = $qMdRe.Match($l)
    if (-not $m.Success) { $m = $qPlainRe.Match($l) }
    if ($m.Success) {
        Flush-Question
        $script:q = [pscustomobject]@{
            stem         = New-Object System.Collections.ArrayList
            options      = New-Object System.Collections.ArrayList
            image        = ''
            optionImages = @{}
            material     = $materialText
            sharedImages = @($materialImages)
        }
        if ($m.Groups[2].Value.Trim()) { [void]$script:q.stem.Add($m.Groups[2].Value.Trim()) }
        continue
    }
    if ($null -eq $script:q) { continue }

    # 图片：占一行时挂到题干/当前选项；行内图片抽出来，文字保留
    $imgOnly = [regex]::Match($l, '^!\[[^\]]*\]\(([^)\s]+)\)$')
    if ($imgOnly.Success) {
        if ($script:q.options.Count -gt 0) { $script:q.optionImages[$script:q.options.Count - 1] = $imgOnly.Groups[1].Value }
        elseif (-not $script:q.image) { $script:q.image = $imgOnly.Groups[1].Value }
        continue
    }
    $inlineImgs = [regex]::Matches($l, '!\[[^\]]*\]\(([^)\s]+)\)')
    foreach ($im in $inlineImgs) {
        if ($script:q.options.Count -gt 0) { $script:q.optionImages[$script:q.options.Count - 1] = $im.Groups[1].Value }
        elseif (-not $script:q.image) { $script:q.image = $im.Groups[1].Value }
    }
    $l = ($l -replace '!\[[^\]]*\]\([^)\s]+\)', '').Trim()
    if ($l -eq '') { continue }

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
