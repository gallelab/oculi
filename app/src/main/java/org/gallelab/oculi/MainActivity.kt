package org.gallelab.oculi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.gallelab.oculi.ui.OculiRoot
import org.gallelab.oculi.ui.theme.OculiTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as OculiApp
        setContent {
            OculiTheme {
                OculiRoot(app = app)
            }
        }
    }
}
