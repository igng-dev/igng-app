package net.igng.mcstatus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import net.igng.core.auth.AuthTabHost
import net.igng.core.auth.AuthTabLauncher

class MainActivity : ComponentActivity(), AuthTabHost {
    override val authTab = AuthTabLauncher(this) { (application as IgngApplication).container.sessionManager }

    private val shortcutEvents = Channel<String>(Channel.BUFFERED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as IgngApplication
        setContent {
            IgngMcApp(
                container = app.container,
                incomingShortcuts = shortcutEvents.receiveAsFlow(),
            )
        }
        if (savedInstanceState == null) handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (authTab.handleIntent(intent?.data)) {
            // Avoid replaying an already consumed callback on recreation.
            intent?.data = null
            return
        }
        intent?.getStringExtra(EXTRA_SHORTCUT_ACTION)?.takeIf { it.isNotBlank() }?.let { action ->
            shortcutEvents.trySend(action)
        }
    }
}
