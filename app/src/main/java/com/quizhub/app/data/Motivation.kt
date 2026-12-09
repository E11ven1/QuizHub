package com.quizhub.app.data

/**
 * 每日激励语。
 *
 * - 内置一批，按日期挑一条（同一天打开看到的是同一句）
 * - 用户可以在设置里自定义（每行一句），也可以「导入」文本文件
 */
object Motivation {

    const val KEY = "motivate_quotes"

    /** 内置句子：不灌鸡汤，讲点实际的。 */
    val builtin = listOf(
        "今天多刷 10 题，考场上就少慌 1 分钟。",
        "错题不是负担，是还没收走的分。",
        "不必一次做很多，只要每天都做一点。",
        "题干读两遍，选项读一遍，正确率会谢谢你。",
        "你现在的每一道错题，都在提醒你哪里薄。",
        "稳住节奏，比冲刺更重要。",
        "数量关系不怕慢，怕的是不算。",
        "资料分析先看问题，再回材料找数。",
        "言语理解：先找主旨，再看选项。",
        "判断推理：规律优先，别凭感觉。",
        "常识靠积累，一天三条也是积累。",
        "今天刷一组，明天少一个坑。",
        "把不会的弄会，比把会的刷快更值钱。",
        "模考不是审判，是体检。",
        "别和别人比进度，和昨天的自己比。",
        "一道题想 3 分钟没思路，就看解析，不丢人。",
        "复盘 10 分钟，抵得上盲刷 100 题。",
        "错题本翻一遍，比新题刷一遍有用。",
        "状态不好就做简单的，保持手感。",
        "每天固定时间刷题，比周末突击有效。",
        "考试时间不够，是因为平时没计时。",
        "先易后难，是本场考试最重要的策略。",
        "把「我不会」换成「我还没会」。",
        "刷题是手段，得分才是目的。",
        "今天的坚持，会在成绩单上说话。",
        "别怕错，怕的是错了不看。",
        "一题一题来，焦虑就会小一点。",
        "复盘错因：是知识、方法，还是粗心？",
        "考场上多拿 1 分，可能就是上岸的距离。",
        "睡前刷 5 题，比刷手机 30 分钟踏实。"
    )

    fun custom(): List<String> =
        Model.setting(KEY, "").split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    fun setCustom(lines: List<String>) {
        Model.putSetting(KEY, lines.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"))
    }

    fun all(): List<String> = if (custom().isEmpty()) builtin else custom()

    /** 按日期固定的那句（同一天不变）。 */
    fun today(epochDay: Long = System.currentTimeMillis() / 86_400_000L): String {
        val list = all()
        if (list.isEmpty()) return ""
        val idx = ((epochDay * 2654435761L) % list.size).toInt().let { if (it < 0) it + list.size else it }
        return list[idx]
    }

    /** 换一句：随机挑一条不同的。 */
    fun random(exclude: String = ""): String {
        val list = all()
        if (list.isEmpty()) return ""
        val candidates = if (list.size > 1) list.filter { it != exclude } else list
        return candidates.random()
    }
}
