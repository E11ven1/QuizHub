# 导入诊断报告格式（quizhub-diagnostic/1）

「题库 → 书名 ⋮ → 导出诊断报告」生成，文件名 `<书名>-诊断.json`。
和标准题库 JSON 一一对应（book → groups → questions），但多了**统计、体检、问题清单**，用来判断"这本书导进来到底能不能用"。

## 和标准题库 JSON 的关系

| 标准题库 JSON（导入用） | 诊断报告（分析用） |
| --- | --- |
| `title` | `book.title` |
| `groups[].name` | `groups[].name`（同名字段，可直接对照） |
| `groups[].questions[]` | 不重复正文，只给 `issues[]` 里的定位（题序 ord / 组名 / 题干前 30 字） |
| `answerLetter` / `options` | `stats` 里聚合（缺答案率、四选项率、答案越界数），逐题明细进 `issues` |

**为什么这样设计**：诊断文件只关心"哪里不对"，不搬运题干全文，所以同样 269 题的书，完整 JSON 271 KB、诊断文件 82 KB。

## 结构

```json
{
  "format": "quizhub-diagnostic/1",
  "generatedAt": "2026-12-05 21:46:04",
  "app": { "versionName": "1.1.0-test20", "versionCode": 29 },
  "book": { "id": 4, "title": "…", "groups": 15, "questions": 269, "kind": "practice" },
  "stats": {
    "answersMissing": 269, "answersMissingPct": 100,
    "answerOutOfRange": 0,
    "optionsLt4": 11, "optionsLt4Pct": 4,
    "optionsLe2": 2,
    "emptyStem": 0,
    "avgOptions": "4.19",
    "duplicateStemPrefix": 0,
    "questionsWithImage": 0,
    "questionsWithMaterialImage": 0,
    "multiChoice": 0
  },
  "groups": [ { "index": 1, "name": "第 1 组", "questions": 18, "answersMissing": 18, "optionsLt4": 0 } ],
  "issues": {
    "missingAnswer":    [ { "kind": "missing_answer", "ord": 1, "group": "第 1 组", "stem": "…", "options": 4, "answer": -1, "hasImage": false } ],
    "optionsIncomplete":[ { "kind": "options_incomplete", "ord": 5, "group": "第 1 组", "stem": "…", "options": 3, "answer": 2, "hasImage": false } ]
  },
  "checks": [
    { "name": "答案覆盖率", "value": "0%", "level": "bad", "hint": "答案全的题才能自动判分" },
    { "name": "四选项占比", "value": "96%", "level": "ok", "hint": "选项不全的题做题时看不出缺什么" }
  ],
  "hints": [ "…" ]
}
```

## 怎么看（四个体检项）

| 指标 | 健康线 | 不达标说明什么 | 该动哪里 |
| --- | --- | --- | --- |
| `answersMissingPct` | < 5% | 答案页没被认出 / 书本身没答案 | 补答案（PDF/图片识别）；对无答案书属正常 |
| `optionsLt4Pct` | < 10% | 选项被吞进题干或下一题 | 切题规则（行首字母 / 行内粘连） |
| `answerOutOfRange` | 0 | 答案字母超过选项数 | 选项漏了一行，或被误切 |
| `emptyStem` | 0 | 切题错位，题干被切走 | 题号识别 |
| `avgOptions` | ≈ 4.0 | 小于 3.5 说明选项成片丢失 | 同上 |
| `duplicateStemPrefix` | ≤ 题数/20 | 同一段被切成两次 | 题号识别 / 分组 |

## 实际案例（27国考言语题本，同一本书两次导入）

| 指标 | 旧解析导入 | 新解析导入（test19 之后） |
| --- | --- | --- |
| 题数 | 269 | 269 |
| 选项 < 4 | 238（88%） | **11（4%）** |
| 选项 ≤ 2 | 7 | **2** |
| 平均选项数 | 3.20 | **4.19** |
| 答案 | 154 缺 + 23 越界 | 269 缺（书本身没答案页） |

结论：选项问题已经解决；这本书剩下的唯一问题是**没有答案**，用「补答案 → 从 PDF/图片识别」补即可。

## 排查建议

1. 先看 `checks` 哪一项 `bad`
2. 看 `issues` 前 5 条，把 `stem` 拿去原 PDF 搜索，确认是"切题"还是"OCR"
3. 若是 `options_incomplete` 集中在前几组 → 多半是某页版式特殊，重新 OCR 该页即可
4. 改完规则重跑同一本书，对比两次诊断的 `stats` 即可验证改动是否有效
