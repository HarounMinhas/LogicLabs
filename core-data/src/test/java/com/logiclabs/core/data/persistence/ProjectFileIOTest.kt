package com.logiclabs.core.data.persistence

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class ProjectFileIOTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun atomicReplacementPreservesUtf8AndCleansTemp() {
        val file = File(folder.root, "project.json")
        ProjectFileIO.write(file, "{\"title\":\"old\"}")
        val newValue = "{\"title\":\"café Ω\"}"
        ProjectFileIO.write(file, newValue)
        assertEquals(newValue, ProjectFileIO.read(file))
        assertEquals(listOf("project.json"), folder.root.list()!!.toList())
    }

    @Test fun boundedReadRejectsExtraByteAndMalformedUtf8() {
        assertEquals("abcd", ProjectFileIO.read(ByteArrayInputStream("abcd".toByteArray()), 4))
        assertThrows(IllegalArgumentException::class.java) {
            ProjectFileIO.read(ByteArrayInputStream("abcde".toByteArray()), 4)
        }
        assertThrows(java.nio.charset.CharacterCodingException::class.java) {
            ProjectFileIO.read(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28)))
        }
    }
    @Test fun binaryDocumentsAreBoundedWithoutUtf8Conversion() {
        val bytes = byteArrayOf(0x4c, 0x4c, 0x50, 0x52, 0xff.toByte())
        assertArrayEquals(bytes, ProjectFileIO.readBytes(ByteArrayInputStream(bytes), bytes.size))
        assertThrows(IllegalArgumentException::class.java) {
            ProjectFileIO.readBytes(ByteArrayInputStream(bytes), bytes.size - 1)
        }
    }
}
