package com.quizhub.app.ui.screens

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.quizhub.app.R
import com.quizhub.app.data.Attempt
import com.quizhub.app.data.Model
import com.quizhub.app.data.Question
import com.quizhub.app.data.Rules
import com.quizhub.app.data.Session
import com.quizhub.app.data.Stats
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Images
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.ScratchView
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/**
 * 答题页。
 *
 * 行为要点（按用户要求改过）：
 * - 选答案时**不立刻标对错**，只标「已选」；对错颜色要等答案揭示后才出现
 * - 揭示时机由「看答案」设置决定：手动 / 每 N 题 / 整组做完（默认整组）
 * - 每答一题、每次翻页都把进度写进 session，退出后能接着做
 * - 支持题干配图与选项配图（图形推理）
 */
class QuizScreen(nav: Nav, private val sessionId: Long) : Screen(nav) {

    private lateinit var session: Session
    private var questions: List<Question> = emptyList()
    private val answers = HashMap<Long, Attempt>()
    private val revealed = HashSet<Long>()
    private val startTimes = HashMap<Long, Long>()
    private val analyses = HashMap<Long, String>()
    private var index = 0
    private var autoSubmitted = false

    private var root: LinearLayout? = null
    private var scroll: ScrollView? = null
    private var questionBox: LinearLayout? = null
    private var optionsBox: LinearLayout? = null
    private var answerBox: LinearLayout? = null
    private var titleView: TextView? = null
    private var timerView: TextView? = null
    private var progress: LinearProgressIndicator? = null
    private var prevBtn: MaterialButton? = null
    private var nextBtn: MaterialButton? = null

    /** 草算层：打开后手指在题面上画线 */
    private var scratch: ScratchView? = null
    private var scratchBar: View? = null
    private var scratchOn = false
    private var scratchDim: View? = null
    private var undoBtn: TextView? = null
    private var materialBox: LinearLayout? = null
    private var materialContent: LinearLayout? = null
    private var materialScroll: android.widget.ScrollView? = null
    private var scratchBtn: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private val timerTick = object : Runnable {
        override fun run() {
            val r = root ?: return
            if (!r.isAttachedToWindow) return
            updateTimer()
            handler.postDelayed(this, 1000)
        }
    }

    private class OptionHolder(
        val card: MaterialCardView,
        val letter: TextView,
        val text: TextView
    )

    override fun createView(ctx: Context): View {
        val loaded = Model.getSession(sessionId)
        if (loaded == null) return missing(ctx, "这次练习不存在了")
        session = loaded
        questions = Model.questionsOfSession(session)
        if (questions.isEmpty()) return missing(ctx, "这个范围里还没有题目")

        for (a in Model.sessionAttempts(sessionId)) answers[a.questionId] = a
        revealed.addAll(session.revealed)
        if (session.mode == Rules.MODE_INSTANT) revealed.addAll(answers.keys)
        if (session.mode == Rules.MODE_GROUP && questions.isNotEmpty() &&
            questions.all { answers.containsKey(it.id) }
        ) {
            revealed.addAll(questions.map { it.id })
        }

        index = session.lastIndex.coerceIn(0, questions.lastIndex)
        if (index == 0) {
            val first = questions.indexOfFirst { !answers.containsKey(it.id) }
            if (first > 0) index = first
        }

        val page = Ui.page(ctx)
        root = page
        page.addView(topBar(ctx))
        page.addView(progressBar(ctx))

        val pane = ScrollView(ctx)
        pane.isFillViewport = true
        scroll = pane
        val body = Ui.column(ctx)
        body.setPadding(ctx.dp(16f), ctx.dp(8f), ctx.dp(16f), ctx.dp(24f))
        pane.addView(
            body,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        // 材料分栏：材料在上、题目在下，各自独立滚动（粉笔式）
        val matBox = Ui.column(ctx)
        matBox.setPadding(ctx.dp(14f), ctx.dp(6f), ctx.dp(14f), 0)
        matBox.visibility = View.GONE
        materialBox = matBox
        val matHead = Ui.row(ctx)
        val matTitle = Ui.text(ctx, "材料 · 上下可分别滑动", 11.5f, C.text2(ctx), true)
        matHead.addView(matTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        var expanded = false
        matHead.addView(Ui.textButton(ctx, "展开", C.primary(ctx)) {
            expanded = !expanded
            materialScroll?.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, if (expanded) ctx.dp(360f) else ctx.dp(190f)
            )
            materialScroll?.requestLayout()
        })
        matBox.addView(matHead)
        val matScroll = android.widget.ScrollView(ctx)
        materialScroll = matScroll
        val matInner = Ui.column(ctx)
        materialContent = matInner
        matScroll.addView(matInner)
        matBox.addView(matScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(190f)))

        // 中间的可拖动分割条：上下拖动调整材料/题目各占多少高度
        val handle = View(ctx)
        handle.setBackgroundColor(C.border(ctx))
        matBox.addView(handle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(6f)).apply {
            topMargin = ctx.dp(4f)
        })
        handle.setOnTouchListener(object : View.OnTouchListener {
            private var lastY = 0f
            override fun onTouch(v: View, e: android.view.MotionEvent): Boolean {
                when (e.action) {
                    android.view.MotionEvent.ACTION_DOWN -> { lastY = e.rawY; return true }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dy = e.rawY - lastY
                        lastY = e.rawY
                        val lp = matScroll.layoutParams as LinearLayout.LayoutParams
                        lp.height = (lp.height + dy.toInt()).coerceIn(ctx.dp(120f), ctx.dp(620f))
                        matScroll.layoutParams = lp
                        return true
                    }
                }
                return false
            }
        })
        page.addView(matBox)

        // 题目区 + 草算层：草算打开时手指画线，题目照样可见
        val stack = FrameLayout(ctx)
        stack.addView(
            pane,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // 进入草算时整页加一层淡灰，仍然看得清题目，用来区分「草算模式」
        val dim = View(ctx)
        dim.setBackgroundColor(android.graphics.Color.parseColor("#33000000"))
        dim.visibility = View.GONE
        dim.isClickable = false
        scratchDim = dim
        stack.addView(
            dim,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val scratchView = ScratchView(ctx)
        scratchView.visibility = View.GONE
        scratch = scratchView
        stack.addView(
            scratchView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val scratchTools = scratchToolbar(ctx)
        scratchTools.visibility = View.GONE
        scratchBar = scratchTools
        stack.addView(
            scratchTools,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END
            ).apply { topMargin = ctx.dp(8f); rightMargin = ctx.dp(12f) }
        )
        page.addView(stack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val qBox = Ui.column(ctx)
        questionBox = qBox
        body.addView(qBox)

        val opts = Ui.column(ctx)
        opts.setPadding(0, ctx.dp(10f), 0, 0)
        optionsBox = opts
        body.addView(opts)

        val ans = Ui.column(ctx)
        ans.setPadding(0, ctx.dp(6f), 0, 0)
        answerBox = ans
        body.addView(ans)

        page.addView(bottomBar(ctx))
        renderQuestion(ctx, scrollTop = true)
        handler.post(timerTick)
        return page
    }

    private fun missing(ctx: Context, message: String): View {
        val page = Ui.page(ctx)
        page.addView(Ui.toolbar(ctx, "答题", { nav.pop() }))
        page.addView(
            Ui.emptyState(ctx, R.drawable.ic_close, message, "返回上一页重新选择", "返回") { nav.pop() }
        )
        return page
    }

    private fun topBar(ctx: Context): View {
        val bar = Ui.row(ctx)
        bar.setPadding(ctx.dp(12f), ctx.dp(10f), ctx.dp(10f), ctx.dp(4f))
        bar.addView(Ui.icon(ctx, R.drawable.ic_back, C.text(ctx), 24) { nav.pop() })

        titleView = Ui.text(ctx, "", 15f, C.text(ctx), true).apply { gravity = Gravity.CENTER }
        bar.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        timerView = Ui.text(ctx, "00:00", 12f, C.text2(ctx)).apply { gravity = Gravity.CENTER }
        timerView?.setPadding(0, 0, ctx.dp(6f), 0)
        bar.addView(timerView)

        bar.addView(Ui.icon(ctx, R.drawable.ic_grid, C.text2(ctx), 22) { showAnswerCard(ctx) })
        scratchBtn = Ui.textButton(ctx, "草算", C.text2(ctx)) { toggleScratch(ctx) }
        bar.addView(scratchBtn)
        bar.addView(Ui.textButton(ctx, "交卷", C.primary(ctx)) { submit(ctx) })
        return bar
    }

    /** 草算打开时浮在右上角的两个小按钮：清除 / 退出 */
    private fun scratchToolbar(ctx: Context): View {
        val bar = Ui.row(ctx)
        bar.background = GradientDrawable().apply {
            cornerRadius = ctx.dp(18f).toFloat()
            setColor(C.surface(ctx))
            setStroke(ctx.dp(1f), C.border(ctx))
        }
        bar.setPadding(ctx.dp(6f), ctx.dp(2f), ctx.dp(6f), ctx.dp(2f))
        undoBtn = Ui.textButton(ctx, "撤销", C.text2(ctx)) { doUndo(ctx) }
        bar.addView(undoBtn)
        bar.addView(Ui.textButton(ctx, "清除", C.text2(ctx)) { scratch?.clear(); refreshUndo() })
        bar.addView(Ui.textButton(ctx, "退出", C.primary(ctx)) { toggleScratch(ctx) })
        return bar
    }

    /** 撤销一笔（最多 3 笔） */
    private fun doUndo(ctx: Context) {
        val ok = scratch?.undo() ?: false
        if (!ok) Ui.toast(ctx, "最多撤销 3 笔")
        refreshUndo()
    }

    private fun refreshUndo() {
        undoBtn?.alpha = if ((scratch?.undoLeft() ?: 0) > 0 && !(scratch?.isEmpty() ?: true)) 1f else 0.4f
    }

    private fun toggleScratch(ctx: Context) {
        scratchOn = !scratchOn
        scratch?.visibility = if (scratchOn) View.VISIBLE else View.GONE
        scratchDim?.visibility = if (scratchOn) View.VISIBLE else View.GONE
        scratchBar?.visibility = if (scratchOn) View.VISIBLE else View.GONE
        scratchBtn?.setTextColor(if (scratchOn) C.primary(ctx) else C.text2(ctx))
        if (!scratchOn) scratch?.clear()
    }

    private fun progressBar(ctx: Context): View {
        val bar = LinearProgressIndicator(ctx)
        bar.max = questions.size
        bar.setProgressCompat(answers.size, false)
        bar.trackColor = C.border(ctx)
        bar.setIndicatorColor(C.primary(ctx))
        bar.trackCornerRadius = 0
        bar.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(3f))
        progress = bar
        return bar
    }

    private fun renderQuestion(ctx: Context, scrollTop: Boolean) {
        // 换题就把草算清空，避免上一题的笔迹留在新题上
        if (scratchOn) scratch?.clear()
        val q = questions[index]
        titleView?.text = "第 ${index + 1}/${questions.size} 题"
        progress?.setProgressCompat(answers.size, true)


        val attempt = answers[q.id]
        val reveal = revealed.contains(q.id)

        renderMaterial(ctx, q)

        questionBox?.removeAllViews()
        questionBox?.addView(questionCard(ctx))

        optionsBox?.removeAllViews()
        q.options.forEachIndexed { i, option ->
            optionsBox?.addView(optionView(ctx, i, q, option).card)
        }
        if (q.options.isEmpty() && q.imagePath.isBlank()) {
            optionsBox?.addView(
                Ui.text(ctx, "这道题没有选项，可能导入时解析失败。长按题干可编辑修正。", 13f, C.warn(ctx))
            )
        }
        // 用户补的「选项截图」：optionImages 里超出选项数的部分，整块显示在选项下方
        for (extra in q.optionImages.drop(q.options.size)) {
            val bmp = Images.load(extra) ?: continue
            val iv = ImageView(ctx)
            iv.setImageBitmap(bmp)
            iv.adjustViewBounds = true
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            optionsBox?.addView(iv, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ctx.dp(8f) })
        }
        startTimes.putIfAbsent(q.id, System.currentTimeMillis())

        renderAnswerBox(ctx, q, attempt, reveal)
        prevBtn?.isEnabled = index > 0
        prevBtn?.alpha = if (index > 0) 1f else 0.4f
        nextBtn?.text = if (index == questions.lastIndex) "交卷" else "下一题"

        persist()
        if (scrollTop) scroll?.post { scroll?.scrollTo(0, 0) }
    }

    /** 材料题：材料放上面这一栏（独立滚动），题目在下面那一栏。 */
    private fun renderMaterial(ctx: Context, q: Question) {
        val box = materialBox ?: return
        val inner = materialContent ?: return
        val hasMaterial = q.material.isNotBlank() || q.sharedImages.isNotEmpty()
        if (!hasMaterial) {
            box.visibility = View.GONE
            inner.removeAllViews()
            return
        }
        inner.removeAllViews()
        if (q.material.isNotBlank()) {
            val tv = Ui.text(ctx, q.material, 13.5f * Model.questionScale, C.text(ctx), false, 1.5f)
            inner.addView(tv)
        }
        for (path in q.sharedImages) {
            val bmp = Images.load(path) ?: continue
            val iv = ImageView(ctx)
            iv.setImageBitmap(bmp)
            iv.adjustViewBounds = true
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            inner.addView(iv, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ctx.dp(8f) })
        }
        box.visibility = View.VISIBLE
        materialScroll?.post { materialScroll?.scrollTo(0, 0) }
    }

    private fun questionCard(ctx: Context): View {
        val card = Ui.card(ctx, 16)
        val body = card.getChildAt(0) as LinearLayout
        val q = questions[index]

        val row = Ui.row(ctx)
        row.addView(Ui.badge(ctx, "单选题", C.primary(ctx), C.primarySoft(ctx)))
        if (q.needsFix) row.addView(Ui.badge(ctx, "待修正", C.warn(ctx), C.warnSoft(ctx)))
        if (q.hasImage) row.addView(Ui.badge(ctx, "图片题", C.primary(ctx), C.primarySoft(ctx)))
        body.addView(row)

        if (q.sharedImages.isNotEmpty()) {
            val mats = q.sharedImages.mapNotNull { Images.load(it) }
            if (mats.isNotEmpty()) {
                body.addView(Ui.badge(ctx, "材料", C.primary(ctx), C.primarySoft(ctx)))
                if (mats.size == 1) {
                    val shared = ImageView(ctx)
                    shared.setImageBitmap(mats.first())
                    shared.adjustViewBounds = true
                    shared.scaleType = ImageView.ScaleType.FIT_CENTER
                    shared.setPadding(0, ctx.dp(10f), 0, 0)
                    body.addView(shared)
                } else {
                    // 跨页材料 / 一页里多张图表：横向滑动查看，下一张露出一角提示可以滑
                    val strip = LinearLayout(ctx)
                    strip.orientation = LinearLayout.HORIZONTAL
                    strip.setPadding(0, ctx.dp(10f), 0, 0)
                    val w = (ctx.resources.displayMetrics.widthPixels - ctx.dp(150f)).coerceAtLeast(ctx.dp(220f))
                    mats.forEachIndexed { i, bmp ->
                        val iv = ImageView(ctx)
                        iv.setImageBitmap(bmp)
                        iv.adjustViewBounds = true
                        iv.scaleType = ImageView.ScaleType.FIT_CENTER
                        strip.addView(iv, LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            if (i < mats.size - 1) rightMargin = ctx.dp(8f)
                        })
                    }
                    val hsv = HorizontalScrollView(ctx)
                    hsv.isHorizontalScrollBarEnabled = false
                    hsv.addView(strip)
                    body.addView(hsv)
                }
                val tip = Ui.text(
                    ctx,
                    if (mats.size == 1) "以上资料为本组题目共用" else "材料共 ${mats.size} 张，左右滑动查看",
                    11f, C.text3(ctx)
                )
                tip.setPadding(0, ctx.dp(4f), 0, 0)
                body.addView(tip)
            }
        }

        if (q.stem.isNotBlank()) {
            val scale = Model.questionScale
            val stem = Ui.text(ctx, q.stem, 17.5f * scale, C.text(ctx), false, 1.6f)
            stem.setPadding(0, ctx.dp(10f), 0, 0)
            stem.setOnLongClickListener {
                nav.push(EditScreen(nav, q.id))
                true
            }
            body.addView(stem)
        }

        if (q.optionsIncomplete || q.options.size < 4) {
            val hint = Ui.row(ctx)
            hint.setPadding(0, ctx.dp(8f), 0, 0)
            hint.addView(
                Ui.text(ctx, "选项可能不全（OCR 漏了）", 11.5f, C.warn(ctx)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            hint.addView(Ui.textButton(ctx, "补选项截图", C.primary(ctx)) {
                nav.host.pickImageFiles { uris ->
                    val uri = uris.firstOrNull() ?: return@pickImageFiles
                    val path = Images.saveFromUri(ctx, uri)
                    if (path == null) {
                        Ui.toast(ctx, "图片保存失败")
                        return@pickImageFiles
                    }
                    Model.appendOptionImage(q.id, path)
                    Ui.toast(ctx, "已添加选项截图")
                    nav.refresh()
                }
            })
            body.addView(hint)
        }

        if (q.imagePath.isNotBlank()) {
            val img = ImageView(ctx)
            val bmp = Images.load(q.imagePath)
            if (bmp != null) {
                img.setImageBitmap(bmp)
                img.adjustViewBounds = true
                img.scaleType = ImageView.ScaleType.FIT_CENTER
                img.setPadding(0, ctx.dp(10f), 0, 0)
                body.addView(img, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
        } else if (q.stem.isBlank()) {
            body.addView(
                Ui.text(ctx, "（本题没有题干，长按可编辑）", 13f, C.text3(ctx))
                    .apply { setPadding(0, ctx.dp(10f), 0, 0) }
            )
        }
        return card
    }

    private fun optionView(ctx: Context, i: Int, q: Question, option: String): OptionHolder {
        val card = MaterialCardView(ctx)
        card.radius = ctx.dp(14f).toFloat()
        card.cardElevation = 0f
        card.strokeWidth = ctx.dp(1.2f)
        card.setCardBackgroundColor(C.surface(ctx))
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = ctx.dp(10f) }

        val col = Ui.column(ctx)
        col.setPadding(ctx.dp(14f), ctx.dp(14f), ctx.dp(14f), ctx.dp(14f))

        val row = Ui.row(ctx)
        val letter = Ui.text(ctx, Rules.letter(i), 13.5f, C.text2(ctx), true)
        letter.gravity = Gravity.CENTER
        letter.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(C.surface2(ctx))
        }
        row.addView(letter, LinearLayout.LayoutParams(ctx.dp(28f), ctx.dp(28f)).apply {
            rightMargin = ctx.dp(12f)
        })
        // 图形推理这类「选项在图里」的占位文字不显示，只留字母，图在题干上方
        val shown = if (option.trim().startsWith("（见图")) "" else option
        val text = Ui.text(ctx, shown, 17f * Model.questionScale, C.text(ctx), false, 1.5f)
        row.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(row)

        val optionImage = q.optionImages.getOrNull(i).orEmpty()
        if (optionImage.isNotBlank()) {
            val bmp = Images.load(optionImage)
            if (bmp != null) {
                val iv = ImageView(ctx)
                iv.setImageBitmap(bmp)
                iv.adjustViewBounds = true
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                iv.maxHeight = ctx.dp(260f)
                col.addView(iv, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ctx.dp(8f) })
            }
        }
        card.addView(col)

        val attempt = answers[q.id]
        val reveal = revealed.contains(q.id)

        val isCorrectOption = i == q.answer
        val isSelected = attempt?.sel == i

        when {
            reveal && isSelected && attempt!!.correct -> styleOption(ctx, card, letter, C.success(ctx), C.successSoft(ctx), true)
            reveal && isSelected && !attempt.correct -> styleOption(ctx, card, letter, C.error(ctx), C.errorSoft(ctx), true)
            reveal && isCorrectOption -> styleOption(ctx, card, letter, C.success(ctx), C.successSoft(ctx), true)
            !reveal && isSelected -> styleOption(ctx, card, letter, C.primary(ctx), C.primarySoft(ctx), true)
            else -> {
                card.strokeColor = C.border(ctx)
                if (attempt != null) card.alpha = 0.9f
            }
        }

        card.setOnClickListener {
            if (answers.containsKey(q.id)) return@setOnClickListener
            onSelect(ctx, i)
        }
        return OptionHolder(card, letter, text)
    }

    private fun styleOption(
        ctx: Context,
        card: MaterialCardView,
        letter: TextView,
        accent: Int,
        soft: Int,
        filledLetter: Boolean
    ) {
        card.setCardBackgroundColor(soft)
        card.strokeColor = accent
        letter.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
        }
        letter.setTextColor(Color.WHITE)
    }

    private fun renderAnswerBox(ctx: Context, q: Question, attempt: Attempt?, reveal: Boolean) {
        val box = answerBox ?: return
        box.removeAllViews()

        if (session.mode == Rules.MODE_EXAM) {
            box.addView(
                Ui.text(ctx, "考试模式：交卷后统一显示答案与解析", 12.5f, C.text3(ctx))
                    .apply { setPadding(0, ctx.dp(6f), 0, 0) }
            )
            return
        }

        if (attempt == null) {
            val hint = when (session.mode) {
                Rules.MODE_MANUAL -> "选完不标对错；做完这组后再统一查看答案"
                Rules.MODE_GROUP -> "选完不标对错，做完这组统一显示答案"
                Rules.MODE_EVERY_N -> "每 ${session.batchN} 题显示一次答案"
                Rules.MODE_INSTANT -> "选完立即显示答案"
                else -> "选完不标对错"
            }
            box.addView(Ui.text(ctx, hint, 12.5f, C.text3(ctx)).apply { setPadding(0, ctx.dp(6f), 0, 0) })
            return
        }

        if (!reveal) {
            val row = Ui.row(ctx)
            row.setPadding(0, ctx.dp(6f), 0, 0)
            row.addView(
                Ui.text(ctx, "已作答 · 暂不显示对错", 12.5f, C.text2(ctx)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(Ui.textButton(ctx, "查看答案", C.primary(ctx)) {
                revealed.add(q.id)
                renderQuestion(ctx, scrollTop = false)
            })
            box.addView(row)
            return
        }

        val card = Ui.card(ctx, 16)
        val body = card.getChildAt(0) as LinearLayout

        val status = Ui.row(ctx)
        if (attempt.correct) {
            status.addView(Ui.badge(ctx, "回答正确", C.success(ctx), C.successSoft(ctx)))
            status.addView(Ui.text(ctx, "答案 ${Rules.letter(q.answer)}", 13f, C.text2(ctx)))
        } else {
            status.addView(Ui.badge(ctx, "回答错误", C.error(ctx), C.errorSoft(ctx)))
            status.addView(
                Ui.text(
                    ctx,
                    if (q.answer >= 0) "正确答案 ${Rules.letter(q.answer)}" else "本题答案缺失",
                    13f,
                    C.text2(ctx)
                )
            )
        }
        body.addView(status)

        val analysis = analyses[q.id] ?: q.analysis
        if (analysis.isNotBlank()) {
            val tv = Ui.text(ctx, analysis, 14f, C.text(ctx), false, 1.5f)
            tv.setPadding(0, ctx.dp(12f), 0, 0)
            body.addView(tv)
        }

        val row = Ui.row(ctx)
        row.setPadding(0, ctx.dp(10f), 0, 0)
        row.addView(Ui.textButton(ctx, if (analysis.isBlank()) "添加解析" else "编辑解析", C.primary(ctx)) {
            Ui.input(
                ctx,
                if (analysis.isBlank()) "添加解析" else "编辑解析",
                "写下你的理解、易错点…",
                analysis,
                multiline = true
            ) { text ->
                analyses[q.id] = text
                Model.setAnalysis(q.id, text)
                renderQuestion(ctx, scrollTop = false)
            }
        })
        row.addView(Ui.hspace(ctx, 4))
        row.addView(Ui.textButton(ctx, "编辑题目", C.text2(ctx)) { nav.push(EditScreen(nav, q.id)) })
        body.addView(row)

        box.addView(card)
    }

    private fun onSelect(ctx: Context, selected: Int) {
        val q = questions[index]
        if (answers.containsKey(q.id)) return
        val now = System.currentTimeMillis()
        val startedAt = startTimes[q.id] ?: now
        val correct = Model.recordAnswer(session, q, selected, now - startedAt)
        answers[q.id] = Attempt(
            id = 0,
            sessionId = sessionId,
            questionId = q.id,
            bookId = session.bookId,
            groupId = q.groupId,
            sel = selected,
            correct = correct,
            ms = now - startedAt,
            at = now
        )
        val isLast = index == questions.lastIndex
        if (Rules.showAnswerNow(session.mode, answers.size, session.batchN, isLast)) {
            revealed.add(q.id)
            if (session.mode == Rules.MODE_GROUP && isLast) {
                revealed.addAll(questions.map { it.id })
            }
        }
        renderQuestion(ctx, scrollTop = false)
    }

    private fun bottomBar(ctx: Context): View {
        val bar = Ui.row(ctx)
        bar.setPadding(ctx.dp(16f), ctx.dp(8f), ctx.dp(16f), ctx.dp(12f))
        bar.setBackgroundColor(C.surface(ctx))

        val prev = Ui.secondaryButton(ctx, "上一题") {
            if (index > 0) {
                index--
                renderQuestion(ctx, scrollTop = true)
            }
        }
        prev.layoutParams = LinearLayout.LayoutParams(0, ctx.dp(48f), 1f).apply { rightMargin = ctx.dp(10f) }
        prevBtn = prev
        bar.addView(prev)

        val next = Ui.primaryButton(ctx, "下一题") { goNext(ctx) }
        next.layoutParams = LinearLayout.LayoutParams(0, ctx.dp(48f), 1f)
        nextBtn = next
        bar.addView(next)
        return bar
    }

    private fun goNext(ctx: Context) {
        if (index < questions.lastIndex) {
            index++
            renderQuestion(ctx, scrollTop = true)
        } else {
            submit(ctx)
        }
    }

    private fun submit(ctx: Context) {
        val remaining = questions.size - answers.size
        fun finish() {
            handler.removeCallbacks(timerTick)
            revealed.addAll(questions.map { it.id })
            persist()
            Model.finishSession(sessionId)
            nav.replaceTop(ResultScreen(nav, sessionId))
        }
        if (remaining > 0) {
            Ui.confirm(
                ctx, "确认交卷",
                "还有 $remaining 题没有作答，交卷后本次练习结束（仍可在首页继续）。",
                positive = "交卷", negative = "继续答题"
            ) { finish() }
        } else {
            finish()
        }
    }

    /** 把「做到哪了 + 看了哪些答案」写回数据库。 */
    private fun persist() {
        try {
            Model.saveSessionProgress(sessionId, index, revealed)
        } catch (e: Exception) {
            // 进度保存失败不影响答题
        }
    }

    private fun updateTimer() {
        val elapsed = System.currentTimeMillis() - session.startedAt
        if (session.durationMin > 0) {
            val remain = session.durationMin * 60_000L - elapsed
            if (remain <= 0) {
                timerView?.text = "00:00"
                if (!autoSubmitted) {
                    autoSubmitted = true
                    handler.removeCallbacks(timerTick)
                    revealed.addAll(questions.map { it.id })
                    persist()
                    Model.finishSession(sessionId)
                    Ui.toast(nav.host, "时间到，已自动交卷")
                    nav.replaceTop(ResultScreen(nav, sessionId))
                }
                return
            }
            val sec = remain / 1000
            val m = sec / 60
            val s = sec % 60
            timerView?.text = String.format("剩 %02d:%02d", m, s)
            timerView?.setTextColor(if (remain <= 60_000) C.error(nav.host) else C.text2(nav.host))
            return
        }
        val totalSec = elapsed / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        timerView?.text = if (h > 0) {
            String.format("%d:%02d:%02d", h, m, s)
        } else {
            String.format("%02d:%02d", m, s)
        }
    }

    private fun showAnswerCard(ctx: Context) {
        val wrap = Ui.column(ctx)
        wrap.setPadding(ctx.dp(20f), ctx.dp(8f), ctx.dp(20f), ctx.dp(8f))
        val grid = android.widget.GridLayout(ctx)
        grid.columnCount = 6
        for ((i, q) in questions.withIndex()) {
            val a = answers[q.id]
            val shown = revealed.contains(q.id)
            val cell = Ui.text(ctx, "${i + 1}", 13f, C.text(ctx), true)
            cell.gravity = Gravity.CENTER
            val bg = when {
                a == null -> C.surface2(ctx)
                shown && a.correct -> C.successSoft(ctx)
                shown && !a.correct -> C.errorSoft(ctx)
                else -> C.primarySoft(ctx)
            }
            val border = when {
                i == index -> C.primary(ctx)
                a == null -> C.border(ctx)
                shown && a.correct -> C.success(ctx)
                shown && !a.correct -> C.error(ctx)
                else -> C.primary(ctx)
            }
            cell.background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = ctx.dp(10f).toFloat()
                setStroke(ctx.dp(if (i == index) 2f else 1f), border)
            }
            if (a != null && shown) {
                cell.setTextColor(if (a.correct) C.success(ctx) else C.error(ctx))
            }
            val lp = android.widget.GridLayout.LayoutParams().apply {
                width = ctx.dp(44f)
                height = ctx.dp(38f)
                setMargins(ctx.dp(3f), ctx.dp(3f), ctx.dp(3f), ctx.dp(3f))
            }
            grid.addView(cell, lp)
        }
        val inner = ScrollView(ctx)
        inner.addView(grid)
        val rows = ((questions.size + 5) / 6).coerceAtLeast(1)
        wrap.addView(inner, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp((rows * 44).coerceAtMost(320).toFloat())
        ))

        val unanswered = questions.count { answers[it.id] == null }
        val summary = Ui.text(
            ctx,
            "已答 ${questions.size - unanswered}/${questions.size} 题" +
                if (unanswered > 0) " · 未作答 $unanswered 题（灰色，点题号可跳转）" else " · 全部作答",
            12f,
            if (unanswered > 0) C.warn(ctx) else C.success(ctx)
        )
        summary.setPadding(0, ctx.dp(8f), 0, 0)
        wrap.addView(summary)

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("答题卡")
            .setView(wrap)
            .setNegativeButton("关闭", null)
            .create()
        dialog.show()

        for (i in questions.indices) {
            grid.getChildAt(i).setOnClickListener {
                index = i
                renderQuestion(ctx, scrollTop = true)
                dialog.dismiss()
            }
        }
    }
}
