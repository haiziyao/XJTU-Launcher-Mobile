package cn.xjtu.launcher

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.xjtu.launcher.app.LauncherApp
import cn.xjtu.launcher.data.LocalProfileStore
import cn.xjtu.launcher.data.SchoolModel
import cn.xjtu.launcher.design.LauncherTheme
import cn.xjtu.launcher.design.isDarkAppearance
import cn.xjtu.launcher.platform.update.notifyUpdated

class MainActivity : ComponentActivity() {
    private val school by viewModels<SchoolModel> {
        viewModelFactory { initializer { SchoolModel(LocalProfileStore(applicationContext)) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Use the saved mode while the first Compose frame is being prepared.
        if (isDarkAppearance(this)) window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        notifyUpdated(this)
        setContent {
            LauncherTheme {
                LauncherApp(school)
                cn.xjtu.launcher.diagnostics.FeedbackPrompt((application as LauncherApplication).feedback)
            }
        }
    }
}
