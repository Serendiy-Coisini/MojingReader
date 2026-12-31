package io.legado.app.feature.manga.translation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.BuildConfig
import io.legado.app.data.repository.manga.engine.COMPONENT_SOURCE
import io.legado.app.data.repository.manga.translation.MangaInpaintModelCatalog
import io.legado.app.data.repository.manga.translation.MangaInpaintModelRepository
import io.legado.app.data.repository.manga.translation.MangaOcrModelRepository
import io.legado.app.data.repository.manga.translation.MangaPaddleModelCatalog
import io.legado.app.data.repository.manga.translation.MangaVisionModelRepository
import io.legado.app.data.repository.manga.engine.MangaLocalEngine
import io.legado.app.data.repository.manga.engine.MangaRuntimeStore
import java.io.File
import kotlinx.coroutines.CancellationException
import io.legado.app.data.repository.manga.engine.MangaLocalEngineUnavailableException
import io.legado.app.domain.gateway.MangaComponentGateway
import io.legado.app.domain.gateway.MangaInpaintModelGateway
import io.legado.app.domain.gateway.MangaOcrModelGateway
import io.legado.app.domain.gateway.MangaVisionModelGateway
import io.legado.app.domain.model.manga.MangaInpaintEngine
import io.legado.app.domain.model.manga.MangaLocalOcrEngine
import io.legado.app.domain.model.manga.MangaOcrModelPhase
import io.legado.app.domain.model.manga.MangaOcrOptions
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

@RunWith(AndroidJUnit4::class)
class MangaComponentInstrumentedTest {
    @Test fun mlProbe() = runBlocking {
        assumeTrue(BuildConfig.DEBUG)
        val store = GlobalContext.get().get<MangaVisionModelGateway>() as MangaComponentGateway
        val args = InstrumentationRegistry.getArguments()
        if (args.getString("offline") != "true") store.mlKit.download()
        val engine = GlobalContext.get().get<MangaLocalEngine>()
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        try {
            val samples = mapOf("en" to "HELLO", "ja" to "こんにちは", "ko" to "안녕하세요", "zh" to "你好世界")
            repeat(args.getString("rounds")?.toInt()?.coerceIn(1, 50) ?: 1) { round ->
                for ((lang, sample) in samples) {
                    bitmap.eraseColor(Color.WHITE)
                    Canvas(bitmap).drawText(sample, 60f, 320f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 72f })
                    val regions = engine.recognize(bitmap, lang, MangaLocalOcrEngine.ML_KIT, MangaOcrOptions())
                    Log.i("ComponentTest", "$lang ${regions.map { it.original }}")
                    assertEquals(sample, regions.joinToString("") { it.original }.replace(" ", ""))
                }
                Log.i("ComponentTest", "round=$round pssKiB=${android.os.Debug.getPss()}")
            }
        } finally { bitmap.recycle() }
    }

    @Test fun publicRetryWithoutReplacingInstalledFiles() = runBlocking {
        assumeTrue(BuildConfig.MANGA_PUBLIC_COMPONENTS)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "public-retry-test")
        val store = MangaRuntimeStore(context, directory = dir)
        val detector = MangaVisionModelRepository(context, File(dir, "detector"),
            spec = io.legado.app.data.repository.manga.translation.MangaVisionModelCatalog.file.copy(
                url = io.legado.app.data.repository.manga.engine.publicDetectorUrl))
        store.download()
        assertEquals(MangaOcrModelPhase.READY, store.state.value.phase)
        Log.i("ComponentTest", "public runtime verified")
        detector.download()
        assertEquals(MangaOcrModelPhase.READY, detector.state.value.phase)
        Log.i("ComponentTest", "public detector verified")
        detector.delete()
        store.delete()
    }

    @Test fun activeLeaseDelaysDeletionAndConcurrentRetryReusesFiles() = runBlocking {
        assumeTrue(BuildConfig.DEBUG)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val abi = io.legado.app.data.repository.manga.engine.runtimeAbi(context)
        val installed = File(context.noBackupFilesDir, "manga-runtime/1.28.0/$abi")
        assumeTrue(File(installed, "libonnxruntime.so").isFile)
        val root = File(context.cacheDir, "runtime-lease-test")
        var transfers = 0
        val store = MangaRuntimeStore(context, directory = root, publicSource = false) { spec, file, _ ->
            transfers++
            File(installed, spec.name).copyTo(file, overwrite = true)
        }
        store.delete()
        val first = async { store.download() }
        val second = async { store.download() }
        first.await()
        second.await()
        assertEquals(2, transfers)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val active = async {
            store.use {
                entered.complete(Unit)
                release.await()
                assertTrue(File(it, "libonnxruntime.so").isFile)
            }
        }
        entered.await()
        val deletion = async(start = CoroutineStart.UNDISPATCHED) { store.delete() }
        try {
            kotlinx.coroutines.delay(100)
            assertTrue(!deletion.isCompleted)
        } finally { release.complete(Unit) }
        active.await()
        deletion.await()
        assertEquals(MangaOcrModelPhase.MISSING, store.state.value.phase)
    }

    @Test fun partialAndCorruptLibrariesAreNotExecutable() = runBlocking {
        assumeTrue(BuildConfig.DEBUG && !(android.os.Build.SUPPORTED_ABIS.first().startsWith("x86") && File(InstrumentationRegistry.getInstrumentation().targetContext.applicationInfo.nativeLibraryDir).name.startsWith("arm")))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "runtime-negative-test")
        var pause = true
        val store = MangaRuntimeStore(context, directory = root, publicSource = false) { _, file, progress ->
            file.writeBytes(byteArrayOf(1, 2, 3))
            progress(3)
            if (pause) throw CancellationException("pause")
        }
        store.delete()
        assertTrue(runCatching { store.download() }.exceptionOrNull() is CancellationException)
        assertEquals(3L, store.state.value.downloadedBytes)
        assertEquals(MangaOcrModelPhase.MISSING, store.state.value.phase)
        pause = false
        assertTrue(runCatching { store.download() }.isFailure)
        assertEquals(MangaOcrModelPhase.FAILED, store.state.value.phase)
        assertTrue(runCatching { store.use { } }.exceptionOrNull() is MangaLocalEngineUnavailableException)
        store.delete()
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test fun downloadAndInfer() = runBlocking {
        assumeTrue(BuildConfig.DEBUG)
        val args = InstrumentationRegistry.getArguments()
        val koin = GlobalContext.get()
        val models = koin.get<MangaVisionModelGateway>() as MangaComponentGateway
        val engine = koin.get<MangaLocalEngine>()
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            Canvas(bitmap).drawText("HELLO", 80f, 315f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 92f
            })
            if (args.getString("offline") != "true") {
                models.runtime.delete()
                assertTrue(runCatching { engine.detectBubbles(bitmap) }.exceptionOrNull()
                    is MangaLocalEngineUnavailableException)
                models.delete()
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                val abi = when (val arch = File(context.applicationInfo.nativeLibraryDir).name) {
                    "arm64" -> "arm64-v8a"
                    "arm" -> "armeabi-v7a"
                    else -> arch
                }
                Log.i("ComponentTest", "runtime ABI=$abi")
                if (abi.startsWith("arm") && android.os.Build.SUPPORTED_ABIS.first().startsWith("x86")) {
                    models.runtime.refresh()
                    assertEquals(MangaOcrModelPhase.FAILED, models.runtime.state.value.phase)
                    assertTrue(runCatching { models.runtime.download() }.exceptionOrNull()
                        is MangaLocalEngineUnavailableException)
                    Log.i("ComponentTest", "translated ARM blocked before JNI")
                    return@runBlocking
                }
                val root = File(context.noBackupFilesDir, "manga-runtime/1.28.0/$abi")
                check(root.isDirectory || root.mkdirs())
                File(root, "libonnxruntime.so").writeText("obsolete")
                if (BuildConfig.MANGA_PUBLIC_COMPONENTS) {
                    val prefix = context.assets.open("manga-vision/$abi.ranges").bufferedReader().use {
                        it.readLine().substringAfterLast(" ")
                    }
                    File(root, "libonnxruntime.so.deflate").writeBytes(
                        prefix.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
                } else File(root, "libonnxruntime.so.part").writeBytes(byteArrayOf(127, 69, 76, 70))
                models.runtime.refresh()
                assertEquals(4L, models.runtime.state.value.downloadedBytes)
                assertTrue(models.runtime.state.value.needsUpdate)
                models.runtime.download()
                models.download()
            }
            models.runtime.refresh()
            models.refresh()
            assertEquals(MangaOcrModelPhase.READY, models.runtime.state.value.phase)
            assertEquals(MangaOcrModelPhase.READY, models.state.value.phase)
            val detections = engine.detectBubbles(bitmap)
            assertEquals(detections, engine.detectBubbles(bitmap))
            Log.i("ComponentTest", "detector OK, bubbles=${detections.size}")
            if (args.getString("models") == "true") {
                val ocr = MangaLocalOcrEngine.PADDLE_V6_TINY
                if (args.getString("publicModels") == "true" && args.getString("offline") != "true") {
                    koin.get<MangaOcrModelGateway>().apply { delete(ocr); download(ocr) }
                    koin.get<MangaInpaintModelGateway>().apply {
                        delete(MangaInpaintEngine.MI_GAN)
                        download(MangaInpaintEngine.MI_GAN)
                    }
                }
                if (args.getString("mirror") == "true" && args.getString("offline") != "true") {
                    val context = InstrumentationRegistry.getInstrumentation().targetContext
                    val files = MangaPaddleModelCatalog.files.getValue(ocr).map {
                        it.copy(url = "$COMPONENT_SOURCE/test-models/${it.name}")
                    }
                    MangaOcrModelRepository(context, catalogs = mapOf(ocr to files)).apply {
                        delete(ocr)
                        download(ocr)
                    }
                    val mode = MangaInpaintEngine.MI_GAN
                    val spec = MangaInpaintModelCatalog.files.getValue(mode)
                        .copy(url = "$COMPONENT_SOURCE/test-models/model.onnx")
                    MangaInpaintModelRepository(context, catalog = mapOf(mode to spec)).apply {
                        delete(mode)
                        download(mode)
                    }
                }
                koin.get<MangaOcrModelGateway>().refresh()
                val regions = engine.recognize(bitmap, "en", ocr, MangaOcrOptions())
                Log.i("ComponentTest", "OCR regions=${regions.size}")
                assertTrue(regions.isNotEmpty())
                val mode = MangaInpaintEngine.MI_GAN
                koin.get<MangaInpaintModelGateway>().refresh()
                engine.requireInpaint(mode)
                val before = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                val mask = BooleanArray(640 * 640) { it / 640 in 230..330 && it % 640 in 70..410 }
                engine.erase(bitmap, mask, mode)
                assertTrue(!bitmap.sameAs(before))
                before.recycle()
                Log.i("ComponentTest", "inpaint OK")
            }
        } finally { bitmap.recycle() }
    }
}
