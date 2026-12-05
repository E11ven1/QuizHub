package com.quizhub.app.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 统计聚合：输入作答记录，输出统计值。与网页版 app/js/stats.js 一致。 */
object Stats {

    data class Summary(val count: Int, val correct: Int, val accuracy: Double)

    data class DayStat(val day: String, val count: Int, val correct: Int)

    /** 考试口径：每题只取第一次作答。 */
    fun firstAttempts(attempts: List<Attempt>): List<Attempt> {
        val first = HashMap<Long, Attempt>()
        for (a in attempts) {
            val prev = first[a.questionId]
            if (prev == null || a.at < prev.at) first[a.questionId] = a
        }
        return first.values.toList()
    }

    /** scope: practice（含重复） / exam（首答）。 */
    fun summarize(attempts: List<Attempt>, exam: Boolean): Summary {
        val set = if (exam) firstAttempts(attempts) else attempts
        val correct = set.count { it.correct }
        val acc = if (set.isEmpty()) 0.0 else correct.toDouble() / set.size
        return Summary(set.size, correct, acc)
    }

    /** 平均每题用时（毫秒），排除超过阈值的数据。 */
    fun avgMs(attempts: List<Attempt>, thresholdMs: Long): Long {
        val valid = attempts.filter { Rules.withinThreshold(it.ms, thresholdMs) }
        if (valid.isEmpty()) return 0
        return valid.sumOf { it.ms } / valid.size
    }

    /** 最近 n 天（含今天）按天聚合，缺省补 0。 */
    fun daily(attempts: List<Attempt>, days: Int, now: Long = System.currentTimeMillis()): List<DayStat> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val bucket = HashMap<String, IntArray>()
        for (a in attempts) {
            val key = fmt.format(Date(a.at))
            val row = bucket.getOrPut(key) { IntArray(2) }
            row[0]++
            if (a.correct) row[1]++
        }
        val result = ArrayList<DayStat>(days)
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_MONTH, -(days - 1))
        repeat(days) {
            val key = fmt.format(Date(cal.timeInMillis))
            val row = bucket[key]
            result.add(DayStat(key, row?.get(0) ?: 0, row?.get(1) ?: 0))
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return result
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0) return "0 秒"
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return when {
            h > 0 -> "${h} 小时 ${m} 分"
            m > 0 -> "${m} 分 ${s} 秒"
            else -> "${s} 秒"
        }
    }

    fun formatMs(ms: Long): String = when {
        ms <= 0 -> "—"
        ms < 1000 -> "${ms}ms"
        else -> String.format(Locale.getDefault(), "%.1fs", ms / 1000.0)
    }

    fun percent(v: Double): String = "${Math.round(v * 100)}%"
}
