param(
    [Parameter(Mandatory = $true)][string]$Pdf,
    [Parameter(Mandatory = $true)][string]$Out,
    [int]$Scale = 2200,
    [int]$From = 1,
    [int]$To = 0
)

# 电脑端 OCR：PDF 逐页渲染 -> Windows 自带中文识别 -> 输出与手机端一致的 ===PAGE=== 分页文本
# 依赖只有 Windows 自带的 Windows.Data.Pdf 与 Windows.Media.Ocr（语言包 zh-Hans-CN）。
# 用法：.\ocr-pages.ps1 -Pdf "D:\书.pdf" -Out "D:\ocr_pages.txt" [-Scale 2200] [-From 1] [-To 0]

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

$file = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($Pdf)) ([Windows.Storage.StorageFile])
$doc = Await ([Windows.Data.Pdf.PdfDocument]::LoadFromFileAsync($file)) ([Windows.Data.Pdf.PdfDocument])
$total = $doc.PageCount
$first = [Math]::Max(1, $From)
$last = if ($To -le 0) { $total } else { [Math]::Min($To, $total) }
Write-Host "PDF pages: $total, OCR $first..$last, width $Scale"

$sb = New-Object System.Text.StringBuilder
$sw = [System.Diagnostics.Stopwatch]::StartNew()
for ($i = $first; $i -le $last; $i++) {
    $page = $doc.GetPage($i - 1)
    $stream = New-Object Windows.Storage.Streams.InMemoryRandomAccessStream
    $opts = New-Object Windows.Data.Pdf.PdfPageRenderOptions
    $opts.DestinationWidth = $Scale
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
    $tol = [Math]::Max(8, $Scale * 0.006)
    $rows = @()
    foreach ($it in ($items | Sort-Object Top, Left)) {
        if ($rows.Count -gt 0 -and [Math]::Abs($it.Top - $rows[-1].Top) -le $tol) {
            $rows[-1].Parts += $it
        }
        else {
            $rows += [pscustomobject]@{ Top = $it.Top; Parts = @($it) }
        }
    }
    $lineList = @()
    foreach ($row in $rows) {
        $parts = @($row.Parts | Sort-Object Left | ForEach-Object { $_.Text })
        $lineList += (($parts -join ' ').Trim())
    }
    $pageText = ($lineList -join "`n")
    [void]$sb.AppendLine('===PAGE===')
    [void]$sb.AppendLine($pageText.Trim())

    $bmp.Dispose()
    $stream.Dispose()
    $page.Dispose()

    if ($i % 10 -eq 0 -or $i -eq $last) {
        $min = [int]$sw.Elapsed.TotalMinutes
        $sec = [int]($sw.Elapsed.TotalSeconds % 60)
        Write-Host ("  done {0}/{1} ({2:00}:{3:00})" -f $i, $last, $min, $sec)
    }
}
$sb.ToString() | Set-Content -Path $Out -Encoding UTF8
Write-Host "written: $Out"
