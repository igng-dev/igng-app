package net.igng.ink

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import net.igng.core.auth.AuthTabHost
import net.igng.core.auth.AuthTabLauncher
import net.igng.ink.feature.reader.InkVolumeKeyBridge
import net.igng.ink.feature.reader.LocalInkVolumeKeyBridge

class MainActivity : ComponentActivity(), AuthTabHost {
    override val authTab = AuthTabLauncher(this) { (application as InkApplication).container.sessionManager }


    private val deepLinkEvents = Channel<InkRoute>(Channel.BUFFERED)
    private val volumeKeyBridge = InkVolumeKeyBridge()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as InkApplication

        setContent {
            CompositionLocalProvider(LocalInkVolumeKeyBridge provides volumeKeyBridge) {
                InkAppRoot(
                    container = app.container,
                    incomingDeepLinks = deepLinkEvents.receiveAsFlow(),
                )
            }
        }

        if (savedInstanceState == null) handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (volumeKeyBridge.interceptActive &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val direction = if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) -1 else +1
                volumeKeyBridge.dispatch(direction)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (authTab.handleIntent(uri)) {
            // Avoid replaying an already consumed callback on recreation.
            intent?.data = null
            return
        }

        AppRoutes.resolveDeepLink(uri)?.let { route ->
            deepLinkEvents.trySend(route)
        }
    }
}
