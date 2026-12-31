package io.legado.app.feature.manga.translation

import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.BuildConfig
import io.legado.app.R
import io.legado.app.domain.model.manga.MangaOcrModelPhase
import io.legado.app.domain.model.manga.MangaVisionModelState
import io.legado.app.domain.model.settings.AppUiConfiguration
import io.legado.app.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class MangaComponentUiTest {
    @Test fun downloadPauseResumeAndConfirmRemoval() {
        assumeTrue(BuildConfig.DEBUG)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val events = LinkedBlockingQueue<MangaComponentAction>()
        val state = mutableStateOf(MangaVisionModelState(MangaOcrModelPhase.MISSING, 0, 100))
        fun click(id: Int) {
            val label = context.getString(id)
            repeat(50) {
                val root = instrumentation.uiAutomation.rootInActiveWindow
                if (root?.packageName == context.packageName) {
                    fun collect(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
                        listOf(node) + (0 until node.childCount).flatMap { index ->
                            node.getChild(index)?.let { collect(it) }.orEmpty()
                        }
                    val nodes = collect(root)
                    for (node in nodes) {
                        if (node.text?.toString() != label && node.contentDescription?.toString() != label) continue
                        var button: AccessibilityNodeInfo? = node
                        while (button != null && !button.isClickable) button = button.parent
                        if (button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
                    }
                }
                Thread.sleep(100)
            }
            error("Missing action: $label")
        }
        ActivityScenario.launch(ComponentActivity::class.java).use { host ->
            host.onActivity { activity ->
                activity.setContent {
                    AppTheme(AppUiConfiguration()) {
                        MangaComponentControls(MangaComponent.ML_KIT, state.value) { intent ->
                            val action = (intent as MangaTranslationIntent.ManageComponent).action
                            events.offer(action)
                            state.value = when (action) {
                                MangaComponentAction.DOWNLOAD -> state.value.copy(
                                    phase = MangaOcrModelPhase.DOWNLOADING, downloadedBytes = 20)
                                MangaComponentAction.PAUSE -> state.value.copy(phase = MangaOcrModelPhase.MISSING)
                                MangaComponentAction.DELETE -> MangaVisionModelState()
                            }
                        }
                    }
                }
            }
            click(R.string.manga_component_download)
            assertEquals(MangaComponentAction.DOWNLOAD, events.poll(2, TimeUnit.SECONDS))
            click(R.string.manga_component_pause)
            assertEquals(MangaComponentAction.PAUSE, events.poll(2, TimeUnit.SECONDS))
            click(R.string.manga_component_resume)
            assertEquals(MangaComponentAction.DOWNLOAD, events.poll(2, TimeUnit.SECONDS))
            host.onActivity { state.value = MangaVisionModelState(MangaOcrModelPhase.READY, 100, 100) }
            click(R.string.delete)
            Thread.sleep(550)
            assertEquals(0, events.size)
            click(R.string.delete)
            assertEquals(MangaComponentAction.DELETE, events.poll(2, TimeUnit.SECONDS))
        }
    }
}
