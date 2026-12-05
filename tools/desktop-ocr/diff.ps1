param(
    [Parameter(Mandatory = $true)][string]$A,
    [Parameter(Mandatory = $true)][string]$B,
    [string]$Out = ''
)

# 对账：同一本书「电脑端 OCR」和「手机端导入」两条链路的结果差异
#
#   .\diff.ps1 -A pc.json -B phone.json [-Out diff.csv]
#
# 输出：两边题量/组数、逐题差异（只在一侧存在的题、答案不同、选项数不同）
$ErrorActionPreference = 'Stop'
$ja = Get-Content $A -Raw -Encoding UTF8 | ConvertFrom-Json
$jb = Get-Content $B -Raw -Encoding UTF8 | ConvertFrom-Json

function Flatten($j) {
    $rows = @()
    $gi = 0
    foreach ($g in $j.groups) {
        $gi++
        $qi = 0
        foreach ($q in $g.questions) {
            $qi++
            $key = ($q.stem -replace '[\s\p{P}]', '')
            if ($key.Length -gt 40) { $key = $key.Substring(0, 40) }
            $rows += [pscustomobject]@{
                Group = $g.name
                Index = $qi
                Key   = $key
                Stem  = $q.stem
                Answer = $q.answerLetter
                Options = @($q.options).Count
            }
        }
    }
    return $rows
}

$ra = Flatten $ja
$rb = Flatten $jb

$keyA = @{}; foreach ($r in $ra) { $keyA[$r.Key] = $r }
$keyB = @{}; foreach ($r in $rb) { $keyB[$r.Key] = $r }

$onlyA = $ra | Where-Object { -not $keyB.ContainsKey($_.Key) }
$onlyB = $rb | Where-Object { -not $keyA.ContainsKey($_.Key) }
$diffAns = @()
$diffOpt = @()
foreach ($r in $ra) {
    if (-not $keyB.ContainsKey($r.Key)) { continue }
    $o = $keyB[$r.Key]
    if ($r.Answer -and $o.Answer -and $r.Answer -ne $o.Answer) {
        $diffAns += [pscustomobject]@{ Key = $r.Key; Stem = $r.Stem; A = $r.Answer; B = $o.Answer }
    }
    if ($r.Options -ne $o.Options) {
        $diffOpt += [pscustomobject]@{ Key = $r.Key; Stem = $r.Stem; A = $r.Options; B = $o.Options }
    }
}

$aPages = $ja.sourcePages; $bPages = $jb.sourcePages
Write-Host ("A: {0}（{1} 页） {2} 组 / {3} 题" -f $ja.title, $aPages, @($ja.groups).Count, $ra.Count)
Write-Host ("B: {0}（{1} 页） {2} 组 / {3} 题" -f $jb.title, $bPages, @($jb.groups).Count, $rb.Count)
Write-Host ""
Write-Host ("只在 A：{0} 题   只在 B：{1} 题   答案不同：{2} 题   选项数不同：{3} 题" -f `
        $onlyA.Count, $onlyB.Count, $diffAns.Count, $diffOpt.Count)

if ($onlyA.Count -gt 0) {
    Write-Host "`n-- 只在 A 里（多半是 B 漏切） --"
    $onlyA | Select-Object -First 10 | ForEach-Object { "  [{0}] {1}" -f $_.Index, ($_.Stem -replace '\s+', ' ').Substring(0, [Math]::Min(30, $_.Stem.Length)) }
}
if ($onlyB.Count -gt 0) {
    Write-Host "`n-- 只在 B 里（多半是 A 多切/误切） --"
    $onlyB | Select-Object -First 10 | ForEach-Object { "  [{0}] {1}" -f $_.Index, ($_.Stem -replace '\s+', ' ').Substring(0, [Math]::Min(30, $_.Stem.Length)) }
}
if ($diffAns.Count -gt 0) {
    Write-Host "`n-- 答案不同（重点核对） --"
    $diffAns | Select-Object -First 10 | ForEach-Object { "  A={0} B={1}  {2}" -f $_.A, $_.B, ($_.Stem -replace '\s+', ' ').Substring(0, [Math]::Min(24, $_.Stem.Length)) }
}

if ($Out) {
    $csv = $diffAns | Select-Object Stem, A, B
    if ($csv) { $csv | Export-Csv -Path $Out -NoTypeInformation -Encoding UTF8; Write-Host "`n答案差异已写入：$Out" }
}
