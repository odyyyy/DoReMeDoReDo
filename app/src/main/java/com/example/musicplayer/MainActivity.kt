package com.example.musicplayer

import android.animation.ValueAnimator
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.musicplayer.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.domain.repository.FolderRepository
import com.example.musicplayer.navigation.AppNavigation
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.presentation.components.StartupLogo
import com.example.musicplayer.ui.theme.DoReMeDoReDoTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var playerController: PlayerController

    @Inject
    lateinit var userMessageBus: UserMessageBus

    @Inject
    lateinit var folderRepository: FolderRepository

    @Inject
    lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_DoReMeDoReDo)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val showIntro = savedInstanceState == null && ValueAnimator.areAnimatorsEnabled()
        setContent {
            DoReMeDoReDoTheme {
                // No Surface here: the app-level Scaffold in AppNavigation paints
                // the same background over the whole window. Stacking a second
                // opaque full-screen layer underneath only adds overdraw to
                // every frame. The window background from `themes.xml` covers
                // the very first frame before Scaffold is laid out.
                AppNavigation(userMessages = userMessageBus)
                if (showIntro) {
                    StartupLogo(settingsRepository.isStartupAnimationEnabled)
                }
            }
        }

        // Commands connect on demand. Only a saved session needs a binding
        // before the user interacts with playback.
        lifecycleScope.launch {
            if (settingsRepository.lastPlaybackState.first() != null) {
                playerController.connect()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        folderRepository.refreshSelectedFolderAccess()
    }
}
