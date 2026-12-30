package com.logiclabs.core.data.persistence

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Bounded UTF-8 reads and same-directory atomic replacement on Android API 26+. */
object ProjectFileIO {
    const val MAX_BYTES = 16 * 1024 * 1024

    fun read(input: InputStream, limit: Int = MAX_BYTES): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(readBytes(input, limit))).toString()

    /** Read binary and text project documents with the same bounded streaming limit. */
    fun readBytes(input: InputStream, limit: Int = MAX_BYTES): ByteArray {
        require(limit in 1..MAX_BYTES)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size() + 1))
            if (n < 0) break
            if (n == 0) {
                val one = input.read()
                if (one < 0) break
                out.write(one)
            } else out.write(buffer, 0, n)
            require(out.size() <= limit) { "Project file exceeds size limit" }
        }
        return out.toByteArray()
    }

    fun read(file: File): String = file.inputStream().use { read(it) }

    fun write(file: File, text: String) {
        require(text.length <= MAX_BYTES) { "Project exceeds size limit" }
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "Project exceeds size limit" }
        val target = file.toPath()
        val directory = requireNotNull(target.toAbsolutePath().parent)
        val temp = Files.createTempFile(directory, ".logiclabs-", ".tmp")
        try {
            FileOutputStream(temp.toFile()).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            // Fail without replacing the old project on a filesystem that cannot
            // guarantee atomic moves. A crash may leave an ignored .tmp file.
            Files.move(temp, target.toAbsolutePath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}
