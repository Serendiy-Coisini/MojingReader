# These classes run in a dedicated loader and must not be merged into the host.
-keep class io.legado.app.data.repository.manga.engine.** { *; }
-keep class io.legado.app.data.repository.manga.translation.MangaBubbleDetector** { *; }
-keep class io.legado.app.data.repository.manga.translation.MangaPaddleOcr** { *; }
-keep class io.legado.app.data.repository.manga.translation.MangaLocalInpainter** { *; }
-keep class io.legado.app.data.repository.manga.translation.Manga*ModelRepository { *; }
