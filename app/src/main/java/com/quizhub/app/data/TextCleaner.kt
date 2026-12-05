package com.quizhub.app.data

/**
 * 文本清洗：把水印、页眉页脚、平台广告这些「不属于题目」的行去掉。
 *
 * 遇到新的水印样式，往 [NOISE_WORDS] 里加词即可。
 */
object TextCleaner {

    private val NOISE_WORDS = listOf(
        "超格", "学员专用", "粉笔", "仅供内部", "内部资料", "水印",
        "微信公众号", "扫码", "客服", "关注我们", "更多资料", "下载APP",
        "版权所有", "翻印必究", "自习室", "小程序"
    )

    private val PAGE_NO = Regex("""^\s*[|｜]?\s*\d{1,4}\s*[|｜]?\s*$""")
    private val HEADER_BOOK = Regex("""^\s*20\d{2}.{0,10}(刷题|题库|题)\s*$""")
    /** 页眉上的书名：「资料分析300题」「判断推理600题」。 */
    private val RUNNING_TITLE = Regex("""^[^\d\n]{0,10}\d{2,3}\s*题$""")
    /** 页眉上的场次：「资料分析高分训练第一场」（`第3组` 这种组标题要留给 Parser）。 */
    private val RUNNING_SECTION = Regex("""^[^\d\n]{1,12}第[一二三四五六七八九十百\d]{1,3}[场组]\s*$""")

    /** 是否是水印/页眉/广告行。 */
    fun isNoise(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return false
        if (PAGE_NO.matches(t)) return true
        if (HEADER_BOOK.matches(t)) return true
        if (t.length <= 18 && (RUNNING_TITLE.matches(t) || RUNNING_SECTION.matches(t))) return true
        if (t.length <= 24 && NOISE_WORDS.any { t.contains(it) }) return true
        // 「扫码打印 首单免费」这类广告
        if (t.contains("扫码") || t.contains("首单") || t.contains("免费领取")) return true
        return false
    }

    /**
     * 清一整页文本：
     * - 去掉水印/页码/广告行
     * - 去掉行首 OCR 噪声（`L 如果…`、`| 由此…` 里的竖线和孤立的 I/L）
     * - 合并多余空行
     */
    fun clean(text: String): String {
        val sb = StringBuilder()
        for (raw in text.split("\n")) {
            val line = raw.trim()
            if (isNoise(line)) continue
            sb.append(stripLeadingJunk(line))
            sb.append('\n')
        }
        return sb.toString().replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    /** 行尾的「粉笔」圆图标残字（`回微迴`、`回關回`、`回品3口`）。 */
    private val LOGO_TAIL = Regex(
        """\s*回(?:[微關关馬马激影品站空就西為为題题也])[口回C迴]?\s*$""" +
            """|\s*回[口回C迴]\s*$""" +
            """|\s*回\S{1,2}[口迴C]\s*$"""
    )
    /** 行尾扫码广告（`扫一扫`、`*打开 APP…`）。 */
    private val AD_TAIL = Regex("""[\s\*＊]*(?:打开\s*APP|扫一扫).*$""")

    /** 去掉行首的 `|`、`L `、`I ` 这类 OCR 噪点（后面接中文时才去）。 */
    fun stripLeadingJunk(line: String): String {
        var t = line
        t = t.replace(Regex("""^[|｜]+\s*"""), "")
        t = t.replace(Regex("""^(?:L|I|l|i)\s+(?=[\u4e00-\u9fa5])"""), "")
        // 行内重复水印
        for (w in NOISE_WORDS) {
            t = t.replace(Regex("""\s*[|｜]?\s*$w\s*[|｜]?\s*"""), " ")
        }
        t = t.replace(LOGO_TAIL, "").replace(AD_TAIL, "")
        return t.trim()
    }

    /** 用于标题比对的归一化：去空格标点、统一 OCR 易混字。 */
    fun normalizeTitle(title: String): String =
        title.replace('項', '项').replace('題', '题').replace('都', '部')
            .replace('刷', '刷')
            .replace(Regex("""[\s\.·…\-—–_|｜:：,，。;；、()（）]"""), "")
            .replace(Regex("""\d+$"""), "")
            .trim()
}
