package io.legado.app.model

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import io.legado.app.help.config.ReadBookConfig
import io.legado.app.help.config.ReadStyleResolver
import io.legado.app.utils.getMeanColor
import java.io.File

/** 仅在当前阅读会话内有效的渲染资源，不参与持久化。 */
object ReadSessionState {
    data class BackgroundSnapshot(
        val drawable: Drawable?,
        val meanColor: Int,
    )

    private data class BackgroundCacheKey(
        val mode: ReadStyleResolver.ReadStyleMode,
        val bgType: Int,
        val bgValue: String,
        val fileLastModified: Long,
        val width: Int,
        val height: Int,
    )

    var isComic: Boolean = false
        internal set

    @Volatile
    var isDarkThemeOverride: Boolean? = null
        internal set

    var lastNavigationBarHeight: Int = 0

    var background: Drawable? = null
        private set

    var backgroundMeanColor: Int = 0
        private set

    @Volatile
    private var cachedKey: BackgroundCacheKey? = null

    @Volatile
    private var cachedSnapshot: BackgroundSnapshot? = null

    private fun currentCacheKey(width: Int, height: Int): BackgroundCacheKey? {
        if (width <= 0 || height <= 0) return null
        return runCatching {
            val config = ReadBookConfig.durConfig
            val mode = ReadStyleResolver.currentMode()
            val bg = ReadStyleResolver.currentBackground(config, mode)
            val mtime = if (bg.type == 2) {
                ReadStyleResolver.backgroundPath(bg.type, bg.value)
                    ?.let { File(it).lastModified() } ?: 0L
            } else {
                0L
            }
            BackgroundCacheKey(
                mode = mode,
                bgType = bg.type,
                bgValue = bg.value,
                fileLastModified = mtime,
                width = width,
                height = height,
            )
        }.getOrNull()
    }

    fun getCachedBackground(width: Int, height: Int): BackgroundSnapshot? {
        val key = currentCacheKey(width, height) ?: return null
        return if (cachedKey == key) cachedSnapshot else null
    }

    fun loadBackground(width: Int, height: Int): BackgroundSnapshot {
        val key = currentCacheKey(width, height)
        if (key != null && cachedKey == key) {
            cachedSnapshot?.let { return it }
        }
        val drawable = ReadBookConfig.durConfig.curBgDrawable(width, height)
        val meanColor = when (drawable) {
            is BitmapDrawable -> drawable.bitmap?.getMeanColor() ?: 0
            is ColorDrawable -> drawable.color
            else -> 0
        }
        return BackgroundSnapshot(drawable, meanColor).also { snapshot ->
            if (key != null && (key.bgType == 0 || drawable is BitmapDrawable)) {
                cachedKey = key
                cachedSnapshot = snapshot
            }
        }
    }

    fun invalidateBackgroundCache() {
        cachedKey = null
        cachedSnapshot = null
    }

    fun applyBackground(snapshot: BackgroundSnapshot) {
        background = snapshot.drawable
        backgroundMeanColor = snapshot.meanColor
    }
}
