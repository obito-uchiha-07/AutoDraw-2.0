package com.obito.autodraw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        VyroxDrawingSession.service?.markDashboardForeground()
        // Keep the drawing executor from targeting the VYROX dashboard itself.
        // Resume drawing from the floating controls after returning to the target app.
        if (VyroxDrawingSession.running && !VyroxDrawingSession.paused) {
            VyroxDrawingSession.pause()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        window.requestFeature(android.view.Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 11, 19)
        window.navigationBarColor = android.graphics.Color.rgb(8, 11, 19)
        setContent { VyroxAppShell() }
    }
}
