# 电脑端 OCR → 题库 JSON

把矢量/扫描版 PDF 在电脑上识别成题库 JSON，格式与 App 内置的 `seed_bank.json` 完全一致，手机导入即可用。

```
PDF ──(Windows 自带 PDF 渲染)──> 每页图片 ──(Windows 自带中文 OCR)──> 分页文本
      ──(与 App 同一套 Kotlin 解析器)──> 题库 JSON
```

## 依赖

| 依赖 | 说明 |
| --- | --- |
| Windows 10 / 11 | 用系统自带的 `Windows.Data.Pdf` 渲染、`Windows.Media.Ocr` 识别，**不用装 Python / Tesseract / 浏览器** |
| 中文 OCR 语言包 | 设置 → 时间和语言 → 语言 → 中文（简体）→ 语言选项 → 光学字符识别（一般已装） |
| Java 17+ | 解析器是 Kotlin 编译的 jar；有 `JAVA_HOME` 或 PATH 里有 `java` 即可 |

## 用法

### 最简：拖进去就行

把 PDF 文件**拖到 `转换.bat` 上**（或双击 `转换.bat` 后粘贴 PDF 路径），等它跑完：

- 同目录会生成同名 `.json`（例如 `资料分析300题.json`）
- 把 JSON 传到手机 → App「题库 → ＋ → 题库文件」→ 选中它 → 确认导入

### 命令行

```powershell
cd tools\desktop-ocr
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force

# 一条命令：PDF -> JSON（JSON 默认生成在 PDF 同目录）
.\ocr2json.ps1 -Pdf "D:\刷题\20260622-资料分析300题（2027）.pdf"

# 指定输出和书名
.\ocr2json.ps1 -Pdf "D:\书.pdf" -Out "D:\书.json" -Title "资料分析300题" -Scale 2400
```

分两步跑也可以（便于复用 OCR 结果）：

```powershell
.\ocr-pages.ps1 -Pdf "D:\书.pdf" -Out "D:\书.ocr.txt"
java -jar quizhub-booktool.jar "D:\书.ocr.txt" "D:\书.json" "书名"
```

## 参数

| 参数 | 默认 | 说明 |
| --- | --- | --- |
| `-Pdf` | 必填 | 源 PDF |
| `-Out` | PDF 同目录同名 `.json` | 输出题库文件 |
| `-Title` | PDF 文件名 | 题库标题（App 里显示的名字） |
| `-Scale` | 2200 | 渲染宽度（像素）。小字/表格密时用 2400~2600，慢一点但更准 |
| `-Passes` | 1 | 每页识别几遍（2 = 再放大 18% 认一遍，两遍的行取并集）。密排版建议 2，慢一倍 |
| `-Rect` | 整页 | 只识别页面上某一块：`"x,y,w,h"`，取值 0~1。比如 `0.0,0.0,1.0,0.62` 只认上 62%，把页脚二维码/说明整块跳掉 |
| `-KeepOcr` | 关 | 保留中间的分页文本 `*.ocr.txt`，方便排查 |

### 跳过二维码 / 页脚说明 / 只识别某块

- 二维码和图标的杂字（`凵辶见`、`回 ．`）会被丢弃：非字母数字占比 >60% 的行不要
- `打开粉笔APP…`、`扫一扫`、`扫描二维码` 这类注解行直接过滤
- 还想更保险，可以把正文区域写死：
  ```powershell
  .\ocr2json.ps1 -Pdf "D:\书.pdf" -Rect "0.0,0.0,1.0,0.62" -Passes 2
  ```
  （`-Rect` 目前只走 `ocr-pages.ps1`；`ocr2json.ps1` 也接受同名参数并透传）

## 产出的 JSON 长什么样

```json
{
  "title": "资料分析300题",
  "sourcePages": 105,
  "groups": [
    {
      "name": "资料分析高分训练第一场·第一组",
      "questions": [
        {
          "stem": "2023年1—11月，G省社会消费品零售额约为多少万亿元？",
          "options": ["4.34", "4.43", "4.54", "4.63"],
          "answer": 0,
          "answerLetter": "A",
          "analysis": "",
          "status": "normal",
          "optionsIncomplete": false
        }
      ]
    }
  ]
}
```

- `groups[].name`：按书里的目录/章节/场次自动命名（`第一场·第一组`、`第一部分 · 专项刷题一 逻辑判断`）
- `answer` 是选项下标（A=0），`answerLetter` 给只认字母的工具用，两者 App 都认
- `status` = `needs_fix` 表示缺答案或缺选项，App 里会标「待修正」，不影响导入

## 导入手机

1. 把 `.json` 传到手机（QQ / 微信 / 数据线）
2. App：**题库 → ＋ 导入题库 → 导入题库文件 → 选择文件**
3. 预览页可改名、选分类、选分组方式（按目录 / 目录+每组N题 / 固定题数），确认导入

## 和手机端 OCR 的关系

- 同一套解析器（`app/src/main/java/.../data` 下的 `Parser`、`PdfBook`），所以分组、题号容错、答案回填规则完全一致
- 不同点：电脑端用 Windows OCR，通常比手机端 ML Kit 更准、更快；且不占手机流量和电量
- 电脑端不带图：JSON 里没有材料图/选项图，图形题会落成「A/B/C/D 占位选项 + 待修正」；
  需要图的书建议还是用手机端 PDF 导入（会自动裁材料图与选项图）

## 常见问题

| 现象 | 处理 |
| --- | --- |
| `no Chinese OCR language pack` | 按上面「依赖」装中文 OCR 语言包 |
| 题量偏少 / 分组乱 | 把 `-Scale` 调到 2400~2600 重跑；仍不对时保留 `-KeepOcr`，看 `*.ocr.txt` 里题号行是否被识别 |
| 全部堆成「未分组」 | 多半是书名页/目录页字符太乱；先确认 `*.ocr.txt` 里有「第X场 / 专项刷题」这类标题 |
| 想改解析规则 | 改 App 里的 `Parser.kt` / `PdfBook.kt`，然后删掉 `tools\.desktop-ocr\.lib` 与 `quizhub-booktool.jar`，重跑 `build-jar.ps1` |

## 维护者：重新打包 jar

```powershell
.\build-jar.ps1
```

脚本会把 `Parser.kt`、`Models.kt`、`TextCleaner.kt`、`PdfBook.kt`、`PdfText.kt` 与 `BookMain.kt`
一起编译，并把 Kotlin 标准库打进同一个 jar（约 1.8 MB）。依赖 JDK 17 与本机 Gradle 缓存里的 Kotlin 编译器。
