package io.legado.app.domain.usecase

import io.legado.app.data.entities.SearchBook
import io.legado.app.domain.gateway.BookSearchGateway
import io.legado.app.model.webBook.WebBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal const val XIMALAYA_SOURCE = "https://www.ximalaya.com"

class SearchAlbumsUseCase(private val gateway: BookSearchGateway) {
    suspend operator fun invoke(keyword: String, page: Int): List<SearchBook> =
        withContext(Dispatchers.IO) {
            // 单源失效时不能回退到全部书源，也不能按同名书合并不同专辑。
            val source = checkNotNull(gateway.getBookSource(XIMALAYA_SOURCE))
            if (page > 1 && !source.supportsSearchPage()) return@withContext emptyList()
            val albums = withTimeout(60_000) {
                WebBook.searchBookAwait(source, keyword, page)
            }.filter { it.origin == XIMALAYA_SOURCE && it.bookUrl.isNotBlank() }
                .distinctBy { it.bookUrl }
            ensureActive()
            albums.forEach { it.releaseHtmlData() }
            if (albums.isNotEmpty()) gateway.saveSearchBooks(albums)
            albums
        }
}
