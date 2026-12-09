package com.quizhub.app.ui

import android.content.Context
import com.quizhub.app.data.Category
import com.quizhub.app.data.Model

/** 分类选择弹窗：支持一级/二级，以及就地新建。 */
object CategoryPicker {

    private const val NEW_TOP = -1L
    private const val NEW_SUB = -2L

    fun pick(ctx: Context, current: Long, onPick: (Long) -> Unit) {
        val cats = Model.listCategories()
        val tops = cats.filter { it.isTop }
        val items = ArrayList<Pair<String, Long>>()
        items.add("不分类" to 0L)
        for (t in tops) {
            items.add(t.name to t.id)
            for (s in cats.filter { it.parentId == t.id }) {
                items.add("    └ ${s.name}" to s.id)
            }
        }
        items.add("＋ 新建一级分类" to NEW_TOP)
        items.add("＋ 新建二级分类" to NEW_SUB)

        val labels = items.map { (label, id) ->
            if (current > 0 && id == current) "✓ $label" else label
        }
        Ui.choose(ctx, "选择分类", labels) { which ->
            when (val id = items[which].second) {
                NEW_TOP -> Ui.input(ctx, "新建一级分类", "分类名称") { name ->
                    if (name.isNotBlank()) onPick(Model.addCategory(name))
                }
                NEW_SUB -> pickParent(ctx, tops) { parentId ->
                    Ui.input(ctx, "新建二级分类", "在「${parentName(tops, parentId)}」下") { name ->
                        if (name.isNotBlank()) onPick(Model.addCategory(name, parentId))
                    }
                }
                else -> onPick(id)
            }
        }
    }

    private fun pickParent(ctx: Context, tops: List<Category>, onPick: (Long) -> Unit) {
        if (tops.isEmpty()) {
            Ui.toast(ctx, "先建一个一级分类")
            return
        }
        Ui.choose(ctx, "放在哪个一级分类下", tops.map { it.name }) { i ->
            onPick(tops[i].id)
        }
    }

    fun parentName(tops: List<Category>, id: Long): String =
        tops.firstOrNull { it.id == id }?.name ?: "未命名"

    /** 只选二级（导入时用）：返回一级 + 可选的二级。 */
    fun pickTwoLevel(ctx: Context, topId: Long, subId: Long, onPick: (top: Long, sub: Long) -> Unit) {
        val tops = Model.listTopCategories()
        val labels = ArrayList<String>()
        labels.add("不分类")
        tops.forEach { labels.add(it.name) }
        labels.add("＋ 新建一级")
        Ui.choose(ctx, "一级分类", labels) { i ->
            when {
                i == 0 -> onPick(0, 0)
                i == labels.size - 1 -> Ui.input(ctx, "新建一级分类", "分类名称") { name ->
                    if (name.isNotBlank()) {
                        val id = Model.addCategory(name)
                        onPick(id, 0)
                    }
                }
                else -> {
                    val top = tops[i - 1]
                    pickSub(ctx, top) { sub -> onPick(top.id, sub) }
                }
            }
        }
    }

    private fun pickSub(ctx: Context, top: Category, onPick: (Long) -> Unit) {
        val subs = Model.listSubCategories(top.id)
        val labels = ArrayList<String>()
        labels.add("（不设二级，直接归到「${top.name}」）")
        subs.forEach { labels.add(it.name) }
        labels.add("＋ 新建二级")
        Ui.choose(ctx, "二级分类", labels) { i ->
            when {
                i == 0 -> onPick(0)
                i == labels.size - 1 -> Ui.input(ctx, "新建二级分类", "分类名称") { name ->
                    if (name.isNotBlank()) onPick(Model.addCategory(name, top.id))
                }
                else -> onPick(subs[i - 1].id)
            }
        }
    }

    /** 三级选择（导入用）：一级 → 二级 → 三级，每级都可以「不设」。 */
    fun pickThreeLevel(
        ctx: Context,
        topId: Long,
        subId: Long,
        thirdId: Long,
        onPick: (top: Long, sub: Long, third: Long) -> Unit
    ) {
        val tops = Model.listTopCategories()
        val labels = ArrayList<String>()
        labels.add("不分类")
        tops.forEach { labels.add(it.name) }
        labels.add("＋ 新建一级")
        Ui.choose(ctx, "一级分类", labels) { i ->
            when {
                i == 0 -> onPick(0, 0, 0)
                i == labels.size - 1 -> Ui.input(ctx, "新建一级分类", "分类名称") { name ->
                    if (name.isNotBlank()) onPick(Model.addCategory(name), 0, 0)
                }
                else -> pickSub3(ctx, tops[i - 1]) { sub -> onPick(tops[i - 1].id, sub, 0) }
            }
        }
    }

    private fun pickSub3(ctx: Context, top: Category, onPick: (Long) -> Unit) {
        val subs = Model.listSubCategories(top.id)
        val labels = ArrayList<String>()
        labels.add("（不设二级，直接归到「${top.name}」）")
        subs.forEach { labels.add(it.name) }
        labels.add("＋ 新建二级")
        Ui.choose(ctx, "二级分类", labels) { i ->
            when {
                i == 0 -> onPick(0)
                i == labels.size - 1 -> Ui.input(ctx, "新建二级分类", "分类名称") { name ->
                    if (name.isNotBlank()) onPick(Model.addCategory(name, top.id))
                }
                else -> pickThird(ctx, top, subs[i - 1], onPick)
            }
        }
    }

    private fun pickThird(ctx: Context, top: Category, sub: Category, onPick: (Long) -> Unit) {
        val thirds = Model.listSubCategories(sub.id)
        val labels = ArrayList<String>()
        labels.add("（不设三级，直接归到「${sub.name}」）")
        thirds.forEach { labels.add(it.name) }
        labels.add("＋ 新建三级")
        Ui.choose(ctx, "三级分类", labels) { i ->
            when {
                i == 0 -> onPick(sub.id)
                i == labels.size - 1 -> Ui.input(ctx, "新建三级分类", "分类名称") { name ->
                    if (name.isNotBlank()) onPick(Model.addCategory(name, sub.id))
                }
                else -> onPick(thirds[i - 1].id)
            }
        }
    }

    /** 从零建一个分类（一级/二级/三级均可），用于「全部」页面上的 ＋ 按钮。 */
    fun create(ctx: Context, onDone: () -> Unit = {}) {
        Ui.choose(ctx, "新建分类", listOf("一级分类", "二级分类", "三级分类")) { i ->
            when (i) {
                0 -> Ui.input(ctx, "新建一级分类", "分类名称") { name ->
                    if (name.isNotBlank()) { Model.addCategory(name); onDone() }
                }
                1 -> {
                    val tops = Model.listTopCategories()
                    if (tops.isEmpty()) { Ui.toast(ctx, "先建一个一级分类"); return@choose }
                    Ui.choose(ctx, "放在哪个一级分类下", tops.map { it.name }) { k ->
                        Ui.input(ctx, "新建二级分类", "分类名称") { name ->
                            if (name.isNotBlank()) { Model.addCategory(name, tops[k].id); onDone() }
                        }
                    }
                }
                else -> {
                    val tops = Model.listTopCategories()
                    if (tops.isEmpty()) { Ui.toast(ctx, "先建一个一级分类"); return@choose }
                    Ui.choose(ctx, "选一级分类", tops.map { it.name }) { k ->
                        val subs = Model.listSubCategories(tops[k].id)
                        if (subs.isEmpty()) { Ui.toast(ctx, "先给「${tops[k].name}」建二级分类"); return@choose }
                        Ui.choose(ctx, "选二级分类", subs.map { it.name }) { m ->
                            Ui.input(ctx, "新建三级分类", "分类名称") { name ->
                                if (name.isNotBlank()) { Model.addCategory(name, subs[m].id); onDone() }
                            }
                        }
                    }
                }
            }
        }
    }}
