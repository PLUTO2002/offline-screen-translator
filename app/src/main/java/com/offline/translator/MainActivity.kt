package com.offline.translator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.offline.translator.ui.screens.OfflineTranslatorApp
import com.offline.translator.ui.theme.OfflineTranslatorTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OfflineTranslatorTheme {
                OfflineTranslatorApp()
            }
        }
    }
}
