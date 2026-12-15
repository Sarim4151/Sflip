package com.sarim.frameoverlay.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalPainterModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg names: String): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> names.forEach { z.putNextEntry(ZipEntry(it)); z.write(ByteArray(16)); z.closeEntry() } }
        return ByteArrayInputStream(out.toByteArray())
    }

    private val model = (LocalPainterModel.REQUIRED_FILES + "extra.weight.bin").toTypedArray()

    @Test
    fun installsZippedFolderAndReplacesOldModel() {
        val files = tmp.newFolder()
        val first = LocalPainterModel.installFromZip(zip(*model.map { "bins/$it" }.toTypedArray()), files, minBinFiles = 3, minTotalBytes = 1)
        assertTrue(first.problem, first.ok)
        val dir = File(files, LocalPainterModel.MODEL_DIR)
        assertTrue(LocalPainterModel.REQUIRED_FILES.all { File(dir, it).isFile })
        // A second install with files at the zip root replaces the first and leaves no staging folders.
        assertTrue(LocalPainterModel.installFromZip(zip(*model), files, minBinFiles = 3, minTotalBytes = 1).ok)
        assertEquals(setOf("painter-sd15"), File(files, "models").list()!!.toSet())
    }

    @Test
    fun rejectsIncompleteModelAndKeepsTheOldOne() {
        val files = tmp.newFolder()
        LocalPainterModel.installFromZip(zip(*model), files, minBinFiles = 3, minTotalBytes = 1)
        val bad = LocalPainterModel.installFromZip(zip("a.bin", "b.bin", "c.bin"), files, minBinFiles = 3, minTotalBytes = 1)
        assertFalse(bad.ok)
        assertTrue(bad.problem!!.contains("missing"))
        assertTrue(LocalPainterModel.inspect(File(files, LocalPainterModel.MODEL_DIR), 3, 1).ok)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsZipEntriesThatEscapeTheModelFolder() {
        LocalPainterModel.installFromZip(zip("../../evil.bin"), tmp.newFolder(), minBinFiles = 1, minTotalBytes = 1)
    }
}
