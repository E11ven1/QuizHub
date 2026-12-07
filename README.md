# QuizHub · 离线刷题

<p>
  <img alt="Platform" src="https://img.shields.io/badge/Platform-Android%2024%2B-3ddc84">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.21-7f52ff">
  <img alt="License" src="https://img.shields.io/badge/License-MIT-blue">
  <img alt="Version" src="https://img.shields.io/badge/Version-1.1.0--test27-orange">
  <a href="https://github.com/E11ven1/QuizHub"><img alt="GitHub" src="https://img.shields.io/badge/GitHub-E11ven1%2FQuizHub-181717"></a>
</p>

一个**完全离线**的个人刷题 App：把 PDF / 文本 / 图片题库导入手机，一题一屏练习、整组后统一看答案、自动收集错题、按考试模式限时模考、统计图表看进步。
数据全部存在本机 SQLite，**不联网、无账号、不申请任何权限**。

---

## 功能特性

### 刷题
- 首页：今日概览、继续上次练习、按分类筛选、**考试专栏**入口
- 三种看答案时机：**手动查看 / 每 N 题 / 整组做完**（默认整组，答题过程中不标对错）
- 一题一屏：进度、计时、答题卡跳题、上一题/下一题
- 答案揭示后才标红绿；可内联添加/编辑解析；长按题干直接进编辑
- 交卷后给正确率、用时、错题清单，可一键重做错题
- **继续下一组**：整组看完答案后直接进入同书下一组

### 考试专栏
- 导入时把题库设为「**考试题库**」，会在考试专栏里出现
- 自选倒计时（15/30/45/60/90 分钟或自定义 1–300 分钟）
- 考试中不显示对错，倒计时结束**自动交卷**；交卷后统一看答案解析
- 题目支持纯文字、带图（图形推理）混合

### 题库
- 一级 / **二级分类**，导入时可选分类，书本可移动分类
- **按目录分组**：自动识别 `第X部分 / 专项刷题N`，组名「一级 · 二级」；无目录时按题号重置切组，
  并用人眼能认的场次命名（`第一场 · 一`、`第一场 · 二`…）
- **材料题**：资料分析的一段表格/图表自动裁成图，挂到这一段的所有题上；一段多图时可左右滑动
- 分组管理、题目编辑（题干、选项、配图、答案、解析）
- **补答案**：逐题点选，或整段粘贴（`1.A 2.B` / `ABCDA…` / `1-5 ABCDA`）批量补
- 单本题库导出为 JSON

### 导入：四种通道 + OCR
| 通道 | 说明 |
| --- | --- |
| PDF（文字版） | 抽文字 → **按目录分组** → **末尾答案表**回填（支持 `1-5 ABCDA`、`1.A 2.B`、`(1) A`、`1 A`） |
| PDF（矢量/扫描） | 逐页渲染 → 离线 OCR → 同一套切题/答案逻辑，带进度与取消；自动裁材料图与图形题配图 |
| 图片 | 多选截图，ML Kit 中文 OCR 预填题干，自动识别「参考答案：B」 |
| 文本 / JSON | 粘贴文本或选择题库文件，非 JSON 自动回退按文本解析 |

> 切题容错（v1.1.0-test3 起）：题号紧贴正文（`1.2023年`）、分隔符被认错（`3,` `3・`）、
> 题号前有图标残字（`回微迴 3.`）都能认；小数、表格数字行、材料里的 `(1)` 条件句不会被误判成新题。

### 错题本 & 统计
- 错题按书筛选、记录错误次数/连对次数/笔记、重刷、移出
- 统计：双口径（刷题含重复 / 考试看首答）、近 7 天题量柱状图（带日期）、近 7 天正确率折线图、答题构成环形饼图、**按分类正确率与平均用时**、**按月汇总**、按题库正确率、最慢的题

### 其它
- 深色模式（跟随系统 / 浅色 / 深色），适配小米 / 红米 澎湃 OS（禁止系统强制反色、刘海屏、大字体）
- 进度实时落库：杀进程重进仍停在上次那题
- 备份导出 / 从备份恢复（整库 JSON）

---

## 技术栈

| 项 | 选择 |
| --- | --- |
| 语言 / UI | Kotlin 2.0.21 + 原生 View（程序化构建，无 XML 布局膨胀） |
| 构建 | Gradle 8.9 + AGP 8.7.3，compileSdk 35 / minSdk 24 |
| 存储 | SQLite（SQLiteOpenHelper，8 张表，单事务写入） |
| PDF | pdfbox-android（文字层、书签目录）+ Android PdfRenderer（矢量页渲染） |
| OCR | ML Kit 中文离线模型（text-recognition-chinese） |
| 图表 | 自绘 Canvas（柱状 / 折线 / 环形饼图），不引图表库 |

---

## 快速开始

环境：JDK 17、Android SDK（platform 35、build-tools 35）。

```bash
# 编译 Debug
./gradlew :app:assembleDebug

# 安装到设备
./gradlew :app:installDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

### 本机环境说明

- `gradle.properties` 里固定了 `org.gradle.java.home`（AGP 8.7.3 不支持比 17 更新的 JDK）
- 若在国内网络，`gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 可换成腾讯云镜像

---

## 电脑端：PDF → 题库 JSON

手机上导入要跑 OCR，慢且费电。电脑上可以用同一个解析器把 PDF 离线转成题库 JSON，再传进手机导入。

```powershell
cd tools\desktop-ocr
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass -Force
.\ocr2json.ps1 -Pdf "D:\刷题\资料分析300题.pdf" -Title "资料分析300题"
```

- 渲染和识别用 Windows 自带的 `Windows.Data.Pdf` + `Windows.Media.Ocr`（中文语言包），不需要 Python / Tesseract
- 解析用的是 App 里同一套 `Parser` / `PdfBook`（打成 `quizhub-booktool.jar`），分组、题号容错、答案回填与手机端一致
- 产出的 JSON 与内置 `seed_bank.json` 同格式，手机「题库 → ＋ → 题库文件」直接导入
- 详见 [tools/desktop-ocr/README.md](tools/desktop-ocr/README.md)；识别踩过的坑见 [docs/OCR-ISSUES.md](docs/OCR-ISSUES.md)；导入诊断格式见 [docs/DIAGNOSTIC.md](docs/DIAGNOSTIC.md)；通用识别方法见 [docs/OCR-METHOD.md](docs/OCR-METHOD.md)；多本书的回归基线见 [corpus/](tools/desktop-ocr/corpus/README.md)

---

## 签名与打包

1. 生成测试签名（已在 `keystore/` 下放了一份）：

```bash
keytool -genkeypair -v -keystore keystore/quizhub-release.jks -alias quizhub \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass <你的密码> -keypass <你的密码> \
  -dname "CN=QuizHub, OU=Personal, O=QuizHub, L=Beijing, ST=Beijing, C=CN"
```

2. 复制 `keystore/keystore.properties.example` 为 `keystore/keystore.properties` 并填写密码
3. 打包 release：

```bash
./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

> `keystore/keystore.properties` 与 `*.jks` 已在 `.gitignore` 中排除，不要上传到 GitHub。
> 当前是**测试签名**，正式发布请换成自己的 keystore。

---

## 目录结构

```
QuizHub/
├── app/                      Android 应用模块
│   ├── src/main/java/com/quizhub/app/
│   │   ├── MainActivity.kt   底部 Tab + 导航栈 + 系统栏适配
│   │   ├── QuizHubApp.kt     初始化（DB / PDF / 主题）
│   │   ├── data/             数据与纯逻辑（DB、Model、Rules、Stats、Parser、PdfBook、PdfOcr、Ocr、Backup）
│   │   └── ui/               组件库、导航、图表、15+ 页面
│   ├── src/main/res/         主题、颜色（含 values-night）、图标
│   └── src/main/assets/      内置示例题库（600 题）
├── docs/                     文档与截图（CHANGELOG / INTRO / FOLDERS）
├── keystore/                 测试签名（不提交）
├── dist/                     打包产物（APK）
├── gradle/                   Version Catalog + wrapper
└── README.md
```

详细说明见 [docs/FOLDERS.md](docs/FOLDERS.md)。

---

## 数据与隐私

- 所有数据保存在本机 SQLite，**不联网、不上传**
- 应用不申请网络、存储、相机等敏感权限
- 卸载应用会删除全部数据，请用「设置 → 导出备份」定期备份

---

## 已知限制

- 手机端 OCR 精度不如电脑端，导入后建议抽几题核对
- PDF 目录依赖 PDF 自带书签；没有书签会退化为按标题/整体切分
- 题型目前只有单选
- OCR 模型使 APK 约 55MB

---

## 更新日志

见 [docs/CHANGELOG.md](docs/CHANGELOG.md)，功能详解见 [docs/INTRO.md](docs/INTRO.md)。

## License

[MIT](LICENSE)
