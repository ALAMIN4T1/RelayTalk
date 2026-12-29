package com.example

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppTab
import com.example.ui.MainViewModel
import com.example.ui.RelayTalkRoot
import com.example.ui.theme.RelayTalkTheme
import com.example.widget.RelayWidgetContract

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var activeVolumeKeyCode: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleWidgetIntent(intent)
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            RelayTalkTheme(themeMode = settings.themeMode) {
                RelayTalkRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    private fun handleWidgetIntent(intent: Intent?) {
        val tabName = intent?.getStringExtra(RelayWidgetContract.EXTRA_OPEN_TAB)
        if (tabName != null) {
            runCatching { AppTab.valueOf(tabName) }.getOrNull()?.let { viewModel.selectTab(it) }
            intent.removeExtra(RelayWidgetContract.EXTRA_OPEN_TAB)
        }
        if (intent?.getBooleanExtra(RelayWidgetContract.EXTRA_TRIGGER_ALARM, false) == true) {
            viewModel.openSendAlarmDialog()
            intent.removeExtra(RelayWidgetContract.EXTRA_TRIGGER_ALARM)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isRemoteToggleKey = code == KeyEvent.KEYCODE_HEADSETHOOK ||
            code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            code == KeyEvent.KEYCODE_MEDIA_PLAY ||
            code == KeyEvent.KEYCODE_MEDIA_PAUSE
        if (isRemoteToggleKey) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                viewModel.onRemoteToggleTalk(viaVolumeButton = true)
            }
            return true
        }

        val isVolumeKey = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
        if (isVolumeKey && viewModel.isVolumePttEnabled()) {
            if (viewModel.isLatchMode()) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    viewModel.onRemoteToggleTalk(viaVolumeButton = true)
                }
                return true
            }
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
        if (activeVolumeKeyCode != null && !viewModel.isLatchMode()) {
            activeVolumeKeyCode = null
            viewModel.onPttRelease(viaVolumeButton = true)
        }
        super.onPause()
    }
}
