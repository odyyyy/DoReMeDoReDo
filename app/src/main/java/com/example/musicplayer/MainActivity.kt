package com.example.musicplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.navigation.AppNavigation
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.ui.theme.DoReMeDoReDoTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var playerController: PlayerController

    @Inject
    lateinit var userMessageBus: UserMessageBus

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DoReMeDoReDoTheme {
                // No Surface here: the app-level Scaffold in AppNavigation paints
                // the same background over the whole window. Stacking a second
                // opaque full-screen layer underneath only adds overdraw to
                // every frame. The window background from `themes.xml` covers
                // the very first frame before Scaffold is laid out.
                AppNavigation(userMessages = userMessageBus)
            }
        }

        // Connecting binds the playback service, which creates the single
        // ExoPlayer, its renderers and the MediaSession on the main thread.
        // It is deferred past the first frames so startup composition, the
        // initial Room read and the first draw are not competing with service
        // creation for the main thread. Commands issued earlier are queued by
        // PlayerController and replayed once the connection is ready, so a tap
        // during this window still starts playback.
        window.decorView.postDelayed(
            { playerController.connect() },
            PLAYBACK_CONNECT_DELAY_MS,
        )
    }

    private companion object {
        /** Delay before binding the playback service after the first frame. */
        const val PLAYBACK_CONNECT_DELAY_MS = 250L
    }
}
