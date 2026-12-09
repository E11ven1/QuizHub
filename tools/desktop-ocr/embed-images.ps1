param(
    [Parameter(Mandatory = $true)][string]$Json,
    [string]$Out = '',
    [switch]$InPlace
)

# 把题库 JSON 里的网络图片下载后内联成 data: URI。
# 这样 JSON 自带图片，导入 App 就能直接显示，不依赖网络。
#
#   .\embed-images.ps1 -Json "D:\书.json"                 # 输出 书.img.json
#   .\embed-images.ps1 -Json "D:\书.json" -InPlace        # 原地替换
$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Json)) { throw "找不到文件：$Json" }
if (-not $Out) {
    $Out = if ($InPlace) { $Json } else { [System.IO.Path]::ChangeExtension($Json, '.img.json') }
}

$text = Get-Content $Json -Raw -Encoding UTF8
$root = $text | ConvertFrom-Json

$script:hasDrawing = $false
try { Add-Type -AssemblyName System.Drawing; $script:hasDrawing = $true } catch { }

$cache = @{}
$ok = 0; $fail = 0

function Get-DataUri([string]$url) {
    if ([string]::IsNullOrWhiteSpace($url)) { return '' }
    if ($url.StartsWith('data:')) { return $url }
    if (-not ($url -match '^https?://')) { return $url }
    if ($script:cache.ContainsKey($url)) { return $script:cache[$url] }
    try {
        $wc = New-Object System.Net.WebClient
        $wc.Headers.Add('User-Agent', 'Mozilla/5.0 QuizHub')
        $bytes = $wc.DownloadData($url)
        if ($bytes.Length -le 0) { throw '空响应' }
        $mime = 'image/jpeg'
        if ($url -match '\.png') { $mime = 'image/png' }
        # 太大就缩到 1200px 转 JPEG，避免 JSON 膨胀到几十 MB
        if ($bytes.Length -gt 260KB -and $script:hasDrawing) {
            try {
                $ms = New-Object System.IO.MemoryStream(,$bytes)
                $src = [System.Drawing.Image]::FromStream($ms)
                $max = [Math]::Max($src.Width, $src.Height)
                if ($max -gt 1200) {
                    $k = 1200.0 / $max
                    $w = [int]($src.Width * $k); $h = [int]($src.Height * $k)
                    $bmp = New-Object System.Drawing.Bitmap($w, $h)
                    $gfx = [System.Drawing.Graphics]::FromImage($bmp)
                    $gfx.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
                    $gfx.DrawImage($src, 0, 0, $w, $h)
                    $outMs = New-Object System.IO.MemoryStream
                    $bmp.Save($outMs, [System.Drawing.Imaging.ImageFormat]::Jpeg)
                    $bytes = $outMs.ToArray()
                    $mime = 'image/jpeg'
                    $gfx.Dispose(); $bmp.Dispose(); $src.Dispose(); $ms.Dispose(); $outMs.Dispose()
                }
            } catch { }
        }
        $uri = 'data:' + $mime + ';base64,' + [Convert]::ToBase64String($bytes)
        $script:cache[$url] = $uri
        $script:ok++
        return $uri
    } catch {
        $script:fail++
        $script:cache[$url] = ''
        return ''
    }
}

foreach ($g in $root.groups) {
    foreach ($q in $g.questions) {
        if ($q.PSObject.Properties.Name -contains 'imagePath' -and $q.imagePath) {
            $q.imagePath = Get-DataUri $q.imagePath
        }
        if ($q.PSObject.Properties.Name -contains 'optionImages' -and $q.optionImages) {
            for ($i = 0; $i -lt $q.optionImages.Count; $i++) {
                $q.optionImages[$i] = Get-DataUri $q.optionImages[$i]
            }
        }
    }
}

($root | ConvertTo-Json -Depth 12 -Compress:$false) | Set-Content $Out -Encoding UTF8
$size = [math]::Round((Get-Item $Out).Length / 1MB, 1)
Write-Host ("图片内联完成：成功 {0} 张，失败 {1} 张，输出 {2}（{3} MB）" -f $ok, $fail, $Out, $size)
