package io.legado.app.feature.manga.translation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.legado.app.BuildConfig
import io.legado.app.data.repository.manga.engine.SignedMangaBundle
import io.legado.app.data.repository.manga.engine.runtimeAbi
import io.legado.app.data.repository.manga.translation.MangaLocalTextDetector
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Run separately after mlProbe. The only native input is the APK-pinned ML Kit library. */
@RunWith(AndroidJUnit4::class)
class SignedBundleDeviceTest {
    @Test fun offlineRollbackAndLoad() = runBlocking {
        assumeTrue(BuildConfig.DEBUG)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val abi = runtimeAbi(context)
        val spec = context.assets.open("manga-vision/mlkit-$abi.txt").bufferedReader().use { it.readText() }
        val name = spec.substringBefore(" ")
        val source = File(context.noBackupFilesDir, "manga-mlkit/17.0.0/$abi/$name")
        check(source.isFile)
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val staging = Files.createTempDirectory(context.cacheDir.toPath(), "bundle").toFile()
        val root = staging.canonicalFile
        android.util.Log.i("SignedLab", "canonicalized=${root != staging}, child=${File(root, "1").canonicalFile == File(root, "1")}")
        val code = BuildConfig.VERSION_CODE
        fun store() = SignedMangaBundle(root, keys.public, abi, code, "ml17", "ocr16", listOf(name))
        val image = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        try {
            for (v in 1..2) {
                val body = "mojing-bundle-v1 $v $abi $code $code ml17 ocr16\n$spec".toByteArray()
                val sig = Signature.getInstance("SHA256withRSA").run {
                    initSign(keys.private)
                    update(body)
                    sign()
                }
                store().install(body, sig, { source.inputStream() }) { dir ->
                    check(!File(dir, name).canWrite())
                }
            }
            val active = store().load {
                if (it.name == "2") throw UnsatisfiedLinkError("simulated load failure before JNI")
                System.load(File(it, name).absolutePath)
                it.name
            }
            assertEquals("1", active)
            assertEquals("1", store().load { it.name })
            image.eraseColor(Color.WHITE)
            Canvas(image).drawText("HELLO", 60f, 320f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 72f })
            assertEquals("HELLO", MangaLocalTextDetector.detect(image, "en").single().original)
        } finally {
            image.recycle()
            root.deleteRecursively()
        }
    }
}
