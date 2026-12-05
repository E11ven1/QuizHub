package com.quizhub.app

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.quizhub.app.ui.C
import com.quizhub.app.ui.Nav
import com.quizhub.app.ui.Tab
import com.quizhub.app.ui.dp
import com.quizhub.app.ui.screens.BankScreen
import com.quizhub.app.ui.screens.HomeScreen
import com.quizhub.app.ui.screens.StatsScreen
import com.quizhub.app.ui.screens.WrongScreen

class MainActivity : AppCompatActivity() {

    private lateinit var nav: Nav
    var bottomInsetPx: Int = 0
    private var lastBackAt: Long = 0L
    private lateinit var bottomBar: LinearLayout
    private val tabViews = ArrayList<LinearLayout>()

    private var pendingOpen: ((Uri?) -> Unit)? = null
    private var pendingCreate: ((Uri?) -> Unit)? = null

    private val openLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb = pendingOpen
        pendingOpen = null
        cb?.invoke(uri)
    }

    private var pendingImages: ((List<Uri>) -> Unit)? = null

    private val imageLauncher =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            val cb = pendingImages
            pendingImages = null
            cb?.invoke(uris ?: emptyList())
        }

    private val createLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val cb = pendingCreate
            pendingCreate = null
            cb?.invoke(uri)
        }

    /** 拉起系统文件选择器（PDF / JSON / 文本）。 */
    fun pickDocument(mimes: Array<String>, onPick: (Uri?) -> Unit) {
        pendingOpen = onPick
        openLauncher.launch(mimes)
    }

    /** 一次选多张图片（图片题导入）。 */
    fun pickImageFiles(onPicked: (List<Uri>) -> Unit) {
        pendingImages = onPicked
        imageLauncher.launch("image/*")
    }

    /** 拉起「另存为」。 */
    fun createDocument(suggestedName: String, onReady: (Uri?) -> Unit) {
        pendingCreate = onReady
        createLauncher.launch(suggestedName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.bg(this@MainActivity))
        }
        val content = FrameLayout(this)
        root.addView(
            content,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        bottomBar = buildBottomBar()
        root.addView(
            bottomBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(root)

        val tabs = listOf(
            Tab("刷题", R.drawable.ic_practice) { HomeScreen(it) },
            Tab("题库", R.drawable.ic_bank) { BankScreen(it) },
            Tab("错题本", R.drawable.ic_wrong) { WrongScreen(it) },
            Tab("统计", R.drawable.ic_stats) { StatsScreen(it) }
        )
        nav = Nav(this, content, bottomBar, tabs) { index -> selectTab(index) }
        nav.start()

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, 0)
            bottomBar.setPadding(0, dp(9f), 0, dp(9f) + bars.bottom)
            bottomInsetPx = bars.bottom
            if (::nav.isInitialized) nav.updateInsets()
            insets
        }
        applySystemBarAppearance()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (nav.back()) return
                val now = System.currentTimeMillis()
                if (now - lastBackAt < 2000) {
                    finish()
                } else {
                    lastBackAt = now
                    android.widget.Toast.makeText(this@MainActivity, "再按一次退出", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    private fun applySystemBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !night
            isAppearanceLightNavigationBars = !night
        }
    }

    private fun buildBottomBar(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setBackgroundColor(C.surface(this))
        bar.elevation = dp(8f).toFloat()
        val items = listOf(
            Triple("刷题", R.drawable.ic_practice, 0),
            Triple("题库", R.drawable.ic_bank, 1),
            Triple("错题本", R.drawable.ic_wrong, 2),
            Triple("统计", R.drawable.ic_stats, 3)
        )
        for ((label, iconRes, index) in items) {
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            item.setPadding(0, dp(9f), 0, dp(9f))

            val icon = ImageView(this)
            icon.setImageResource(iconRes)
            icon.layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }

            val text = TextView(this)
            text.text = label
            text.setTextSize(11f)
            text.gravity = Gravity.CENTER
            text.setPadding(0, dp(4f), 0, 0)
            text.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )

            item.addView(icon)
            item.addView(text)
            item.setOnClickListener { nav.switchTab(index) }
            bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            tabViews.add(item)
        }
        return bar
    }

    private fun selectTab(index: Int) {
        tabViews.forEachIndexed { i, item ->
            val selected = i == index
            val color = if (selected) C.primary(this) else C.text3(this)
            val icon = item.getChildAt(0) as ImageView
            val label = item.getChildAt(1) as TextView
            icon.imageTintList = ColorStateList.valueOf(color)
            label.setTextColor(color)
            label.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }
}
