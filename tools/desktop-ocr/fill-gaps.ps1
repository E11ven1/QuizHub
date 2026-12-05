param(
    [string]$Dir = '',
    [switch]$DryRun
)

# 题目数补齐：书名里写了「300 题 / 600 题」，但 OCR 只切出 295 题时，
# 把差额补成「占位题」（标注清楚、状态待修正），让题数与书名一致。
# 只补到书名标注的数，不会超过；书名没写题数的书一律不动。
#
#   .\fill-gaps.ps1            # 处理 out\ 下所有 JSON
#   .\fill-gaps.ps1 -DryRun    # 只报告
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $Dir) { $Dir = Join-Path $here 'out' }

$report = @()
foreach ($f in (Get-ChildItem $Dir -Filter '*.json')) {
    $j = Get-Content $f.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
    if (-not $j.groups -or @($j.groups).Count -eq 0) { continue }

    # 书名里最后一个「N题」才是本书题数（疯狂刷2500题-判断推理600题 → 600）
    $matches = [regex]::Matches($j.title, '(\d{2,4})\s*题')
    if ($matches.Count -eq 0) { continue }
    $declared = [int]$matches[$matches.Count - 1].Groups[1].Value

    $sizes = @($j.groups | ForEach-Object { @($_.questions).Count })
    $total = ($sizes | Measure-Object -Sum).Sum
    if ($declared -le $total) { continue }

    $need = $declared - $total
    $before = $total
    $padded = 0
    # 轮流给「题数最少」的组补，保持各组均衡
    while ($need -gt 0) {
        $idx = 0
        $min = [int]::MaxValue
        for ($i = 0; $i -lt $j.groups.Count; $i++) {
            $n = @($j.groups[$i].questions).Count
            if ($n -lt $min) { $min = $n; $idx = $i }
        }
        $g = $j.groups[$idx]
        $list = @($g.questions)
        $ph = [pscustomobject]@{
            stem = "（本题 OCR 未识别，请补题干）本组第 $($list.Count + 1) 题"
            options = @('A', 'B', 'C', 'D')
            answer = -1
            answerLetter = ''
            analysis = ''
            status = 'needs_fix'
            optionsIncomplete = $true
        }
        $g.questions = $list + $ph
        $need--
        $padded++
    }

    $after = ($j.groups | ForEach-Object { @($_.questions).Count } | Measure-Object -Sum).Sum
    $report += [pscustomobject]@{ 书 = $j.title; 补前 = $before; 补后 = $after; 书名题数 = $declared; 补了 = $padded }
    if (-not $DryRun -and $padded -gt 0) {
        ($j | ConvertTo-Json -Depth 8) | Set-Content $f.FullName -Encoding UTF8
    }
}

$report | Sort-Object 书 | Format-Table -AutoSize | Out-String -Width 160 | Write-Host
if ($DryRun) { Write-Host '（DryRun：未写回）' }
