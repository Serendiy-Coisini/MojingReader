package io.legado.app.data.entities

data class BookProgress(
    val name: String,
    val author: String,
    val durChapterIndex: Int,
    val durChapterPos: Int,
    val durChapterTime: Long,
    val durChapterTitle: String?
) {

    /** 自动同步只接受同一本书中比实时阅读位置更靠前、且没有过期的云端记录。 */
    fun canAdvance(book: Book, chapterIndex: Int, position: Int, chapterCount: Int): Boolean =
        name == book.name && author == book.author &&
            durChapterIndex in 0 until chapterCount && durChapterPos >= 0 &&
            (durChapterIndex > chapterIndex || durChapterIndex == chapterIndex && durChapterPos > position) &&
            (durChapterTime <= 0 || durChapterTime > book.durChapterTime)

    constructor(book: Book) : this(
        name = book.name,
        author = book.author,
        durChapterIndex = book.durChapterIndex,
        durChapterPos = book.durChapterPos,
        durChapterTime = book.durChapterTime,
        durChapterTitle = book.durChapterTitle
    )

}