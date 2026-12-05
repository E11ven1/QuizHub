package com.quizhub.app.ui.screens

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import com.quizhub.app.R
import com.quizhub.app.data.Model
import com.quizhub.app.data.Rules
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Images
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Screen
import com.quizhub.app.ui.Ui
import com.quizhub.app.ui.dp

/** 题目编辑页：题干 / 题干配图 / 选项（可配图）/ 答案 / 解析。 */
class EditScreen(nav: Nav, private val questionId: Long) : Screen(nav) {

    private lateinit var stemEdit: EditText
    private lateinit var analysisEdit: EditText
    private val optionEdits = ArrayList<EditText>()
    private val optionImages = ArrayList<String>()
    private var stemImage: String = ""
    private var optionsBox: LinearLayout? = null
    private var stemImageBox: LinearLayout? = null
    private var answerRow: LinearLayout? = null
    private var answer: Int = 0

    override fun createView(ctx: Context): View {
        val q = Model.getQuestion(questionId)
        val root = Ui.page(ctx)
        if (q == null) {
            root.addView(Ui.toolbar(ctx, "编辑题目", { nav.pop() }))
            root.addView(Ui.emptyState(ctx, R.drawable.ic_close, "题目不存在", "可能已经被删除了"))
            return root
        }
        answer = if (q.answer in q.options.indices) q.answer else 0
        stemImage = q.imagePath
        optionImages.clear()
        q.options.forEachIndexed { i, _ -> optionImages.add(q.optionImages.getOrNull(i).orEmpty()) }

        root.addView(
            Ui.toolbar(
                ctx, "编辑题目", { nav.pop() },
                listOf(Ui.icon(ctx, R.drawable.ic_more, C.text2(ctx), 22) { more(ctx, q.bookId) })
            )
        )

        val pane = Ui.scrollPane(ctx)
        root.addView(pane.scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val body = pane.body

        body.addView(Ui.sectionHeader(ctx, "题干"))
        stemEdit = Ui.editText(ctx, "题干", q.stem, multiline = true, minLines = 4)
        body.addView(stemEdit)

        body.addView(Ui.sectionHeader(ctx, "题干配图", "图形推理等需要配图的题"))
        val box = Ui.column(ctx)
        stemImageBox = box
        body.addView(box)
        rebuildStemImage(ctx)

        body.addView(Ui.sectionHeader(ctx, "选项"))
        optionsBox = Ui.column(ctx)
        body.addView(optionsBox)
        q.options.forEachIndexed { i, option -> addOptionRow(ctx, option) }
        if (q.options.isEmpty()) addOptionRow(ctx, "")
        body.addView(Ui.textButton(ctx, "＋ 添加选项", C.primary(ctx)) { addOptionRow(ctx, "") })

        body.addView(Ui.sectionHeader(ctx, "正确答案"))
        answerRow = Ui.row(ctx)
        body.addView(answerRow)
        rebuildAnswerChips(ctx)

        body.addView(Ui.sectionHeader(ctx, "解析"))
        analysisEdit = Ui.editText(ctx, "解析（可留空）", q.analysis, multiline = true, minLines = 3)
        body.addView(analysisEdit)

        body.addView(Ui.primaryButton(ctx, "保存修改") { save(ctx) })
        body.addView(Ui.dangerButton(ctx, "删除这道题") {
            Ui.confirm(ctx, "删除题目", "删除后该题及其作答、错题记录都会消失。", danger = true) {
                Model.deleteQuestion(questionId)
                Ui.toast(ctx, "已删除")
                nav.pop()
            }
        })
        return root
    }

    // ---------------- 图片 ----------------

    private fun rebuildStemImage(ctx: Context) {
        val box = stemImageBox ?: return
        box.removeAllViews()
        if (stemImage.isNotBlank()) {
            val bmp = Images.load(stemImage)
            if (bmp != null) {
                val iv = ImageView(ctx)
                iv.setImageBitmap(bmp)
                iv.adjustViewBounds = true
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                box.addView(iv, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ))
            }
        }
        val row = Ui.row(ctx)
        row.addView(Ui.secondaryButton(ctx, if (stemImage.isBlank()) "添加图片" else "更换图片") {
            pickImage(ctx) { path ->
                if (path != null) {
                    stemImage = path
                    rebuildStemImage(ctx)
                }
            }
        })
        if (stemImage.isNotBlank()) {
            row.getChildAt(0).layoutParams = LinearLayout.LayoutParams(0, ctx.dp(44f), 1f).apply {
                rightMargin = ctx.dp(8f)
            }
            val del = Ui.secondaryButton(ctx, "移除图片") {
                stemImage = ""
                rebuildStemImage(ctx)
            }
            row.addView(del, LinearLayout.LayoutParams(0, ctx.dp(44f), 1f))
        }
        row.setPadding(0, ctx.dp(6f), 0, 0)
        box.addView(row)
    }

    private fun pickImage(ctx: Context, onPicked: (String?) -> Unit) {
        nav.host.pickDocument(arrayOf("image/*")) { uri ->
            if (uri == null) return@pickDocument
            val path = Images.saveFromUri(ctx, uri)
            if (path == null) {
                Ui.toast(ctx, "图片读取失败")
            }
            onPicked(path)
        }
    }

    // ---------------- 选项 ----------------

    private fun addOptionRow(ctx: Context, value: String) {
        val box = optionsBox ?: return
        if (optionEdits.size >= 6) {
            Ui.toast(ctx, "最多 6 个选项")
            return
        }
        val index = optionEdits.size
        val imagePath = optionImages.getOrNull(index).orEmpty()

        val wrap = Ui.column(ctx)
        wrap.setPadding(0, ctx.dp(4f), 0, ctx.dp(4f))

        val row = Ui.row(ctx)
        val letter = Ui.text(ctx, Rules.letter(index), 13f, C.text2(ctx), true)
        letter.gravity = Gravity.CENTER
        letter.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(C.surface2(ctx))
        }
        row.addView(letter, LinearLayout.LayoutParams(ctx.dp(26f), ctx.dp(26f)).apply {
            rightMargin = ctx.dp(8f)
        })

        val edit = Ui.editText(ctx, "选项内容", value)
        row.addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        optionEdits.add(edit)

        val imgBtn = Ui.icon(
            ctx,
            if (imagePath.isBlank()) R.drawable.ic_add else R.drawable.ic_check,
            if (imagePath.isBlank()) C.text3(ctx) else C.primary(ctx),
            18
        ) {
            pickImage(ctx) { path ->
                if (path != null) {
                    optionImages[index] = path
                    rebuildOptions(ctx)
                }
            }
        }
        imgBtn.setPadding(ctx.dp(8f), ctx.dp(6f), ctx.dp(4f), ctx.dp(6f))
        row.addView(imgBtn)

        val del = Ui.icon(ctx, R.drawable.ic_close, C.text3(ctx), 18) {
            collect()
            val idx = optionEdits.indexOf(edit)
            if (idx >= 0) {
                optionEdits.removeAt(idx)
                if (idx < optionImages.size) optionImages.removeAt(idx)
                if (answer >= optionEdits.size) answer = (optionEdits.size - 1).coerceAtLeast(0)
                rebuildOptions(ctx)
            }
        }
        del.setPadding(ctx.dp(6f), ctx.dp(6f), ctx.dp(2f), ctx.dp(6f))
        row.addView(del)
        wrap.addView(row)

        if (imagePath.isNotBlank()) {
            val bmp = Images.load(imagePath, 900)
            if (bmp != null) {
                val iv = ImageView(ctx)
                iv.setImageBitmap(bmp)
                iv.adjustViewBounds = true
                iv.scaleType = ImageView.ScaleType.FIT_CENTER
                wrap.addView(iv, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ctx.dp(6f) })
            }
        }
        box.addView(wrap)

        edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                rebuildAnswerChips(ctx)
            }
        })
    }

    private fun collect() {
        while (optionImages.size < optionEdits.size) optionImages.add("")
        while (optionImages.size > optionEdits.size) optionImages.removeAt(optionImages.size - 1)
    }

    private fun rebuildOptions(ctx: Context) {
        val texts = optionEdits.map { it.text.toString() }
        collect()
        val images = optionImages.toList()
        optionsBox?.removeAllViews()
        optionEdits.clear()
        optionImages.clear()
        texts.forEachIndexed { i, t ->
            optionImages.add(images.getOrNull(i).orEmpty())
            addOptionRow(ctx, t)
        }
        rebuildAnswerChips(ctx)
    }

    private fun rebuildAnswerChips(ctx: Context) {
        val row = answerRow ?: return
        row.removeAllViews()
        val count = optionEdits.size.coerceAtLeast(1)
        if (answer >= count) answer = count - 1
        if (answer < 0) answer = 0
        for (i in 0 until count) {
            val selected = i == answer
            val chip = Ui.text(ctx, Rules.letter(i), 13.5f, if (selected) 0xFFFFFFFF.toInt() else C.text2(ctx), true)
            chip.gravity = Gravity.CENTER
            chip.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (selected) C.primary(ctx) else C.surface2(ctx))
                setStroke(ctx.dp(1f), if (selected) C.primary(ctx) else C.border(ctx))
            }
            chip.layoutParams = LinearLayout.LayoutParams(ctx.dp(40f), ctx.dp(40f)).apply {
                rightMargin = ctx.dp(8f)
            }
            chip.setOnClickListener {
                answer = i
                rebuildAnswerChips(ctx)
            }
            row.addView(chip)
        }
    }

    private fun save(ctx: Context) {
        val stem = stemEdit.text.toString()
        val options = optionEdits.map { it.text.toString().trim() }
        val nonEmpty = options.filter { it.isNotEmpty() }
        if (stem.isBlank() && stemImage.isBlank()) {
            Ui.toast(ctx, "题干不能为空（也可以只放一张图）")
            return
        }
        // 图片题允许用 A/B/C/D 占位选项
        if (nonEmpty.size < 2) {
            Ui.toast(ctx, "至少需要 2 个选项")
            return
        }
        if (answer !in nonEmpty.indices) {
            Ui.toast(ctx, "请选择正确答案")
            return
        }
        collect()
        val imagesForOptions = if (optionImages.size == options.size) optionImages.toList() else emptyList()
        try {
            Model.updateQuestion(
                questionId,
                stem,
                options,
                answer,
                analysisEdit.text.toString(),
                stemImage,
                imagesForOptions
            )
            Ui.toast(ctx, "已保存")
            nav.pop()
        } catch (e: Exception) {
            Ui.toast(ctx, e.message ?: "保存失败")
        }
    }

    private fun more(ctx: Context, bookId: Long) {
        Ui.sheetActions(
            ctx, "题目操作",
            listOf(
                "查看所在分组" to {
                    Model.getQuestion(questionId)?.let { q ->
                        nav.push(QListScreen(nav, bookId, q.groupId))
                    }
                },
                "移出错题本" to {
                    Model.removeWrongOfQuestion(questionId)
                    Ui.toast(ctx, "已移出")
                }
            )
        )
    }
}
