package app.orbit.android

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import app.orbit.android.link.LinkState
import app.orbit.android.ui.OrbitShell
import app.orbit.android.ui.theme.OrbitTheme

class MainActivity : ComponentActivity() {
    private var askingForScreenCapture = false

    private val screenCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        askingForScreenCapture = false
        (application as OrbitApp).controller.mirrorConsent(result.resultCode, result.data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val controller = (application as OrbitApp).controller
        // The PC asked to show this screen: Android requires the permission dialog to come from a visible screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                controller.mirrorRequest.collect { request ->
                    if (request != null && !askingForScreenCapture) {
                        askingForScreenCapture = true
                        val manager = getSystemService(MediaProjectionManager::class.java)
                        screenCapture.launch(manager.createScreenCaptureIntent())
                    }
                }
            }
        }
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            OrbitTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    OrbitShell(controller)
                }
            }
        }
    }

    // Android only lets an app read the clipboard once its window has focus, so this is the moment to sync.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) (application as OrbitApp).controller.syncClipboardIfChanged()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShare(intent)
    }

    /** Text from the Android share sheet opens the share screen; files are sent straight away while connected. */
    private fun handleShare(intent: Intent?) {
        intent ?: return
        val controller = (application as OrbitApp).controller
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (stream != null) controller.shareFiles(listOf(stream)) else controller.offerSharedText(intent.getStringExtra(Intent.EXTRA_TEXT))
            }
            Intent.ACTION_VIEW -> {
                // A scanned pairing code from this PC's Orbit window opens as orbit://pair?...
                val link = intent.dataString ?: return
                val invite = app.orbit.android.link.PairInvite.parse(link)
                if (invite != null) controller.connectWithInvite(invite) else controller.reportPairLinkProblem()
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val streams = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (!streams.isNullOrEmpty()) controller.shareFiles(streams)
            }
        }
    }
}
