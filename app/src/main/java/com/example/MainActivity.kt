package com.example

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainViewModel
import com.example.ui.RelayTalkRoot
import com.example.ui.theme.RelayTalkTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var activeVolumeKeyCode: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            RelayTalkTheme(themeMode = settings.themeMode) {
                RelayTalkRoot(viewModel = viewModel)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isVolumeKey = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
        if (isVolumeKey && viewModel.isVolumePttEnabled()) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0 && activeVolumeKeyCode == null) {
                        activeVolumeKeyCode = code
                        viewModel.onPttPressStart(viaVolumeButton = true)
                    }
                    return true
                }
                KeyEvent.ACTION_UP -> {
                    if (activeVolumeKeyCode == code || activeVolumeKeyCode != null) {
                        activeVolumeKeyCode = null
                        viewModel.onPttRelease(viaVolumeButton = true)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        if (activeVolumeKeyCode != null) {
            activeVolumeKeyCode = null
            viewModel.onPttRelease(viaVolumeButton = true)
        }
        super.onPause()
    }
}
