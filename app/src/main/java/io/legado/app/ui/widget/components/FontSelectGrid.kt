package io.legado.app.ui.widget.components

import android.graphics.Typeface
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.help.DownloadableFontPreset
import io.legado.app.help.FontFolderRead
import io.legado.app.help.downloadPresetFont
import io.legado.app.help.downloadableFontPresets
import io.legado.app.help.scanFontFiles
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.menu.AppChoiceDropdown
import io.legado.app.ui.widget.components.menu.AppChoiceOption
import io.legado.app.utils.FileDoc
import io.legado.app.utils.cnCompare
import io.legado.app.utils.toastOnUi
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

private val fontGridHeight = 360.dp

enum class FontSort(@param:StringRes val labelRes: Int) {
    NameAsc(R.string.sort_name_asc),
    NameDesc(R.string.sort_name_desc),
    SizeAsc(R.string.sort_size_asc),
    SizeDesc(R.string.sort_size_desc),
    DateAsc(R.string.sort_time_asc),
    DateDesc(R.string.sort_time_desc);

    companion object {
        fun fromInt(value: Int): FontSort {
            return entries.getOrElse(value) { NameAsc }
        }
    }
}


sealed interface FontFolderState {
    data object Loading : FontFolderState
    data class Loaded(val uri: Uri?) : FontFolderState
}

/**
 * Shared font selection grid with search support.
 *
 * @param folderState 字体文件夹加载状态，见 [FontFolderState]
 * @param selectedFontName currently selected font name (for check mark), null to hide
 * @param onSelectFont called when a font file is selected
 * @param emptyText text to show when no fonts found
 * @param reloadKey 变化时重新扫描字体（导入字体后由宿主递增）
 */
@Composable
fun FontSelectGrid(
    folderState: FontFolderState,
    selectedFontName: String?,
    onSelectFont: (FileDoc) -> Unit,
    emptyText: String? = null,
    reloadKey: Int = 0,
    systemTypefaces: Array<String>? = null,
    selectedSystemTypeface: Int = 0,
    onSelectSystemTypeface: ((Int) -> Unit)? = null,
    otherSettings: OtherSettingsGateway = koinInject(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fontItems by remember { mutableStateOf<List<FileDoc>>(emptyList()) }
    var filesLoading by remember { mutableStateOf(false) }
    var folderRead by remember { mutableStateOf<FontFolderRead?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var downloadingFonts by remember { mutableStateOf<Set<String>>(emptySet()) }
    var localRefreshSeq by remember { mutableStateOf(0) }
    val downloadDoneTemplate = stringResource(R.string.online_font_download_done)
    val downloadFailedTemplate = stringResource(R.string.online_font_download_failed)
    val fontSortFlow = remember(otherSettings) {
        otherSettings.settings.map { it.fontSort }.distinctUntilChanged()
    }
    val fontSort by fontSortFlow.collectAsStateWithLifecycle(
        initialValue = otherSettings.currentSettings.fontSort
    )

    LaunchedEffect(folderState, reloadKey, localRefreshSeq) {
        if (folderState is FontFolderState.Loaded) {
            filesLoading = true
            try {
                val result = withContext(Dispatchers.IO) {
                    scanFontFiles(context, folderState.uri)
                }
                fontItems = result.fontFiles
                folderRead = result.folder
            } finally {
                filesLoading = false
            }
        }
    }

    val filteredItems = remember(fontItems, searchQuery, fontSort) {
        val filtered = if (searchQuery.isBlank()) fontItems
        else fontItems.filter { it.name.contains(searchQuery, ignoreCase = true) }

        val comparator = when (FontSort.fromInt(fontSort)) {
            FontSort.NameAsc -> Comparator<FileDoc> { a, b -> a.name.cnCompare(b.name) }
            FontSort.NameDesc -> Comparator<FileDoc> { a, b -> b.name.cnCompare(a.name) }
            FontSort.SizeAsc -> compareBy<FileDoc> { it.size }
            FontSort.SizeDesc -> compareByDescending<FileDoc> { it.size }
            FontSort.DateAsc -> compareBy<FileDoc> { it.lastModified }
            FontSort.DateDesc -> compareByDescending<FileDoc> { it.lastModified }
        }
        filtered.sortedWith(comparator)
    }

    val visibleSystemTypefaces = remember(systemTypefaces, onSelectSystemTypeface, searchQuery) {
        if (systemTypefaces == null || onSelectSystemTypeface == null) {
            emptyList()
        } else {
            systemTypefaces.mapIndexedNotNull { index, name ->
                if (searchQuery.isBlank() || name.contains(searchQuery, ignoreCase = true)) {
                    index to name
                } else {
                    null
                }
            }
        }
    }

    val pendingDownloadPresets = remember(fontItems, searchQuery) {
        val installedNames = fontItems.mapTo(hashSetOf()) { it.name.lowercase() }
        downloadableFontPresets.filter { preset ->
            preset.fileName.lowercase() !in installedNames &&
                (searchQuery.isBlank() ||
                    preset.displayName.contains(searchQuery, ignoreCase = true) ||
                    preset.fileName.contains(searchQuery, ignoreCase = true))
        }
    }

    val showLoading = folderState is FontFolderState.Loading || filesLoading

    Column(
        modifier = Modifier
            .fillMaxWidth()
    ) {
        // Search
        SearchBar(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            placeholder = stringResource(R.string.search_placeholder),
            autoFocus = false,
            trailingIcon = {
                val sortOptions = FontSort.entries.map { sort ->
                    AppChoiceOption(id = sort.ordinal.toString(), label = stringResource(sort.labelRes))
                }.toImmutableList()
                AppChoiceDropdown(
                    options = sortOptions,
                    selectedId = fontSort.toString(),
                    onSelect = { id ->
                        scope.launch {
                            otherSettings.update { it.copy(fontSort = id.toInt()) }
                        }
                    },
                    title = stringResource(R.string.sort),
                    compact = true,
                ) {
                    // 纯展示 trigger：尺寸对齐原 IconButton，由入口包装出唯一可点控件。
                    Box(
                        modifier = this.modifier.size(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Sort,
                            contentDescription = stringResource(R.string.sort),
                            tint = LegadoTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        )

        Spacer(Modifier.height(4.dp))

        // 字体文件夹读不出来时给出明确原因，否则用户只会看到一个空列表
        fontFolderMessage(folderRead)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            Spacer(Modifier.height(4.dp))
        }

        // Font grid
        if (showLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fontGridHeight),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else if (visibleSystemTypefaces.isEmpty() && filteredItems.isEmpty() && pendingDownloadPresets.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fontGridHeight),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyText ?: stringResource(R.string.empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.height(fontGridHeight),
            ) {
                items(visibleSystemTypefaces, key = { "system:${it.first}" }) { (index, name) ->
                    SystemTypefaceItem(
                        name = name,
                        typefaceIndex = index,
                        isSelected = selectedFontName.isNullOrBlank() && selectedSystemTypeface == index,
                        onClick = { onSelectSystemTypeface?.invoke(index) },
                    )
                }
                items(pendingDownloadPresets, key = { "preset:${it.fileName}" }) { preset ->
                    val isDownloading = preset.fileName in downloadingFonts
                    DownloadableFontItem(
                        preset = preset,
                        isDownloading = isDownloading,
                        onClick = {
                            if (isDownloading) return@DownloadableFontItem
                            downloadingFonts = downloadingFonts + preset.fileName
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    downloadPresetFont(context, preset)
                                }
                                downloadingFonts = downloadingFonts - preset.fileName
                                res.onSuccess { doc ->
                                    localRefreshSeq++
                                    context.toastOnUi(String.format(downloadDoneTemplate, preset.displayName))
                                    onSelectFont(doc)
                                }.onFailure { err ->
                                    context.toastOnUi(
                                        String.format(
                                            downloadFailedTemplate,
                                            err.localizedMessage ?: preset.displayName
                                        )
                                    )
                                }
                            }
                        },
                    )
                }
                items(filteredItems, key = { it.name }) { item ->
                    FontItem(
                        item = item,
                        isSelected = item.name == selectedFontName,
                        onClick = { onSelectFont(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun fontFolderMessage(folder: FontFolderRead?): String? = when (folder) {
    null, FontFolderRead.NotConfigured -> null
    FontFolderRead.Unreadable -> stringResource(R.string.font_folder_not_accessible)
    FontFolderRead.Empty -> stringResource(R.string.font_folder_empty_hint)
    is FontFolderRead.Loaded -> if (folder.fonts.isEmpty()) {
        stringResource(R.string.font_folder_no_fonts)
    } else null
}

@Composable
private fun SystemTypefaceItem(
    name: String,
    typefaceIndex: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val fontFamily = when (typefaceIndex) {
        1 -> FontFamily.Serif
        2 -> FontFamily.Monospace
        else -> FontFamily.Default
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(LegadoTheme.colorScheme.surface, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(48.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = name,
                    style = LegadoTheme.typography.bodyMedium.copy(fontFamily = fontFamily),
                    color = LegadoTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.system_preset_font_hint),
                    style = LegadoTheme.typography.labelSmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            if (isSelected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = LegadoTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun DownloadableFontItem(
    preset: DownloadableFontPreset,
    isDownloading: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(LegadoTheme.colorScheme.surface, RoundedCornerShape(8.dp))
            .clickable(enabled = !isDownloading, onClick = onClick)
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(48.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = preset.displayName,
                    style = LegadoTheme.typography.bodyMedium,
                    color = LegadoTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (isDownloading) {
                        stringResource(R.string.online_font_downloading)
                    } else {
                        stringResource(R.string.online_font_download_hint, preset.sizeLabel)
                    },
                    style = LegadoTheme.typography.labelSmall,
                    color = LegadoTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            if (isDownloading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    Icons.Default.CloudDownload,
                    contentDescription = preset.displayName,
                    tint = LegadoTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun FontItem(
    item: FileDoc,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val fontFamily by rememberItemFontFamily(item.uri)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(LegadoTheme.colorScheme.surface, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.height(48.dp)
        ) {
            Text(
                text = item.name,
                style = LegadoTheme.typography.bodyMedium.copy(fontFamily = fontFamily),
                color = LegadoTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            if (isSelected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = LegadoTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun rememberItemFontFamily(uri: Uri): State<FontFamily?> {
    val context = LocalContext.current
    return produceState<FontFamily?>(initialValue = null, uri) {
        val parsed = withContext(Dispatchers.IO) {
            runCatching {
                val typeface: Typeface? = if (uri.scheme == "content") {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use {
                        Typeface.Builder(it.fileDescriptor).build()
                    }
                } else {
                    uri.path?.let { Typeface.createFromFile(it) }
                }
                typeface?.let { FontFamily(it) }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        if (parsed != null) value = parsed
    }
}
