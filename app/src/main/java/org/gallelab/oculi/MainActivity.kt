package org.gallelab.oculi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import org.gallelab.oculi.data.UserSettings
import org.gallelab.oculi.ui.OculiRoot
import org.gallelab.oculi.ui.theme.OculiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as OculiApp
        setContent {
            val settings by app.preferences.settingsFlow.collectAsState(initial = UserSettings())
            OculiTheme(nightMode = settings.nightModeEnabled) {
                OculiRoot(app = app, settings = settings)
            }
        }
    }
}
