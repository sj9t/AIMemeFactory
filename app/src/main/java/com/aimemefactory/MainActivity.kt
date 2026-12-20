package com.aimemefactory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aimemefactory.domain.model.UserPreferences
import com.aimemefactory.ui.navigation.AiMemeFactoryRoot
import com.aimemefactory.ui.theme.AiMemeFactoryTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AiMemeFactoryApp).container

        setContent {
            val prefs by container.settingsRepository.preferences
                .collectAsStateWithLifecycle(initialValue = UserPreferences())

            AiMemeFactoryTheme(
                themeMode = prefs.themeMode,
                useDynamicColor = prefs.useDynamicColor,
            ) {
                AiMemeFactoryRoot(container = container)
            }
        }
    }
}
