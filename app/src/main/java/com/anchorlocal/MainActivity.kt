package com.anchorlocal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.anchorlocal.ui.MainScaffold
import com.anchorlocal.ui.theme.AnchorLocalTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AnchorLocalApp).container
        setContent {
            AnchorLocalTheme {
                MainScaffold(container = container)
            }
        }
    }
}
