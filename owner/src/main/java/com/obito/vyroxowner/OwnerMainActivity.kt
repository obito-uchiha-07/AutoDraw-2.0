package com.obito.vyroxowner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class OwnerMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 12, 16)
        window.navigationBarColor = android.graphics.Color.rgb(9, 12, 16)
        setContent { OwnerApp() }
    }
}
