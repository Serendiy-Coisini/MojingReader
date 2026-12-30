package io.legado.app.feature.explore

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.domain.usecase.XIMALAYA_SOURCE
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.SearchBar
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.image.cover.BookCoverImage
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import org.koin.androidx.compose.koinViewModel

@Composable
fun AlbumSearchRoute(
    onBack: () -> Unit,
    onAlbum: (AlbumItem) -> Unit,
    active: Boolean,
    viewModel: AlbumSearchViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AlbumSearchScreen(state, viewModel::onIntent, onBack, onAlbum, active)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun AlbumSearchScreen(
    state: AlbumSearchUiState,
    onIntent: (AlbumSearchIntent) -> Unit,
    onBack: () -> Unit,
    onAlbum: (AlbumItem) -> Unit,
    active: Boolean
) {
    val focus = LocalFocusManager.current
    val list = key(state.keyword) { rememberLazyListState() }
    val nearEnd by remember(list) {
        derivedStateOf {
            val layout = list.layoutInfo
            layout.totalItemsCount > 1 &&
                (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.page, active, state.loading) {
        if (active && nearEnd && state.more && !state.failed && !state.loading) {
            onIntent(AlbumSearchIntent.Next)
        }
    }
    AppScaffold(topBar = {
        Column {
            GlassMediumFlexibleTopAppBar(
                title = stringResource(R.string.xm_search_title),
                navigationIcon = { TopBarNavigationButton(onClick = onBack) },
                isContentScrolled = list.canScrollBackward
            )
            SearchBar(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                query = state.query,
                onQueryChange = { onIntent(AlbumSearchIntent.Edit(it)) },
                placeholder = stringResource(R.string.xm_search_hint),
                autoFocus = active && state.keyword.isEmpty(),
                onClear = { onIntent(AlbumSearchIntent.Edit("")) },
                onSearch = { onIntent(AlbumSearchIntent.Submit(it)) }
            )
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            if (state.albums.isNotEmpty()) {
                AppText(
                    stringResource(R.string.xm_search_count, state.albums.size, state.page),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = LegadoTheme.typography.labelMedium
                )
            }
            LazyColumn(
                state = list, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.albums, key = { it.url }) { album ->
                    GlassCard(modifier = Modifier.fillMaxWidth(), onClick = {
                        focus.clearFocus()
                        onAlbum(album)
                    }, cornerRadius = 16.dp) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            BookCoverImage(
                                name = album.title, author = album.host, path = album.cover,
                                sourceOrigin = XIMALAYA_SOURCE, bookUrl = album.url,
                                modifier = Modifier.size(88.dp).clip(RoundedCornerShape(10.dp))
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                AppText(album.title, style = LegadoTheme.typography.titleMedium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (album.host.isNotBlank()) AppText(album.host,
                                    style = LegadoTheme.typography.labelMedium,
                                    color = LegadoTheme.colorScheme.primary, maxLines = 1)
                                if (album.intro.isNotBlank()) AppText(album.intro,
                                    style = LegadoTheme.typography.bodySmall, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = LegadoTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        when {
                            state.loading -> AppText(stringResource(R.string.loading))
                            state.failed -> {
                                AppText(stringResource(R.string.search_failed))
                                TextButton(onClick = { onIntent(AlbumSearchIntent.Retry) }) {
                                    AppText(stringResource(R.string.retry))
                                }
                            }
                            state.keyword.isBlank() -> AppText(stringResource(R.string.xm_search_hint))
                            state.albums.isEmpty() -> AppText(stringResource(R.string.xm_search_empty))
                            state.more -> TextButton(onClick = { onIntent(AlbumSearchIntent.Next) }) {
                                AppText(stringResource(R.string.load_more))
                            }
                            else -> AppText(stringResource(R.string.xm_search_end))
                        }
                    }
                }
            }
        }
    }
}
