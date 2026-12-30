package io.legado.app.feature.explore

import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.BookSourcePart
import io.legado.app.data.entities.SearchBook
import io.legado.app.domain.gateway.BookSearchGateway
import io.legado.app.domain.model.BookSearchScope
import io.legado.app.domain.usecase.SearchAlbumsUseCase
import io.legado.app.domain.usecase.XIMALAYA_SOURCE
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AlbumSearchTest {
    private fun album(id: String) = AlbumItem(id, "同名专辑", "主播", null, "")

    @Test
    fun paginationKeepsDistinctAlbumsAndStopsOnRepeatedOrEmptyPage() {
        val first = AlbumSearchUiState().append(listOf(album("1"), album("2")))
        val second = first.append(listOf(album("2"), album("3")))
        assertEquals(listOf("1", "2", "3"), second.albums.map { it.url })
        assertTrue(second.more)
        assertEquals(2, second.page)
        val repeated = second.append(listOf(album("3")))
        assertFalse(repeated.more)
        assertEquals(2, repeated.page)
        assertFalse(first.append(emptyList()).more)
        assertTrue(AlbumSearchUiState().append(emptyList()).albums.isEmpty())
    }

    @Test
    fun missingSourceNeverFallsBackToOtherProviders() = runBlocking {
        var requested: String? = null
        var fallback = false
        val gateway = object : BookSearchGateway {
            override suspend fun getBookSourceParts(scope: BookSearchScope): List<BookSourcePart> {
                fallback = true
                return emptyList()
            }
            override suspend fun getBookSource(sourceUrl: String): BookSource? {
                requested = sourceUrl
                return null
            }
            override suspend fun saveSearchBooks(books: List<SearchBook>) = error("No results")
        }
        val failure = runCatching { SearchAlbumsUseCase(gateway)("关键词", 1) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals(XIMALAYA_SOURCE, requested)
        assertFalse(fallback)
    }
}
