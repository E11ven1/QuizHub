# 目录说明（FOLDERS）

> 说明当前仓库里**每个目录/文件是做什么的**。层级保持不变，只是加说明，方便后续继续开发。

## 顶层

```
QuizHub/
├── app/            Android 应用模块（全部代码与资源）
├── docs/           文档、截图、开发日志
├── keystore/       测试签名与签名配置（不提交到 Git）
├── dist/           打包产物（APK，可选提交小体积说明）
├── gradle/         Gradle Version Catalog 与 wrapper
├── gradlew / gradlew.bat / settings.gradle.kts / build.gradle.kts / gradle.properties
├── README.md       项目说明（GitHub 首页）
├── LICENSE         开源协议（MIT）
└── .gitignore      忽略规则
```

---

## app/ — 应用模块

```
app/
├── build.gradle.kts      模块构建脚本（签名、依赖、编译配置）
├── proguard-rules.pro    Release 混淆规则（当前 minify 关闭）
└── src/main/
    ├── AndroidManifest.xml
    ├── assets/seed_bank.json        内置示例题库（600 题）
    ├── java/com/quizhub/app/
    │   ├── MainActivity.kt          底部 4 Tab、导航栈、系统栏 insets、文件选择器
    │   ├── QuizHubApp.kt            初始化 DB / PDF 引擎 / 主题
    │   ├── data/                    数据与纯逻辑层
    │   │   ├── Db.kt                SQLiteOpenHelper（8 表 + 事务 + 版本迁移 v1→v3）
    │   │   ├── Models.kt            领域模型（Book/Question/Session/Wrong…）
    │   │   ├── Model.kt             业务 CRUD、级联删除、原子作答、导入、补答案
    │   │   ├── Rules.kt             判分 / 看答案时机 / 错题演进（纯函数）
    │   │   ├── Stats.kt             统计聚合（纯函数）
    │   │   ├── Parser.kt            文本 → 题目（题号/选项/答案/解析）
    │   │   ├── BankJson.kt          题库 JSON 解析 / 生成
    │   │   ├── PdfText.kt           pdfbox：文字层探测、按页文本、书签目录
    │   │   ├── PdfBook.kt           整本 PDF → 题库（目录分组 + 答案表回填）
    │   │   ├── PdfOcr.kt            矢量 PDF：渲染 + OCR + 行重组
    │   │   ├── Ocr.kt               ML Kit 中文离线识别（按线程复用）
    │   │   ├── Backup.kt            整库备份导出 / 恢复
    │   │   └── Seed.kt              内置示例题库加载
    │   └── ui/                      UI 层
    │       ├── Colors.kt            语义色板（values / values-night）
    │       ├── Ui.kt                组件库（卡片、chip、分段控件、弹窗、空状态…）
    │       ├── Nav.kt               Screen 基类 + 导航栈 + Tab 切换
    │       ├── CategoryPicker.kt    两级分类选择弹窗
    │       ├── Images.kt            题目配图的存取与解码
    │       ├── BarChartView.kt      柱状图（近 7 天题量）
    │       ├── LineChartView.kt     折线图（近 7 天正确率）
    │       ├── PieChartView.kt      环形饼图（答题构成）
    │       └── screens/             页面
    │           ├── HomeScreen.kt        刷题首页（含考试专栏入口）
    │           ├── ExamScreen.kt        考试专栏（选题库 + 倒计时）
    │           ├── GroupsScreen.kt      选组 + 看答案时机
    │           ├── QuizScreen.kt        答题（含考试倒计时/自动交卷）
    │           ├── ResultScreen.kt      交卷结果
    │           ├── BankScreen.kt        题库（两级分类）
    │           ├── ImportScreen.kt      导入（PDF/图片/文本/JSON + OCR）
    │           ├── ImportedScreen.kt    导入完成
    │           ├── BookScreen.kt        书详情（分组）
    │           ├── QListScreen.kt       题目列表
    │           ├── EditScreen.kt        题目编辑（含配图）
    │           ├── AnswerFillerScreen.kt 补答案
    │           ├── WrongScreen.kt       错题本
    │           ├── WrongDetailScreen.kt 错题详情
    │           ├── StatsScreen.kt       统计（图表）
    │           ├── QStatScreen.kt       单题统计
    │           ├── SettingsScreen.kt    设置（主题/阈值/备份）
    │           └── BookOps.kt           书本操作菜单（公共）
    └── res/
        ├── values/          颜色、主题、字符串（浅色）
        ├── values-night/    深色色板
        ├── drawable*/       图标、背景、启动图
        ├── layout/          activity_main.xml（唯一 XML 布局，其余为程序化 UI）
        ├── mipmap-*/        启动图标（含自适应图标）
        └── xml/             备份规则
```

---

## docs/ — 文档

```
docs/
├── CHANGELOG.md          开发日志（每个版本改了什么、修了什么）
├── INTRO.md              功能详细介绍
├── FOLDERS.md            本文件（目录说明）
└── screenshots/          界面截图（历史存档，README 不再引用）
    ├── 01-home.png
    ├── 02-quiz-answer.png
    ├── 03-category.png
    ├── 04-stats-line.png
    ├── 05-stats-pie.png
    ├── 06-pdf-ocr.png
    ├── 07-image-question.png
    └── 08-book.png
```

## keystore/ — 签名（不提交）

```
keystore/
├── quizhub-release.jks          测试签名（RSA 2048，10000 天）
├── keystore.properties          签名密码（已在 .gitignore）
└── keystore.properties.example  模板，供他人参考
```

## dist/ — 产物

```
dist/
├── quizhub-1.0.0-test1-debug.apk     调试包
├── quizhub-1.0.0-test1-release.apk   签名 release 包
└── SHA256SUMS.txt                    校验值
```

## gradle/ — 构建配置

```
gradle/
├── libs.versions.toml     版本目录（AGP/Kotlin/依赖版本）
└── wrapper/               Gradle Wrapper（固定 8.9）
```

---

## 约定（继续开发时请遵守）

1. **UI 全部程序化构建**，只保留 `activity_main.xml`；新页面继承 `ui.Screen`，在 `Nav` 里 push
2. **颜色只从 `C.xxx(ctx)` 取**，不要硬编码，深色模式靠 `values-night` 自动切换
3. **数据库改动必须加迁移**（`Db.onUpgrade`），不能只改 `onCreate`
4. **写作答 + 演进错题必须在同一事务**（`Model.recordAnswer`）
5. **删除必须级联**（书/组/题删除时清理 attempt、wrong）
6. **大批量导入单事务**（`Model.importParsedBook`）
7. **OCR/PDF 解析等耗时任务放后台线程**，结果回主线程再动 UI
