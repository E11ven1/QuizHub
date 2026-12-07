param(
    [Parameter(Mandatory = $true)][string]$Pdf,
    [Parameter(Mandatory = $true)][string]$Out,
    [int]$Scale = 2200,
    [int]$From = 1,
    [int]$To = 0,
    [string]$Rect = '',
    [int]$Passes = 1,
    [int]$SkipHeader = 0,
    [int]$SkipFooter = 0
)

# 电脑端 OCR：PDF 逐页渲染 -> Windows 自带中文识别 -> 输出与手机端一致的 ===PAGE=== 分页文本
# 依赖只有 Windows 自带的 Windows.Data.Pdf 与 Windows.Media.Ocr（语言包 zh-Hans-CN）。
#
# 参数：
#   -Rect "0.05,0.10,0.90,0.60"  只识别页面上这一块（x,y,w,h 都是 0~1 的比例），默认整页
#   -Passes 2                    每页识别两遍（第二遍放大 18%），取文字更多的那一遍，减少漏字
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8
Add-Type -AssemblyName System.Runtime.WindowsRuntime

$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType = WindowsRuntime]
$null = [Windows.Data.Pdf.PdfDocument, Windows.Data.Pdf, ContentType = WindowsRuntime]
$null = [Windows.Graphics.Imaging.BitmapDecoder, Windows.Graphics.Imaging, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.InMemoryRandomAccessStream, Windows.Storage.Streams, ContentType = WindowsRuntime]
$null = [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType = WindowsRuntime]
$null = [Windows.Globalization.Language, Windows.Globalization, ContentType = WindowsRuntime]

$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
        $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
    })[0]
$asTaskAction = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
        $_.GetParameters()[0].ParameterType.FullName -eq 'Windows.Foundation.IAsyncAction'
    })[0]

function Await($op, $type) {
    $task = $asTaskGeneric.MakeGenericMethod($type).Invoke($null, @($op))
    $task.Wait(-1) | Out-Null
    return $task.Result
}
function AwaitAction($action) {
    $task = $asTaskAction.Invoke($null, @($action))
    $task.Wait(-1) | Out-Null
}

$lang = New-Object Windows.Globalization.Language 'zh-Hans-CN'
$engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromLanguage($lang)
if ($null -eq $engine) { throw 'no Chinese OCR language pack (Settings > Time & Language > Language > Chinese > OCR)' }

# 页面广告/二维码说明行的过滤：这类字不是题目内容
$noiseLine = [regex]'(打开\s*.*APP|扫一扫|扫描.*二维码|二维码|粉笔\s*APP|仅限.*学员|内部资料)'
# 纯符号/乱码行（二维码、图标被认成的杂字）比例过高时丢弃
function Test-Garbage([string]$line) {
    if ($line.Length -lt 2) { return $false }
    $good = 0
    foreach ($c in $line.ToCharArray()) {
        if ([char]::IsLetterOrDigit($c)) { $good++ }
    }
    return ($good -lt [Math]::Ceiling($line.Length * 0.4))
}

$rectParts = @()
if ($Rect) {
    $rectParts = $Rect.Split(',') | ForEach-Object { [double]($_ -as [string]) }
    if ($rectParts.Count -ne 4) { throw 'Rect 格式应为 "x,y,w,h"（0~1 的比例），例如 0.05,0.1,0.9,0.6' }
    $rx = [Math]::Max(0.0, [Math]::Min(1.0, $rectParts[0]))
    $ry = [Math]::Max(0.0, [Math]::Min(1.0, $rectParts[1]))
    $rw = [Math]::Max(0.05, [Math]::Min(1.0 - $rx, $rectParts[2]))
    $rh = [Math]::Max(0.05, [Math]::Min(1.0 - $ry, $rectParts[3]))
}

$file = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($Pdf)) ([Windows.Storage.StorageFile])
$doc = Await ([Windows.Data.Pdf.PdfDocument]::LoadFromFileAsync($file)) ([Windows.Data.Pdf.PdfDocument])
$total = $doc.PageCount
$first = [Math]::Max(1, $From)
$last = if ($To -le 0) { $total } else { [Math]::Min($To, $total) }
$passCount = [Math]::Max(1, [Math]::Min(4, $Passes))
Write-Host "PDF pages: $total, OCR $first..$last, width $Scale, passes $passCount"
if ($Rect) { Write-Host "region: x=$rx y=$ry w=$rw h=$rh" }

function Invoke-PageOcr($page, [int]$width, $rect) {
    $stream = New-Object Windows.Storage.Streams.InMemoryRandomAccessStream
    $opts = New-Object Windows.Data.Pdf.PdfPageRenderOptions
    $opts.DestinationWidth = $width
    if ($null -ne $rect) { $opts.SourceRect = $rect }
    AwaitAction ($page.RenderToStreamAsync($stream, $opts))
    $stream.Seek(0)
    $decoder = Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
    $bmp = Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
    $res = Await ($engine.RecognizeAsync($bmp)) ([Windows.Media.Ocr.OcrResult])
    $items = @()
    foreach ($line in $res.Lines) {
        $words = @($line.Words)
        if ($words.Count -eq 0) { continue }
        $r = $words[0].BoundingRect
        $text = (($words | ForEach-Object { $_.Text }) -join '')
        $items += [pscustomobject]@{ Top = [double]$r.Top; Left = [double]$r.Left; Text = $text }
    }
    $bmp.Dispose()
    $stream.Dispose()
    return $items
}

$sb = New-Object System.Text.StringBuilder
$sw = [System.Diagnostics.Stopwatch]::StartNew()
for ($i = $first; $i -le $last; $i++) {
    $page = $doc.GetPage($i - 1)
    $sourceRect = $null
    if ($Rect) {
        $sourceRect = New-Object Windows.Foundation.Rect(
            ($rx * $page.Size.Width), ($ry * $page.Size.Height),
            ($rw * $page.Size.Width), ($rh * $page.Size.Height))
    }

    # 多遍识别：按坐标对齐——同一「行 + 横向位置」只留文字最全的那份，不同遍漏认的行互相补。
    # 第 2 遍是放大渲染的，坐标要按倍率缩回第 1 遍的尺度才能对齐。
    $all = @()
    for ($p = 0; $p -lt $passCount; $p++) {
        $k = 1 + 0.18 * $p
        $w = [int]($Scale * $k)
        foreach ($it in (Invoke-PageOcr $page $w $sourceRect)) {
            $all += [pscustomobject]@{ Top = ($it.Top / $k); Left = ($it.Left / $k); Text = $it.Text }
        }
    }
    $all = @($all | Sort-Object Top, Left)
    $yTol = [Math]::Max(8, $Scale * 0.006)
    $xTol = [Math]::Max(12, $Scale * 0.01)
    $cells = @()
    foreach ($it in $all) {
        $placed = $false
        $key = ($it.Text -replace '[^\p{L}\p{N}]', '')
        for ($ci = 0; $ci -lt $cells.Count; $ci++) {
            $c = $cells[$ci]
            if ([Math]::Abs($it.Top - $c.Top) -le $yTol -and [Math]::Abs($it.Left - $c.Left) -le $xTol) {
                # 只有「同一句话的两种写法」才算重复；位置很靠近但内容不同的两段都要留
                $ck = ($c.Text -replace '[^\p{L}\p{N}]', '')
                if ($key -eq $ck -or $ck.Contains($key) -or $key.Contains($ck)) {
                    if ($it.Text.Length -gt $c.Text.Length) { $c.Text = $it.Text }
                    $placed = $true
                    break
                }
            }
        }
        if (-not $placed) { $cells += [pscustomobject]@{ Top = $it.Top; Left = $it.Left; Text = $it.Text } }
    }
    $best = @($cells)

    $tol = [Math]::Max(8, $Scale * 0.006)
    $rows = @()
    foreach ($it in ($best | Sort-Object Top, Left)) {
        if ($rows.Count -gt 0 -and [Math]::Abs($it.Top - $rows[-1].Top) -le $tol) {
            $rows[-1].Parts += $it
        }
        else {
            $rows += [pscustomobject]@{ Top = $it.Top; Parts = @($it) }
        }
    }
    $lineList = @()
    foreach ($row in $rows) {
        $text = ((@($row.Parts | Sort-Object Left | ForEach-Object { $_.Text })) -join ' ').Trim()
        if ($text -eq '') { continue }
        # Windows OCR 常把小数点认成间隔号：4·34 -> 4.34（题号 3·内容 不受影响，点在数字之间才换）
        $text = [regex]::Replace($text, '(?<=\d)·(?=\d)', '.')
        if ($noiseLine.IsMatch($text)) { continue }
        if (Test-Garbage $text) { continue }
        $lineList += $text
    }
    # 按版面位置裁掉每页开头/末尾的若干行（页眉页脚），借鉴 PyMuPDF 的做法
    if ($SkipHeader -gt 0 -or $SkipFooter -gt 0) {
        $from = [Math]::Min($SkipHeader, $lineList.Count)
        $to = $lineList.Count - [Math]::Min($SkipFooter, $lineList.Count - $from)
        if ($to -lt $from) { $to = $from }
        $lineList = @($lineList[$from..($to - 1)] | Where-Object { $_ })
    }
    $pageText = ($lineList -join "`n")
    [void]$sb.AppendLine('===PAGE===')
    [void]$sb.AppendLine($pageText.Trim())

    $page.Dispose()

    if ($i % 10 -eq 0 -or $i -eq $last) {
        $min = [int]$sw.Elapsed.TotalMinutes
        $sec = [int]($sw.Elapsed.TotalSeconds % 60)
        Write-Host ("  done {0}/{1} ({2:00}:{3:00})" -f $i, $last, $min, $sec)
    }
}
$sb.ToString() | Set-Content -Path $Out -Encoding UTF8
Write-Host "written: $Out"
