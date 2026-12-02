package org.gallelab.oculi

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ui.OculiRoot
import org.gallelab.oculi.ui.theme.OculiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val app = application as OculiApp
        setContent {
            val settings by app.preferences.settingsFlow.collectAsState(initial = UserSettings())
            DisposableEffect(settings.nightModeEnabled) {
                if (settings.nightModeEnabled) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                    )
                    window.decorView.setBackgroundColor(Color.BLACK)
                    window.attributes = window.attributes.apply {
                        screenBrightness = 0.18f
                    }
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                    )
                    window.decorView.setBackgroundColor(Color.parseColor("#FAF8F2"))
                    window.attributes = window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                }
                onDispose {}
            }
            OculiTheme(nightMode = settings.nightModeEnabled) {
                OculiRoot(app = app, settings = settings)
            }
        }
    }
}
