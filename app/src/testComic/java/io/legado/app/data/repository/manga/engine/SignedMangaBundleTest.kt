package io.legado.app.data.repository.manga.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.concurrent.CancellationException

class SignedMangaBundleTest {
    @get:Rule val folder = TemporaryFolder()
    private val names = listOf("runtime.so", "detector.onnx")
    private fun store() = SignedMangaBundle(folder.root, keys.public, "arm64-v8a", 10012, "ort1", "vision4", names)
    private fun sign(bytes: ByteArray) = Signature.getInstance("SHA256withRSA").run {
        initSign(keys.private)
        update(bytes)
        sign()
    }
    private fun install(version: Int, header: String = "arm64-v8a 10012 10013 ort1 vision4",
                        badSignature: Boolean = false, badFile: Boolean = false, probe: (File) -> Unit = {}) {
        val body = ("mojing-bundle-v1 $version $header" + names.joinToString("") {
            val data = "$it-$version".toByteArray()
            val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { b -> "%02x".format(b) }
            "\n$it ${data.size} $hash"
        }).toByteArray()
        store().install(body, if (badSignature) sign(body).apply { this[lastIndex] = (last().toInt() xor 1).toByte() } else sign(body), {
            (if (badFile && it == names.last()) "$it-x" else "$it-$version").byteInputStream()
        }, probe)
    }
    private fun active() = store().load { it.name.toInt() }

    @Test fun signedCompatibility() {
        install(1)
        listOf("x86 10012 10013 ort1 vision4", "arm64-v8a 10013 10014 ort1 vision4",
            "arm64-v8a 1 10011 ort1 vision4", "arm64-v8a 1 10013 ort2 vision4",
            "arm64-v8a 1 10013 ort1 vision5").forEach {
            assertThrows(IllegalArgumentException::class.java) { install(2, it) }
        }
        assertThrows(IllegalArgumentException::class.java) { install(2, badSignature = true) }
        assertEquals(1, active())
    }

    @Test fun failedTransferAndFailedProbeKeepOldPair() {
        install(1)
        assertThrows(IllegalStateException::class.java) { install(2, badFile = true) }
        assertThrows(UnsatisfiedLinkError::class.java) { install(2) {
            assertEquals(1, active())
            throw UnsatisfiedLinkError()
        } }
        assertEquals(1, active())
        install(2)
        assertEquals(2, active())
    }

    @Test fun loadFailureRollsBackWithoutLoweringCeiling() {
        install(1)
        install(2)
        assertThrows(CancellationException::class.java) { store().load<Unit> { throw CancellationException() } }
        assertEquals(2, active())
        assertEquals("1", store().load { if (it.name == "2") throw UnsatisfiedLinkError() else it.name })
        assertEquals(1, active())
        for (v in 1..2) assertThrows(IllegalStateException::class.java) { install(v) }
        install(3)
        assertEquals(3, active())
    }

    @Test fun corruptionRecheckedOffline() {
        install(1)
        install(2)
        val file = File(folder.root, "2/detector.onnx")
        check(file.setWritable(true))
        file.writeText("detector.onnx-9")
        assertEquals(1, active())
        File(folder.root, "1/.manifest").writeText("forged")
        assertThrows(IllegalArgumentException::class.java) { active() }
    }

    companion object {
        private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }
}
