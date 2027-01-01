package io.legado.app.help

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import io.legado.app.constant.AppLog
import io.legado.app.feature.reader.platform.ReaderAndroidPaintFactory
import io.legado.app.help.http.okHttpClient
import io.legado.app.utils.FileDoc
import io.legado.app.utils.isContentScheme
import io.legado.app.utils.listFileDocs
import io.legado.app.utils.treeChildren
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

private val fontFileRegex = Regex("(?i).*\\.(ttf|otf|ttc)")
private val bundledUiOnlyFonts = setOf("number.ttf")

/** 支持按需在线下载安装的精选阅读字体，不占用安装包初始体积。 */
data class DownloadableFontPreset(
    val displayName: String,
    val fileName: String,
    val repository: String,
    val revision: String,
    val path: String,
    val sizeLabel: String,
    val bytes: Long,
    val sha256: String,
)

val downloadableFontPresets: List<DownloadableFontPreset> = listOf(
    DownloadableFontPreset(
        displayName = "霞鹜文楷",
        fileName = "霞鹜文楷.ttf",
        repository = "lxgw/LxgwWenKai",
        revision = "b3c80faad2a95745a1733ca96efabf3c169b3746",
        path = "fonts/TTF/LXGWWenKai-Regular.ttf",
        sizeLabel = "25.9 MB",
        bytes = 25937144L,
        sha256 = "9fe0868ce1910bfab748506c4d01015f257a1bcbc4ef08658b1744a6548ddc90",
    ),
    DownloadableFontPreset(
        displayName = "思源黑体",
        fileName = "思源黑体.otf",
        repository = "adobe-fonts/source-han-sans",
        revision = "a4f7cf94edfb9d7ffbdfc4841de276358bd7e0f2",
        path = "SubsetOTF/CN/SourceHanSansCN-Regular.otf",
        sizeLabel = "8.4 MB",
        bytes = 8429224L,
        sha256 = "e2bc8a2e7f37474b774fff8db758681ece40bb6947a90d571bce9dd60671a8e4",
    ),
    DownloadableFontPreset(
        displayName = "思源宋体",
        fileName = "思源宋体.otf",
        repository = "adobe-fonts/source-han-serif",
        revision = "7889f11bf31170b5d092a083b357c8c8130f89e0",
        path = "SubsetOTF/CN/SourceHanSerifCN-Regular.otf",
        sizeLabel = "11.6 MB",
        bytes = 11626108L,
        sha256 = "3754ea669c530e2473354f8f6d9f79680a44d7e26ec7d00eeabee4a7e0753c5d",
    ),
    DownloadableFontPreset(
        displayName = "方正盛世楷书",
        fileName = "方正盛世楷书.ttf",
        repository = "Serendiy-Coisini/MojingReader",
        revision = "7b5be119311d02bf86752614b13827063cdf168b",
        path = "fangzheng_shengshi_kaishu.ttf",
        sizeLabel = "5.4 MB",
        bytes = 5429000L,
        sha256 = "c5c62728b4c29a4f5bb2f99bdf6d0de098f74c806ec3dec59047365846ff9aab",
    ),
)

internal fun buildFontDownloadUrls(preset: DownloadableFontPreset): List<String> = with(preset) {
    val raw = "https://raw.githubusercontent.com/$repository/$revision/$path"
    listOf(raw, "https://cdn.jsdelivr.net/gh/$repository@$revision/$path", "https://gh-proxy.com/$raw")
}

private fun isValidFontHeader(file: File): Boolean {
    if (!file.isFile || file.length() < 100_000L) return false
    val magic = ByteArray(4)
    val read = runCatching {
        file.inputStream().use { it.read(magic) }
    }.getOrDefault(-1)
    if (read != 4) return false
    val b0 = magic[0].toInt() and 0xFF
    val b1 = magic[1].toInt() and 0xFF
    val b2 = magic[2].toInt() and 0xFF
    val b3 = magic[3].toInt() and 0xFF
    // TrueType (00 01 00 00), OpenType CFF ("OTTO"), Apple ("true"), TTC ("ttcf")
    val isTrueType = b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00
    val tag = String(magic, Charsets.US_ASCII)
    return isTrueType || tag == "OTTO" || tag == "true" || tag == "ttcf"
}

/**
 * 按需从云端镜像下载预置字体到应用私有目录，下载校验通过后清掉字体缓存以便立即生效。
 */
fun downloadPresetFont(context: Context, preset: DownloadableFontPreset): Result<FileDoc> = runCatching {
    val dir = fontDir(context) ?: error("无法访问应用字体目录")
    if (!dir.isDirectory && !dir.mkdirs()) error("创建字体目录失败")
    val target = File(dir, preset.fileName)
    if (isValidFontHeader(target)) {
        ReaderAndroidPaintFactory.clearTypefaceCache()
        return@runCatching FileDoc.fromUri(Uri.fromFile(target), false)
    }
    var lastError: Exception? = null
    for (url in buildFontDownloadUrls(preset)) {
        try {
            val request = Request.Builder().url(url).build()
            okHttpClient.newCall(request).execute().use { response ->
                check(response.code == 200) { "HTTP ${response.code}" }
                installPresetFont(target, response.body.byteStream(), preset.bytes, preset.sha256)
            }
        } catch (e: Exception) {
            lastError = e
            AppLog.put("字体节点下载失败 ($url): ${e.localizedMessage}")
            continue
        }
        ReaderAndroidPaintFactory.clearTypefaceCache()
        return@runCatching FileDoc.fromUri(Uri.fromFile(target), false)
    }
    throw (lastError ?: IllegalStateException("所有字体下载节点均不可达"))
}

internal fun installPresetFont(target: File, input: InputStream, bytes: Long, sha256: String) {
    val temp = File.createTempFile("preset-", ".tmp", target.parentFile)
    try {
        val digest = MessageDigest.getInstance("SHA-256")
        var remaining = bytes
        temp.outputStream().buffered().use { output ->
            val buffer = ByteArray(65536)
            while (remaining > 0) {
                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                check(count > 0) { "字体文件不完整" }
                digest.update(buffer, 0, count)
                output.write(buffer, 0, count)
                remaining -= count
            }
            check(input.read() == -1) { "字体文件超过预期大小" }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        check(actual == sha256 && isValidFontHeader(temp)) { "字体文件校验失败" }
        Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE)
    } finally {
        temp.delete()
    }
}

/** 是否是受支持的字体文件名。 */
fun isFontFileName(name: String): Boolean = name.matches(fontFileRegex)

/**
 * 纯文件目录扫描：按 [fontFileRegex] 过滤目录下的字体文件。
 *
 * 不依赖 Android 类型，便于在 JVM 单测里验证 file:// 目录这条路径；
 * 路径不存在、不是目录或没有读取权限时返回 null，调用方据此标记为不可访问。
 */
internal fun listFontFilesInDir(dir: File): List<File>? =
    if (dir.isDirectory) {
        dir.listFiles()?.filter { it.isFile && isFontFileName(it.name) }
    } else {
        null
    }

/**
 * 应用私有字体目录 `Android/data/{package}/files/font`。
 *
 * 「导入字体」与排版/主题包导入的字体都放在这里，读取不需要任何存储授权，
 * 因此在任何 ROM 上都可用。
 */
fun fontDir(context: Context): File? = context.getExternalFilesDir(null)?.let { File(it, "font") }

/**
 * 已配置的字体文件夹的读取结果。UI 依赖它区分“空目录”和“读不了”，
 * 避免用户什么都看不到却没有任何解释。
 */
sealed interface FontFolderRead {

    /** 没有配置字体文件夹。 */
    data object NotConfigured : FontFolderRead

    /**
     * 读到了目录内容。
     * @param fonts 其中的字体文件（目录里可能只有非字体文件，这时为空）
     */
    data class Loaded(val fonts: List<FileDoc>) : FontFolderRead

    /**
     * 目录能访问，但一个条目都没读出来。
     * 部分国产 ROM 的文件选择器返回的 tree URI 就是这种情况：查询不报错也没有结果。
     */
    data object Empty : FontFolderRead

    /** 目录读不了：授权失效、不是目录，或者查询直接抛异常。 */
    data object Unreadable : FontFolderRead
}

/**
 * 字体扫描结果。
 *
 * @param fontFiles 可用字体：配置的字体文件夹 + 应用私有字体目录，按文件名去重
 * @param folder 配置的字体文件夹的读取结果
 */
data class FontScanResult(
    val fontFiles: List<FileDoc>,
    val folder: FontFolderRead,
)

/**
 * 将安装包 `assets/font` 内置的默认阅读字体（如方正盛世楷书）自动释放到应用私有字体目录，
 * 保证开箱即作为已安装默认字体展示并可直接选用，其余扩展字体仍保持云端按需下载。
 */
fun ensureBundledFontsInstalled(context: Context) {
    val dir = fontDir(context) ?: return
    if (!dir.isDirectory && !dir.mkdirs()) return
    val assetFonts = runCatching { context.assets.list("font").orEmpty() }.getOrDefault(emptyArray())
    var extractedAny = false
    for (name in assetFonts) {
        if (name in bundledUiOnlyFonts || !isFontFileName(name)) continue
        val target = File(dir, name)
        if (isValidFontHeader(target)) continue
        val tempFile = File(dir, "$name.tmp")
        runCatching {
            context.assets.open("font/$name").use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            }
            if (!isValidFontHeader(tempFile)) {
                error("内置字体文件头校验失败: $name")
            }
            target.delete()
            if (!tempFile.renameTo(target)) {
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            }
            extractedAny = true
        }.onFailure {
            tempFile.delete()
            target.delete()
            AppLog.put("释放内置字体失败: $name", it)
        }
    }
    if (extractedAny) {
        ReaderAndroidPaintFactory.clearTypefaceCache()
    }
}

/**
 * 扫描可用字体。
 *
 * 应用私有字体目录始终参与列表，因为「导入字体」的结果就放在那里，
 * 否则用户配置了字体文件夹之后就再也看不到导入的字体。
 */
fun scanFontFiles(context: Context, folderUri: Uri?): FontScanResult {
    ensureBundledFontsInstalled(context)
    val privateFonts = fontDir(context)?.listFileDocs { isFontFileName(it.name) }.orEmpty()
    if (folderUri == null) {
        return FontScanResult(privateFonts, FontFolderRead.NotConfigured)
    }
    val folder = readFontFolder(context, folderUri)
    val folderFonts = (folder as? FontFolderRead.Loaded)?.fonts.orEmpty()
    if (folderFonts.isEmpty()) {
        return FontScanResult(privateFonts, folder)
    }
    // 同名时以配置的字体文件夹优先：用户显式选过的那一份应该生效
    val merged = LinkedHashMap<String, FileDoc>(folderFonts.size + privateFonts.size)
    folderFonts.forEach { merged[it.name] = it }
    privateFonts.forEach { merged.putIfAbsent(it.name, it) }
    return FontScanResult(merged.values.toList(), folder)
}

/**
 * 把用户选中的字体文件复制进应用私有字体目录。
 *
 * 这是“系统文件夹选择器读不出内容”的兜底路径：`ACTION_OPEN_DOCUMENT` 给的是单个文件的
 * 授权，不需要遍历目录、不需要「所有文件访问」，任何 ROM 都能用；复制完成后也不再需要
 * 保留任何授权。
 *
 * @return 实际导入的字体数量
 */
fun importFontFiles(context: Context, uris: List<Uri>): Int {
    val dir = fontDir(context) ?: return 0
    if (!dir.isDirectory && !dir.mkdirs()) {
        AppLog.put("创建字体目录失败: $dir")
        return 0
    }
    var imported = 0
    uris.forEach { uri ->
        val name = runCatching {
            DocumentFile.fromSingleUri(context, uri)?.name ?: uri.lastPathSegment.orEmpty()
        }.getOrDefault("")
        if (!isFontFileName(name)) {
            AppLog.put("忽略非字体文件: $uri")
            return@forEach
        }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // 只取文件名，避免 uri 里带出目录分隔符
                File(dir, File(name).name).outputStream().use(input::copyTo)
            } ?: error("打开输入流失败")
        }.onSuccess {
            imported++
        }.onFailure {
            AppLog.put("导入字体失败: $uri", it)
        }
    }
    return imported
}

private fun readFontFolder(context: Context, folderUri: Uri): FontFolderRead {
    if (!folderUri.isContentScheme()) {
        val dir = File(folderUri.path ?: folderUri.toString())
        val fonts = listFontFilesInDir(dir)
        if (fonts == null) {
            AppLog.put("字体文件夹不可访问: $folderUri")
            return FontFolderRead.Unreadable
        }
        return FontFolderRead.Loaded(fonts.map(FileDoc::fromFile))
    }
    return readTreeFontFolder(context, folderUri)
}

/**
 * 读取 SAF tree URI。
 *
 * 部分国产 ROM（ColorOS 等）的文件选择器返回的 tree URI 用常规方式查不到任何子条目，
 * 这里依次尝试三种取法，任意一种拿到条目就用它：
 * 1. `getDocumentId` —— 与 `FileDoc.list()` 一致，绝大多数设备走这条；
 * 2. `getTreeDocumentId` —— 处理 `tree/{root}/document/{doc}` 形式的 URI；
 * 3. `DocumentFile` 自己的实现 —— 对 provider 的 projection 兼容性更好。
 */
private fun readTreeFontFolder(context: Context, folderUri: Uri): FontFolderRead {
    var lastError: Throwable? = null
    var queried = false
    val readers = listOf<Pair<String, () -> List<FileDoc>>>(
        "documentId" to {
            treeChildren(context, folderUri, DocumentsContract.getDocumentId(folderUri))
        },
        "treeDocumentId" to {
            treeChildren(context, folderUri, DocumentsContract.getTreeDocumentId(folderUri))
        },
        "documentFile" to {
            DocumentFile.fromTreeUri(context, folderUri)?.listFiles()
                ?.map(FileDoc::fromDocumentFile)
                .orEmpty()
        },
    )
    for ((label, read) in readers) {
        val entries = try {
            read()
        } catch (e: Exception) {
            lastError = e
            AppLog.put("读取字体文件夹失败[$label]: $folderUri", e)
            continue
        }
        queried = true
        if (entries.isEmpty()) continue
        return FontFolderRead.Loaded(
            fonts = entries.filter { !it.isDir && isFontFileName(it.name) },
        )
    }
    return if (queried) {
        AppLog.put("字体文件夹查不到任何条目, 可能是系统文件选择器不支持: $folderUri")
        FontFolderRead.Empty
    } else {
        AppLog.put("字体文件夹不可访问: $folderUri", lastError)
        FontFolderRead.Unreadable
    }
}
