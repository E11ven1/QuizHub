param(
    [Parameter(Mandatory = $true)][string]$Bank,
    [Parameter(Mandatory = $true)][string]$Answers,
    [string]$Out = ''
)

# 把「答案合订」合并进题库 JSON
#
#   .\merge-answers.ps1 -Bank 题目.json -Answers 答案.md [-Out 已配答案.json]
#
# 答案格式（按节）：
#   ## **逻辑填空高分必刷难题（一）**
#   1—5 ADBDC
#   6—10 ABCAA
#   11—15 DAADA
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Bank)) { throw "找不到题库：$Bank" }
if (-not (Test-Path $Answers)) { throw "找不到答案：$Answers" }
if (-not $Out) { $Out = [System.IO.Path]::ChangeExtension($Bank, '.answered.json') }

$book = Get-Content $Bank -Raw -Encoding UTF8 | ConvertFrom-Json
$lines = Get-Content $Answers -Encoding UTF8

$secRe = [regex]'^##\s+\*{0,2}(.+?)\*{0,2}\s*$'
$rangeRe = [regex]'^\s*(\d{1,3})\s*[—\-~至一]\s*(\d{1,3})\s*[:：]?\s*([A-Ha-h]{1,20})\s*$'
$singleRe = [regex]'^\s*(\d{1,3})\s*[.、：:]?\s*[\s\u3000]+([A-Ha-h])\s*$'

$sections = [ordered]@{}
$cur = $null
foreach ($raw in $lines) {
    $l = ($raw -replace '^\uFEFF', '').Trim()
    if ($l -eq '') { continue }
    if ($l -match '^#\s') { continue }
    if ($secRe.IsMatch($l)) {
        $name = $secRe.Match($l).Groups[1].Value.Trim()
        if ($name -eq '目录') { continue }
        $cur = $name
        if (-not $sections.Contains($cur)) { $sections[$cur] = @{} }
        continue
    }
    if ($null -ne $cur) {
        $sm = $singleRe.Match($l)
        if ($sm.Success) {
            $sections[$cur][[int]$sm.Groups[1].Value] = $sm.Groups[2].Value.ToUpper()
            continue
        }
    }
    $m = $rangeRe.Match($l)
    if ($m.Success -and $null -ne $cur) {
        $from = [int]$m.Groups[1].Value
        $to = [int]$m.Groups[2].Value
        $letters = $m.Groups[3].Value.ToUpper()
        for ($k = 0; $k -lt $letters.Length; $k++) {
            $num = $from + $k
            if ($num -gt $to) { break }
            $sections[$cur][$num] = $letters[$k]
        }
    }
}

function Normalize([string]$s) {
    return ($s -replace '[\s\*（(）)【】\[\]]', '' -replace '高分必刷难题', '')
}

$filled = 0; $missing = 0; $matchedGroups = 0
$answerKey = [ordered]@{}
foreach ($g in $book.groups) {
    $key = (Normalize $g.name)
    $secName = $null
    foreach ($k in $sections.Keys) { if ((Normalize $k) -eq $key) { $secName = $k; break } }
    if ($null -eq $secName) { continue }
    $matchedGroups++
    $map = $sections[$secName]
    $answerKey[$g.name] = [ordered]@{}
    for ($i = 0; $i -lt @($g.questions).Count; $i++) {
        $num = $i + 1
        $q = $g.questions[$i]
        if ($map.ContainsKey($num)) {
            $letter = $map[$num]
            $idx = [int][char]$letter - [int][char]'A'
            if ($idx -ge 0 -and $idx -lt @($q.options).Count) {
                $q.answer = $idx
                $q.answerLetter = $letter
                $q.status = 'normal'
                $filled++
            }
            else { $missing++ }
        }
        else { $missing++ }
    }
}

($book | ConvertTo-Json -Depth 8) | Set-Content $Out -Encoding UTF8
$keyFile = [System.IO.Path]::ChangeExtension($Out, '.answers.json')
([pscustomobject]@{ title = $book.title; sections = $answerKey } | ConvertTo-Json -Depth 6) |
    Set-Content $keyFile -Encoding UTF8

Write-Host ("匹配分组 {0}/{1}  已填答案 {2} 题  缺 {3} 题" -f $matchedGroups, @($book.groups).Count, $filled, $missing)
Write-Host "题库：$Out"
Write-Host "答案映射：$keyFile"
