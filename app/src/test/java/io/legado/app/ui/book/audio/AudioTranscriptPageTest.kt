package io.legado.app.ui.book.audio

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.legado.app.R
import io.legado.app.constant.ReadAloudBgMode
import io.legado.app.data.repository.CoverAlbumRepository
import io.legado.app.data.repository.SettingsRepository
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.domain.usecase.CoverAlbumUseCase
import io.legado.app.help.config.AppConfigStore
import io.legado.app.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Rule
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import splitties.init.injectAsAppCtx

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "zh-rCN-w398dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AudioTranscriptPageTest {
    @get:Rule val compose = createComposeRule()

    @After fun close() = stopKoin()

    @Test
    fun transcriptRemainsAccessibleWhileLoadingAndAfterSwitchingChapters() {
        val app = RuntimeEnvironment.getApplication().also { it.injectAsAppCtx() }
        AppConfigStore.init(app)
        startKoin {
            modules(module {
                single { CoverAlbumUseCase(CoverAlbumRepository(app, SettingsRepository())) }
            })
        }
        val state = mutableStateOf(AudioPlayUiState(canLogin = true, bgMode = ReadAloudBgMode.Solid))
        val events = mutableListOf<AudioPlayIntent>()
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                AppTheme(AppUiConfiguration(), applyBackground = false) {
                    AudioPlayScreenContent(state.value, { events.add(it) }, {})
                }
            }
        }
        compose.onNodeWithContentDescription(app.getString(R.string.audio_play_transcript))
            .assertIsDisplayed().assertHasClickAction().performClick()
        compose.onNodeWithText(app.getString(R.string.audio_transcript_hint)).assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(isLoading = true) }
        compose.onNodeWithText(app.getString(R.string.data_loading)).assertIsDisplayed()
        compose.runOnIdle {
            state.value = state.value.copy(isLoading = false, lyricLines = parseAudioLyrics("[00:02]第一句"))
        }
        compose.onNodeWithText("第一句").assertIsDisplayed().performClick()
        assertEquals(AudioPlayIntent.SeekTo(2000), events.last())
        compose.runOnIdle {
            state.value = state.value.copy(chapterIndex = 1, lyricLines = parseAudioLyrics("下一章"))
        }
        compose.onNodeWithText("第一句").assertDoesNotExist()
        compose.onNodeWithText("下一章").assertIsDisplayed()
    }
}
