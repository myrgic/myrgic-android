package com.myrgic.stage

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myrgic.stage.ui.StageScreen
import com.myrgic.stage.ui.StageTheme

class MainActivity : ComponentActivity() {
    private val model: StageViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val update = model.update?.collectAsStateWithLifecycle()?.value
            LifecycleStartEffect(Unit) {
                model.setVisible(true)
                onStopOrDispose { model.setVisible(false) }
            }
            StageTheme { StageScreen(state, model.actions(), update) }
        }
    }
}
