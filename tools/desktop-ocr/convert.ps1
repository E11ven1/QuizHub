param(
    [Parameter(Mandatory = $true)][string]$Path,
    [string]$OutDir = 'D:\QuizHub\题库'
)

# 一条命令把源文件转成「可直接导入 App 的题库 JSON」。
#
#   .\convert.ps1 -Path "D:\题库\某书.md"
#   .\convert.ps1 -Path "D:\题库\某书.pdf"
#
# 自动判断：
#   · md + 题答合一 / 题答分册 → 解析题目、合并答案、图片内联
#   · pdf → OCR 分页 → 题库（带图片裁切）
# 产物：<OutDir>\<原文件名>.json（图片已内联，App 直接导入）
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path

if (-not (Test-Path $Path)) { throw "找不到文件：$Path" }
if (-not (Test-Path $OutDir)) { New-Item -ItemType Directory -Force -Path $OutDir | Out-Null }

$item = Get-Item $Path
$base = [System.IO.Path]::GetFileNameWithoutExtension($item.Name)
$work = Join-Path $env:TEMP ("qh_convert_" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $work | Out-Null

try {
    if ($item.Extension -ieq '.md') {
        $text = Get-Content $item.FullName -Raw -Encoding UTF8
        $qanda = ($base -match '题答合一') -or ($text -match '^\*\*【例' -and $text -match '参考答案')

        $qjson = Join-Path $work 'questions.json'
        if ($qanda) {
            Write-Host "· 识别为「题答合一」结构"
            & (Join-Path $here 'md2bank-qanda.ps1') -Md $item.FullName -Out $qjson
        }
        else {
            Write-Host "· 识别为「题目 / 答案分册」结构"
            & (Join-Path $here 'md2bank.ps1') -Md $item.FullName -Out $qjson
            # 找同目录下的答案分册
            $ansName = $base -replace '（题目合订）', '（答案合订）' -replace '\(题目合订\)', '（答案合订）'
            $ansPath = Join-Path $item.DirectoryName ($ansName + '.md')
            if ((Test-Path $ansPath) -and $ansPath -ne $item.FullName) {
                Write-Host "· 合并答案：$([System.IO.Path]::GetFileName($ansPath))"
                $merged = Join-Path $work 'merged.json'
                & (Join-Path $here 'merge-answers.ps1') -Bank $qjson -Answers $ansPath -Out $merged
                $qjson = $merged
            }
            else {
                Write-Host "· 没找到答案分册，输出的题库没有答案（导入后可在 App 里补）"
            }
        }

        $final = Join-Path $OutDir ($base + '.json')
        & (Join-Path $here 'embed-images.ps1') -Json $qjson -Out $final
        Write-Host "完成：$final"
        $final
    }
    elseif ($item.Extension -ieq '.pdf') {
        Write-Host "· PDF：先 OCR 再解析"
        $dump = Join-Path $work 'ocr.txt'
        $json = Join-Path $work 'book.json'
        & (Join-Path $here 'ocr2json.ps1') -Pdf $item.FullName -Out $json -Dump $dump
        $final = Join-Path $OutDir ($base + '.json')
        Copy-Item $json $final -Force
        Write-Host "完成：$final"
        $final
    }
    else {
        throw "只支持 .md / .pdf，收到 $($item.Extension)"
    }
}
finally {
    Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
}
