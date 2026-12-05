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
}
