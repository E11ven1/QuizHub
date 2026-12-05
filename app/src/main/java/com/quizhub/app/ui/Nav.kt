package com.quizhub.app.ui

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/** 一个页面。每次导航都会重建视图，页面本身只负责「怎么画」。 */
abstract class Screen(val nav: Nav) {
    abstract fun createView(ctx: Context): View
    open val showsBottomBar: Boolean = false
}

class Tab(val label: String, val iconRes: Int, val factory: (Nav) -> Screen)

/** 极简导航栈：push / pop / 切 Tab，返回键逐层回退。 */
class Nav(
    val host: com.quizhub.app.MainActivity,
    private val container: FrameLayout,
    private val bottomBar: View,
    private val tabs: List<Tab>,
    private val onTabChanged: (Int) -> Unit
) {
    private val stack = ArrayList<Screen>()
    private var tabIndex = 0

    val currentTab: Int get() = tabIndex

    fun start() {
        tabIndex = 0
        stack.clear()
        stack.add(tabs[0].factory(this))
        onTabChanged(0)
        render()
    }

    fun switchTab(index: Int) {
        tabIndex = index
        stack.clear()
        stack.add(tabs[index].factory(this))
        onTabChanged(index)
        render()
    }

    fun push(screen: Screen) {
        stack.add(screen)
        render()
    }

    /** 用新页面顶掉当前页（例如导入完成页）。 */
    fun replaceTop(screen: Screen) {
        if (stack.isNotEmpty()) stack[stack.size - 1] = screen else stack.add(screen)
        render()
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.size - 1)
        render()
        return true
    }

    fun refresh() = render()

    fun current(): Screen = stack.last()

    private fun render() {
        val screen = current()
        container.removeAllViews()
        val view = screen.createView(host)
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        bottomBar.visibility = if (screen.showsBottomBar) View.VISIBLE else View.GONE
        updateInsets()
    }

    /** 没有底部 Tab 的页面，把内容抬到系统导航栏之上。 */
    fun updateInsets() {
        val pad = if (bottomBar.visibility == View.VISIBLE) 0 else host.bottomInsetPx
        if (container.paddingBottom != pad) {
            container.setPadding(0, 0, 0, pad)
        }
    }

    fun back(): Boolean {
        if (pop()) return true
        if (tabIndex != 0) {
            switchTab(0)
            return true
        }
        return false
    }
}
