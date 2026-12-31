package io.legado.app.data.repository.manga.engine

import android.content.Context
import android.os.Build
import io.legado.app.BuildConfig
import io.legado.app.R
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import io.legado.app.data.repository.manga.translation.MangaOcrModelFile
import io.legado.app.data.repository.manga.translation.MangaVisionModelCatalog
import io.legado.app.data.repository.manga.translation.MangaVisionModelRepository
import io.legado.app.data.repository.manga.translation.downloadMangaOcrFile
import io.legado.app.domain.gateway.MangaComponentGateway
import io.legado.app.domain.gateway.MangaVisionModelGateway
import io.legado.app.domain.model.manga.MangaOcrModelPhase
import io.legado.app.domain.model.manga.MangaVisionModelState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

// The lab server is only reachable via the device loopback (adb reverse).
internal const val COMPONENT_SOURCE = "http://127.0.0.1:18963"

private const val ARCHIVE = "https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/" +
    "onnxruntime-android/1.28.0/onnxruntime-android-1.28.0.aar"
private const val VISION = "https://raw.githubusercontent.com/Serendiy-Coisini/MojingReader/" +
    "0a43d3b797b3a8be97a8267311cb81724135a933/app/src/comic/assets/manga-vision"

internal val publicDetectorUrl = "$VISION/${MangaVisionModelCatalog.MODEL}"

internal class MangaComponents(
    override val runtime: MangaRuntimeStore,
    override val mlKit: MangaRuntimeStore,
    val detector: MangaVisionModelRepository,
) : MangaComponentGateway, MangaVisionModelGateway by detector {
    constructor(context: Context) : this(
        MangaRuntimeStore(context),
        MangaRuntimeStore(context, ml = true),
        MangaVisionModelRepository(context, spec = MangaVisionModelCatalog.file.copy(
            url = if (BuildConfig.MANGA_PUBLIC_COMPONENTS) publicDetectorUrl
                else "$COMPONENT_SOURCE/${MangaVisionModelCatalog.MODEL}"
        ))
    )
}

// A 32-bit install or a native bridge may use a different ABI than the device's first choice.
internal fun runtimeAbi(context: Context): String = when (File(context.applicationInfo.nativeLibraryDir).name) {
    "arm64" -> "arm64-v8a"
    "arm" -> "armeabi-v7a"
    "x86_64" -> "x86_64"
    "x86" -> "x86"
    else -> if (android.os.Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS.first()
        else Build.SUPPORTED_32_BIT_ABIS.first()
}

/** The catalog comes from the signed APK, never from the download server. */
internal class MangaRuntimeStore(
    private val context: Context,
    private val abi: String = runtimeAbi(context),
    private val ml: Boolean = false,
    private val directory: File = File(context.noBackupFilesDir,
        if (ml) "manga-mlkit/17.0.0/$abi" else "manga-runtime/1.28.0/$abi"),
    private val publicSource: Boolean = BuildConfig.MANGA_PUBLIC_COMPONENTS,
    private val fetch: suspend (MangaOcrModelFile, File, (Long) -> Unit) -> Unit = ::resumeRuntimeFile,
) : MangaVisionModelGateway {
    private val lock = Mutex()
    private val status = MutableStateFlow(MangaVisionModelState())
    override val state = status.asStateFlow()
    // ORT 1.28 crashes during CPU initialization under the x86 Android native bridge.
    // Do not enter JNI on this combination, even if a previous build cached the files.
    private val translatedArm = abi.startsWith("arm") && Build.SUPPORTED_ABIS.first().startsWith("x86")

    private fun requireNativeAbi() {
        if (translatedArm) throw MangaLocalEngineUnavailableException(
            context.getString(R.string.manga_runtime_native_required))
    }
    private val catalog = if (ml) "mlkit-$abi" else abi
    private val files by lazy {
        context.assets.open("manga-vision/$catalog.txt").bufferedReader().useLines { lines ->
            lines.map { line ->
                val (name, bytes, digest) = line.split(" ")
                MangaOcrModelFile(name, "$COMPONENT_SOURCE/$abi/$name", bytes.toLong(), digest)
            }.toList()
        }.also { specs ->
            check(specs.map { it.name } == if (ml) listOf("libmlkit_google_ocr_pipeline.so") else listOf("libonnxruntime.so", "libonnxruntime4j_jni.so"))
        }
    }
    private data class Range(val offset: Long, val wire: MangaOcrModelFile)

    private val ranges by lazy {
        if (!publicSource) emptyMap() else
            context.assets.open("manga-vision/$catalog.ranges").bufferedReader().useLines { lines ->
                lines.associate { line ->
                    val (name, start, length, digest) = line.split(" ")
                    name to Range(start.toLong(), MangaOcrModelFile(name, ARCHIVE, length.toLong(), digest))
                }
            }
    }

    private fun transfer(spec: MangaOcrModelFile) = ranges[spec.name]?.wire ?: spec
    private fun partialFile(spec: MangaOcrModelFile) =
        File(directory, spec.name + if (publicSource) ".deflate" else ".part")

    private val total get() = files.sumOf { transfer(it).bytes }

    // All mirrors must serve precisely the same pinned archive. Never trust a
    // mirror's metadata or continue past the expected byte range.
    private suspend fun fetchRange(range: Range, part: File, progress: (Long) -> Unit) {
        val spec = range.wire
        val path = spec.url.substringAfter("/maven2/")
        val sources = if (ml) {
            val artifact = "com/google/mlkit/text-recognition-bundled-common/17.0.0/text-recognition-bundled-common-17.0.0.aar"
            listOf("https://dl.google.com/dl/android/maven2/$artifact",
                "https://maven.aliyun.com/repository/google/$artifact",
                "https://repo.huaweicloud.com/repository/maven/$artifact")
        } else listOf(spec.url, "https://maven.aliyun.com/repository/central/$path",
            "https://repo.huaweicloud.com/repository/maven/$path")
        for ((index, source) in sources.withIndex()) {
            currentCoroutineContext().ensureActive()
            try {
                downloadMangaOcrFile(spec.copy(url = source), part, progress, resume = true,
                    archiveOffset = range.offset)
                if (valid(part, spec)) return
                throw java.io.IOException("Invalid component range")
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (failure is CancellationException || index == sources.lastIndex ||
                    (failure !is java.io.IOException && failure !is IllegalStateException)) throw failure
                if (part.length() >= spec.bytes) check(part.delete())
                kotlinx.coroutines.delay(500L shl index)
            }
        }
    }

    private suspend fun unpack(source: File, spec: MangaOcrModelFile, target: File) {
        val inflater = Inflater(true)
        try {
            InflaterInputStream(source.inputStream().buffered(), inflater).use { input ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(65536)
                    var written = 0L
                    while (written < spec.bytes) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        check(count > 0 && written + count <= spec.bytes)
                        output.write(buffer, 0, count)
                        written += count
                    }
                }
            }
        } finally { inflater.end() }
    }
    private var ready = false

    private fun valid(file: File, spec: MangaOcrModelFile): Boolean {
        if (!file.isFile || file.length() != spec.bytes) return false
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { source ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == spec.sha256
    }

    private fun inspect() {
        ready = false
        if (translatedArm) {
            status.value = MangaVisionModelState(MangaOcrModelPhase.FAILED,
                error = context.getString(R.string.manga_runtime_native_required))
            return
        }
        var installed = 0L
        var partial = 0L
        var outdated = false
        for (spec in files) {
            if (valid(File(directory, spec.name), spec)) installed += transfer(spec).bytes
            else {
                outdated = outdated || File(directory, spec.name).exists()
                partial += partialFile(spec).length().coerceAtMost(transfer(spec).bytes)
            }
        }
        ready = installed == total
        status.value = MangaVisionModelState(
            if (ready) MangaOcrModelPhase.READY else MangaOcrModelPhase.MISSING,
            installed + partial, total, needsUpdate = outdated
        )
    }

    override suspend fun refresh() = withContext(Dispatchers.IO) { lock.withLock { inspect() } }

    override suspend fun download() = withContext(Dispatchers.IO) {
        lock.withLock {
            requireNativeAbi()
            ready = false
            try {
                check(directory.isDirectory || directory.mkdirs())
                var offset = 0L
                for (spec in files) {
                    val target = File(directory, spec.name)
                    if (!valid(target, spec)) {
                        val wire = transfer(spec)
                        val part = partialFile(spec)
                        val range = ranges[spec.name]
                        status.value = MangaVisionModelState(MangaOcrModelPhase.DOWNLOADING, offset, total)
                        val unpacked = File(directory, spec.name + ".new")
                        if (unpacked.exists()) check(unpacked.delete())
                        if (part.length() > wire.bytes || (part.length() == wire.bytes && !valid(part, wire))) {
                            check(part.delete())
                        }
                        val needed = wire.bytes - part.length() + (if (range == null) 0L else spec.bytes)
                        check(directory.usableSpace >= needed + 1024 * 1024) {
                            context.getString(R.string.manga_runtime_storage)
                        }
                        val progress: (Long) -> Unit = { count ->
                            status.value = MangaVisionModelState(MangaOcrModelPhase.DOWNLOADING, offset + count, total)
                        }
                        if (part.length() < wire.bytes) {
                            if (range == null) fetch(wire, part, progress)
                            else fetchRange(range, part, progress)
                        }
                        currentCoroutineContext().ensureActive()
                        val staged = if (range == null) part else unpacked
                        try {
                            check(valid(part, wire)) { context.getString(R.string.manga_ocr_integrity_failed) }
                            if (range != null) {
                                unpack(part, spec, staged)
                                check(valid(staged, spec)) { context.getString(R.string.manga_ocr_integrity_failed) }
                            }
                            currentCoroutineContext().ensureActive()
                            check(staged.setReadOnly())
                            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                                StandardCopyOption.REPLACE_EXISTING)
                        } finally {
                            staged.delete()
                            if (range != null) part.delete()
                        }
                    }
                    offset += transfer(spec).bytes
                }
                inspect()
            } catch (failure: Exception) {
                withContext(NonCancellable) { inspect() }
                currentCoroutineContext().ensureActive()
                if (failure !is CancellationException) status.value = status.value.copy(
                    phase = MangaOcrModelPhase.FAILED, error = failure.message?.take(200))
                throw failure
            }
        }
    }

    override suspend fun delete() = withContext(Dispatchers.IO) {
        lock.withLock {
            ready = false
            try {
                for (spec in files) for (suffix in listOf("", ".part", ".deflate", ".new")) {
                    Files.deleteIfExists(File(directory, spec.name + suffix).toPath())
                }
            } finally { inspect() }
        }
    }

    private var loaded = false

    suspend fun <T> useMlKit(action: suspend () -> T): T = use { dir ->
        check(ml)
        if (!loaded) {
            try {
                System.load(File(dir, files.single().name).absolutePath)
                System.loadLibrary("mlkit_google_ocr_pipeline")
                loaded = true
            } catch (failure: LinkageError) {
                throw MangaLocalEngineFailureException(context.getString(R.string.manga_mlkit_needed), failure)
            }
        }
        action()
    }

    // Keep the lease through each native call, including non-cancellable inference.
    suspend fun <T> use(block: suspend (File) -> T): T = withContext(Dispatchers.IO) {
        lock.withLock {
            requireNativeAbi()
            if ((!ready && status.value.phase == MangaOcrModelPhase.CHECKING) || (ml && !loaded)) inspect()
            if (!ready) throw MangaLocalEngineUnavailableException(context.getString(if (ml) R.string.manga_mlkit_needed else R.string.manga_runtime_needed))
            block(directory)
        }
    }
}

private suspend fun resumeRuntimeFile(spec: MangaOcrModelFile, file: File, progress: (Long) -> Unit) =
    downloadMangaOcrFile(spec, file, progress, resume = true)
