package io.legado.app.ui.book.read

import android.content.Context
import io.legado.app.R
import io.legado.app.constant.AppLog
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.repository.BookRepository
import io.legado.app.data.repository.ChapterSourceRepository
import io.legado.app.data.repository.PreparedChapterSourceRestore
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.book.BookHelp
import io.legado.app.help.book.ChapterCacheTheme
import io.legado.app.help.book.ChapterSourceEditedException
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.model.ReadBook
import io.legado.app.ui.book.changesource.ChapterSourceTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 阅读页章节缓存：刷新、单章换源与恢复、离线范围预览和下载筛选。
 *
 * 两件事都必须在 IO 上做：
 * - 预览要遍历全书章节做 `hasContent`（只看正文文件是否存在，宽松判定）；
 * - 派发要按 `CacheBookModel` 出队时的同一跳过条件（卷、无正文、显式图片已完整）过滤，
 *   否则已缓存章节会白占队列条目、白刷一遍状态广播。
 *
 * 严格图片校验（`hasExplicitImageContent`）只在派发路径用；预览用宽松判定，
 * 避免打开弹窗就扫全书图片索引。
 */
class ReadBookCacheDelegate(
    private val context: Context,
    private val scope: CoroutineScope,
    private val bookRepository: BookRepository,
    private val chapterSourceRepository: ChapterSourceRepository,
    private val stateFlow: MutableStateFlow<ReadBookUiState>,
    private val emit: (ReadBookEffect) -> Unit,
    private val onPreview: (CacheRangePreview) -> Unit,
) {

    private var pendingChapterSourceRestore: PreparedChapterSourceRestore? = null

    fun dismissRestore() {
        pendingChapterSourceRestore = null
    }

    fun refreshContentAfter() {
        Coroutine.async(scope, Dispatchers.IO) {
            ReadBook.book?.let { book ->
                bookRepository.getChapters(
                    book.bookUrl,
                    ReadBook.durChapterIndex,
                    book.totalChapterNum
                ).forEach { chapter ->
                    BookHelp.delContent(book, chapter)
                }
                ReadBook.loadContent(false)
            }
        }
    }

    fun refreshAllChapters() {
        Coroutine.async(scope, Dispatchers.IO) {
            ReadBook.book?.let { book ->
                BookHelp.clearCache(book)
                ReadBook.loadContent(false)
            }
        }
    }

    fun saveContent(book: Book, intent: ReadBookIntent.SaveChapterContent) {
        val chapterIndex = intent.target.chapterIndex
        Coroutine.async(scope, Dispatchers.IO) {
            chapterSourceRepository.save(
                book, chapterIndex, intent.content, intent.origin, intent.originName,
                intent.target.chapterUrl, intent.themeFingerprint,
            )
            ReadBook.onChapterSourceContentChanged(book.bookUrl, chapterIndex)
            // 后台完成的单章换源可能对应非当前章：只落盘，不打断当前页重新排版/加载。
            if (ReadBook.isCurrentBook(book) && chapterIndex == ReadBook.durChapterIndex) {
                ReadBook.loadContent(chapterIndex, resetPageOffset = false, preserveReadAloudPosition = true)
            }
        }.onError {
            AppLog.put("单章换源保存失败", it)
            val message = if (it is ChapterSourceEditedException) {
                context.getString(R.string.reader_source_edited)
            } else {
                context.getString(R.string.reader_source_save_failed, it.localizedMessage)
            }
            emit(ReadBookEffect.ShowToast(message))
        }
    }

    fun restoreChapterSource(confirmed: Boolean = false, expected: ChapterSourceTarget? = null) {
        val state = stateFlow.value
        if (state.restoringChapterSource) return
        val book = state.book ?: return
        val index = state.durChapterIndex
        val pending = pendingChapterSourceRestore
        pendingChapterSourceRestore = null
        stateFlow.update { it.copy(restoringChapterSource = true, activeDialog = null) }
        Coroutine.async(scope, Dispatchers.IO) {
            val target = if (confirmed) pending else chapterSourceRepository.prepare(book, index)
            if (target == null || target.bookUrl != book.bookUrl || target.chapterIndex != index ||
                (expected != null && (expected.bookUrl != target.bookUrl || expected.defaultOrigin != book.origin ||
                    expected.chapterIndex != index || expected.chapterUrl != target.chapter.url)) ||
                !ReadBook.isCurrentBook(book) || ReadBook.durChapterIndex != index
            ) {
                throw NoStackTraceException(context.getString(R.string.reader_source_stale))
            }
            if (target.hasManualChanges && !confirmed) {
                pendingChapterSourceRestore = target
                stateFlow.update { it.copy(activeDialog = ReadBookDialog.ConfirmRestoreChapterSource) }
                return@async
            }
            if (!chapterSourceRepository.restore(target, confirmed)) {
                throw NoStackTraceException(context.getString(R.string.reader_source_stale))
            }
            ReadBook.onChapterSourceContentChanged(book.bookUrl, index)
            if (ReadBook.isCurrentBook(book) && ReadBook.durChapterIndex == index) {
                ReadBook.loadContent(index, resetPageOffset = false, preserveReadAloudPosition = true)
            }
        }.onError {
            AppLog.put("恢复默认书源失败", it)
            emit(ReadBookEffect.ShowToast(context.getString(R.string.reader_source_restore_failed, it.localizedMessage)))
        }.onFinally {
            stateFlow.update { it.copy(restoringChapterSource = false) }
        }
    }

    /** 统计范围预览：全书已缓存章数 + 范围内仍缺正文的章数。 */
    fun previewRange(startIndex: Int, endIndex: Int) {
        val book = ReadBook.book ?: return
        val themeFingerprint = ChapterCacheTheme.current(ReadBook.bookSource)?.fingerprint
        scope.launch {
            val preview = try {
                withContext(Dispatchers.IO) {
                    val chapters = bookRepository.getChapters(book.bookUrl)
                    var cached = 0
                    var pending = 0
                    for (chapter in chapters) {
                        val hasContent = chapter.isVolume || BookHelp.hasContent(book, chapter, themeFingerprint)
                        if (hasContent) {
                            cached++
                        } else if (chapter.index in startIndex..endIndex) {
                            pending++
                        }
                    }
                    CacheRangePreview(
                        bookUrl = book.bookUrl,
                        start = startIndex,
                        end = endIndex,
                        totalChapters = book.totalChapterNum,
                        cachedChapters = cached,
                        pendingChapters = pending,
                    )
                }
            } catch (e: Exception) {
                AppLog.put("统计离线缓存范围失败", e)
                return@launch
            }
            onPreview(preview)
        }
    }

    /** 把范围内真正需要下载的章节交给缓存队列；一章都不用下时直接告诉用户。 */
    fun downloadRange(startIndex: Int, endIndex: Int) {
        val book = ReadBook.book ?: return
        if (endIndex < startIndex) return
        val themeFingerprint = ChapterCacheTheme.current(ReadBook.bookSource)?.fingerprint
        scope.launch {
            val indices = try {
                withContext(Dispatchers.IO) {
                    bookRepository.getChapters(book.bookUrl, startIndex, endIndex)
                        .asSequence()
                        .filterNot { it.isVolume }
                        .filterNot { isChapterFullyCachedForTheme(book, it, themeFingerprint) }
                        .map { it.index }
                        .toList()
                }
            } catch (e: Exception) {
                AppLog.put("筛选待缓存章节失败", e)
                emit(ReadBookEffect.ShowToast(context.getString(R.string.error_load_msg, e.localizedMessage)))
                return@launch
            }
            if (indices.isEmpty()) {
                emit(ReadBookEffect.ShowToast(context.getString(R.string.all_chapters_cached)))
                return@launch
            }
            emit(ReadBookEffect.DownloadChapters(indices))
            emit(
                ReadBookEffect.ShowToast(
                    context.getString(R.string.start_downloading_chapters, indices.size)
                )
            )
        }
    }
}

internal fun isChapterFullyCachedForTheme(
    book: Book,
    chapter: BookChapter,
    themeFingerprint: String?,
): Boolean = BookHelp.hasExplicitImageContent(book, chapter, themeFingerprint)
