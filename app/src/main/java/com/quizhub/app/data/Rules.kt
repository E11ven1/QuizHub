package com.quizhub.app.data

/**
 * 业务规则：纯函数，不碰数据库/界面。
 * 与网页版 app/js/rules.js 行为一致。
 */
object Rules {

    val LETTERS = listOf("A", "B", "C", "D", "E", "F")

    const val MODE_INSTANT = "instant"
    const val MODE_MANUAL = "manual"
    const val MODE_EXAM = "exam"
    const val MODE_EVERY_N = "everyN"
    const val MODE_GROUP = "group"

    fun letter(index: Int): String = LETTERS.getOrElse(index) { "" }

    /** 单选题判定。 */
    fun judgeSingle(selected: Int, answer: Int): Boolean = selected >= 0 && selected == answer

    /**
     * 是否该展示答案。
     * @param answeredCount 本次练习「已作答题数（含本题）」
     */
    fun showAnswerNow(mode: String, answeredCount: Int, batchN: Int, isLastOfGroup: Boolean): Boolean =
        when (mode) {
            MODE_INSTANT -> true
            MODE_MANUAL -> false
            MODE_EXAM -> false
            MODE_EVERY_N -> {
                if (isLastOfGroup) true
                else {
                    val n = if (batchN <= 0) 10 else batchN
                    answeredCount > 0 && answeredCount % n == 0
                }
            }
            MODE_GROUP -> isLastOfGroup
            else -> false
        }

    /** 错题状态演进结果。 */
    data class WrongEvolution(val times: Int, val streak: Int, val state: String)

    fun resolveWrong(times: Int, streak: Int, isCorrect: Boolean, exitN: Int): WrongEvolution =
        if (isCorrect) {
            val nextStreak = streak + 1
            val state = if (exitN > 0 && nextStreak >= exitN) Wrong.STATE_REMOVED else Wrong.STATE_FIXED
            WrongEvolution(times, nextStreak, state)
        } else {
            WrongEvolution(times + 1, 0, Wrong.STATE_OPEN)
        }

    /** 用时是否计入平均（阈值 <= 0 表示不限制）。 */
    fun withinThreshold(elapsedMs: Long, thresholdMs: Long): Boolean {
        if (thresholdMs <= 0) return true
        return elapsedMs >= 0 && elapsedMs <= thresholdMs
    }

    fun modeLabel(mode: String): String = when (mode) {
        MODE_INSTANT -> "手动查看答案"
        MODE_EVERY_N -> "每 N 题看一次"
        MODE_GROUP -> "整组做完再看"
        else -> "手动查看答案"
    }
}
