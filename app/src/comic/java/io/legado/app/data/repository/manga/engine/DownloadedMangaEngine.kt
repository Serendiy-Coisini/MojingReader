package io.legado.app.data.repository.manga.engine

import android.content.Context
import android.graphics.Bitmap
import dalvik.system.PathClassLoader
import io.legado.app.R
import io.legado.app.data.repository.manga.translation.MangaInpaintModelRepository
import io.legado.app.data.repository.manga.translation.MangaLocalInpainter
import io.legado.app.data.repository.manga.translation.MangaOcrModelRepository
import io.legado.app.data.repository.manga.translation.MangaPaddleOcr
import io.legado.app.data.repository.manga.translation.MangaVisionModelRepository
import io.legado.app.domain.model.manga.MangaInpaintEngine
import io.legado.app.domain.model.manga.MangaLocalOcrEngine
import io.legado.app.domain.model.manga.MangaOcrOptions
import java.io.File
import java.lang.reflect.InvocationTargetException

/** Only the installed APK supplies bytecode. ORT calls System.loadLibrary from its own loader. */
internal class DownloadedMangaEngine(
    private val context: Context,
    private val components: MangaComponents,
    private val ocr: MangaOcrModelRepository,
    private val inpaint: MangaInpaintModelRepository,
    private val bundled: LocalMangaEngine,
) : MangaLocalEngine {
    // Never load two copies of JNI in one process. Deletion revokes use, the OS unmaps on exit.
    private var active: MangaLocalEngine? = null

    private fun open(directory: File): MangaLocalEngine {
        val parent = context.classLoader
        val isolated = listOf(
            RuntimeEntry::class.java.name, LocalMangaEngine::class.java.name,
            MangaPaddleOcr::class.java.name, MangaLocalInpainter::class.java.name,
            "io.legado.app.data.repository.manga.translation.MangaBubbleDetector"
        )
        val loader = object : PathClassLoader(context.applicationInfo.sourceDir, directory.path, parent) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (!name.startsWith("ai.onnxruntime.") && isolated.none { name == it || name.startsWith(it + '$') })
                    return super.loadClass(name, resolve)
                return synchronized(this) { findLoadedClass(name) ?: findClass(name) }
            }
        }
        val ctor = loader.loadClass(RuntimeEntry::class.java.name).getConstructor(
            Context::class.java, File::class.java, MangaOcrModelRepository::class.java,
            MangaInpaintModelRepository::class.java, MangaVisionModelRepository::class.java)
        return ctor.newInstance(context, directory, ocr, inpaint, components.detector) as MangaLocalEngine
    }

    private suspend fun <T> runNative(action: suspend (MangaLocalEngine) -> T) =
        components.runtime.use { directory ->
            val engine = active ?: try {
                open(directory).also { active = it }
            } catch (error: ReflectiveOperationException) {
                throw MangaLocalEngineFailureException(context.getString(R.string.manga_ocr_runtime_unavailable),
                    (error as? InvocationTargetException)?.targetException ?: error)
            } catch (error: LinkageError) {
                throw MangaLocalEngineFailureException(context.getString(R.string.manga_ocr_runtime_unavailable), error)
            }
            action(engine)
        }

    override suspend fun detectBubbles(bitmap: Bitmap) = runNative { it.detectBubbles(bitmap) }

    override suspend fun recognize(bitmap: Bitmap, language: String, engine: MangaLocalOcrEngine, options: MangaOcrOptions) =
        if (engine == MangaLocalOcrEngine.ML_KIT) components.mlKit.useMlKit {
            bundled.recognize(bitmap, language, engine, options)
        }
        else runNative { it.recognize(bitmap, language, engine, options) }

    override suspend fun requireInpaint(engine: MangaInpaintEngine) = runNative { it.requireInpaint(engine) }

    override suspend fun erase(bitmap: Bitmap, mask: BooleanArray, engine: MangaInpaintEngine) =
        runNative { it.erase(bitmap, mask, engine) }

    override suspend fun locate(bitmap: Bitmap, language: String) = try {
        components.mlKit.useMlKit { bundled.locate(bitmap, language) }
    } catch (_: MangaLocalEngineUnavailableException) {
        null
    }
}

/** Created in the same loader as the three native consumers. */
internal class RuntimeEntry(
    context: Context, directory: File, ocr: MangaOcrModelRepository,
    inpaint: MangaInpaintModelRepository, detector: MangaVisionModelRepository,
) : MangaLocalEngine by LocalMangaEngine(context, MangaPaddleOcr(ocr), MangaLocalInpainter(context, inpaint), detector) {
    init {
        System.load(File(directory, "libonnxruntime.so").absolutePath)
        ai.onnxruntime.OrtEnvironment.getEnvironment()
    }
}
