package com.quizhub.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.quizhub.app.data.Db
import com.quizhub.app.data.Model
import com.quizhub.app.data.PdfText

class QuizHubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Db.init(this)
        PdfText.init(this)
        applyTheme(Model.theme)
    }

    companion object {
        fun applyTheme(theme: String) {
            val mode = when (theme) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            if (AppCompatDelegate.getDefaultNightMode() != mode) {
                AppCompatDelegate.setDefaultNightMode(mode)
            }
        }
    }
}
