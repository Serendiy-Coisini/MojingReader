package io.legado.app.ui.book.read.sheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.constant.PageAnim
import io.legado.app.data.repository.ReadPreferences
import io.legado.app.data.repository.ReadSettingsRepository
import io.legado.app.model.ReadBook
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.settingItem.TinyDropdownSettingItem
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun PageAnimConfigSheet(
    onDismissRequest: () -> Unit,
    onAnimChanged: () -> Unit,
) {
    val readSettingsRepository: ReadSettingsRepository = koinInject()
    val preferences by readSettingsRepository.preferences.collectAsStateWithLifecycle(
        initialValue = ReadPreferences()
    )
    val scope = rememberCoroutineScope()

    val manualItems = listOf(
        R.string.btn_default_s to -1,
        R.string.page_anim_cover to PageAnim.coverPageAnim,
        R.string.page_anim_slide to PageAnim.slidePageAnim,
        R.string.page_anim_simulation to PageAnim.simulationPageAnim,
        R.string.page_anim_ios_curl to PageAnim.iosCurlPageAnim,
        R.string.page_anim_google_curl to PageAnim.googleCurlPageAnim,
        R.string.page_anim_parallax to PageAnim.parallaxPageAnim,
        R.string.page_anim_scroll to PageAnim.scrollPageAnim,
        R.string.page_anim_fade to PageAnim.fadePageAnim,
        R.string.page_anim_none to PageAnim.noAnim,
    )

    val autoItems = listOf(
        R.string.follow_manual_page_anim to -1,
        R.string.page_anim_scroll to PageAnim.scrollPageAnim,
        R.string.page_anim_cover to PageAnim.coverPageAnim,
        R.string.page_anim_slide to PageAnim.slidePageAnim,
        R.string.page_anim_simulation to PageAnim.simulationPageAnim,
        R.string.page_anim_ios_curl to PageAnim.iosCurlPageAnim,
        R.string.page_anim_google_curl to PageAnim.googleCurlPageAnim,
        R.string.page_anim_parallax to PageAnim.parallaxPageAnim,
        R.string.page_anim_fade to PageAnim.fadePageAnim,
        R.string.page_anim_none to PageAnim.noAnim,
    )

    AppAlertDialog(
        show = true,
        onDismissRequest = onDismissRequest,
        title = stringResource(R.string.page_anim),
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TinyDropdownSettingItem(
                    title = stringResource(R.string.manual_page_anim),
                    selectedValue = ReadBook.book?.getPageAnim()?.toString() ?: "-1",
                    displayEntries = manualItems.map { stringResource(it.first) }.toTypedArray(),
                    entryValues = manualItems.map { it.second.toString() }.toTypedArray(),
                    onValueChange = {
                        ReadBook.book?.setPageAnim(it.toInt())
                        onAnimChanged()
                    },
                )
                TinyDropdownSettingItem(
                    title = stringResource(R.string.auto_page_anim),
                    selectedValue = preferences.autoPageAnim.toString(),
                    displayEntries = autoItems.map { stringResource(it.first) }.toTypedArray(),
                    entryValues = autoItems.map { it.second.toString() }.toTypedArray(),
                    onValueChange = { value ->
                        scope.launch {
                            readSettingsRepository.setAutoPageAnim(value.toInt())
                        }
                    },
                )
            }
        },
    )
}
