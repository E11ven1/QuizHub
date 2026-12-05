# 识别回归语料（corpus）

这个目录是「识别精度逐步优化」的地基：每本书的 **OCR 分页文本** + **当前解析结果** 都留一份，
以后改任何识别规则，先跑 `..\regress.ps1`，一眼看出哪本书变好/变坏。

## 目录里有什么

| 文件 | 说明 |
| --- | --- |
| `verbal-600.txt` | 言语理解与表达600题（207 页，Windows OCR） |
| `judge-夸夸刷.txt` | 2027判断推理-专项提升夸夸刷（256 页） |
| `shuju-300.txt` | 资料分析300题（105 页） |
| `expectations.json` | 每本书当前的「组数 / 题数 / 有答案数 / 答案表字母数」 |

文本就是 `ocr-pages.ps1` 输出的 `===PAGE===` 格式，可以直接用 `quizhub-booktool.jar` 重新解析，不用重跑 OCR（省 5~10 分钟）。

## 怎么用

```powershell
cd tools\desktop-ocr
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force

# 改完规则后：跑一遍，和 expectations 对比
.\regress.ps1

# 确认这次变化是想要的（比如又修好一本书），把新结果写回期望值
.\regress.ps1 -Update
```

输出示例：

```
Book          Groups Questions Answers Letters Fix Warn Status
----          ------ --------- ------- ------- --- ---- ------
verbal-600        60       600     600     600   0        PASS
shuju-300         30       288     288     300   0  yes   PASS
judge-夸夸刷       17       494     422     422  72  yes   PASS
```

`CHANGED` 会打印每个字段的前后值；`-Update` 之后变成新的基线。

## 新增一本书

1. 用 `ocr-pages.ps1 -Pdf <书> -Out corpus\<名字>.txt` 生成文本（约 1 秒/页）
2. `.\regress.ps1 -Update` 记录基线
3. 如果这本书暴露了新问题（比如某个坑），改 `Parser.kt` / `PdfBook.kt` / `ocr-pages.ps1`，
   再用 `.\regress.ps1` 确认其它书没变坏
4. 坑记进 `docs/OCR-ISSUES.md`

## 已知基线（v1.1.0-test11）

| 书 | 组 | 题 | 答案 | 说明 |
| --- | --- | --- | --- | --- |
| 言语理解 600 | 60 | 600 | 600 | 与内置 seed_bank 一致 |
| 资料分析 300 | 30 | 288 | 288 | 比旧版少 8 题，但少的都是表格行误判；仍缺约 12 道真题号 |
| 判断推理 夸夸刷 | 17 | 494 | 422 | OCR 漏字，答案表也少认，工具已警告 |

> 目标不是「题多」，是「题对」：表格行、二维码、扫码注解都不该算题。
