package net.igng.bbs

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
    override val authTab = AuthTabLauncher(this) { (application as BbsApplication).container.sessionManager }


    private val deepLinkEvents = Channel<BbsRoute>(Channel.BUFFERED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as BbsApplication

        setContent {
            BbsAppRoot(
                container = app.container,
                incomingDeepLinks = deepLinkEvents.receiveAsFlow(),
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
