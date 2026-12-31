package io.legado.app.data.repository.manga.engine

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.util.concurrent.CancellationException

/** Local lab channel. The caller supplies a pinned key and an isolated private directory.
 * One process, one owner. Native probes must run in a fresh process, never hot-swap JNI.
 */
internal class SignedMangaBundle(
    private val root: File,
    private val key: PublicKey,
    private val abi: String,
    private val appCode: Int,
    private val engineApi: String,
    private val modelApi: String,
    private val names: List<String>,
) {
    private data class Entry(val name: String, val size: Long, val hash: String)
    private data class Release(val version: Long, val entries: List<Entry>)
    private data class State(val ceiling: Long, val current: Long, val previous: Long)

    private val pointer = File(root, "active")
    private fun state(): State {
        if (!pointer.exists()) return State(0, 0, 0)
        val fields = pointer.readText().split(" ").map { it.toLong() }
        require(fields.size == 3 && fields[0] >= fields[1] && fields[1] >= fields[2] && fields[2] >= 0)
        return State(fields[0], fields[1], fields[2])
    }

    private fun commit(s: State) {
        val temp = File(root, "active.tmp")
        temp.outputStream().use {
            it.write("${s.ceiling} ${s.current} ${s.previous}".toByteArray())
            it.fd.sync()
        }
        Files.move(temp.toPath(), pointer.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun parse(body: ByteArray, signature: ByteArray): Release {
        require(body.size in 1..8192 && signature.size in 1..512)
        require(Signature.getInstance("SHA256withRSA").run {
            initVerify(key)
            update(body)
            verify(signature)
        })
        val lines = body.decodeToString(throwOnInvalidSequence = true).split('\n')
        val h = lines.first().split(" ")
        require(h.size == 7 && h[0] == "mojing-bundle-v1" && h[2] == abi &&
            appCode in h[3].toInt()..h[4].toInt() && h[5] == engineApi && h[6] == modelApi)
        val entries = lines.drop(1).map {
            val row = it.split(" ")
            require(row.size == 3 && row[0].matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,95}")))
            require(row[1].toLong() in 1..268435456L && row[2].matches(Regex("[0-9a-f]{64}")))
            Entry(row[0], row[1].toLong(), row[2])
        }
        require(entries.isNotEmpty() && entries.map { it.name } == names && names.distinct() == names)
        return Release(h[1].toLong().also { require(it > 0) }, entries)
    }

    private fun verified(version: Long): File {
        val dir = File(root, version.toString())
        check(dir.canonicalFile == dir.absoluteFile)
        check(dir.list()?.toSet() == names.toSet() + setOf(".manifest", ".sig"))
        check(File(dir, ".manifest").length() in 1..8192 && File(dir, ".sig").length() in 1..512)
        val release = parse(File(dir, ".manifest").readBytes(), File(dir, ".sig").readBytes())
        check(release.version == version)
        for (entry in release.entries) {
            val file = File(dir, entry.name)
            check(file.length() == entry.size && file.canonicalFile == file.absoluteFile)
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().use {
                val buffer = ByteArray(65536)
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    hash.update(buffer, 0, n)
                }
            }
            check(hash.digest().joinToString("") { "%02x".format(it) } == entry.hash)
        }
        return dir
    }

    @Synchronized
    fun install(body: ByteArray, signature: ByteArray, source: (String) -> InputStream, probe: (File) -> Unit) {
        val release = parse(body, signature)
        check(root.isDirectory || root.mkdirs())
        val old = state()
        check(release.version > old.ceiling)
        val dir = File(root, release.version.toString())
        check(dir.canonicalFile == dir.absoluteFile)
        if (dir.exists()) check(dir.deleteRecursively()) // uncommitted staging from interrupted install
        check(dir.mkdir())
        try {
            File(dir, ".manifest").writeBytes(body)
            File(dir, ".sig").writeBytes(signature)
            for (entry in release.entries) {
                val target = File(dir, entry.name)
                source(entry.name).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var left = entry.size
                        while (left > 0) {
                            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                            check(n > 0)
                            output.write(buffer, 0, n)
                            left -= n
                        }
                        check(input.read() == -1)
                        output.fd.sync()
                    }
                }
                check(target.setReadOnly())
            }
            probe(verified(release.version))
            commit(State(release.version, release.version, old.current))
        } finally {
            if (state().current != release.version) dir.deleteRecursively()
        }
        if (old.previous > 0) File(root, old.previous.toString()).deleteRecursively()
    }

    @Synchronized
    fun <T> load(open: (File) -> T): T {
        val s = state()
        check(s.current > 0)
        try {
            return open(verified(s.current))
        } catch (failure: Throwable) {
            if (s.previous == 0L || failure is CancellationException ||
                (failure !is Exception && failure !is LinkageError)) throw failure
            val restored = open(verified(s.previous))
            commit(State(s.ceiling, s.previous, 0))
            return restored
        }
    }
}
